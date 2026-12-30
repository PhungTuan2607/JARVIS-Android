package com.jarvis.mobile.brain

import com.jarvis.mobile.domain.brain.LlmImage
import com.jarvis.mobile.domain.brain.LlmRequest
import com.jarvis.mobile.domain.brain.ToolDef
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiLlmProviderTest {

    private class RecordingHttpClient(
        private val responseBody: String = """{"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}"""
    ) : GeminiHttpClient {
        var lastUrl: String = ""
        var lastBody: JSONObject = JSONObject()
        var callCount: Int = 0

        override suspend fun post(
            urlStr: String,
            apiKey: String,
            bodyJson: String
        ): GeminiHttpResponse {
            callCount++
            lastUrl = urlStr
            lastBody = JSONObject(bodyJson)
            return GeminiHttpResponse(200, responseBody)
        }
    }

    @Test
    fun generateAttachesInlineImageDataAndOmitsEmptyTools() = runTest {
        val client = RecordingHttpClient()
        val provider = GeminiLlmProvider(
            apiKey = "test-key",
            model = "gemini-3.5-flash-lite",
            httpClient = client,
            fallbackModels = emptyList()
        )

        val result = provider.generate(
            LlmRequest(
                prompt = "Mô tả màn hình này",
                systemInstruction = "Bạn là trợ lý.",
                images = listOf(LlmImage(base64 = "AAAA", mimeType = "image/jpeg")),
                tools = emptyList()
            )
        )

        assertEquals("ok", result.text)
        assertFalse("tools should be omitted when tool list is empty", client.lastBody.has("tools"))

        val contents = client.lastBody.getJSONArray("contents")
        val parts = contents.getJSONObject(0).getJSONArray("parts")
        assertEquals(2, parts.length())
        assertEquals("Mô tả màn hình này", parts.getJSONObject(0).getString("text"))

        val inlineData = parts.getJSONObject(1).getJSONObject("inlineData")
        assertEquals("image/jpeg", inlineData.getString("mimeType"))
        assertEquals("AAAA", inlineData.getString("data"))
    }

    @Test
    fun generateUsesThinkingLevelOverrideAndIncludesNonEmptyTools() = runTest {
        val client = RecordingHttpClient()
        val provider = GeminiLlmProvider(
            apiKey = "test-key",
            model = "gemini-3.5-flash-lite",
            thinkingLevel = "low",
            httpClient = client,
            fallbackModels = emptyList()
        )

        val tool = ToolDef(
            name = "get_current_time",
            description = "Get current time",
            parameters = JSONObject().put("type", "object")
        )

        provider.generate(
            LlmRequest(
                prompt = "Phân tích kỹ",
                tools = listOf(tool),
                thinkingLevelOverride = "high"
            )
        )

        assertTrue(client.lastBody.has("tools"))
        val thinkingConfig = client.lastBody.getJSONObject("generationConfig").optJSONObject("thinkingConfig")
        assertNotNull(thinkingConfig)
        assertEquals("high", thinkingConfig!!.getString("thinking_level"))
    }

    @Test
    fun generateOmitsThinkingConfigWhenOverrideIsOff() = runTest {
        val client = RecordingHttpClient()
        val provider = GeminiLlmProvider(
            apiKey = "test-key",
            model = "gemini-3.5-flash-lite",
            thinkingLevel = "high",
            httpClient = client,
            fallbackModels = emptyList()
        )

        provider.generate(
            LlmRequest(
                prompt = "Dịch nhanh",
                thinkingLevelOverride = "off"
            )
        )

        val genConfig = client.lastBody.getJSONObject("generationConfig")
        assertFalse(genConfig.has("thinkingConfig"))
    }
}
