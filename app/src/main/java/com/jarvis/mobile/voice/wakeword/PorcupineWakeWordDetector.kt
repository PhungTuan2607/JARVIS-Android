package com.jarvis.mobile.voice.wakeword

import android.content.Context
import android.util.Log
import com.jarvis.mobile.voice.audio.AudioPipeline

/**
 * Porcupine Wake Word Detector placeholder.
 * Throws Exception since Porcupine dependency is disabled,
 * routing WakeWordDetectorFactory to OpenWakeWordDetector.
 */
class PorcupineWakeWordDetector(
    private val context: Context,
    private val porcupineAccessKey: String? = null
) : WakeWordDetector {

    companion object {
        private const val TAG = "PorcupineWWD"
    }

    init {
        Log.i(TAG, "Porcupine dependency is disabled. Routing to OpenWakeWordDetector.")
        throw UnsupportedOperationException("Porcupine dependency disabled")
    }

    override fun startListening(audioPipeline: AudioPipeline, listener: WakeWordDetector.Listener) {}
    override fun stopListening() {}
    override fun release() {}
    override fun isListening(): Boolean = false
}
