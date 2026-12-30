package com.jarvis.mobile.brain

import com.jarvis.mobile.data.local.entity.ResearchReportEntity
import com.jarvis.mobile.domain.brain.LlmProvider
import com.jarvis.mobile.domain.brain.LlmResult
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.domain.repository.MemoryRepository
import com.jarvis.mobile.domain.repository.SettingsRepository
import com.jarvis.mobile.domain.repository.UsageRepository
import com.jarvis.mobile.domain.search.ResearchOrchestrator
import com.jarvis.mobile.tools.ToolExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.IOException

class LocalBrainTest {

    private val memoryRepository: MemoryRepository = mock()
    private val usageRepository: UsageRepository = mock()
    private val settingsRepository: SettingsRepository = mock()
    private val localProvider: LlmProvider = mock()

    @Before
    fun setUp() {
        runBlocking {
            whenever(memoryRepository.getCoreMemories()).thenReturn(emptyList())
            whenever(memoryRepository.search(any())).thenReturn(emptyList())
            whenever(usageRepository.getCallsToday(any())).thenReturn(0)
            whenever(settingsRepository.isLocalFallbackEnabled()).thenReturn(true)
            whenever(localProvider.generate(any(), any())).thenReturn(
                LlmResult("Phản hồi giả lập từ LlmProvider cục bộ")
            )
        }
    }

    private class FakeGeminiHttpClient(
        private val responses: MutableList<(url: String) -> GeminiHttpResponse>
    ) : GeminiHttpClient {
        val requestedUrls = mutableListOf<String>()

        override suspend fun post(urlStr: String, apiKey: String, bodyJson: String): GeminiHttpResponse {
            requestedUrls.add(urlStr)
            if (responses.isEmpty()) {
                throw IOException("No more fake responses configured")
            }
            val handler = responses.removeAt(0)
            return handler(urlStr)
        }
    }

    @Test(timeout = 10_000L)
    fun fakeBrainReturnsOfflineReplyWithoutNetwork() = runTest {
        val fakeBrain = FakeBrain(replyText = "Hệ thống đang chạy chế độ giả lập.")
        val reply = fakeBrain.ask(UserInput(text = "Xin chào"))

        assertEquals("Hệ thống đang chạy chế độ giả lập.", reply.text)
    }

    @Test(timeout = 10_000L)
    fun emptyApiKeyReturnsConfigurationErrorMessage() = runTest {
        val brain = LocalBrain(
            apiKey = "",
            toolExecutor = ToolExecutor(ioDispatcher = Dispatchers.Unconfined),
            model = "gemini-3.5-flash-lite",
            memoryRepository = memoryRepository,
            usageRepository = usageRepository,
            settingsRepository = settingsRepository,
            localProviderOverride = localProvider,
            ioDispatcher = Dispatchers.Unconfined
        )

        val reply = brain.ask(UserInput(text = "Thời tiết hôm nay"))
        assertTrue(reply.text.contains("Chưa cấu hình Gemini API key"))
    }

    @Test(timeout = 10_000L)
    // Policy: try primary model then fallback model; return friendly error when both fail.
    fun networkFailureReturnsFriendlyErrorMessageWithoutCrashing() = runTest {
        val fakeClient = FakeGeminiHttpClient(
            responses = mutableListOf(
                { throw IOException("Simulated network failure on 3.5") },
                { throw IOException("Simulated network failure on fallback") }
            )
        )

        val unavailableLocalProvider: LlmProvider = mock()
        whenever(unavailableLocalProvider.generate(any(), any())).thenThrow(RuntimeException("Local unavailable"))

        val brain = LocalBrain(
            apiKey = "TEST_KEY",
            toolExecutor = ToolExecutor(ioDispatcher = Dispatchers.Unconfined),
            model = "gemini-3.5-flash-lite",
            httpClient = fakeClient,
            memoryRepository = memoryRepository,
            usageRepository = usageRepository,
            settingsRepository = settingsRepository,
            localProviderOverride = unavailableLocalProvider,
            ioDispatcher = Dispatchers.Unconfined
        )

        val reply = brain.ask(UserInput(text = "Xin chào JARVIS"))
        assertNotNull(reply.text)
        assertTrue(reply.text.contains("kết nối"))
        assertEquals(2, fakeClient.requestedUrls.size)
        assertTrue(fakeClient.requestedUrls[0].contains("gemini-3.5-flash-lite"))
    }

