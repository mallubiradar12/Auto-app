package com.example.ai.providers

import com.example.ai.models.AIModel
import com.example.ai.models.AIProviderException
import com.example.ai.models.AIRequest
import com.example.ai.models.AIResponse
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderId
import kotlinx.coroutines.CancellationException
import org.json.JSONArray

class GroqProvider : AIProviderAdapter {
    override val providerId: ProviderId = ProviderId.GROQ

    override suspend fun discoverModels(
        baseUrl: String,
        apiKey: String,
        timeoutSec: Int,
    ): List<AIModel> {
        if (apiKey.isBlank()) throw AIProviderException.InvalidConfiguration("Groq API key is required.")
        val url = OpenAiCompatClient.normalizeModelsEndpoint(baseUrl.ifBlank { ProviderId.GROQ.defaultBaseUrl })
        val json = OpenAiCompatClient.fetchModelsJson(ProviderId.GROQ, url, apiKey, timeoutSec)
        val arr = json.optJSONArray("data") ?: JSONArray()
        val now = System.currentTimeMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.has("active") && !obj.optBoolean("active", true)) continue
                val id = obj.optString("id").trim()
                if (id.isBlank()) continue
                val lower = id.lowercase()
                if ("whisper" in lower || "tts" in lower || "guard" in lower || "playai" in lower) continue
                val ctx = obj.optInt("context_window", 8192).coerceAtLeast(1024)
                val maxOut = obj.optInt("max_completion_tokens", 4096).coerceAtLeast(256)
                val isVision = "vision" in lower || "llama-4" in lower
                // Groq exposes a documented free developer tier with per-minute/day rate limits; API /models omits pricing metadata
                val pricing = obj.optJSONObject("pricing")
                val tier = if (pricing != null) {
                    val p = pricing.optString("prompt").toDoubleOrNull()
                    val c = pricing.optString("completion").toDoubleOrNull()
                    if (p == 0.0 && c == 0.0) PricingTier.VERIFIED_FREE
                    else if ((p ?: 0.0) > 0.0 || (c ?: 0.0) > 0.0) PricingTier.PAID
                    else PricingTier.UNKNOWN
                } else {
                    PricingTier.UNKNOWN
                }
                add(
                    AIModel(
                        providerId = ProviderId.GROQ,
                        modelId = id,
                        displayName = id,
                        contextWindow = ctx,
                        maxOutputTokens = maxOut,
                        pricingTier = tier,
                        supportsStreaming = true,
                        supportsVision = isVision,
                        supportsJsonMode = true,
                        supportsTools = true,
                        discoveredAtMillis = now,
                        note = if (tier == PricingTier.UNKNOWN) "Groq API omits billing metadata; free tier applies only to free-tier keys" else "",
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
            val chosen = models.firstOrNull { it.modelId == modelId } ?: models.firstOrNull()
                ?: return ProviderTestResult(false, System.currentTimeMillis() - start, errorMessage = "No chat models returned by Groq.")
            val ping = generate(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = chosen,
                request = AIRequest(systemPrompt = "Reply OK.", userPrompt = "Ping", maxOutputTokens = 64, preferStreaming = false, featureTag = "connection_test"),
                timeoutSec = timeoutSec,
            )
            ProviderTestResult(true, ping.latencyMs, chosen.modelId, ping.quotaHeaderSummary.ifBlank { "Groq key valid" })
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
        if (apiKey.isBlank()) throw AIProviderException.InvalidConfiguration("Groq API key is required.")
        return OpenAiCompatClient.chatCompletion(
            providerId = ProviderId.GROQ,
            baseUrl = baseUrl.ifBlank { ProviderId.GROQ.defaultBaseUrl },
            apiKey = apiKey,
            model = model,
            request = request,
            timeoutSec = timeoutSec,
            onStreamDelta = onStreamDelta,
        )
    }
}
