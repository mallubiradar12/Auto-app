package com.example.ai.brain

import com.example.ai.models.AIModel
import com.example.ai.models.AIProvider
import com.example.ai.models.AIRequest
import com.example.ai.models.PricingTier
import com.example.ai.models.RoutingPolicy

/**
 * Selects the best eligible model for a provider and request while strictly enforcing
 * FREE ONLY MODE (never silently selects a PAID or unverified dynamic router model).
 */
class SmartModelSelector {

    fun isModelAllowedByPricing(model: AIModel, policy: RoutingPolicy): Boolean {
        return when {
            policy.freeOnlyMode -> model.pricingTier == PricingTier.VERIFIED_FREE
            policy.paidModeEnabled -> true
            else -> model.pricingTier != PricingTier.PAID
        }
    }

    fun selectBestModel(
        provider: AIProvider,
        models: List<AIModel>,
        request: AIRequest,
        policy: RoutingPolicy,
    ): AIModel? {
        val eligible = models
            .filter { it.providerId == provider.id && it.isAvailable }
            .filter { isModelAllowedByPricing(it, policy) }
            .filter { !request.requireVision || it.supportsVision }

        if (eligible.isEmpty()) return null

        // Explicit user/request override if permitted by policy
        val preferredId = request.preferredModelId?.takeIf { it.isNotBlank() }
            ?: provider.selectedModelId.takeIf { it.isNotBlank() }
        if (!policy.smartModelSelection && preferredId != null) {
            return eligible.firstOrNull { it.modelId == preferredId } ?: eligible.first()
        }

        return eligible.maxByOrNull { model -> scoreModel(model, preferredId, request) }
    }

    fun explainRejection(
        provider: AIProvider,
        models: List<AIModel>,
        policy: RoutingPolicy,
    ): String {
        val providerModels = models.filter { it.providerId == provider.id }
        if (providerModels.isEmpty()) return "No models discovered yet — run Discover Models or Auto Configure."
        val allowed = providerModels.filter { isModelAllowedByPricing(it, policy) }
        if (allowed.isEmpty() && policy.freeOnlyMode) {
            val paidCount = providerModels.count { it.pricingTier == PricingTier.PAID }
            val unkCount = providerModels.count { it.pricingTier == PricingTier.UNKNOWN }
            return "Blocked by Free Only Mode: 0 verified free models ($paidCount paid, $unkCount unverified pricing)."
        }
        if (allowed.none { it.isAvailable }) return "All eligible models are currently marked unavailable."
        return "Eligible (${allowed.size} model(s) ready)."
    }

    private fun scoreModel(model: AIModel, preferredId: String?, request: AIRequest): Int {
        var score = 0
        if (model.modelId == preferredId) score += 120
        if (model.pricingTier == PricingTier.VERIFIED_FREE) score += 80
        if (request.requireJson && model.supportsJsonMode) score += 60
        if (request.requireVision && model.supportsVision) score += 80
        if (request.preferStreaming && model.supportsStreaming) score += 20
        if (model.supportsTools) score += 15
        score += (model.contextWindow / 32_768).coerceIn(0, 40)
        if (model.lastLatencyMs in 1..1000) score += 45
        else if (model.lastLatencyMs in 1001..2500) score += 25
        else if (model.lastLatencyMs > 6000) score -= 20
        val lower = model.modelId.lowercase()
        if ("hydrogen" in lower || "flash" in lower) score += 30
        if (lower == "openrouter/free") score += 25
        return score
    }
}