    @Test(timeout = 10_000L)
    // Policy: try primary model then fallback model; return quota message when both hit 429.
    fun rateLimitPerDayFastFailsWithoutTryingSecondaryModel() = runTest {
        val perDayBody = """
            {
              "error": {
                "code": 429,
                "message": "Quota exceeded",
                "details": [
                  {
                    "quotaId": "GenerateRequestsPerDayPerProjectPerModel-FreeTier"
                  }
                ]
              }
            }
        """.trimIndent()

        val fakeClient = FakeGeminiHttpClient(
            responses = mutableListOf(
                { GeminiHttpResponse(429, perDayBody) },
                { GeminiHttpResponse(429, perDayBody) }
            )
        )

        val unavailableLocalProvider: LlmProvider = mock()
        whenever(unavailableLocalProvider.generate(any(), any())).thenThrow(RuntimeException("Local unavailable"))

        val brain = LocalBrain(
            apiKey = "TEST_KEY",
            toolExecutor = ToolExecutor(ioDispatcher = Dispatchers.Unconfined),
            model = "gemini-3.5-flash-lite",
            httpClient = fakeClient,
            memoryRepository = memoryRepository,
            usageRepository = usageRepository,
            settingsRepository = settingsRepository,
            localProviderOverride = unavailableLocalProvider,
            ioDispatcher = Dispatchers.Unconfined
        )

        val reply = brain.ask(UserInput(text = "Xin chào JARVIS"))
        assertTrue(reply.text.contains("giới hạn"))
        assertEquals(2, fakeClient.requestedUrls.size)
        assertTrue(fakeClient.requestedUrls[0].contains("gemini-3.5-flash-lite"))
    }

    @Test(timeout = 10_000L)
    // Policy: on 429 per-minute, fall back to secondary cloud model and succeed when it returns 200.
    fun rateLimitPerMinuteFastFailsToUnavailableLocalFallback() = runTest {
        val perMinuteBody = """
            {
              "error": {
                "code": 429,
                "message": "Rate limit exceeded",
                "details": [
                  {
                    "quotaId": "GenerateRequestsPerMinutePerProjectPerModel-FreeTier"
                  }
                ]
              }
            }
        """.trimIndent()
        val okBody = """
            {
              "candidates": [
                {
                  "content": {
                    "role": "model",
                    "parts": [{ "text": "Chào bạn, tôi là JARVIS." }]
                  }
                }
              ]
            }
        """.trimIndent()

        val fakeClient = FakeGeminiHttpClient(
            responses = mutableListOf(
                { GeminiHttpResponse(429, perMinuteBody) },
                { GeminiHttpResponse(200, okBody) }
            )
        )

        val unavailableLocalProvider: LlmProvider = mock()
        whenever(unavailableLocalProvider.generate(any(), any())).thenThrow(RuntimeException("Local unavailable"))

        val brain = LocalBrain(
            apiKey = "TEST_KEY",
            toolExecutor = ToolExecutor(ioDispatcher = Dispatchers.Unconfined),
            model = "gemini-3.5-flash-lite",
            httpClient = fakeClient,
            memoryRepository = memoryRepository,
            usageRepository = usageRepository,
            settingsRepository = settingsRepository,
            localProviderOverride = unavailableLocalProvider,
            ioDispatcher = Dispatchers.Unconfined
        )

        val reply = brain.ask(UserInput(text = "Xin chào JARVIS"))
        assertTrue(reply.text.contains("JARVIS"))
        assertEquals(2, fakeClient.requestedUrls.size)
        assertTrue(fakeClient.requestedUrls[0].contains("gemini-3.5-flash-lite"))
    }

    @Test(timeout = 10_000L)
    fun successfulCallUsesPrimaryModelOnceOnly() = runTest {
        val okBody = """
            {
              "candidates": [
                {
                  "content": {
                    "role": "model",
                    "parts": [{ "text": "Chào chủ nhân." }]
                  }
                }
              ]
            }
        """.trimIndent()

        val fakeClient = FakeGeminiHttpClient(
            responses = mutableListOf(
                { GeminiHttpResponse(200, okBody) }
            )
        )

        val brain = LocalBrain(
            apiKey = "TEST_KEY",
            toolExecutor = ToolExecutor(ioDispatcher = Dispatchers.Unconfined),
            model = "gemini-3.5-flash-lite",
            httpClient = fakeClient,
            memoryRepository = memoryRepository,
            usageRepository = usageRepository,
            settingsRepository = settingsRepository,
            localProviderOverride = localProvider,
            ioDispatcher = Dispatchers.Unconfined
        )

        val reply = brain.ask(UserInput(text = "Xin chào"))
        assertEquals("Chào chủ nhân.", reply.text)
        assertEquals(1, fakeClient.requestedUrls.size)
        assertTrue(fakeClient.requestedUrls[0].contains("gemini-3.5-flash-lite"))
    }

