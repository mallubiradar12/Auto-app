package com.example.ai.providers

import com.example.ai.models.AIModel
import com.example.ai.models.AIProviderException
import com.example.ai.models.AIRequest
import com.example.ai.models.AIResponse
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderId
import kotlinx.coroutines.CancellationException
import org.json.JSONArray

class OpenRouterProvider : AIProviderAdapter {
    override val providerId: ProviderId = ProviderId.OPENROUTER

    private val appHeaders = mapOf(
        "HTTP-Referer" to "https://saarthi.local",
        "X-Title" to "Saarthi Personal AI Agent",
    )

    override suspend fun discoverModels(
        baseUrl: String,
        apiKey: String,
        timeoutSec: Int,
    ): List<AIModel> {
        val url = OpenAiCompatClient.normalizeModelsEndpoint(baseUrl.ifBlank { ProviderId.OPENROUTER.defaultBaseUrl })
        val json = OpenAiCompatClient.fetchModelsJson(ProviderId.OPENROUTER, url, apiKey, timeoutSec, appHeaders)
        val arr = json.optJSONArray("data") ?: JSONArray()
        val now = System.currentTimeMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                if (id.isBlank()) continue
                val pricing = obj.optJSONObject("pricing")
                val promptPrice = pricing?.optString("prompt")?.toDoubleOrNull()
                val completionPrice = pricing?.optString("completion")?.toDoubleOrNull()
                val requestPrice = pricing?.optString("request")?.toDoubleOrNull() ?: 0.0

                // OpenRouter sentinel values: -1 means dynamic router (unverified cost); exact 0 means verified free.
                val tier = when {
                    promptPrice == -1.0 || completionPrice == -1.0 -> PricingTier.UNKNOWN
                    promptPrice == 0.0 && completionPrice == 0.0 && requestPrice == 0.0 -> PricingTier.VERIFIED_FREE
                    (promptPrice ?: 0.0) > 0.0 || (completionPrice ?: 0.0) > 0.0 || requestPrice > 0.0 -> PricingTier.PAID
                    id.endsWith(":free") || id == "openrouter/free" -> PricingTier.VERIFIED_FREE
                    else -> PricingTier.UNKNOWN
                }

                val arch = obj.optJSONObject("architecture")
                val modalities = arch?.optString("modality").orEmpty().lowercase()
                val inputMods = arch?.optJSONArray("input_modalities")
                val hasVision = "image" in modalities || (inputMods != null && (0 until inputMods.length()).any { inputMods.optString(it) == "image" })

                val supportedParams = obj.optJSONArray("supported_parameters")
                val supportsJson = supportedParams != null && (0 until supportedParams.length()).any {
                    supportedParams.optString(it) in setOf("response_format", "structured_outputs")
                }
                val supportsTools = supportedParams != null && (0 until supportedParams.length()).any {
                    supportedParams.optString(it) == "tools"
                }

                val ctx = obj.optInt("context_length", 8192).coerceAtLeast(1024)
                val maxOut = obj.optJSONObject("top_provider")?.optInt("max_completion_tokens", 4096)
                    ?.takeIf { it > 0 } ?: 4096

                add(
                    AIModel(
                        providerId = ProviderId.OPENROUTER,
                        modelId = id,
                        displayName = obj.optString("name").ifBlank { id },
                        contextWindow = ctx,
                        maxOutputTokens = maxOut,
                        pricingTier = tier,
                        promptCostPerMillionUsd = promptPrice?.takeIf { it >= 0.0 }?.times(1_000_000.0),
                        completionCostPerMillionUsd = completionPrice?.takeIf { it >= 0.0 }?.times(1_000_000.0),
                        supportsStreaming = true,
                        supportsVision = hasVision,
                        supportsJsonMode = supportsJson,
                        supportsTools = supportsTools,
                        discoveredAtMillis = now,
                        note = when (tier) {
                            PricingTier.VERIFIED_FREE -> "Verified $0 prompt & completion pricing"
                            PricingTier.PAID -> "Paid OpenRouter model (blocked in Free Only mode)"
                            PricingTier.UNKNOWN -> "Dynamic/unverified pricing (blocked in strict Free Only mode)"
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
        if (apiKey.isBlank()) {
            return ProviderTestResult(false, 0L, errorMessage = "OpenRouter API key is required.")
        }
        return try {
            val models = discoverModels(baseUrl, apiKey, timeoutSec)
            val chosen = models.firstOrNull { it.modelId == modelId }
                ?: models.firstOrNull { it.pricingTier == PricingTier.VERIFIED_FREE && it.modelId == "openrouter/free" }
                ?: models.firstOrNull { it.pricingTier == PricingTier.VERIFIED_FREE }
                ?: return ProviderTestResult(false, System.currentTimeMillis() - start, errorMessage = "No eligible free OpenRouter models found.")
            val ping = generate(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = chosen,
                request = AIRequest(systemPrompt = "Reply OK.", userPrompt = "Ping", maxOutputTokens = 64, preferStreaming = false, featureTag = "connection_test"),
                timeoutSec = timeoutSec,
            )
            ProviderTestResult(true, ping.latencyMs, chosen.modelId, ping.quotaHeaderSummary.ifBlank { "${models.count { it.isStrictlyFree }} free models" })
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
        if (apiKey.isBlank()) throw AIProviderException.InvalidConfiguration("OpenRouter API key is required.")
        return OpenAiCompatClient.chatCompletion(
            providerId = ProviderId.OPENROUTER,
            baseUrl = baseUrl.ifBlank { ProviderId.OPENROUTER.defaultBaseUrl },
            apiKey = apiKey,
            model = model,
            request = request,
            timeoutSec = timeoutSec,
            extraHeaders = appHeaders,
            onStreamDelta = onStreamDelta,
        )
    }
}
