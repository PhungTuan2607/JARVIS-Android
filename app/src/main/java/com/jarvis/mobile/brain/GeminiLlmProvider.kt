package com.jarvis.mobile.brain

import android.content.Context
import android.util.Log
import com.jarvis.mobile.core.telemetry.LatencyTracer
import com.jarvis.mobile.domain.brain.LlmProvider
import com.jarvis.mobile.domain.brain.LlmRequest
import com.jarvis.mobile.domain.brain.LlmResult
import com.jarvis.mobile.domain.brain.LlmToolCall
import com.jarvis.mobile.domain.brain.ModelTier
import com.jarvis.mobile.domain.brain.ToolDef
import com.jarvis.mobile.domain.repository.UsageRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap

class RateLimitException(
    message: String,
    val retryDelayMs: Long = 2000L,
    val isDailyQuota: Boolean = false
) : IOException(message)

class HttpException(val statusCode: Int, message: String) : IOException(message)

data class RateLimitErrorDetails(
    val isPerDay: Boolean,
    val isPerMinute: Boolean,
    val retryDelaySeconds: Long
)

data class GeminiHttpResponse(
    val statusCode: Int,
    val body: String
)

interface GeminiHttpClient {
    suspend fun post(
        urlStr: String,
        apiKey: String,
        bodyJson: String
    ): GeminiHttpResponse
}

class DefaultGeminiHttpClient(
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000
) : GeminiHttpClient {
    override suspend fun post(
        urlStr: String,
        apiKey: String,
        bodyJson: String
    ): GeminiHttpResponse {
        val url = URL(urlStr)
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.doOutput = true

            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connection.setRequestProperty("x-goog-api-key", apiKey)

            connection.outputStream.use { output ->
                output.write(bodyJson.toByteArray(Charsets.UTF_8))
            }

            val status = connection.responseCode

            val stream = if (status in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val responseBody = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return GeminiHttpResponse(status, responseBody)
        } finally {
            connection.disconnect()
        }
    }
}

internal class ModelRateLimiter(private val maxRequestsPerMinute: Int = 12) {
    private val timestamps = mutableListOf<Long>()
    private val mutex = Mutex()

    suspend fun acquire() {
        var waited = false
        while (true) {
            val waitTime = mutex.withLock {
                val now = System.currentTimeMillis()
                timestamps.removeAll { now - it > 60_000L || now < it }
                if (waited && timestamps.isNotEmpty()) {
                    timestamps.removeAt(0)
                }
                if (timestamps.size < maxRequestsPerMinute) {
                    timestamps.add(now)
                    return
                }
                val oldest = timestamps.firstOrNull() ?: now
                (60_000L - (now - oldest) + 50L).coerceAtLeast(10L)
            }
            if (waitTime > 0) {
                waited = true
                delay(waitTime)
            }
        }
    }
}