    @Test(timeout = 10_000L)
    fun testClearMemoryCacheMethod() {
        val brain = LocalBrain(
            apiKey = "TEST_KEY",
            toolExecutor = ToolExecutor(),
            model = "gemini-3.5-flash-lite",
            memoryRepository = memoryRepository,
            usageRepository = usageRepository,
            settingsRepository = settingsRepository,
            localProviderOverride = localProvider
        )
        brain.clearMemoryCache()
    }

    @Test(timeout = 10_000L)
    fun testRateLimitExceptionFieldsAndQuotaHandling() {
        val rpmException = RateLimitException("Minute limit", retryDelayMs = 3000L, isDailyQuota = false)
        assertEquals(3000L, rpmException.retryDelayMs)
        assertEquals(false, rpmException.isDailyQuota)

        val rpdException = RateLimitException("Daily limit", retryDelayMs = 56271000L, isDailyQuota = true)
        assertEquals(true, rpdException.isDailyQuota)
        assertEquals(56271000L, rpdException.retryDelayMs)
    }

    @Test(timeout = 10_000L)
    fun test429PerDayQuotaDetailsParsing() {
        val responseBody = """
            {
              "error": {
                "code": 429,
                "message": "Quota exceeded",
                "details": [
                  {
                    "quotaId": "GenerateRequestsPerDayPerProjectPerModel-FreeTier",
                    "quotaMetric": "generativelanguage.googleapis.com/generate_content_free_tier_requests"
                  },
                  {
                    "retryDelay": "56271s"
                  }
                ]
              }
            }
        """.trimIndent()

        val details = LocalBrain.parseRateLimitDetails(responseBody)
        assertTrue(details.isPerDay)
        assertEquals(false, details.isPerMinute)
        assertEquals(56271L, details.retryDelaySeconds)
    }

    @Test(timeout = 10_000L)
    fun test429PerMinuteQuotaDetailsParsing() {
        val responseBody = """
            {
              "error": {
                "code": 429,
                "message": "Rate limit exceeded",
                "details": [
                  {
                    "quotaId": "GenerateRequestsPerMinutePerProjectPerModel-FreeTier"
                  },
                  {
                    "retryDelay": "60s"
                  }
                ]
              }
            }
        """.trimIndent()

        val details = LocalBrain.parseRateLimitDetails(responseBody)
        assertEquals(false, details.isPerDay)
        assertTrue(details.isPerMinute)
        assertEquals(60L, details.retryDelaySeconds)
    }

    @Test(timeout = 10_000L)
    fun test429UnparseableDetailsFallback() {
        val unparseableResponseBody = "HTTP 429 Unknown error"

        val details = LocalBrain.parseRateLimitDetails(unparseableResponseBody)
        assertEquals(false, details.isPerDay)
        assertEquals(false, details.isPerMinute)
        assertEquals(60L, details.retryDelaySeconds)
    }

    @Test(timeout = 10_000L)
    fun researchIntentTriggersResearchOrchestrator() = runTest {
        val mockOrchestrator: ResearchOrchestrator = mock()
        val dummyReport = ResearchReportEntity(
            id = 1L,
            query = "Nghiên cứu giúp tôi về công nghệ AI 2026",
            reportMarkdown = "# Báo cáo nghiên cứu AI 2026\nNội dung chi tiết..."
        )
        whenever(mockOrchestrator.conductResearch(any(), anyOrNull())).thenReturn(dummyReport)

        val brain = LocalBrain(
            apiKey = "TEST_KEY",
            toolExecutor = ToolExecutor(ioDispatcher = Dispatchers.Unconfined),
            memoryRepository = memoryRepository,
            usageRepository = usageRepository,
            settingsRepository = settingsRepository,
            researchOrchestrator = mockOrchestrator,
            ioDispatcher = Dispatchers.Unconfined
        )

        val reply = brain.ask(UserInput(text = "Nghiên cứu giúp tôi về công nghệ AI 2026"))
        assertEquals("# Báo cáo nghiên cứu AI 2026\nNội dung chi tiết...", reply.text)
        assertTrue(reply.executedTools.contains("research_orchestrator"))
        verify(mockOrchestrator).conductResearch(eq("Nghiên cứu giúp tôi về công nghệ AI 2026"), anyOrNull())
    }
}
