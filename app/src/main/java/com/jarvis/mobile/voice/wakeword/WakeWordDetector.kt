package com.jarvis.mobile.voice.wakeword

import com.jarvis.mobile.voice.audio.AudioPipeline

/**
 * Interface abstraction for Wake Word Detection receiving PCM stream from AudioPipeline.
 */
interface WakeWordDetector {

    interface Listener {
        /**
         * Triggered when wake word is detected.
         * @param detectedTimestampMs Timestamp when wake word detection completed
         * @param keywordStartTimestampMs Timestamp when wake word keyword started (if available from SDK)
         */
        fun onWakeWordDetected(detectedTimestampMs: Long, keywordStartTimestampMs: Long)
        fun onError(message: String)
    }

    /**
     * Connects to AudioPipeline and starts monitoring PCM stream for the wake word.
     */
    fun startListening(audioPipeline: AudioPipeline, listener: Listener)

    /**
     * Temporarily pauses monitoring without releasing resources.
     */
    fun stopListening()

    /**
     * Fully releases wake word detector resources.
     */
    fun release()

    /**
     * Returns true if currently monitoring audio stream.
     */
    fun isListening(): Boolean
}
