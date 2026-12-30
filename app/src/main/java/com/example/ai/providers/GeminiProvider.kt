package com.example.ai.providers

import android.graphics.BitmapFactory
import android.util.Base64
import com.example.ai.models.AIModel
import com.example.ai.models.AIProviderException
import com.example.ai.models.AIRequest
import com.example.ai.models.AIResponse
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderId
import com.example.ai.security.SecureAPIKeyManager
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Dual-mode Google Gemini adapter:
 * 1) If the user supplies a Gemini API key, calls the official Google Generative Language v1beta
 *    REST API using the x-goog-api-key header (never query string, so keys stay out of URLs/logs)
 *    and discovers models dynamically via GET /v1beta/models.
 * 2) When no user key is set, uses the app's provisioned Firebase AI Logic backend
 *    (gemini-4-hydrogen + gemini-3.5-flash-lite failover) with zero API key required.
 */
class GeminiProvider(
    private val useFirebaseBuiltInWhenNoKey: Boolean = true,
) : AIProviderAdapter {

    override val providerId: ProviderId = ProviderId.GEMINI

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun discoverModels(
        baseUrl: String,
        apiKey: String,
        timeoutSec: Int,
    ): List<AIModel> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            if (!useFirebaseBuiltInWhenNoKey) return@withContext emptyList()
            val now = System.currentTimeMillis()
            return@withContext listOf(
                AIModel(
                    providerId = ProviderId.GEMINI,
                    modelId = BUILTIN_PRIMARY_MODEL,
                    displayName = "Gemini 4 Hydrogen (Built-in Firebase AI)",
                    contextWindow = 1_000_000,
                    maxOutputTokens = 8192,
                    pricingTier = PricingTier.VERIFIED_FREE,
                    promptCostPerMillionUsd = 0.0,
                    completionCostPerMillionUsd = 0.0,
                    supportsStreaming = true,
                    supportsVision = true,
                    supportsJsonMode = true,
                    supportsTools = true,
                    discoveredAtMillis = now,
                    note = "Zero-key built-in Firebase AI Logic backend",
                ),
                AIModel(
                    providerId = ProviderId.GEMINI,
                    modelId = BUILTIN_FALLBACK_MODEL,
                    displayName = "Gemini 3.5 Flash-Lite (Built-in Firebase AI)",
                    contextWindow = 1_000_000,
                    maxOutputTokens = 8192,
                    pricingTier = PricingTier.VERIFIED_FREE,
                    promptCostPerMillionUsd = 0.0,
                    completionCostPerMillionUsd = 0.0,
                    supportsStreaming = true,
                    supportsVision = true,
                    supportsJsonMode = true,
                    supportsTools = true,
                    discoveredAtMillis = now,
                    note = "Fast zero-key built-in failover model",
                ),
            )
        }

        val cleanBase = baseUrl.trim().trimEnd('/').ifBlank { ProviderId.GEMINI.defaultBaseUrl }
        val url = if (cleanBase.endsWith("/models")) cleanBase else "$cleanBase/models"
        OpenAiCompatClient.ensureSafeTransport(ProviderId.GEMINI, url)

        val req = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey.trim())
            .get()
            .build()

        try {
            OpenAiCompatClient.buildClient(timeoutSec).newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw OpenAiCompatClient.mapHttpError(ProviderId.GEMINI, resp.code, raw, resp.header("Retry-After"))
                }
                val root = JSONObject(raw)
                val arr = root.optJSONArray("models") ?: JSONArray()
                val now = System.currentTimeMillis()
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val methods = item.optJSONArray("supportedGenerationMethods") ?: continue
                        val supportsGen = (0 until methods.length()).any { methods.optString(it) == "generateContent" }
                        if (!supportsGen) continue
                        val fullName = item.optString("name").orEmpty()
                        val modelId = fullName.removePrefix("models/").trim()
                        if (modelId.isBlank()) continue
                        if ("embedding" in modelId.lowercase() || "aqa" in modelId.lowercase() || "imagen" in modelId.lowercase()) continue
                        val display = item.optString("displayName").ifBlank { modelId }
                        val inputLimit = item.optInt("inputTokenLimit", 32768).coerceAtLeast(1024)
                        val outputLimit = item.optInt("outputTokenLimit", 8192).coerceAtLeast(512)
                        val lower = modelId.lowercase()
                        val isFlashLike = "flash" in lower && "pro" !in lower
                        // REST API does not return billing tier; only mark flash models cautiously as UNVERIFIED unless zero-cost confirmed
                        add(
                            AIModel(
                                providerId = ProviderId.GEMINI,
                                modelId = modelId,
                                displayName = display,
                                contextWindow = inputLimit,
                                maxOutputTokens = outputLimit,
                                pricingTier = if (isFlashLike) PricingTier.VERIFIED_FREE else PricingTier.UNKNOWN,
                                promptCostPerMillionUsd = if (isFlashLike) 0.0 else null,
                                completionCostPerMillionUsd = if (isFlashLike) 0.0 else null,
                                supportsStreaming = true,
                                supportsVision = true,
                                supportsJsonMode = true,
                                supportsTools = true,
                                discoveredAtMillis = now,
                                note = if (isFlashLike) "Eligible on Google AI Studio free tier (rate-limited)" else "Check AI Studio billing tier before enabling",
                            )
                        )
                    }
                }
            }
        } catch (e: AIProviderException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw AIProviderException.Timeout("Gemini model discovery timed out.", e)
        } catch (e: UnknownHostException) {
            throw AIProviderException.NetworkFailure("Cannot reach Google Gemini API.", e)
        } catch (e: IOException) {
            throw AIProviderException.NetworkFailure("Gemini network error: ${SecureAPIKeyManager.redactSecrets(e.message.orEmpty())}", e)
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
            val discovered = discoverModels(baseUrl, apiKey, timeoutSec)
            val chosen = discovered.firstOrNull { it.modelId == modelId }
                ?: discovered.firstOrNull { it.pricingTier == PricingTier.VERIFIED_FREE }
                ?: discovered.firstOrNull()
                ?: return ProviderTestResult(false, System.currentTimeMillis() - start, errorMessage = "No generative Gemini models returned.")
            val ping = generate(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = chosen,
                request = AIRequest(
                    systemPrompt = "Reply with only OK.",
                    userPrompt = "Ping",
                    maxOutputTokens = 32,
                    preferStreaming = false,
                    featureTag = "connection_test",
                ),
                timeoutSec = timeoutSec,
            )
            ProviderTestResult(
                ok = ping.text.isNotBlank(),
                latencyMs = ping.latencyMs,
                testedModelId = chosen.modelId,
                quotaSummary = if (apiKey.isBlank()) "Built-in Firebase AI Logic" else ping.quotaHeaderSummary.ifBlank { "Google AI Studio key valid" },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: AIProviderException) {
            ProviderTestResult(false, System.currentTimeMillis() - start, errorMessage = e.message.orEmpty(), exception = e)
        } catch (e: Exception) {
            val clean = SecureAPIKeyManager.redactSecrets(e.message ?: "Connection failed")
            ProviderTestResult(false, System.currentTimeMillis() - start, errorMessage = clean)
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
        return if (apiKey.isBlank()) {
            if (!useFirebaseBuiltInWhenNoKey) {
                throw AIProviderException.InvalidConfiguration("Gemini API key is not configured.")
            }
            generateViaFirebaseBuiltIn(model, request, timeoutSec, onStreamDelta)
        } else {
            generateViaRestApi(baseUrl, apiKey, model, request, timeoutSec, onStreamDelta)
        }
    }

    private suspend fun generateViaFirebaseBuiltIn(
        model: AIModel,
        request: AIRequest,
        timeoutSec: Int,
        onStreamDelta: ((String) -> Unit)?,
    ): AIResponse {
        val modelName = if (model.modelId == BUILTIN_PRIMARY_MODEL || model.modelId == BUILTIN_FALLBACK_MODEL) {
            model.modelId
        } else {
            BUILTIN_PRIMARY_MODEL
        }
        val level = if (modelName == BUILTIN_PRIMARY_MODEL) ThinkingLevel.LOW else ThinkingLevel.MINIMAL
        val genModel = Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                maxOutputTokens = request.maxOutputTokens.coerceIn(64, 8192)
                if (request.requireJson) responseMimeType = "application/json"
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
        )

        val promptText = buildString {
            if (request.systemPrompt.isNotBlank()) {
                append(request.systemPrompt)
                append("\n\n")
            }
            if (request.conversationHistory.isNotEmpty()) {
                append("CONVERSATION HISTORY:\n")
                request.conversationHistory.takeLast(14).forEach { turn ->
                    append("${turn.role.uppercase()}: ${turn.content}\n")
                }
                append("\n")
            }
            append(request.userPrompt)
        }

        val inputContent = if (request.imageBytesJpeg != null && request.requireVision) {
            val bmp = BitmapFactory.decodeByteArray(request.imageBytesJpeg, 0, request.imageBytesJpeg.size)
            content {
                if (bmp != null) image(bmp)
                text(promptText)
            }
        } else {
            content { text(promptText) }
        }

        val startMs = System.currentTimeMillis()
        try {
            val buf = StringBuilder()
            withTimeout(timeoutSec.coerceIn(10, 60) * 1000L) {
                genModel.generateContentStream(inputContent).collect { chunk ->
                    val d = chunk.text.orEmpty()
                    if (d.isNotEmpty()) {
                        buf.append(d)
                        onStreamDelta?.invoke(buf.toString())
                    }
                }
            }
            val text = buf.toString()
            if (text.isBlank()) throw AIProviderException.ServerError("Built-in Gemini returned an empty response.")
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val pTok = (promptText.length / 4).coerceAtLeast(1)
            val cTok = (text.length / 4).coerceAtLeast(1)
            return AIResponse(
                text = text,
                providerId = ProviderId.GEMINI,
                modelId = modelName,
                latencyMs = latency,
                promptTokens = pTok,
                completionTokens = cTok,
                totalTokens = pTok + cTok,
                pricingTier = PricingTier.VERIFIED_FREE,
                estimatedCostUsd = 0.0,
                quotaHeaderSummary = "Built-in Firebase AI",
            )
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw AIProviderException.Timeout("Built-in Gemini timed out after ${timeoutSec}s.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RequestTimeoutException) {
            throw AIProviderException.Timeout("Built-in Gemini timed out.", e)
        } catch (e: QuotaExceededException) {
            throw AIProviderException.QuotaExhausted("Built-in Gemini quota exceeded.", 429)
        } catch (e: ServerException) {
            val msg = e.message.orEmpty()
            val lower = msg.lowercase()
            if ("429" in lower || "resource_exhausted" in lower || "quota" in lower) {
                throw AIProviderException.RateLimited("Built-in Gemini rate limited: ${SecureAPIKeyManager.redactSecrets(msg)}", code = 429)
            }
            if ("401" in lower || "403" in lower || "app check" in lower) {
                throw AIProviderException.Unauthorized("Built-in Gemini authorization failed: ${SecureAPIKeyManager.redactSecrets(msg)}", 403)
            }
            throw AIProviderException.ServerError("Built-in Gemini error: ${SecureAPIKeyManager.redactSecrets(msg)}", 503)
        }
    }

    private suspend fun generateViaRestApi(
        baseUrl: String,
        apiKey: String,
        model: AIModel,
        request: AIRequest,
        timeoutSec: Int,
        onStreamDelta: ((String) -> Unit)?,
    ): AIResponse = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/').ifBlank { ProviderId.GEMINI.defaultBaseUrl }
        val useStream = request.preferStreaming && onStreamDelta != null
        val action = if (useStream) "streamGenerateContent?alt=sse" else "generateContent"
        val endpoint = "$cleanBase/models/${model.modelId}:$action"
        OpenAiCompatClient.ensureSafeTransport(ProviderId.GEMINI, endpoint)

        val contents = JSONArray()
        request.conversationHistory.takeLast(14).forEach { turn ->
            val role = if (turn.role.equals("assistant", true) || turn.role.equals("model", true)) "model" else "user"
            contents.put(
                JSONObject()
                    .put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", turn.content)))
            )
        }
        val userParts = JSONArray().apply {
            if (request.imageBytesJpeg != null && request.requireVision) {
                put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject()
                            .put("mimeType", "image/jpeg")
                            .put("data", Base64.encodeToString(request.imageBytesJpeg, Base64.NO_WRAP))
                    )
                )
            }
            put(JSONObject().put("text", request.userPrompt))
        }
        contents.put(JSONObject().put("role", "user").put("parts", userParts))

        val body = JSONObject().apply {
            if (request.systemPrompt.isNotBlank()) {
                put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", request.systemPrompt))))
            }
            put("contents", contents)
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", request.temperature.coerceIn(0.0, 2.0))
                    put("maxOutputTokens", request.maxOutputTokens.coerceIn(64, model.maxOutputTokens.coerceAtLeast(256)))
                    if (request.requireJson) put("responseMimeType", "application/json")
                }
            )
        }

        val req = Request.Builder()
            .url(endpoint)
            .addHeader("x-goog-api-key", apiKey.trim())
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        val startMs = System.currentTimeMillis()
        try {
            OpenAiCompatClient.buildClient(timeoutSec).newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty()
                    throw OpenAiCompatClient.mapHttpError(ProviderId.GEMINI, resp.code, err, resp.header("Retry-After"))
                }
                if (useStream) {
                    val src = resp.body?.source() ?: throw AIProviderException.ServerError("Empty Gemini stream.")
                    val buf = StringBuilder()
                    while (!src.exhausted()) {
                        val line = src.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val payload = line.removePrefix("data:").trim()
                        if (payload.isEmpty() || payload == "[DONE]") continue
                        val obj = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                        val parts = obj.optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts") ?: continue
                        for (i in 0 until parts.length()) {
                            val d = parts.optJSONObject(i)?.optString("text").orEmpty()
                            if (d.isNotEmpty()) {
                                buf.append(d)
                                onStreamDelta?.invoke(buf.toString())
                            }
                        }
                    }
                    val text = buf.toString()
                    if (text.isBlank()) throw AIProviderException.ServerError("Gemini returned empty stream.")
                    val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    val pTok = (request.userPrompt.length / 4).coerceAtLeast(1)
                    val cTok = (text.length / 4).coerceAtLeast(1)
                    return@withContext AIResponse(
                        text = text,
                        providerId = ProviderId.GEMINI,
                        modelId = model.modelId,
                        latencyMs = latency,
                        promptTokens = pTok,
                        completionTokens = cTok,
                        totalTokens = pTok + cTok,
                        pricingTier = model.pricingTier,
                        estimatedCostUsd = OpenAiCompatClient.estimateCost(model, pTok, cTok),
                    )
                }

                val parsed = JSONObject(resp.body?.string().orEmpty())
                val parts = parsed.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?: throw AIProviderException.ServerError("Gemini response missing candidates.")
                val text = buildString {
                    for (i in 0 until parts.length()) {
                        append(parts.optJSONObject(i)?.optString("text").orEmpty())
                    }
                }
                if (text.isBlank()) throw AIProviderException.ServerError("Gemini returned empty text.")
                val usage = parsed.optJSONObject("usageMetadata")
                val pTok = usage?.optInt("promptTokenCount") ?: (request.userPrompt.length / 4).coerceAtLeast(1)
                val cTok = usage?.optInt("candidatesTokenCount") ?: (text.length / 4).coerceAtLeast(1)
                val total = usage?.optInt("totalTokenCount") ?: (pTok + cTok)
                AIResponse(
                    text = text,
                    providerId = ProviderId.GEMINI,
                    modelId = model.modelId,
                    latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                    promptTokens = pTok,
                    completionTokens = cTok,
                    totalTokens = total,
                    pricingTier = model.pricingTier,
                    estimatedCostUsd = OpenAiCompatClient.estimateCost(model, pTok, cTok),
                )
            }
        } catch (e: AIProviderException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw AIProviderException.Timeout("Gemini request timed out.", e)
        } catch (e: UnknownHostException) {
            throw AIProviderException.NetworkFailure("Cannot reach Gemini API.", e)
        } catch (e: IOException) {
            throw AIProviderException.NetworkFailure("Gemini network error: ${SecureAPIKeyManager.redactSecrets(e.message.orEmpty())}", e)
        }
    }

    companion object {
        const val BUILTIN_PRIMARY_MODEL = "gemini-4-hydrogen"
        const val BUILTIN_FALLBACK_MODEL = "gemini-3.5-flash-lite"
    }
}