class GeminiLlmProvider(
    private val apiKey: String,
    private val model: String = "gemma-4-31b-it",
    private val thinkingLevel: String = "high",
    private val clock: Clock = Clock.system(ZoneId.of("Asia/Ho_Chi_Minh")),
    private val httpClient: GeminiHttpClient = DefaultGeminiHttpClient(),
    private val usageRepository: UsageRepository? = null,
    private val context: Context? = null,
    private val fallbackModels: List<String> = DEFAULT_FALLBACK_MODELS
) : LlmProvider {

    companion object {
        private const val TAG = "GeminiLlmProvider"
        private const val QUOTA_PREFS_NAME = "jarvis_model_quota"
        private const val DEFAULT_RPM_PER_MODEL = 12
        val DEFAULT_FALLBACK_MODELS = listOf("gemma-4-31b-it", "gemini-3.5-flash-lite")

        fun parseRateLimitDetails(responseBody: String): RateLimitErrorDetails {
            var retryDelaySeconds = 60L
            val retryMatch = Regex("""(?i)"retryDelay"[\s:]+"([0-9]+)s"""").find(responseBody)
            if (retryMatch != null) {
                retryDelaySeconds = retryMatch.groupValues[1].toLongOrNull() ?: 60L
            }

            val isPerDay = responseBody.contains("PerDay", ignoreCase = true) ||
                    responseBody.contains("per_day", ignoreCase = true) ||
                    responseBody.contains("daily", ignoreCase = true)
            val isPerMinute = responseBody.contains("PerMinute", ignoreCase = true) ||
                    responseBody.contains("per_minute", ignoreCase = true)

            return RateLimitErrorDetails(
                isPerDay = isPerDay,
                isPerMinute = isPerMinute,
                retryDelaySeconds = retryDelaySeconds
            )
        }
    }

    override val id: String = "gemini"
    override val tier: ModelTier = ModelTier.CLOUD

    private val rateLimiters = ConcurrentHashMap<String, ModelRateLimiter>()
    private val modelShortCooldownUntilMs = ConcurrentHashMap<String, Long>()

    private fun limiterFor(targetModel: String): ModelRateLimiter =
        rateLimiters.computeIfAbsent(targetModel) { ModelRateLimiter(DEFAULT_RPM_PER_MODEL) }

    override fun isReady(): Boolean = apiKey.isNotBlank()

    override suspend fun generate(prompt: String, tools: List<ToolDef>): LlmResult {
        val contents = JSONArray().put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
        )
        return generate(
            LlmRequest(
                prompt = prompt,
                tools = tools,
                contents = contents
            )
        )
    }

    override suspend fun generate(request: LlmRequest): LlmResult {
        val contents = request.contents ?: JSONArray().put(
            JSONObject()
                .put("role", "user")
                .put(
                    "parts",
                    JSONArray().apply {
                        put(JSONObject().put("text", request.prompt))
                        request.images.filter { it.base64.isNotBlank() }.forEach { image ->
                            put(
                                JSONObject().put(
                                    "inlineData",
                                    JSONObject()
                                        .put("mimeType", image.mimeType)
                                        .put("data", image.base64)
                                )
                            )
                        }
                    }
                )
        )
        val rawCandidates = (listOf(model) + fallbackModels).distinct()
        val candidates = rawCandidates.filterNot { it in request.skipModels }.ifEmpty { rawCandidates }
        var lastError: Exception? = null
        val now = System.currentTimeMillis()
        for (targetModel in candidates) {
            val shortCooldownUntil = modelShortCooldownUntilMs[targetModel] ?: 0L
            if (shortCooldownUntil > now && targetModel != candidates.last()) {
                Log.w(TAG, "Skipping model '$targetModel' (cooldown ${(shortCooldownUntil - now) / 1000}s remaining)")
                continue
            }
            if (isDailyQuotaExhausted(targetModel, now) && targetModel != candidates.last()) {
                Log.w(TAG, "Skipping model '$targetModel' (daily quota exhausted)")
                continue
            }
            try {
                limiterFor(targetModel).acquire()
                val response = generateContent(
                    contents = contents,
                    systemInstructionText = request.systemInstruction,
                    toolDefs = request.tools,
                    targetModel = targetModel,
                    thinkingLevelOverride = request.thinkingLevelOverride
                )
                return parseResponse(response)
            } catch (e: RateLimitException) {
                lastError = e
                Log.w(TAG, "Model '$targetModel' rate-limited (daily=${e.isDailyQuota}); trying next fallback if available")
            } catch (e: HttpException) {
                lastError = e
                if (e.statusCode in listOf(429, 500, 502, 503, 504)) {
                    val cooldownMs = if (e.statusCode == 429) 15_000L else 5_000L
                    markModelShortCooldown(targetModel, cooldownMs)
                    Log.w(TAG, "Model '$targetModel' HTTP ${e.statusCode}; cooldown ${cooldownMs / 1000}s, trying next fallback")
                } else {
                    throw e
                }
            } catch (e: IOException) {
                lastError = e
                Log.w(TAG, "Model '$targetModel' IO error (${e.message}); trying next fallback if available")
            }
        }
        throw lastError ?: IOException("No Gemini/Gemma model available")
    }

    private fun isDailyQuotaExhausted(targetModel: String, nowMs: Long): Boolean {
        val ctx = context ?: return false
        return try {
            val prefs = ctx.getSharedPreferences(QUOTA_PREFS_NAME, Context.MODE_PRIVATE)
            prefs.getLong("model_quota_expires_$targetModel", 0L) > nowMs
        } catch (_: Exception) {
            false
        }
    }

    private fun parseResponse(response: JSONObject): LlmResult {
        val blocked = response.optJSONObject("promptFeedback")?.optString("blockReason")
        if (!blocked.isNullOrBlank()) {
            return LlmResult("Yêu cầu đã bị hệ thống AI chặn bởi bộ lọc an toàn.")
        }
        val candidates = response.optJSONArray("candidates")
            ?: throw IOException("Gemini response has no candidates")
        val candidate = candidates.optJSONObject(0)
            ?: throw IOException("Gemini response has no candidate")
        val finishReason = candidate.optString("finishReason")
        if (finishReason == "MAX_TOKENS") {
            Log.w(TAG, "Gemini response was truncated due to MAX_TOKENS limit (8192 tokens)")
        }
        val content = candidate.optJSONObject("content")
            ?: throw IOException("Gemini response has no content")
        val parts = content.optJSONArray("parts")
            ?: throw IOException("Gemini response has no parts")
        val text = StringBuilder()
        val calls = mutableListOf<LlmToolCall>()
        for (index in 0 until parts.length()) {
            val part = parts.optJSONObject(index) ?: continue
            if (part.optBoolean("thought", false)) continue
            val partText = part.optString("text")
            if (partText.isNotBlank()) text.append(partText)
            part.optJSONObject("functionCall")?.let { function ->
                val name = function.optString("name")
                if (name.isNotBlank()) {
                    calls += LlmToolCall(name, function.optJSONObject("args") ?: JSONObject())
                }
            }
        }
        return LlmResult(text.toString(), calls, content)
    }

    private suspend fun generateContent(
        contents: JSONArray,
        systemInstructionText: String,
        toolDefs: List<ToolDef>,
        targetModel: String,
        thinkingLevelOverride: String? = null
    ): JSONObject {
        val startTimeMs = System.currentTimeMillis()
        val urlStr = "https://generativelanguage.googleapis.com/v1beta/models/$targetModel:generateContent"

        val genConfig = JSONObject().put("maxOutputTokens", 8192)
        val isThinkingModel = targetModel.contains("3.") || targetModel.contains("thinking")
        val effectiveThinking = (thinkingLevelOverride ?: thinkingLevel).trim()
        val level = effectiveThinking.lowercase()
        if (isThinkingModel && level.isNotBlank() && level != "off" && level != "none") {
            genConfig.put(
                "thinkingConfig",
                JSONObject().put("thinking_level", effectiveThinking)
            )
        }

        val requestBody = JSONObject()
            .put("contents", contents)
            .put("generationConfig", genConfig)
            .put("store", false)

        if (systemInstructionText.isNotBlank()) {
            requestBody.put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstructionText))
                )
            )
        }

        if (toolDefs.isNotEmpty()) {
            val functionDeclarations = JSONArray()
            toolDefs.forEach { def ->
                functionDeclarations.put(
                    JSONObject()
                        .put("name", def.name)
                        .put("description", def.description)
                        .put("parameters", def.parameters)
                )
            }
            requestBody.put(
                "tools",
                JSONArray().put(JSONObject().put("functionDeclarations", functionDeclarations))
            )
        }

        Log.i("JARVIS_HTTP", "Requesting model='$targetModel' (API credential redacted)")

        LatencyTracer.mark(LatencyTracer.Milestone.LLM_REQUEST_SENT)
        val httpResponse = httpClient.post(
            urlStr = urlStr,
            apiKey = apiKey,
            bodyJson = requestBody.toString()
        )
        LatencyTracer.mark(LatencyTracer.Milestone.LLM_FIRST_TOKEN)

        val status = httpResponse.statusCode
        val responseBody = httpResponse.body

        Log.i("JARVIS_HTTP", "Response status=$status")

        if (status == 429) {
            Log.e("JARVIS_HTTP", "HTTP 429 rate limit response received")

            val rateDetails = parseRateLimitDetails(responseBody)

            if (rateDetails.isPerDay) {
                markModelDailyQuotaExhausted(targetModel, rateDetails.retryDelaySeconds)
            } else if (rateDetails.isPerMinute) {
                markModelShortCooldown(targetModel, rateDetails.retryDelaySeconds * 1000L)
            } else {
                markModelShortCooldown(targetModel, 60_000L)
            }

            throw RateLimitException(
                "HTTP 429 Rate Limit on '$targetModel'. Response body redacted.",
                retryDelayMs = rateDetails.retryDelaySeconds * 1000L,
                isDailyQuota = rateDetails.isPerDay
            )
        }

        if (status !in 200..299) {
            throw HttpException(status, "Gemini API HTTP $status (response body redacted)")
        }

        val responseJson = JSONObject(responseBody)
        recordApiUsage(responseJson, System.currentTimeMillis() - startTimeMs)
        return responseJson
    }

    private fun markModelDailyQuotaExhausted(targetModel: String, delaySeconds: Long) {
        val ctx = context ?: return
        val effectiveSeconds = if (delaySeconds > 0) delaySeconds else 24 * 3600L
        val expiresAt = System.currentTimeMillis() + (effectiveSeconds * 1000L)
        val prefs = ctx.getSharedPreferences(QUOTA_PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putLong("model_quota_expires_$targetModel", expiresAt).apply()
        Log.w(TAG, "Model '$targetModel' PerDay quota exhausted. Suspended for ${effectiveSeconds}s (until $expiresAt)")
    }

    private fun markModelShortCooldown(targetModel: String, delayMs: Long = 60_000L) {
        val effectiveDelay = if (delayMs > 0) delayMs else 60_000L
        val cooldownUntil = System.currentTimeMillis() + effectiveDelay
        modelShortCooldownUntilMs[targetModel] = cooldownUntil
        Log.w(TAG, "Model '$targetModel' PerMinute/Short cooldown for ${effectiveDelay / 1000}s (until $cooldownUntil)")
    }

    private suspend fun recordApiUsage(responseJson: JSONObject, latencyMs: Long) {
        try {
            val usageRepo = usageRepository ?: return
            val usage = responseJson.optJSONObject("usageMetadata") ?: return
            val promptTokens = usage.optInt("promptTokenCount", 0)
            val candidateTokens = usage.optInt("candidatesTokenCount", 0)
            val thoughtTokens = usage.optInt("thoughtsTokenCount", 0)

            val zoneId = ZoneId.of("Asia/Ho_Chi_Minh")
            val todayStr = ZonedDateTime.now(clock.withZone(zoneId)).toLocalDate().toString()

            usageRepo.recordUsage(
                dateStr = todayStr,
                promptTokens = promptTokens,
                thoughtTokens = thoughtTokens,
                candidateTokens = candidateTokens,
                latencyMs = latencyMs,
                costUsd = calculateCost(promptTokens, candidateTokens)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun calculateCost(promptTokens: Int, candidateTokens: Int): Double {
        return (promptTokens * 0.000000075) + (candidateTokens * 0.00000030)
    }
}
