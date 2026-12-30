package com.example.ai.providers

import com.example.ai.models.AIModel
import com.example.ai.models.AIProviderException
import com.example.ai.models.AIRequest
import com.example.ai.models.AIResponse
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderId
import kotlinx.coroutines.CancellationException
import org.json.JSONArray

class HuggingFaceProvider : AIProviderAdapter {
    override val providerId: ProviderId = ProviderId.HUGGINGFACE

    override suspend fun discoverModels(
        baseUrl: String,
        apiKey: String,
        timeoutSec: Int,
    ): List<AIModel> {
        if (apiKey.isBlank()) throw AIProviderException.InvalidConfiguration("Hugging Face token is required.")
        val url = OpenAiCompatClient.normalizeModelsEndpoint(baseUrl.ifBlank { ProviderId.HUGGINGFACE.defaultBaseUrl })
        val json = OpenAiCompatClient.fetchModelsJson(ProviderId.HUGGINGFACE, url, apiKey, timeoutSec)
        val arr = json.optJSONArray("data") ?: JSONArray()
        val now = System.currentTimeMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                if (id.isBlank()) continue
                val arch = obj.optJSONObject("architecture")
                val inputMods = arch?.optJSONArray("input_modalities")
                val hasVision = inputMods != null && (0 until inputMods.length()).any { it_idx -> inputMods.optString(it_idx) == "image" }

                var promptPerM: Double? = null
                var compPerM: Double? = null
                var tier = PricingTier.UNKNOWN
                val providersArr = obj.optJSONArray("providers")
                if (providersArr != null && providersArr.length() > 0) {
                    val firstPricing = providersArr.optJSONObject(0)?.optJSONObject("pricing")
                    if (firstPricing != null) {
                        val p = firstPricing.optDouble("input", Double.NaN).takeIf { !it.isNaN() }
                        val c = firstPricing.optDouble("output", Double.NaN).takeIf { !it.isNaN() }
                        if (p != null && c != null) {
                            promptPerM = p
                            compPerM = c
                            tier = if (p == 0.0 && c == 0.0) PricingTier.VERIFIED_FREE else PricingTier.PAID
                        }
                    }
                } else {
                    val directPricing = obj.optJSONObject("pricing")
                    if (directPricing != null) {
                        val p = directPricing.optDouble("prompt", Double.NaN).takeIf { !it.isNaN() }
                        val c = directPricing.optDouble("completion", Double.NaN).takeIf { !it.isNaN() }
                        if (p != null && c != null) {
                            promptPerM = p
                            compPerM = c
                            tier = if (p == 0.0 && c == 0.0) PricingTier.VERIFIED_FREE else PricingTier.PAID
                        }
                    }
                }

                val ctx = obj.optInt("context_length", obj.optJSONObject("providers")?.optInt("context_length") ?: 8192)
                    .coerceAtLeast(1024)
                add(
                    AIModel(
                        providerId = ProviderId.HUGGINGFACE,
                        modelId = id,
                        displayName = id,
                        contextWindow = ctx,
                        maxOutputTokens = 4096,
                        pricingTier = tier,
                        promptCostPerMillionUsd = promptPerM,
                        completionCostPerMillionUsd = compPerM,
                        supportsStreaming = true,
                        supportsVision = hasVision,
                        supportsJsonMode = false,
                        supportsTools = true,
                        discoveredAtMillis = now,
                        note = when (tier) {
                            PricingTier.VERIFIED_FREE -> "Zero per-token cost reported by HF router"
                            PricingTier.PAID -> "Paid HF Inference Provider model"
                            PricingTier.UNKNOWN -> "HF monthly free credits vary by account"
                        },
                    )
                )
            }
        }
    }

    override suspend fun testConnection(
        baseUrl: String,
        apiKey: String,
        modelId: String?,
        timeoutSec: Int,
    ): ProviderTestResult {
        val start = System.currentTimeMillis()
        return try {
            val models = discoverModels(baseUrl, apiKey, timeoutSec)
            val chosen = models.firstOrNull { it.modelId == modelId }
                ?: models.firstOrNull { it.isStrictlyFree }
                ?: models.firstOrNull()
                ?: return ProviderTestResult(false, System.currentTimeMillis() - start, errorMessage = "No Hugging Face Inference models available.")
            val ping = generate(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = chosen,
                request = AIRequest(systemPrompt = "Reply OK.", userPrompt = "Ping", maxOutputTokens = 64, preferStreaming = false, featureTag = "connection_test"),
                timeoutSec = timeoutSec,
            )
            ProviderTestResult(true, ping.latencyMs, chosen.modelId, ping.quotaHeaderSummary.ifBlank { "HF token valid (${models.size} models)" })
        } catch (e: CancellationException) {
            throw e
        } catch (e: AIProviderException) {
            ProviderTestResult(false, System.currentTimeMillis() - start, errorMessage = e.message.orEmpty(), exception = e)
        } catch (e: Exception) {
            ProviderTestResult(false, System.currentTimeMillis() - start, errorMessage = e.message.orEmpty())
        }
    }

    override suspend fun generate(
        baseUrl: String,
        apiKey: String,
        model: AIModel,
        request: AIRequest,
        timeoutSec: Int,
        onStreamDelta: ((String) -> Unit)?,
    ): AIResponse {
        if (apiKey.isBlank()) throw AIProviderException.InvalidConfiguration("Hugging Face token is required.")
        return OpenAiCompatClient.chatCompletion(
            providerId = ProviderId.HUGGINGFACE,
            baseUrl = baseUrl.ifBlank { ProviderId.HUGGINGFACE.defaultBaseUrl },
            apiKey = apiKey,
            model = model,
            request = request,
            timeoutSec = timeoutSec,
            onStreamDelta = onStreamDelta,
        )
    }
}
