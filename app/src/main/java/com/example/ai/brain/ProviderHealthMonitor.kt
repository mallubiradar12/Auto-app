package com.example.ai.brain

import com.example.ai.models.AIProvider
import com.example.ai.models.AIProviderException
import com.example.ai.models.CircuitState
import com.example.ai.models.ProviderId
import com.example.ai.models.ProviderStatus
import com.example.ai.models.RoutingPolicy

/**
 * Tracks per-provider circuit breaker state (CLOSED -> OPEN -> HALF_OPEN),
 * HTTP 429 cooldown windows, and credential invalidity.
 */
class ProviderHealthMonitor(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    fun isProviderCallable(provider: AIProvider, policy: RoutingPolicy): Pair<Boolean, String> {
        if (!provider.enabled) return false to "Disabled by user"
        if (!provider.isConfigured) return false to "API key not configured"
        if (provider.status == ProviderStatus.INVALID_KEY) return false to "API key rejected (401/403) — update key to re-enable"

        val now = clock()
        if (provider.status == ProviderStatus.RATE_LIMITED && provider.rateLimitResetAtMillis > now) {
            val sec = ((provider.rateLimitResetAtMillis - now) / 1000L).coerceAtLeast(1L)
            return false to "Rate limited — cooldown ${sec}s remaining"
        }

        if (provider.circuitState == CircuitState.OPEN) {
            val cooldownMs = policy.circuitBreakerCooldownSec.coerceIn(15, 600) * 1000L
            val openUntil = provider.lastTestedAtMillis + cooldownMs
            if (now < openUntil) {
                val sec = ((openUntil - now) / 1000L).coerceAtLeast(1L)
                return false to "Circuit breaker OPEN — retry in ${sec}s"
            }
        }
        return true to "Eligible"
    }

    fun onSuccess(
        provider: AIProvider,
        latencyMs: Long,
        quotaSummary: String = "",
        testedModelId: String = "",
    ): AIProvider {
        val now = clock()
        return provider.copy(
            status = ProviderStatus.CONNECTED,
            circuitState = CircuitState.CLOSED,
            lastTestedAtMillis = now,
            lastLatencyMs = latencyMs.coerceAtLeast(1L),
            lastError = "",
            quotaInfo = quotaSummary.ifBlank { provider.quotaInfo },
            rateLimitResetAtMillis = 0L,
            consecutiveFailures = 0,
            selectedModelId = testedModelId.ifBlank { provider.selectedModelId },
        )
    }

    fun onFailure(
        provider: AIProvider,
        error: AIProviderException,
        policy: RoutingPolicy,
    ): AIProvider {
        val now = clock()
        val failures = provider.consecutiveFailures + 1
        val cooldownMs = if (error is AIProviderException.RateLimited && error.retryAfterSeconds != null) {
            error.retryAfterSeconds.coerceIn(10L, 600L) * 1000L
        } else {
            policy.circuitBreakerCooldownSec.coerceIn(15, 600) * 1000L
        }
        val nextCircuit = when {
            error.disablesCredentials -> CircuitState.OPEN
            error is AIProviderException.RateLimited -> CircuitState.OPEN
            error is AIProviderException.QuotaExhausted -> CircuitState.OPEN
            failures >= policy.circuitBreakerFailureThreshold -> CircuitState.OPEN
            else -> CircuitState.HALF_OPEN
        }
        return provider.copy(
            enabled = if (error.disablesCredentials) false else provider.enabled,
            status = error.resultingStatus,
            circuitState = nextCircuit,
            lastTestedAtMillis = now,
            lastError = error.message.orEmpty().take(280),
            rateLimitResetAtMillis = if (error is AIProviderException.RateLimited) now + cooldownMs else provider.rateLimitResetAtMillis,
            consecutiveFailures = failures,
        )
    }

    fun halfOpenIfElapsed(provider: AIProvider, policy: RoutingPolicy): AIProvider {
        val now = clock()
        val cooldownMs = policy.circuitBreakerCooldownSec.coerceIn(15, 600) * 1000L
        return if (provider.circuitState == CircuitState.OPEN &&
            provider.status != ProviderStatus.INVALID_KEY &&
            now >= provider.lastTestedAtMillis + cooldownMs &&
            now >= provider.rateLimitResetAtMillis
        ) {
            provider.copy(circuitState = CircuitState.HALF_OPEN)
        } else {
            provider
        }
    }

    fun computePriorityScore(provider: AIProvider, policy: RoutingPolicy, bestFreeLatencyMs: Long): Int {
        var score = 0
        if (provider.id == policy.primaryProviderId) score += 200
        if (provider.id == policy.backupProviderId) score += 120
        score += (10 - provider.id.defaultPriority).coerceAtLeast(1) * 10
        when (provider.status) {
            ProviderStatus.CONNECTED -> score += 100
            ProviderStatus.UNKNOWN -> score += 20
            ProviderStatus.RATE_LIMITED, ProviderStatus.QUOTA_EXHAUSTED -> score -= 250
            ProviderStatus.INVALID_KEY, ProviderStatus.DISABLED, ProviderStatus.NOT_CONFIGURED -> score -= 500
            ProviderStatus.UNAVAILABLE -> score -= 120
        }
        if (provider.circuitState == CircuitState.OPEN) score -= 200
        if (provider.circuitState == CircuitState.HALF_OPEN) score -= 40
        if (bestFreeLatencyMs in 1..1500) score += 40
        else if (bestFreeLatencyMs in 1501..4000) score += 15
        score -= provider.consecutiveFailures * 25
        return score
    }

    companion object {
        val DEFAULT_ORDER = listOf(
            ProviderId.GEMINI,
            ProviderId.GROQ,
            ProviderId.OPENROUTER,
            ProviderId.HUGGINGFACE,
            ProviderId.CEREBRAS,
            ProviderId.OLLAMA,
        )
    }
}
