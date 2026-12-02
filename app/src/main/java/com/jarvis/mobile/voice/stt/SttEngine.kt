package com.jarvis.mobile.voice.stt

import com.jarvis.mobile.voice.audio.AudioPipeline

/**
 * Interface abstraction for Speech-To-Text Engine receiving direct PCM stream from AudioPipeline.
 */
interface SttEngine {

    interface Listener {
        fun onReady()
        fun onLevel(level: Float) {}
        fun onPartialResult(text: String)
        fun onFinalResult(text: String)
        fun onError(message: String)
        fun onEndOfSpeech()
    }

    /**
     * Starts listening to PCM audio stream from AudioPipeline starting from given timestamp.
     */
    fun startListening(
        audioPipeline: AudioPipeline,
        startTimestampMs: Long,
        listener: Listener
    )

    /**
     * Stops listening and completes current recognition session.
     */
    fun stopListening()

    /**
     * Destroys STT engine instance and cleans up resources.
     */
    fun destroy()

    /**
     * Returns true if currently processing PCM stream.
     */
    fun isListening(): Boolean
}
