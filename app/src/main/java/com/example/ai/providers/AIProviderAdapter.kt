package com.example.ai.providers

import android.util.Base64
import com.example.ai.models.AIModel
import com.example.ai.models.AIProviderException
import com.example.ai.models.AIRequest
import com.example.ai.models.AIResponse
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderId
import com.example.ai.security.SecureAPIKeyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

data class ProviderTestResult(
    val ok: Boolean,
    val latencyMs: Long,
    val testedModelId: String = "",
    val quotaSummary: String = "",
    val errorMessage: String = "",
    val exception: AIProviderException? = null,
)

interface AIProviderAdapter {
    val providerId: ProviderId

    suspend fun discoverModels(
        baseUrl: String,
        apiKey: String,
        timeoutSec: Int,
    ): List<AIModel>

    suspend fun testConnection(
        baseUrl: String,
        apiKey: String,
        modelId: String?,
        timeoutSec: Int,
    ): ProviderTestResult

    suspend fun generate(
        baseUrl: String,
        apiKey: String,
        model: AIModel,
        request: AIRequest,
        timeoutSec: Int,
        onStreamDelta: ((String) -> Unit)? = null,
    ): AIResponse
}

/**
 * Shared HTTPS/HTTP + OpenAI-compatible SSE client used by Groq, OpenRouter,
 * Hugging Face Inference Providers, Cerebras, and Ollama local API.
 */
object OpenAiCompatClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun buildClient(timeoutSec: Int): OkHttpClient {
        val clamped = timeoutSec.coerceIn(5, 90).toLong()
        return OkHttpClient.Builder()
            .connectTimeout(clamped.coerceAtMost(20), TimeUnit.SECONDS)
            .readTimeout(clamped, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun normalizeChatEndpoint(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        return when {
            clean.endsWith("/chat/completions") -> clean
            clean.endsWith("/v1") -> "$clean/chat/completions"
            else -> "$clean/v1/chat/completions"
        }
    }

    fun normalizeModelsEndpoint(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        return when {
            clean.endsWith("/models") -> clean
            clean.endsWith("/v1") -> "$clean/models"
            else -> "$clean/v1/models"
        }
    }

    fun ensureSafeTransport(providerId: ProviderId, url: String) {
        if (!SecureAPIKeyManager.isValidEndpointUrl(providerId, url)) {
            throw AIProviderException.InvalidConfiguration(
                if (providerId == ProviderId.OLLAMA) {
                    "Invalid Ollama URL. Use https:// or local http:// address."
                } else {
                    "Cloud provider ${providerId.displayName} must use HTTPS."
                }
            )
        }
    }

    fun extractQuotaSummary(response: Response): String {
        val parts = mutableListOf<String>()
        val remReq = response.header("x-ratelimit-remaining-requests")
        val limReq = response.header("x-ratelimit-limit-requests")
        if (!remReq.isNullOrBlank()) {
            parts.add(if (!limReq.isNullOrBlank()) "Req $remReq/$limReq" else "Req rem: $remReq")
        }
        val remTok = response.header("x-ratelimit-remaining-tokens")
        val limTok = response.header("x-ratelimit-limit-tokens")
        if (!remTok.isNullOrBlank()) {
            parts.add(if (!limTok.isNullOrBlank()) "Tok $remTok/$limTok" else "Tok rem: $remTok")
        }
        return parts.joinToString(" • ")
    }

    fun mapHttpError(
        providerId: ProviderId,
        code: Int,
        rawBody: String,
        retryAfterHeader: String?,
    ): AIProviderException {
        val cleanBody = SecureAPIKeyManager.redactSecrets(rawBody).take(220)
        val lower = cleanBody.lowercase()
        val retryAfter = retryAfterHeader?.trim()?.toLongOrNull()
        return when (code) {
            401, 403 -> AIProviderException.Unauthorized(
                "${providerId.displayName} rejected credentials (HTTP $code). Check your API key.",
                code,
            )
            429 -> {
                if ("insufficient_quota" in lower || "credit" in lower || "billing" in lower || "quota exceeded" in lower) {
                    AIProviderException.QuotaExhausted("${providerId.displayName} quota exhausted (HTTP 429).", code)
                } else {
                    AIProviderException.RateLimited(
                        "${providerId.displayName} rate limited (HTTP 429)${if (retryAfter != null) ", retry in ${retryAfter}s" else ""}.",
                        retryAfter,
                        code,
                    )
                }
            }
            402 -> AIProviderException.QuotaExhausted("${providerId.displayName} requires credits (HTTP 402).", code)
            404 -> AIProviderException.ModelUnavailable("${providerId.displayName} model not found (HTTP 404): $cleanBody", code)
            in 500..599 -> AIProviderException.ServerError("${providerId.displayName} server error (HTTP $code).", code)
            else -> AIProviderException.ServerError("${providerId.displayName} HTTP $code: $cleanBody", code)
        }
    }

    suspend fun fetchModelsJson(
        providerId: ProviderId,
        url: String,
        apiKey: String,
        timeoutSec: Int,
        extraHeaders: Map<String, String> = emptyMap(),
    ): JSONObject = withContext(Dispatchers.IO) {
        ensureSafeTransport(providerId, url)
        val reqBuilder = Request.Builder().url(url).get()
        if (apiKey.isNotBlank()) reqBuilder.addHeader("Authorization", "Bearer $apiKey")
        extraHeaders.forEach { (k, v) -> reqBuilder.addHeader(k, v) }
        try {
            buildClient(timeoutSec).newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw mapHttpError(providerId, resp.code, raw, resp.header("Retry-After"))
                }
                JSONObject(raw)
            }
        } catch (e: AIProviderException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw AIProviderException.Timeout("${providerId.displayName} model discovery timed out.", e)
        } catch (e: UnknownHostException) {
            throw AIProviderException.NetworkFailure("Cannot reach ${providerId.displayName}. Check internet connection.", e)
        } catch (e: IOException) {
            throw AIProviderException.NetworkFailure("${providerId.displayName} network error: ${SecureAPIKeyManager.redactSecrets(e.message.orEmpty())}", e)
        }
    }

    fun buildMessagesJson(request: AIRequest): JSONArray {
        val messages = JSONArray()
        if (request.systemPrompt.isNotBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", request.systemPrompt))
        }
        request.conversationHistory.takeLast(14).forEach { turn ->
            val role = when (turn.role.lowercase()) {
                "assistant", "model" -> "assistant"
                "system" -> "system"
                else -> "user"
            }
            if (turn.content.isNotBlank()) {
                messages.put(JSONObject().put("role", role).put("content", turn.content))
            }
        }
        if (request.imageBytesJpeg != null && request.requireVision) {
            val b64 = Base64.encodeToString(request.imageBytesJpeg, Base64.NO_WRAP)
            val contentParts = JSONArray().apply {
                put(JSONObject().put("type", "text").put("text", request.userPrompt))
                put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                )
            }
            messages.put(JSONObject().put("role", "user").put("content", contentParts))
        } else {
            messages.put(JSONObject().put("role", "user").put("content", request.userPrompt))
        }
        return messages
    }

    suspend fun chatCompletion(
        providerId: ProviderId,
        baseUrl: String,
        apiKey: String,
        model: AIModel,
        request: AIRequest,
        timeoutSec: Int,
        extraHeaders: Map<String, String> = emptyMap(),
        onStreamDelta: ((String) -> Unit)? = null,
    ): AIResponse = withContext(Dispatchers.IO) {
        val endpoint = normalizeChatEndpoint(baseUrl)
        ensureSafeTransport(providerId, endpoint)

        val useStream = request.preferStreaming && model.supportsStreaming && onStreamDelta != null
        val body = JSONObject().apply {
            put("model", model.modelId)
            put("messages", buildMessagesJson(request))
            put("temperature", request.temperature.coerceIn(0.0, 2.0))
            put("max_tokens", request.maxOutputTokens.coerceIn(64, model.maxOutputTokens.coerceAtLeast(256)))
            if (useStream) put("stream", true)
            if (request.requireJson && model.supportsJsonMode && !useStream) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
        }

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .post(body.toString().toRequestBody(jsonMediaType))
        if (apiKey.isNotBlank()) reqBuilder.addHeader("Authorization", "Bearer $apiKey")
        extraHeaders.forEach { (k, v) -> reqBuilder.addHeader(k, v) }

        val startMs = System.currentTimeMillis()
        try {
            buildClient(timeoutSec).newCall(reqBuilder.build()).execute().use { resp ->
                val quotaSummary = extractQuotaSummary(resp)
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    throw mapHttpError(providerId, resp.code, errBody, resp.header("Retry-After"))
                }

                if (useStream) {
                    val source = resp.body?.source() ?: throw AIProviderException.ServerError("Empty stream from ${providerId.displayName}.")
                    val buf = StringBuilder()
                    var promptTokens = 0
                    var completionTokens = 0
                    while (!source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val payload = line.removePrefix("data:").trim()
                        if (payload == "[DONE]" || payload.isEmpty()) break
                        val obj = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                        val delta = obj.optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("delta")
                            ?.optString("content")
                            .orEmpty()
                        if (delta.isNotEmpty()) {
                            buf.append(delta)
                            onStreamDelta?.invoke(buf.toString())
                        }
                        val usage = obj.optJSONObject("usage")
                        if (usage != null) {
                            promptTokens = usage.optInt("prompt_tokens", promptTokens)
                            completionTokens = usage.optInt("completion_tokens", completionTokens)
                        }
                    }
                    val text = buf.toString()
                    if (text.isBlank()) throw AIProviderException.ServerError("${providerId.displayName} returned empty stream.")
                    val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    val pTok = if (promptTokens > 0) promptTokens else (request.userPrompt.length / 4).coerceAtLeast(1)
                    val cTok = if (completionTokens > 0) completionTokens else (text.length / 4).coerceAtLeast(1)
                    return@withContext AIResponse(
                        text = text,
                        providerId = providerId,
                        modelId = model.modelId,
                        latencyMs = latency,
                        promptTokens = pTok,
                        completionTokens = cTok,
                        totalTokens = pTok + cTok,
                        pricingTier = model.pricingTier,
                        estimatedCostUsd = estimateCost(model, pTok, cTok),
                        quotaHeaderSummary = quotaSummary,
                    )
                }

                val raw = resp.body?.string().orEmpty()
                val parsed = JSONObject(raw)
                val choice = parsed.optJSONArray("choices")?.optJSONObject(0)
                    ?: throw AIProviderException.ServerError("${providerId.displayName} response missing choices.")
                val content = choice.optJSONObject("message")?.optString("content").orEmpty()
                if (content.isBlank()) {
                    throw AIProviderException.ServerError("${providerId.displayName} returned empty text.")
                }
                val usage = parsed.optJSONObject("usage")
                val pTok = usage?.optInt("prompt_tokens") ?: (request.userPrompt.length / 4).coerceAtLeast(1)
                val cTok = usage?.optInt("completion_tokens") ?: (content.length / 4).coerceAtLeast(1)
                val total = usage?.optInt("total_tokens") ?: (pTok + cTok)
                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                AIResponse(
                    text = content,
                    providerId = providerId,
                    modelId = model.modelId,
                    latencyMs = latency,
                    promptTokens = pTok,
                    completionTokens = cTok,
                    totalTokens = total,
                    pricingTier = model.pricingTier,
                    estimatedCostUsd = estimateCost(model, pTok, cTok),
                    quotaHeaderSummary = quotaSummary,
                )
            }
        } catch (e: AIProviderException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw AIProviderException.Timeout("${providerId.displayName} request timed out after ${timeoutSec}s.", e)
        } catch (e: UnknownHostException) {
            throw AIProviderException.NetworkFailure("Cannot reach ${providerId.displayName}. Check internet connection.", e)
        } catch (e: IOException) {
            throw AIProviderException.NetworkFailure("${providerId.displayName} network error: ${SecureAPIKeyManager.redactSecrets(e.message.orEmpty())}", e)
        }
    }

    fun estimateCost(model: AIModel, promptTokens: Int, completionTokens: Int): Double {
        if (model.pricingTier == PricingTier.VERIFIED_FREE) return 0.0
        val pCost = model.promptCostPerMillionUsd ?: return 0.0
        val cCost = model.completionCostPerMillionUsd ?: return 0.0
        return (promptTokens * pCost + completionTokens * cCost) / 1_000_000.0
    }
}
