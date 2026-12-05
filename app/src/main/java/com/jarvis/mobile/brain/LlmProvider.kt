package com.jarvis.mobile.brain

import org.json.JSONArray
import org.json.JSONObject

data class ToolDef(
    val name: String,
    val description: String,
    val parameters: JSONObject
)

data class LlmToolCall(val name: String, val arguments: JSONObject)

data class LlmResult(
    val text: String,
    val toolCalls: List<LlmToolCall> = emptyList(),
    /** Provider-specific conversation payload, used by Gemini to preserve its function-call protocol. */
    val providerPayload: JSONObject? = null
)

interface LlmProvider {
    suspend fun generate(prompt: String, tools: List<ToolDef>): LlmResult
    fun isReady(): Boolean
}

/** Adapter around the existing Gemini request path, including its quota and model handling. */
class GeminiLlmProvider(
    private val rawGenerate: suspend (prompt: String, tools: List<ToolDef>) -> JSONObject,
    private val ready: () -> Boolean = { true }
) : LlmProvider {
    override fun isReady(): Boolean = ready()

    override suspend fun generate(prompt: String, tools: List<ToolDef>): LlmResult {
        val response = rawGenerate(prompt, tools)
        val blocked = response.optJSONObject("promptFeedback")?.optString("blockReason")
        if (!blocked.isNullOrBlank()) {
            return LlmResult("Yêu cầu của anh bị hệ thống AI chặn bởi bộ lọc an toàn.")
        }
        val candidates = response.optJSONArray("candidates")
            ?: throw java.io.IOException("Gemini response has no candidates")
        val candidate = candidates.optJSONObject(0)
            ?: throw java.io.IOException("Gemini response has no candidate")
        val content = candidate.optJSONObject("content")
            ?: throw java.io.IOException("Gemini response has no content")
        val parts = content.optJSONArray("parts")
            ?: throw java.io.IOException("Gemini response has no parts")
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
}

internal fun toolDefsFromGeminiDeclarations(declarations: JSONArray): List<ToolDef> =
    (0 until declarations.length()).mapNotNull { index ->
        val item = declarations.optJSONObject(index) ?: return@mapNotNull null
        val name = item.optString("name").takeIf(String::isNotBlank) ?: return@mapNotNull null
        ToolDef(
            name = name,
            description = item.optString("description"),
            parameters = item.optJSONObject("parameters") ?: JSONObject()
        )
    }
