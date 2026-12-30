package com.example.ai.brain

import com.example.ai.models.AIModel
import com.example.ai.models.AutoConfigureReport
import com.example.ai.models.CircuitState
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderId
import com.example.ai.models.ProviderStatus
import com.example.ai.providers.AIProviderAdapter
import com.example.ai.repository.AIRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Full 11-step Auto Configure pipeline:
 * 1. Detect all providers
 * 2. Check available API keys / built-in auth
 * 3. Validate credentials & endpoint safety
 * 4. Fetch available models dynamically
 * 5. Identify verified zero-cost models
 * 6. Live test eligible models
 * 7. Measure response latency
 * 8. Check provider availability
 * 9. Calculate dynamic priority ranking
 * 10. Persist updated states to Room + policy DataStore
 * 11. Activate the best eligible provider & model
 *
 * Never generates fake keys or marks an untested provider as CONNECTED.
 */
class AutoConfigurationManager(
    private val repository: AIRepository,
    private val adapters: Map<ProviderId, AIProviderAdapter>,
    private val modelDiscovery: ModelDiscoveryManager,
    private val healthMonitor: ProviderHealthMonitor,
    private val modelSelector: SmartModelSelector,
    private val router: AIProviderRouter,
    private val usageTracker: UsageTracker,
) {
    suspend fun runAutoConfigure(
        onProgress: (String) -> Unit = {},
    ): AutoConfigureReport {
        val policy = repository.policyFlow.first()
        repository.ensureDefaultProviders()
        val providers = repository.getProvidersSnapshot()
        var testedCount = 0
        var connectedCount = 0
        var totalFreeModels = 0
        val scoredCandidates = mutableListOf<Triple<ProviderId, String, Int>>()

        usageTracker.log("INFO", "AutoConfig", "Starting Auto Configure across ${providers.size} providers")

        for (provider in providers) {
            onProgress("Checking ${provider.id.displayName}…")
            if (!provider.isConfigured) {
                repository.saveProvider(
                    provider.copy(
                        status = ProviderStatus.NOT_CONFIGURED,
                        lastError = "No API key saved for ${provider.id.displayName}.",
                    )
                )
                continue
            }
            if (provider.id == ProviderId.OLLAMA && !provider.enabled) {
                // Only probe optional local Ollama when explicitly enabled by the user
                continue
            }
            val adapter = adapters[provider.id] ?: continue
            val apiKey = repository.keyManager.getApiKey(provider.id)
            val baseUrl = repository.keyManager.getBaseUrl(provider.id)

            onProgress("Discovering models on ${provider.id.displayName}…")
            val discovered = modelDiscovery.discoverForProvider(provider, policy.connectionTimeoutSec)
            val models = discovered.getOrElse { err ->
                testedCount++
                val mappedStatus = when {
                    err.message?.contains("401") == true || err.message?.contains("403") == true -> ProviderStatus.INVALID_KEY
                    err.message?.contains("429") == true -> ProviderStatus.RATE_LIMITED
                    else -> ProviderStatus.UNAVAILABLE
                }
                repository.saveProvider(
                    provider.copy(
                        status = mappedStatus,
                        circuitState = CircuitState.OPEN,
                        lastTestedAtMillis = System.currentTimeMillis(),
                        lastError = err.message.orEmpty().take(260),
                        consecutiveFailures = provider.consecutiveFailures + 1,
                    )
                )
                continue
            }

            val freeModels = models.filter { it.pricingTier == PricingTier.VERIFIED_FREE }
            totalFreeModels += freeModels.size
            val candidateModel = modelSelector.selectBestModel(
                provider = provider,
                models = models,
                request = com.example.ai.models.AIRequest(
                    systemPrompt = "",
                    userPrompt = "Ping",
                    featureTag = "auto_config",
                ),
                policy = policy,
            )

            if (candidateModel == null) {
                repository.saveProvider(
                    provider.copy(
                        status = if (policy.freeOnlyMode) ProviderStatus.QUOTA_EXHAUSTED else ProviderStatus.UNAVAILABLE,
                        lastTestedAtMillis = System.currentTimeMillis(),
                        lastError = modelSelector.explainRejection(provider, models, policy),
                        quotaInfo = "${freeModels.size} free / ${models.size} total models",
                    )
                )
                continue
            }

            onProgress("Testing ${provider.id.displayName} (${candidateModel.modelId})…")
            testedCount++
            try {
                val res = adapter.testConnection(baseUrl, apiKey, candidateModel.modelId, policy.connectionTimeoutSec)
                if (res.ok) {
                    connectedCount++
                    val updatedModels = models.map { m ->
                        if (m.modelId == res.testedModelId) m.copy(lastLatencyMs = res.latencyMs) else m
                    }
                    repository.replaceModelsForProvider(provider.id, updatedModels)
                    val healthy = healthMonitor.onSuccess(
                        provider = provider.copy(enabled = true),
                        latencyMs = res.latencyMs,
                        quotaSummary = res.quotaSummary.ifBlank { "${freeModels.size} free / ${models.size} total" },
                        testedModelId = res.testedModelId,
                    )
                    repository.saveProvider(healthy)
                    val score = healthMonitor.computePriorityScore(healthy, policy, res.latencyMs)
                    scoredCandidates.add(Triple(provider.id, res.testedModelId, score))
                } else {
                    val err = res.exception
                    val updated = if (err != null) {
                        healthMonitor.onFailure(provider, err, policy)
                    } else {
                        provider.copy(
                            status = ProviderStatus.UNAVAILABLE,
                            lastTestedAtMillis = System.currentTimeMillis(),
                            lastError = res.errorMessage,
                            consecutiveFailures = provider.consecutiveFailures + 1,
                        )
                    }
                    repository.saveProvider(updated)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                repository.saveProvider(
                    provider.copy(
                        status = ProviderStatus.UNAVAILABLE,
                        lastTestedAtMillis = System.currentTimeMillis(),
                        lastError = e.message.orEmpty().take(240),
                    )
                )
            }
        }

        // Recompute and persist priorities based on live scores
        val ranked = scoredCandidates.sortedByDescending { it.third }
        val latestProviders = repository.getProvidersSnapshot()
        ranked.forEachIndexed { idx, (pid, modelId, _) ->
            val p = latestProviders.firstOrNull { it.id == pid } ?: return@forEachIndexed
            repository.saveProvider(p.copy(priority = idx + 1, selectedModelId = modelId))
        }

        val best = ranked.firstOrNull()
        val backup = ranked.getOrNull(1)
        if (best != null) {
            repository.updatePolicy {
                it.copy(
                    primaryProviderId = best.first,
                    backupProviderId = backup?.first ?: it.backupProviderId,
                    activeProviderId = best.first,
                    activeModelId = best.second,
                )
            }
        }

        val diagnostics = router.buildDiagnostics()
        val summary = if (best != null) {
            "Connected $connectedCount/$testedCount • $totalFreeModels free models • Active: ${best.first.displayName} (${best.second})"
        } else {
            "No eligible provider connected ($testedCount tested). Check API keys or network."
        }
        usageTracker.log("INFO", "AutoConfig", summary)

        return AutoConfigureReport(
            testedCount = testedCount,
            connectedCount = connectedCount,
            freeModelsFound = totalFreeModels,
            activeProvider = best?.first,
            activeModel = best?.second,
            summary = summary,
            diagnostics = diagnostics,
        )
    }

    suspend fun testSingleProvider(providerId: ProviderId): Pair<Boolean, String> {
        val policy = repository.policyFlow.first()
        val providers = repository.getProvidersSnapshot()
        val provider = providers.firstOrNull { it.id == providerId }
            ?: return false to "Provider not found."
        if (!provider.isConfigured) {
            val updated = provider.copy(status = ProviderStatus.NOT_CONFIGURED, lastError = "API key required.")
            repository.saveProvider(updated)
            return false to "Add an API key for ${providerId.displayName} first."
        }
        val adapter = adapters[providerId] ?: return false to "Adapter missing."
        val apiKey = repository.keyManager.getApiKey(providerId)
        val baseUrl = repository.keyManager.getBaseUrl(providerId)
        val res = adapter.testConnection(baseUrl, apiKey, provider.selectedModelId.ifBlank { null }, policy.connectionTimeoutSec)
        if (res.ok) {
            val healthy = healthMonitor.onSuccess(provider, res.latencyMs, res.quotaSummary, res.testedModelId)
            repository.saveProvider(healthy)
            modelDiscovery.discoverForProvider(healthy, policy.connectionTimeoutSec)
            usageTracker.log("INFO", "Test", "${providerId.displayName} connected in ${res.latencyMs}ms (${res.testedModelId})")
            return true to "Connected in ${res.latencyMs}ms • ${res.testedModelId}"
        } else {
            val err = res.exception
            val updated = if (err != null) {
                healthMonitor.onFailure(provider, err, policy)
            } else {
                provider.copy(
                    status = ProviderStatus.UNAVAILABLE,
                    lastTestedAtMillis = System.currentTimeMillis(),
                    lastError = res.errorMessage,
                    consecutiveFailures = provider.consecutiveFailures + 1,
                )
            }
            repository.saveProvider(updated)
            usageTracker.log("WARN", "Test", "${providerId.displayName} failed: ${res.errorMessage}")
            return false to res.errorMessage.ifBlank { "Connection test failed." }
        }
    }
}
