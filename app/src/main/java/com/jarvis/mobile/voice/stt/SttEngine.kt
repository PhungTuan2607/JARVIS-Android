package com.jarvis.mobile.voice.stt

import com.jarvis.mobile.voice.audio.AudioPipeline

/**
 * Unified interface abstraction for Speech-To-Text Engine.
 */
interface SttEngine {

    interface Listener {
        fun onReady()
        fun onBeginningOfSpeech() {}
        fun onLevel(level: Float) {}
        fun onPartialResult(text: String)
        fun onFinalResult(text: String)
        fun onError(message: String)
        /** Structured errors preserve Android SpeechRecognizer codes (for example 5 and 7). */
        fun onError(code: Int, message: String) {
            onError(message)
        }
        fun onEndOfSpeech() {}
    }

    /**
     * Starts listening using the engine's built-in recognizer.
     */
    fun startListening(listener: Listener) {}

    /**
     * Starts listening to PCM audio stream from AudioPipeline starting from given timestamp.
     */
    fun startListening(
        audioPipeline: AudioPipeline,
        startTimestampMs: Long,
        listener: Listener
    ) {}

    /**
     * Stops listening and completes current recognition session.
     */
    fun stopListening()

    /**
     * Cancels current recognition session.
     */
    fun cancel() {}

    /**
     * Destroys STT engine instance and cleans up resources.
     */
    fun destroy()

    /**
     * Resets/destroys the underlying recognizer so it can be re-created on next listen
     * (e.g., when audio routing changes such as Bluetooth headset disconnect).
     */
    fun resetRecognizer() {}

    /**
     * Returns true if currently processing PCM stream.
     */
    fun isListening(): Boolean = false
}
