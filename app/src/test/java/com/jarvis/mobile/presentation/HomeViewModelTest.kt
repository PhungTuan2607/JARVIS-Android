package com.jarvis.mobile.presentation

import android.app.Application
import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.model.ApprovalItem
import com.jarvis.mobile.domain.model.BrainReply
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.ui.home.formatApprovalMessage
import com.jarvis.mobile.voice.service.JarvisState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private lateinit var testDispatcher: TestDispatcher
    private lateinit var vm: HomeViewModel
    private lateinit var fakeVoice: FakeVoiceController

    @Before
    fun setup() {
        testDispatcher = UnconfinedTestDispatcher(TestCoroutineScheduler())
        Dispatchers.setMain(testDispatcher)
        fakeVoice = FakeVoiceController()

        vm = HomeViewModel(
            application = Application(),
            brainOverride = FakeBrain(),
            voiceControllerOverride = fakeVoice,
            toolExecutorOverride = null,
            dbOverride = null,
            chatRepoOverride = null,
            ioDispatcher = testDispatcher,
            mainDispatcher = testDispatcher
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun databaseInitializationFailureIsVisibleInUiState() {
        val state = vm.ui.value.state
        assertTrue(state is JarvisState.Error)
        assertEquals("Database not initialized", (state as JarvisState.Error).message)
    }

    @Test
    fun onMicTogglesListening() {
        vm.onMic()
        assertEquals(1, fakeVoice.startListeningCalls)

        vm.onMic()
        assertEquals(2, fakeVoice.startListeningCalls)
    }

    @Test
    fun onSendTriggersBrainAndUpdatesStateToSpeaking() {
        vm.onSend("Xin chào JARVIS")

        assertEquals(
            JarvisState.Speaking("Tôi là JARVIS, quản gia của bạn."),
            vm.ui.value.state
        )
        assertEquals(false, vm.ui.value.isInteractingViaVoice)
    }

    @Test
    fun onMicSetsInteractingViaVoiceTrue() {
        vm.onMic()
        assertTrue(vm.ui.value.isInteractingViaVoice)
    }

    @Test
    fun voiceModeSuppressesPendingApprovalsDialog() {
        val item = ApprovalItem(
            id = 1L,
            toolName = "create_automation",
            details = """{"name":"Test"}""",
            createdAt = 1000L,
            expiresAt = 60_000L
        )
        vm.setPendingApprovalsForTest(listOf(item))
        assertEquals(1, vm.ui.value.pendingApprovals.size)
        assertEquals(false, vm.ui.value.isVoiceMode)

        vm.setVoiceMode(true)
        assertTrue(vm.ui.value.isVoiceMode)
        assertTrue(vm.ui.value.pendingApprovals.isEmpty())

        vm.setVoiceMode(false)
        assertEquals(false, vm.ui.value.isVoiceMode)
        assertEquals(1, vm.ui.value.pendingApprovals.size)
    }

    @Test
    fun formatApprovalMessageFormatsAutomationsAndFallbacksCleanly() {
        assertEquals(
            "Tạo tự động hóa: Kiểm tra phần mềm vào lúc 10:30",
            formatApprovalMessage(
                "create_automation",
                """{"prompt":"Kiểm tra phần mềm","time":"10:30","toolName":"web_search"}"""
            )
        )
        assertEquals(
            "Tạo tự động hóa: Đọc tin sáng vào lúc 07:00",
            formatApprovalMessage(
                "create_automation",
                """{"name":"Đọc tin sáng","time":"07:00"}"""
            )
        )
        assertEquals(
            "Xóa tự động hóa: Đọc tin sáng",
            formatApprovalMessage(
                "delete_automation",
                """{"name":"Đọc tin sáng"}"""
            )
        )
        assertEquals(
            "Gọi điện đến số 0123456789",
            formatApprovalMessage("place_call", """{"phoneNumber":"0123456789"}""")
        )
        assertEquals(
            "Thực hiện hành động: create_automation",
            formatApprovalMessage("create_automation", "{invalid-json")
        )
    }

    private class FakeBrain : Brain {
        override suspend fun ask(input: UserInput): BrainReply {
            return BrainReply("Tôi là JARVIS, quản gia của bạn.")
        }
    }

    private class FakeVoiceController : JarvisVoiceController {
        var startListeningCalls = 0
        var stopListeningCalls = 0

        override fun initialize() {}
        override fun startListening() { startListeningCalls++ }
        override fun stopListening() { stopListeningCalls++ }
        override fun speak(text: String) {}
        override fun setVoiceProfile(speed: Float, pitch: Float) {}
        override fun release() {}
    }
}
