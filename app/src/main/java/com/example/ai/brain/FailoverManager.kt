package com.example.ai.brain

import com.example.ai.models.AIModel
import com.example.ai.models.AIProvider
import com.example.ai.models.AIProviderException
import com.example.ai.models.AIRequest
import com.example.ai.models.AIResponse
import com.example.ai.models.ProviderId
import com.example.ai.models.RoutingPolicy
import com.example.ai.providers.AIProviderAdapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Executes a single stateless LLM inference across an ordered candidate list
 * with bounded retries on transient 5xx/network errors and automatic failover
 * on 429, 401/403, timeout, quota exhaustion, or unavailable model.
 *
 * Never executes Android phone tools or sends WhatsApp messages during retries,
 * guaranteeing zero duplicate side effects.
 */
class FailoverManager(
    private val adapters: Map<ProviderId, AIProviderAdapter>,
    private val healthMonitor: ProviderHealthMonitor,
) {
    data class AttemptOutcome(
        val response: AIResponse?,
        val updatedProviders: Map<ProviderId, AIProvider>,
        val failureLog: List<String>,
        val lastError: Exception?,
        val switchedFrom: List<String>,
    )

    suspend fun executeWithFailover(
        candidates: List<Pair<AIProvider, AIModel>>,
        request: AIRequest,
        policy: RoutingPolicy,
        apiKeyProvider: (ProviderId) -> String,
        baseUrlProvider: (ProviderId) -> String,
        onStreamDelta: ((String) -> Unit)? = null,
        onProviderAttempted: suspend (AIProvider, AIModel, Boolean, Long, Boolean, String) -> Unit = { _, _, _, _, _, _ -> },
    ): AttemptOutcome {
        val updated = mutableMapOf<ProviderId, AIProvider>()
        val failures = mutableListOf<String>()
        val switchedFrom = mutableListOf<String>()
        var lastException: Exception? = null
        val maxProviders = if (policy.autoSwitchEnabled && policy.autoMode) {
            policy.maxFallbackAttempts.coerceIn(1, 6)
        } else {
            1
        }
        val effectiveRequest = if (policy.preserveContextOnSwitch) {
            request
        } else {
            request.copy(conversationHistory = emptyList())
        }

        val cappedCandidates = candidates.take(maxProviders)
        for ((index, pair) in cappedCandidates.withIndex()) {
            var provider = pair.first
            val model = pair.second
            val adapter = adapters[provider.id]
            if (adapter == null) {
                failures.add("${provider.id.displayName}: adapter missing")
                continue
            }
            val apiKey = apiKeyProvider(provider.id)
            val baseUrl = baseUrlProvider(provider.id)
            val maxRetries = policy.retryAttempts.coerceIn(0, 3)

            for (attempt in 0..maxRetries) {
                val attemptStart = System.currentTimeMillis()
                try {
                    val reqForProvider = effectiveRequest.copy(
                        preferStreaming = policy.streamingEnabled && effectiveRequest.preferStreaming,
                        // Only pass full conversation context on switch when preserveContextOnSwitch is true
                        conversationHistory = if (index > 0 && !policy.preserveContextOnSwitch) emptyList() else effectiveRequest.conversationHistory,
                    )
                    val response = adapter.generate(
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        model = model,
                        request = reqForProvider,
                        timeoutSec = policy.connectionTimeoutSec,
                        onStreamDelta = if (reqForProvider.preferStreaming) onStreamDelta else null,
                    )
                    val healthy = healthMonitor.onSuccess(
                        provider = provider,
                        latencyMs = response.latencyMs,
                        quotaSummary = response.quotaHeaderSummary,
                        testedModelId = model.modelId,
                    )
                    updated[provider.id] = healthy
                    val enriched = response.copy(
                        switchCount = switchedFrom.size,
                        switchedFrom = switchedFrom.toList(),
                    )
                    onProviderAttempted(healthy, model, true, response.latencyMs, switchedFrom.isNotEmpty(), "")
                    return AttemptOutcome(enriched, updated, failures, null, switchedFrom)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AIProviderException) {
                    val elapsed = (System.currentTimeMillis() - attemptStart).coerceAtLeast(0L)
                    lastException = e
                    provider = healthMonitor.onFailure(provider, e, policy)
                    updated[provider.id] = provider
                    failures.add("${provider.id.displayName} (${model.modelId}): ${e.message.orEmpty()}")
                    onProviderAttempted(provider, model, false, elapsed, switchedFrom.isNotEmpty(), e.message.orEmpty())

                    if (e.isRetryableSameProvider && attempt < maxRetries) {
                        delay(350L * (attempt + 1))
                        continue
                    }
                    if (e.shouldSwitchProvider && index < cappedCandidates.lastIndex) {
                        switchedFrom.add("${provider.id.displayName}/${model.modelId}")
                    }
                    break
                } catch (e: Exception) {
                    val elapsed = (System.currentTimeMillis() - attemptStart).coerceAtLeast(0L)
                    val wrapped = AIProviderException.NetworkFailure(e.message ?: "Unexpected error", e)
                    lastException = wrapped
                    provider = healthMonitor.onFailure(provider, wrapped, policy)
                    updated[provider.id] = provider
                    failures.add("${provider.id.displayName}: ${wrapped.message.orEmpty()}")
                    onProviderAttempted(provider, model, false, elapsed, switchedFrom.isNotEmpty(), wrapped.message.orEmpty())
                    if (attempt < maxRetries) {
                        delay(350L * (attempt + 1))
                        continue
                    }
                    if (index < cappedCandidates.lastIndex) {
                        switchedFrom.add("${provider.id.displayName}/${model.modelId}")
                    }
                    break
                }
            }
        }
        return AttemptOutcome(null, updated, failures, lastException, switchedFrom)
    }
}
