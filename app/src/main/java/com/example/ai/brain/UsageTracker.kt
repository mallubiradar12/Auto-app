package com.example.ai.brain

import com.example.ai.database.AIUsageEntity
import com.example.ai.models.AIResponse
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderId
import com.example.ai.repository.AIRepository
import com.example.ai.security.SecureAPIKeyManager

class UsageTracker(private val repository: AIRepository) {

    suspend fun recordSuccess(
        response: AIResponse,
        featureTag: String,
    ) {
        repository.insertUsage(
            AIUsageEntity(
                timestampMillis = System.currentTimeMillis(),
                providerId = response.providerId.id,
                modelId = response.modelId,
                featureTag = featureTag,
                success = true,
                latencyMs = response.latencyMs,
                promptTokens = response.promptTokens,
                completionTokens = response.completionTokens,
                totalTokens = response.totalTokens,
                pricingTier = response.pricingTier.name,
                estimatedCostUsd = if (response.pricingTier == PricingTier.VERIFIED_FREE) 0.0 else response.estimatedCostUsd,
                switched = response.switchCount > 0,
                errorSummary = "",
            )
        )
    }

    suspend fun recordFailure(
        providerId: ProviderId,
        modelId: String,
        featureTag: String,
        latencyMs: Long,
        pricingTier: PricingTier,
        switched: Boolean,
        errorMessage: String,
    ) {
        repository.insertUsage(
            AIUsageEntity(
                timestampMillis = System.currentTimeMillis(),
                providerId = providerId.id,
                modelId = modelId,
                featureTag = featureTag,
                success = false,
                latencyMs = latencyMs.coerceAtLeast(0L),
                promptTokens = 0,
                completionTokens = 0,
                totalTokens = 0,
                pricingTier = pricingTier.name,
                estimatedCostUsd = 0.0,
                switched = switched,
                errorSummary = SecureAPIKeyManager.redactSecrets(errorMessage).take(220),
            )
        )
    }

    suspend fun log(level: String, tag: String, message: String, debugEnabled: Boolean = true) {
        if (!debugEnabled && level == "DEBUG") return
        repository.appendLog(level, tag, message)
    }
}
