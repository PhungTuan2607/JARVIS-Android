
package com.jarvis.mobile.voice

import com.jarvis.mobile.voice.model.VoiceState
import com.jarvis.mobile.voice.model.VoiceStatus
import com.jarvis.mobile.voice.stt.SttEngine
import com.jarvis.mobile.voice.tts.TextToSpeechEngine

class VoiceManager(
    private val stt: SttEngine,
    private val tts: TextToSpeechEngine,
    private val onStateChanged: (VoiceState) -> Unit,
    private val onTextRecognized: (String) -> Unit,
    private val onUserSpeechEnded: (() -> Unit)? = null
) {

    private var currentState = VoiceState()

    private fun updateState(state: VoiceState) {
        currentState = state
        onStateChanged(state)
    }

    fun initialize() {
        updateState(
            VoiceState(status = VoiceStatus.INITIALIZING)
        )

        tts.initialize(object : TextToSpeechEngine.Listener {

            override fun onInitialized(success: Boolean) {
                updateState(
                    VoiceState(
                        status = if (success) {
                            VoiceStatus.IDLE
                        } else {
                            VoiceStatus.ERROR
                        },
                        errorMessage = if (success) null else {
                            "TTS initialization failed"
                        }
                    )
                )
            }

            override fun onSpeechStarted() {
                updateState(
                    currentState.copy(status = VoiceStatus.SPEAKING)
                )
            }

            override fun onSpeechCompleted() {
                updateState(
                    currentState.copy(status = VoiceStatus.IDLE)
                )
            }

            override fun onError(message: String) {
                updateState(
                    currentState.copy(
                        status = VoiceStatus.ERROR,
                        errorMessage = message
                    )
                )
            }
        })
    }

    fun startListening() {
        tts.stop()

        updateState(
            VoiceState(status = VoiceStatus.LISTENING)
        )

        stt.startListening(object : SttEngine.Listener {

            override fun onReady() {
                updateState(
                    currentState.copy(
                        status = VoiceStatus.LISTENING
                    )
                )
            }

            override fun onPartialResult(text: String) {
                updateState(
                    currentState.copy(
                        partialText = text
                    )
                )
            }

            override fun onEndOfSpeech() {
                onUserSpeechEnded?.invoke()
            }

            override fun onFinalResult(text: String) {
                updateState(
                    VoiceState(
                        status = VoiceStatus.PROCESSING,
                        recognizedText = text
                    )
                )
                onTextRecognized(text)
            }

            override fun onError(message: String) {
                updateState(
                    VoiceState(
                        status = VoiceStatus.ERROR,
                        errorMessage = message
                    )
                )
            }
        })
    }

    fun stopListening() {
        stt.stopListening()
    }

    fun speak(text: String) {
        stt.cancel()
        tts.speak(text)
    }

    fun setVoiceProfile(speed: Float, pitch: Float) {
        tts.setSpeechRate(speed)
        tts.setPitch(pitch)
    }

    fun setVolume(volume: Float) {
        tts.setVolume(volume)
    }

    fun stopSpeaking() {
        tts.stop()
        updateState(
            currentState.copy(status = VoiceStatus.IDLE)
        )
    }

    fun release() {
        stt.destroy()
        tts.shutdown()
        updateState(VoiceState())
    }
}
