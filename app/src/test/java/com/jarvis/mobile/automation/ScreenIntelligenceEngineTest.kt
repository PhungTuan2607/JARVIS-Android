package com.jarvis.mobile.automation

import com.jarvis.mobile.core.network.NetworkMonitor
import com.jarvis.mobile.domain.brain.LlmProvider
import com.jarvis.mobile.domain.brain.LlmRequest
import com.jarvis.mobile.domain.brain.LlmResult
import com.jarvis.mobile.domain.brain.ModelRouter
import com.jarvis.mobile.domain.brain.ModelTier
import com.jarvis.mobile.domain.brain.ProviderRegistry
import com.jarvis.mobile.domain.brain.ToolDef
import com.jarvis.mobile.domain.system.SystemHealthMonitor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class ScreenIntelligenceEngineTest {

    private class CapturingCloudProvider(private val reply: String = "ok") : LlmProvider {
        override val id: String = "gemini-test"
        override val tier: ModelTier = ModelTier.CLOUD
        var lastRequest: LlmRequest? = null

        override fun isReady(): Boolean = true
        override suspend fun generate(prompt: String, tools: List<ToolDef>): LlmResult = LlmResult(reply)
        override suspend fun generate(request: LlmRequest): LlmResult {
            lastRequest = request
            return LlmResult(reply)
        }
    }

    private fun buildRouter(provider: LlmProvider): ModelRouter {
        val registry = ProviderRegistry().apply { register(provider) }
        val network = object : NetworkMonitor { override fun isOnline() = true }
        val health: SystemHealthMonitor = mock()
        whenever(health.getBatteryStatus()).thenReturn(Triple(80, false, false))
        whenever(health.getThermalStatus()).thenReturn(0)
        return ModelRouter(registry, networkMonitor = network, systemHealthMonitor = health)
    }

    @Test
    fun mergeUniqueLinesDeduplicatesOverlappingPages() {
        val merged = ScreenIntelligenceEngine.mergeUniqueLines(
            listOf(
                "Tiêu đề bài viết\nĐoạn 1\nĐoạn 2",
                "Đoạn 2\n  đoạn   2 \nĐoạn 3"
            )
        )
        assertEquals("Tiêu đề bài viết\nĐoạn 1\nĐoạn 2\nĐoạn 3", merged)
    }

    @Test
    fun screenModeFromStringParsesEnglishAndVietnamese() {
        assertEquals(ScreenMode.TRANSLATE, ScreenMode.fromString("translate"))
        assertEquals(ScreenMode.TRANSLATE, ScreenMode.fromString("dịch"))
        assertEquals(ScreenMode.SUMMARIZE, ScreenMode.fromString("tóm tắt"))
        assertEquals(ScreenMode.REASON, ScreenMode.fromString("suy luận"))
        assertEquals(ScreenMode.READ, ScreenMode.fromString("unknown"))
    }

    @Test
    fun reasonModeAttachesVisionImageAndUsesHighThinking() = runTest {
        val cloud = CapturingCloudProvider("Nên tạo lịch họp lúc 9h.")
        val engine = ScreenIntelligenceEngine(
            modelRouter = buildRouter(cloud),
            captureProvider = {
                ScreenCapture(
                    packageName = "com.example.notes",
                    uiText = "Họp dự án ngày mai 9h",
                    ocrText = "",
                    screenshotBase64 = "BASE64IMG",
                    source = "shizuku"
                )
            }
        )

        val result = engine.analyze(mode = ScreenMode.REASON, userQuestion = "Tôi nên làm gì?")

        assertTrue(result.ok)
        assertTrue(result.usedVision)
        assertEquals("high", cloud.lastRequest?.thinkingLevelOverride)
        assertEquals(1, cloud.lastRequest?.images?.size)
        assertEquals("BASE64IMG", cloud.lastRequest?.images?.first()?.base64)
        assertTrue(cloud.lastRequest?.prompt.orEmpty().contains("<ui_screen_data>"))
    }

    @Test
    fun translateModeDisablesThinkingOverhead() = runTest {
        val cloud = CapturingCloudProvider("Xin chào thế giới")
        val engine = ScreenIntelligenceEngine(
            modelRouter = buildRouter(cloud),
            captureProvider = {
                ScreenCapture(
                    packageName = "com.example.reader",
                    uiText = "Hello world. This is a sufficiently long English paragraph to skip OCR fallback cleanly.",
                    ocrText = "",
                    screenshotBase64 = "BASE64IMG",
                    source = "shizuku"
                )
            }
        )

        val result = engine.analyze(mode = ScreenMode.TRANSLATE, targetLanguage = "vi")

        assertTrue(result.ok)
        assertEquals("off", cloud.lastRequest?.thinkingLevelOverride)
        assertFalse(result.usedVision)
        assertTrue(cloud.lastRequest?.prompt.orEmpty().contains("tiếng Việt"))
    }

    @Test
    fun summarizeScrollsAndMergesUniqueContent() = runTest {
        val cloud = CapturingCloudProvider("1. Ý chính\n2. Số liệu\n3. Hành động")
        val pages = listOf(
            "Trang 1 tiêu đề\nDòng chung",
            "Dòng chung\nTrang 2 nội dung mới",
            "Dòng chung\nTrang 2 nội dung mới"
        )
        var index = 0
        var scrollCalls = 0
        val engine = ScreenIntelligenceEngine(
            modelRouter = buildRouter(cloud),
            captureProvider = {
                val content = pages[index.coerceAtMost(pages.lastIndex)]
                index++
                ScreenCapture(
                    packageName = "com.example.article",
                    uiText = content,
                    ocrText = "",
                    screenshotBase64 = null,
                    source = "shizuku"
                )
            },
            scrollDownAction = {
                scrollCalls++
                true
            }
        )

        val result = engine.analyze(mode = ScreenMode.SUMMARIZE, scrollPages = 3)

        assertTrue(result.ok)
        assertEquals(2, scrollCalls)
        assertTrue(result.rawContent.contains("Trang 1 tiêu đề"))
        assertTrue(result.rawContent.contains("Trang 2 nội dung mới"))
    }

    @Test
    fun deniedPackageIsBlockedBeforeSendingToLlm() = runTest {
        val cloud = CapturingCloudProvider("should not run")
        val engine = ScreenIntelligenceEngine(
            modelRouter = buildRouter(cloud),
            captureProvider = {
                ScreenCapture(
                    packageName = "com.vietcombank",
                    uiText = "Số dư tài khoản",
                    ocrText = "",
                    screenshotBase64 = "SECRET",
                    source = "shizuku"
                )
            }
        )

        val result = engine.analyze(mode = ScreenMode.READ)

        assertFalse(result.ok)
        assertTrue(cloud.lastRequest == null)
    }
}
