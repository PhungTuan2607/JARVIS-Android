package com.jarvis.mobile.brain

import com.jarvis.mobile.data.local.converter.AgentPlanConverter
import com.jarvis.mobile.data.local.entity.TaskEntity
import com.jarvis.mobile.domain.brain.LlmProvider
import com.jarvis.mobile.domain.brain.LlmResult
import com.jarvis.mobile.domain.model.AgentPlan
import com.jarvis.mobile.domain.model.AgentStep
import com.jarvis.mobile.domain.model.StepStatus
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.domain.repository.MemoryRepository
import com.jarvis.mobile.domain.repository.SettingsRepository
import com.jarvis.mobile.domain.repository.UsageRepository
import com.jarvis.mobile.tools.ToolExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class AgentLoopTest {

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
                LlmResult("Phản hồi thử nghiệm từ LlmProvider")
            )
        }
    }

    @Test
    fun testDomainModelsAndConverter() {
        val step1 = AgentStep(
            id = "s1",
            toolName = "web_search",
            args = mapOf("query" to "Khách sạn Đà Lạt"),
            preconditions = listOf("Có internet"),
            postconditions = listOf("Tìm thấy danh sách khách sạn"),
            status = StepStatus.SUCCESS,
            result = "OK"
        )
        val plan = AgentPlan(
            goal = "Lên kế hoạch đi Đà Lạt 3 ngày và tìm khách sạn",
            steps = listOf(step1),
            currentStepIndex = 1,
            attempts = 1
        )

        val converter = AgentPlanConverter()
        val json = converter.fromAgentPlan(plan)
        assertNotNull(json)

        val restoredPlan = converter.toAgentPlan(json)
        assertNotNull(restoredPlan)
        assertEquals(plan.goal, restoredPlan!!.goal)
        assertEquals(1, restoredPlan.steps.size)
        assertEquals("web_search", restoredPlan.steps[0].toolName)
        assertEquals(StepStatus.SUCCESS, restoredPlan.steps[0].status)

        val task = TaskEntity(
            id = "task_123",
            title = plan.goal,
            status = "SUCCEEDED",
            progress = 100,
            result = "Hoàn thành",
            plan = plan
        )
        assertEquals("task_123", task.id)
        assertEquals(plan, task.plan)
    }

    @Test
    fun testExecuteAgentLoopExecutesPlanAndUpdatesTasks() = runTest {
        val jsonPlanResponse = """
            {
              "goal": "Lên kế hoạch đi Đà Lạt 3 ngày và tìm khách sạn",
              "steps": [
                {
                  "id": "step_1",
                  "toolName": "get_weather",
                  "args": { "location": "Đà Lạt" },
                  "preconditions": [],
                  "postconditions": ["Có thông tin thời tiết"]
                }
              ]
            }
        """.trimIndent()

        val fakeClient = object : GeminiHttpClient {
            override suspend fun post(urlStr: String, apiKey: String, bodyJson: String): GeminiHttpResponse {
                val textResponse = if (bodyJson.contains("Verifier") || bodyJson.contains("kiểm tra")) {
                    """{"satisfied": true, "reason": "Thành công"}"""
                } else if (bodyJson.contains("tổng hợp")) {
                    "Thưa ngài, tôi đã hoàn tất kế hoạch."
                } else {
                    jsonPlanResponse
                }
                val okBody = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "role": "model",
                            "parts": [{ "text": ${JSONObject.quote(textResponse)} }]
                          }
                        }
                      ]
                    }
                """.trimIndent()
                return GeminiHttpResponse(200, okBody)
            }
        }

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

        val reply = brain.executeAgentLoop("Lên kế hoạch đi Đà Lạt 3 ngày và tìm khách sạn")
        assertNotNull(reply)
        assertTrue(reply.executedTools.contains("get_weather"))
    }

    @Test
    fun testAskTriggersAgentLoopForComplexGoal() = runTest {
        val jsonPlanResponse = """
            {
              "goal": "Lên kế hoạch đi Đà Lạt 3 ngày và tìm khách sạn",
              "steps": [
                {
                  "id": "step_1",
                  "toolName": "get_weather",
                  "args": { "location": "Đà Lạt" },
                  "preconditions": [],
                  "postconditions": ["Có thông tin thời tiết"]
                }
              ]
            }
        """.trimIndent()

        val fakeClient = object : GeminiHttpClient {
            override suspend fun post(urlStr: String, apiKey: String, bodyJson: String): GeminiHttpResponse {
                val textResponse = if (bodyJson.contains("Verifier") || bodyJson.contains("kiểm tra")) {
                    """{"satisfied": true, "reason": "Thành công"}"""
                } else if (bodyJson.contains("tổng hợp")) {
                    "Thưa ngài, tôi đã hoàn tất kế hoạch."
                } else {
                    jsonPlanResponse
                }
                val okBody = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "role": "model",
                            "parts": [{ "text": ${JSONObject.quote(textResponse)} }]
                          }
                        }
                      ]
                    }
                """.trimIndent()
                return GeminiHttpResponse(200, okBody)
            }
        }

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

        val reply = brain.ask(UserInput(text = "Lên kế hoạch đi Đà Lạt 3 ngày và tìm khách sạn"))
        assertNotNull(reply)
        assertTrue(reply.executedTools.contains("get_weather"))
    }

    @Test
    fun testSideEffectToolSkipsVerifierAndCompletesImmediately() = runTest {
        val jsonPlanResponse = """
            {
              "goal": "Thêm việc cần làm mua sữa",
              "steps": [
                {
                  "id": "step_1",
                  "toolName": "add_todo",
                  "args": {
                    "title": "Mua sữa"
                  },
                  "preconditions": [],
                  "postconditions": ["Đã thêm việc cần làm"]
                }
              ]
            }
        """.trimIndent()

        var verifierCalled = false
        val fakeClient = object : GeminiHttpClient {
            override suspend fun post(urlStr: String, apiKey: String, bodyJson: String): GeminiHttpResponse {
                val textResponse = if (bodyJson.contains("Verifier") || bodyJson.contains("kiểm tra")) {
                    verifierCalled = true
                    """{"satisfied": false, "reason": "Should not be called"}"""
                } else if (bodyJson.contains("tổng hợp")) {
                    "Thưa ngài, tôi đã thêm việc cần làm."
                } else {
                    jsonPlanResponse
                }
                val okBody = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "role": "model",
                            "parts": [{ "text": ${JSONObject.quote(textResponse)} }]
                          }
                        }
                      ]
                    }
                """.trimIndent()
                return GeminiHttpResponse(200, okBody)
            }
        }

        val realToolExecutor = ToolExecutor(ioDispatcher = Dispatchers.Unconfined)

        val brain = LocalBrain(
            apiKey = "TEST_KEY",
            toolExecutor = realToolExecutor,
            model = "gemini-3.5-flash-lite",
            httpClient = fakeClient,
            memoryRepository = memoryRepository,
            usageRepository = usageRepository,
            settingsRepository = settingsRepository,
            localProviderOverride = localProvider,
            ioDispatcher = Dispatchers.Unconfined
        )

        val reply = brain.executeAgentLoop(
            goal = "Thêm việc cần làm mua sữa",
            input = UserInput(text = "Thêm việc cần làm mua sữa", isOwner = true, speakerScore = 1.0f)
        )
        assertTrue(!reply.isError)
        assertTrue(!verifierCalled)
        assertTrue(reply.executedTools.contains("add_todo"))
    }
}
