package com.jarvis.mobile.engine

import android.content.Context
import android.content.SharedPreferences
import com.jarvis.mobile.core.network.NetworkMonitor
import com.jarvis.mobile.data.local.entity.ProactiveRuleEntity
import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.brain.LlmProvider
import com.jarvis.mobile.domain.brain.LlmRequest
import com.jarvis.mobile.domain.brain.LlmResult
import com.jarvis.mobile.domain.brain.ModelRouter
import com.jarvis.mobile.domain.brain.ModelTier
import com.jarvis.mobile.domain.brain.ProviderRegistry
import com.jarvis.mobile.domain.brain.ToolDef
import com.jarvis.mobile.domain.model.BrainReply
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.domain.proactive.CalendarTriggerManager
import com.jarvis.mobile.domain.repository.SettingsRepository
import com.jarvis.mobile.domain.system.DevicePerformanceMode
import com.jarvis.mobile.domain.system.SystemHealthMonitor
import com.jarvis.mobile.tools.ToolExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class ProactiveEngineTest {

    private val mockContext: Context = mock()
    private val networkMonitor: NetworkMonitor = mock()
    private val systemHealthMonitor: SystemHealthMonitor = mock()

    @Before
    fun setUp() {
        val mockEditor: SharedPreferences.Editor = mock()
        val mockPrefs: SharedPreferences = mock()
        whenever(mockPrefs.edit()).thenReturn(mockEditor)
        whenever(mockContext.getSharedPreferences(any(), any())).thenReturn(mockPrefs)
        whenever(mockContext.applicationContext).thenReturn(mockContext)
        whenever(networkMonitor.isOnline()).thenReturn(true)
        whenever(systemHealthMonitor.getBatteryStatus()).thenReturn(Triple(100, false, false))
        whenever(systemHealthMonitor.getBatteryLevel()).thenReturn(100)
        whenever(systemHealthMonitor.getThermalStatus()).thenReturn(0)
        whenever(systemHealthMonitor.isThermalThrottled()).thenReturn(0)
        whenever(systemHealthMonitor.getPerformanceMode()).thenReturn(DevicePerformanceMode.NORMAL)
    }

    @Test
    fun testProactiveRuleEntityDefaults() {
        val rule = ProactiveRuleEntity(
            name = "Cảnh báo pin yếu",
            eventType = "BATTERY_LOW",
            condition = "< 20",
            actionSpeakText = "Thưa ngài, pin đã tụt xuống dưới 20%"
        )
        assertNotNull(rule.id)
        assertEquals("Cảnh báo pin yếu", rule.name)
        assertEquals("BATTERY_LOW", rule.eventType)
        assertEquals("< 20", rule.condition)
        assertEquals("Thưa ngài, pin đã tụt xuống dưới 20%", rule.actionSpeakText)
        assertTrue(rule.isEnabled)
        assertEquals(15, rule.cooldownMinutes)
        assertEquals(-1, rule.quietHoursStart)
        assertEquals(-1, rule.quietHoursEnd)
    }

    @Test
    fun testEvaluateConditionLogic() {
        val engine = ProactiveEventEngine.getInstance(mockContext)

        assertTrue(engine.evaluateCondition("BATTERY_LOW", "< 20", "15"))
        assertFalse(engine.evaluateCondition("BATTERY_LOW", "< 20", "25"))
        assertTrue(engine.evaluateCondition("NETWORK_LOST", "", "disconnected"))
    }

    @Test
    fun testIsWithinQuietHoursLogic() {
        val engine = ProactiveEventEngine.getInstance(mockContext)

        // Spanning midnight: 22 to 7
        assertTrue(engine.isWithinQuietHours(22, 7, 23))
        assertTrue(engine.isWithinQuietHours(22, 7, 2))
        assertFalse(engine.isWithinQuietHours(22, 7, 12))

        // Same day: 9 to 17
        assertTrue(engine.isWithinQuietHours(9, 17, 12))
        assertFalse(engine.isWithinQuietHours(9, 17, 20))
    }

    @Test
    fun testModelRouterForcesLocalTierForProactiveRequests() = runBlocking {
        val cloudProvider = object : LlmProvider {
            override val id: String = "gemini-cloud"
            override val tier: ModelTier = ModelTier.CLOUD
            override suspend fun generate(prompt: String, tools: List<ToolDef>): LlmResult {
                return LlmResult("Cloud LLM Answer")
            }
            override fun isReady(): Boolean = true
        }

        val localProvider = object : LlmProvider {
            override val id: String = "qwen-local"
            override val tier: ModelTier = ModelTier.LOCAL
            override suspend fun generate(prompt: String, tools: List<ToolDef>): LlmResult {
                return LlmResult("Cảnh báo pin yếu từ local LLM")
            }
            override fun isReady(): Boolean = true
        }

        val registry = ProviderRegistry().apply {
            register(cloudProvider)
            register(localProvider)
        }
        val router = ModelRouter(
            registry = registry,
            networkMonitor = networkMonitor,
            systemHealthMonitor = systemHealthMonitor
        )

        val request = LlmRequest(
            prompt = "Pin yếu 15%",
            source = "PROACTIVE",
            channel = "background",
            preferLocal = true
        )

        val routed = router.routeAndGenerate(request)
        assertEquals(ModelTier.LOCAL, routed.tier)
        assertEquals("Cảnh báo pin yếu từ local LLM", routed.result.text)
    }

    @Test
    fun testProactiveEngineInvokesBrainWithProactiveSource() = runBlocking {
        val mockBrain: Brain = mock()
        var capturedInput: UserInput? = null
        whenever(mockBrain.ask(any())).thenAnswer { invocation ->
            capturedInput = invocation.getArgument(0)
            BrainReply("Thưa ngài, pin đã tụt xuống dưới 20%.")
        }

        val engine = ProactiveEventEngine(mockContext, db = null, brain = mockBrain, ioDispatcher = Dispatchers.Unconfined)
        engine.onEventOccurred("BATTERY_LOW", "15")

        assertNotNull(capturedInput)
        assertEquals("PROACTIVE", capturedInput!!.source)
        assertEquals("background", capturedInput!!.channel)
        assertTrue(capturedInput!!.text.contains("15%"))
    }

    @Test
    fun testToolExecutorProactiveRuleTools() = runBlocking {
        val executor = ToolExecutor(db = null, ioDispatcher = Dispatchers.Unconfined)

        val createArgs = JSONObject()
            .put("name", "Báo pin yếu")
            .put("eventType", "BATTERY_LOW")
            .put("condition", "< 20")
            .put("actionSpeakText", "Pin yếu rồi ạ")
            .put("cooldownMinutes", 10)

        val createResult = executor.execute("create_proactive_rule", createArgs, isOwner = true)
        assertTrue(createResult.data.optBoolean("success"))
        assertEquals("Đã tạo quy tắc tự động 'Báo pin yếu'.", createResult.data.optString("message"))

        val listResult = executor.execute("list_proactive_rules", JSONObject(), isOwner = true)
        assertTrue(listResult.data.optBoolean("success"))

        val deleteArgs = JSONObject().put("name", "Báo pin yếu")
        val deleteResult = executor.execute("delete_proactive_rule", deleteArgs, isOwner = true)
        assertTrue(deleteResult.data.has("success"))
    }

    @Test
    fun testQuietHoursBypassForCriticalEvents() = runBlocking {
        val mockSettings: SettingsRepository = mock()
        whenever(mockSettings.getQuietHours()).thenReturn(Pair(0, 24)) // Always quiet hours

        val mockBrain: Brain = mock()
        var capturedInput: UserInput? = null
        whenever(mockBrain.ask(any())).thenAnswer { invocation ->
            capturedInput = invocation.getArgument(0)
            BrainReply("Cảnh báo khẩn cấp")
        }

        val engine = ProactiveEventEngine(
            mockContext,
            db = null,
            brain = mockBrain,
            settingsRepository = mockSettings,
            ioDispatcher = Dispatchers.Unconfined
        )

        // Non-critical event during quiet hours should be skipped
        engine.onEventOccurred("NETWORK_LOST", "disconnected")
        // Critical event should NOT be skipped
        engine.onEventOccurred("BATTERY_CRITICAL", "3%")

        assertNotNull(capturedInput)
        assertTrue(capturedInput!!.text.contains("3%"))
    }

    @Test
    fun testCalendarTriggerManagerSkipsWhenPermissionNotGranted() = runBlocking {
        val mockBrain: Brain = mock()
        val engine = ProactiveEventEngine(mockContext, db = null, brain = mockBrain, ioDispatcher = Dispatchers.Unconfined)
        val manager = CalendarTriggerManager(mockContext, engine)
        manager.checkUpcomingEvents()
    }
}
