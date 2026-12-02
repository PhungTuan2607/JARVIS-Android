package com.jarvis.mobile.presentation

import android.app.Application
import com.jarvis.mobile.brain.Brain
import com.jarvis.mobile.domain.model.BrainReply
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.voice.service.JarvisState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class HomeMainDispatcherRule(
    val testDispatcher: TestDispatcher = UnconfinedTestDispatcher()
) : TestWatcher() {

    override fun starting(description: Description) {
        Dispatchers.setMain(testDispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    @get:Rule
    @JvmField
    val mainDispatcherRule = HomeMainDispatcherRule()

    private lateinit var vm: HomeViewModel
    private lateinit var fakeVoice: FakeVoiceController

    @Before
    fun setup() {
        fakeVoice = FakeVoiceController()

        vm = HomeViewModel(
            application = Application(),
            brainOverride = FakeBrain(),
            voiceControllerOverride = fakeVoice,
            toolExecutorOverride = null,
            dbOverride = null,
            chatRepoOverride = null,
            ioDispatcher = mainDispatcherRule.testDispatcher,
            mainDispatcher = mainDispatcherRule.testDispatcher
        )
    }

    @Test
    fun initialStateIsStandby() {
        assertEquals(
            JarvisState.Standby,
            vm.ui.value.state
        )
    }

    @Test
    fun onMicTogglesListening() {
        vm.onMic()
        assertEquals(1, fakeVoice.startListeningCalls)

        vm.onMic()
        assertEquals(2, fakeVoice.startListeningCalls)
    }

    @Test
    fun onSendTriggersBrainAndUpdatesStateToSpeaking() = runTest {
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
