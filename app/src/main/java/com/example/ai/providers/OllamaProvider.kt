package com.example.ai.providers

import com.example.ai.models.AIModel
import com.example.ai.models.AIProviderException
import com.example.ai.models.AIRequest
import com.example.ai.models.AIResponse
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Optional local Ollama provider. Zero inference cost and requires no API key.
 * Discovers installed models via GET /api/tags (falling back to GET /v1/models)
 * and runs chat completions via OpenAI-compatible POST /v1/chat/completions.
 */
class OllamaProvider : AIProviderAdapter {
    override val providerId: ProviderId = ProviderId.OLLAMA

    override suspend fun discoverModels(
        baseUrl: String,
        apiKey: String,
        timeoutSec: Int,
    ): List<AIModel> = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/').ifBlank { ProviderId.OLLAMA.defaultBaseUrl }
        val tagsUrl = if (cleanBase.endsWith("/v1")) {
            cleanBase.removeSuffix("/v1") + "/api/tags"
        } else {
            "$cleanBase/api/tags"
        }
        OpenAiCompatClient.ensureSafeTransport(ProviderId.OLLAMA, tagsUrl)

        val now = System.currentTimeMillis()
        try {
            val req = Request.Builder().url(tagsUrl).get().build()
            OpenAiCompatClient.buildClient(timeoutSec).newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val parsed = JSONObject(resp.body?.string().orEmpty())
                    val arr = parsed.optJSONArray("models") ?: JSONArray()
                    return@withContext buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val name = obj.optString("name").ifBlank { obj.optString("model") }.trim()
                            if (name.isBlank()) continue
                            val hasVision = "llava" in name.lowercase() || "vision" in name.lowercase() || "gemma3" in name.lowercase()
                            add(
                                AIModel(
                                    providerId = ProviderId.OLLAMA,
                                    modelId = name,
                                    displayName = name,
                                    contextWindow = 8192,
                                    maxOutputTokens = 4096,
                                    pricingTier = PricingTier.VERIFIED_FREE,
                                    promptCostPerMillionUsd = 0.0,
                                    completionCostPerMillionUsd = 0.0,
                                    supportsStreaming = true,
                                    supportsVision = hasVision,
                                    supportsJsonMode = true,
                                    supportsTools = false,
                                    discoveredAtMillis = now,
                                    note = "Local Ollama model ($0 API cost)",
                                )
                            )
                        }
                    }
                }
            }
        } catch (_: IOException) {
            // Fall through to OpenAI-compatible /v1/models check below
        }

        // Fallback to OpenAI-compatible /v1/models endpoint
        try {
            val v1Url = OpenAiCompatClient.normalizeModelsEndpoint(cleanBase)
            val json = OpenAiCompatClient.fetchModelsJson(ProviderId.OLLAMA, v1Url, apiKey, timeoutSec)
            val arr = json.optJSONArray("data") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optString("id")?.trim().orEmpty()
                    if (id.isBlank()) continue
                    add(
                        AIModel(
                            providerId = ProviderId.OLLAMA,
                            modelId = id,
                            displayName = id,
                            contextWindow = 8192,
                            maxOutputTokens = 4096,
                            pricingTier = PricingTier.VERIFIED_FREE,
                            promptCostPerMillionUsd = 0.0,
                            completionCostPerMillionUsd = 0.0,
                            supportsStreaming = true,
                            supportsVision = false,
                            supportsJsonMode = true,
                            supportsTools = false,
                            discoveredAtMillis = now,
                            note = "Local Ollama model ($0 API cost)",
                        )
                    )
                }
            }
        } catch (e: AIProviderException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw AIProviderException.Timeout("Ollama local server timed out.", e)
        } catch (e: UnknownHostException) {
            throw AIProviderException.NetworkFailure("Ollama server unreachable at $cleanBase.", e)
        } catch (e: IOException) {
            throw AIProviderException.NetworkFailure("Ollama not reachable at $cleanBase. Ensure Ollama is running.", e)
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
                ?: return ProviderTestResult(false, System.currentTimeMillis() - start, errorMessage = "Ollama reachable, but no models are pulled. Run 'ollama pull <model>'.")
            val ping = generate(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = chosen,
                request = AIRequest(systemPrompt = "Reply OK.", userPrompt = "Ping", maxOutputTokens = 32, preferStreaming = false, featureTag = "connection_test"),
                timeoutSec = timeoutSec,
            )
            ProviderTestResult(true, ping.latencyMs, chosen.modelId, "Local • ${models.size} model(s)")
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
        val cleanBase = baseUrl.trim().trimEnd('/').ifBlank { ProviderId.OLLAMA.defaultBaseUrl }
        return OpenAiCompatClient.chatCompletion(
            providerId = ProviderId.OLLAMA,
            baseUrl = cleanBase,
            apiKey = apiKey,
            model = model,
            request = request,
            timeoutSec = timeoutSec,
            onStreamDelta = onStreamDelta,
        )
    }
}
