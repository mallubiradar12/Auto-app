package com.example.ai.brain

import com.example.ai.models.AIModel
import com.example.ai.models.AIProvider
import com.example.ai.models.AIProviderException
import com.example.ai.models.AIRequest
import com.example.ai.models.AIResponse
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderDiagnostic
import com.example.ai.models.ProviderId
import com.example.ai.models.RoutingPolicy
import com.example.ai.repository.AIRepository
import kotlinx.coroutines.flow.first

/**
 * Central AI Provider Router.
 * Enforces FREE ONLY MODE (rejecting paid fallbacks), Auto vs Manual Mode,
 * dynamic health/latency ranking, circuit breakers, and full context preservation.
 */
class AIProviderRouter(
    private val repository: AIRepository,
    private val healthMonitor: ProviderHealthMonitor,
    private val modelSelector: SmartModelSelector,
    private val modelDiscovery: ModelDiscoveryManager,
    private val failoverManager: FailoverManager,
    private val usageTracker: UsageTracker,
) {
    suspend fun routeAndGenerate(
        request: AIRequest,
        onStreamDelta: ((String) -> Unit)? = null,
    ): AIResponse {
        val policy = repository.policyFlow.first()
        if (!policy.brainEnabled) {
            throw AIProviderException.InvalidConfiguration("AI Brain is turned OFF. Enable it in AI Brain settings.")
        }

        val providers = repository.getProvidersSnapshot().map { healthMonitor.halfOpenIfElapsed(it, policy) }
        var allModels = repository.getAllModels()

        // Ensure built-in Gemini models exist on fresh install so AI works immediately out of the box
        if (allModels.isEmpty() && policy.autoModelDiscovery) {
            val geminiProvider = providers.firstOrNull { it.id == ProviderId.GEMINI }
            if (geminiProvider != null && geminiProvider.isConfigured) {
                modelDiscovery.discoverForProvider(geminiProvider, policy.connectionTimeoutSec)
                allModels = repository.getAllModels()
            }
        }

        val candidates = buildOrderedCandidates(providers, allModels, request, policy)
        if (candidates.isEmpty()) {
            val msg = if (policy.freeOnlyMode) {
                "No eligible free AI provider available right now. Enable a free provider or run Auto Configure."
            } else {
                "No eligible AI provider configured. Run Auto Configure or add an API key."
            }
            usageTracker.log("ERROR", "Router", msg, policy.debugLogsEnabled)
            throw AIProviderException.FreeOnlyViolation(msg)
        }

        usageTracker.log(
            "DEBUG",
            "Router",
            "Routing [${request.featureTag}] candidates=${candidates.joinToString { "${it.first.id.id}:${it.second.modelId}" }} freeOnly=${policy.freeOnlyMode}",
            policy.debugLogsEnabled,
        )

        val outcome = failoverManager.executeWithFailover(
            candidates = candidates,
            request = request,
            policy = policy,
            apiKeyProvider = { repository.keyManager.getApiKey(it) },
            baseUrlProvider = { repository.keyManager.getBaseUrl(it) },
            onStreamDelta = onStreamDelta,
            onProviderAttempted = { updatedProvider, model, ok, latencyMs, switched, err ->
                repository.saveProvider(updatedProvider)
                if (ok) {
                    usageTracker.log(
                        "INFO",
                        "Router",
                        "OK via ${updatedProvider.id.displayName}/${model.modelId} in ${latencyMs}ms" +
                            if (switched) " (after switch)" else "",
                        policy.debugLogsEnabled,
                    )
                } else {
                    usageTracker.recordFailure(
                        providerId = updatedProvider.id,
                        modelId = model.modelId,
                        featureTag = request.featureTag,
                        latencyMs = latencyMs,
                        pricingTier = model.pricingTier,
                        switched = switched,
                        errorMessage = err,
                    )
                    usageTracker.log(
                        "WARN",
                        "Failover",
                        "Failed ${updatedProvider.id.displayName}/${model.modelId}: $err",
                        policy.debugLogsEnabled,
                    )
                }
            },
        )

        val response = outcome.response
        if (response != null) {
            usageTracker.recordSuccess(response, request.featureTag)
            repository.updatePolicy {
                it.copy(
                    activeProviderId = response.providerId,
                    activeModelId = response.modelId,
                )
            }
            return response
        }

        val detail = outcome.failureLog.joinToString(" | ").ifBlank {
            outcome.lastError?.message ?: "All eligible AI providers failed."
        }
        val finalMsg = if (policy.freeOnlyMode) {
            "All free providers failed (Paid fallback blocked by Free Only Mode): $detail"
        } else {
            "All providers failed: $detail"
        }
        usageTracker.log("ERROR", "Router", finalMsg, policy.debugLogsEnabled)
        throw outcome.lastError ?: AIProviderException.ServerError(finalMsg)
    }

    fun buildOrderedCandidates(
        providers: List<AIProvider>,
        allModels: List<AIModel>,
        request: AIRequest,
        policy: RoutingPolicy,
    ): List<Pair<AIProvider, AIModel>> {
        val eligible = mutableListOf<Pair<AIProvider, AIModel>>()
        for (p in providers) {
            val (callable, _) = healthMonitor.isProviderCallable(p, policy)
            if (!callable) continue
            val model = modelSelector.selectBestModel(p, allModels, request, policy) ?: continue
            // Double-guard Free Only invariant before admitting any candidate
            if (policy.freeOnlyMode && model.pricingTier != PricingTier.VERIFIED_FREE) continue
            eligible.add(p to model)
        }

        if (!policy.autoMode) {
            val targetId = request.preferredProviderId ?: policy.primaryProviderId
            return eligible.filter { it.first.id == targetId }
        }

        return eligible.sortedByDescending { (provider, model) ->
            var score = healthMonitor.computePriorityScore(provider, policy, model.lastLatencyMs)
            if (request.preferredProviderId == provider.id) score += 300
            if (model.modelId == provider.selectedModelId) score += 25
            if (request.requireVision && model.supportsVision) score += 60
            score
        }
    }

    suspend fun buildDiagnostics(): List<ProviderDiagnostic> {
        val policy = repository.policyFlow.first()
        val providers = repository.getProvidersSnapshot().map { healthMonitor.halfOpenIfElapsed(it, policy) }
        val models = repository.getAllModels()
        return providers.map { p ->
            val (callable, healthReason) = healthMonitor.isProviderCallable(p, policy)
            val pModels = models.filter { it.providerId == p.id }
            val freeCount = pModels.count { it.isStrictlyFree }
            val modelReason = modelSelector.explainRejection(p, models, policy)
            val eligible = callable && pModels.any { modelSelector.isModelAllowedByPricing(it, policy) && it.isAvailable }
            val reason = if (!callable) healthReason else modelReason
            ProviderDiagnostic(
                providerId = p.id,
                eligible = eligible,
                status = p.status,
                circuitState = p.circuitState,
                reason = reason,
                freeModelsCount = freeCount,
                totalModelsCount = pModels.size,
                lastLatencyMs = p.lastLatencyMs,
            )
        }
    }
}
