package com.example.ai.providers

import com.example.ai.models.AIModel
import com.example.ai.models.AIProviderException
import com.example.ai.models.AIRequest
import com.example.ai.models.AIResponse
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderId
import kotlinx.coroutines.CancellationException
import org.json.JSONArray

class CerebrasProvider : AIProviderAdapter {
    override val providerId: ProviderId = ProviderId.CEREBRAS

    override suspend fun discoverModels(
        baseUrl: String,
        apiKey: String,
        timeoutSec: Int,
    ): List<AIModel> {
        if (apiKey.isBlank()) throw AIProviderException.InvalidConfiguration("Cerebras API key is required.")
        val url = OpenAiCompatClient.normalizeModelsEndpoint(baseUrl.ifBlank { ProviderId.CEREBRAS.defaultBaseUrl })
        val json = OpenAiCompatClient.fetchModelsJson(ProviderId.CEREBRAS, url, apiKey, timeoutSec)
        val arr = json.optJSONArray("data") ?: JSONArray()
        val now = System.currentTimeMillis()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                if (id.isBlank()) continue
                add(
                    AIModel(
                        providerId = ProviderId.CEREBRAS,
                        modelId = id,
                        displayName = id,
                        contextWindow = obj.optInt("context_window", 8192).coerceAtLeast(1024),
                        maxOutputTokens = 4096,
                        pricingTier = PricingTier.UNKNOWN,
                        supportsStreaming = true,
                        supportsVision = false,
                        supportsJsonMode = true,
                        supportsTools = true,
                        discoveredAtMillis = now,
                        note = "Cerebras API omits per-model pricing; verify free-tier eligibility in Cerebras Cloud",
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
                ?: return ProviderTestResult(false, System.currentTimeMillis() - start, errorMessage = "No Cerebras models available for this key.")
            val ping = generate(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = chosen,
                request = AIRequest(systemPrompt = "Reply OK.", userPrompt = "Ping", maxOutputTokens = 64, preferStreaming = false, featureTag = "connection_test"),
                timeoutSec = timeoutSec,
            )
            ProviderTestResult(true, ping.latencyMs, chosen.modelId, ping.quotaHeaderSummary.ifBlank { "Cerebras key valid" })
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
        if (apiKey.isBlank()) throw AIProviderException.InvalidConfiguration("Cerebras API key is required.")
        return OpenAiCompatClient.chatCompletion(
            providerId = ProviderId.CEREBRAS,
            baseUrl = baseUrl.ifBlank { ProviderId.CEREBRAS.defaultBaseUrl },
            apiKey = apiKey,
            model = model,
            request = request,
            timeoutSec = timeoutSec,
            onStreamDelta = onStreamDelta,
        )
    }
}
