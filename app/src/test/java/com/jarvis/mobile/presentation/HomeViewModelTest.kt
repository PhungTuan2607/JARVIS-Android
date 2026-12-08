package com.jarvis.mobile.presentation

import android.app.Application
import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.model.BrainReply
import com.jarvis.mobile.domain.model.UserInput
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
