package com.jarvis.mobile.domain.brain

import org.json.JSONArray
import org.json.JSONObject

enum class ModelTier {
    CLOUD,
    SERVER,
    LOCAL
}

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

data class LlmImage(
    val base64: String,
    val mimeType: String = "image/jpeg"
)

data class LlmRequest(
    val prompt: String,
    val tools: List<ToolDef> = emptyList(),
    val systemInstruction: String = "",
    val contents: JSONArray? = null,
    val source: String = "UI",
    val channel: String = "text",
    val skipModels: Set<String> = emptySet(),
    val images: List<LlmImage> = emptyList(),
    val thinkingLevelOverride: String? = null,
    val preferLocal: Boolean = false
)

interface LlmProvider {
    val id: String
    val tier: ModelTier
    suspend fun generate(prompt: String, tools: List<ToolDef>): LlmResult
    suspend fun generate(request: LlmRequest): LlmResult = generate(request.prompt, request.tools)
    fun isReady(): Boolean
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
