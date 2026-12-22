package com.jarvis.mobile.voice.stt

import android.content.Context
import android.util.Log
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.voice.audio.AudioPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Service STT Engine Implementation for background JarvisService.
 * Safely releases AudioPipeline microphone hardware before launching SpeechRecognizer session,
 * strips wake word prefix, and runs Custom Vocabulary Correction on recognized text.
 */
class ServiceSttEngine(
    private val context: Context,
    private val maxUtteranceDurationMs: Long = 30000L,
    private val speechToTextFallback: SttEngine = AndroidSpeechToText(context)
) : SttEngine {

    companion object {
        private const val TAG = "ServiceSttEngine"
    }

    @Volatile
    private var active = false

    private var sttJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main)
    private var sessionStartTimeMs = 0L

    override fun startListening(
        audioPipeline: AudioPipeline,
        startTimestampMs: Long,
        listener: SttEngine.Listener
    ) {
        if (active) return
        active = true
        sessionStartTimeMs = System.currentTimeMillis()

        Log.d(TAG, "Starting STT listening session from timestamp=$startTimestampMs")

        // 1. Release AudioPipeline to free AudioRecord hardware for SpeechRecognizer
        try {
            audioPipeline.release()
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing AudioPipeline prior to STT: ${e.message}")
        }

        listener.onReady()

        // 2. Delegate recognition session to SpeechRecognizer
        speechToTextFallback.startListening(object : SttEngine.Listener {
            override fun onReady() {
                listener.onReady()
            }

            override fun onPartialResult(text: String) {
                if (active) {
                    val cleanPartial = text.replace("(?i)^(hey\\s+)?jarvis[,\\s]*".toRegex(), "").trim()
                    val rawPartial = if (cleanPartial.isBlank()) text.trim() else cleanPartial
                    listener.onPartialResult(rawPartial)
                }
            }

            override fun onEndOfSpeech() {
                if (active) {
                    listener.onEndOfSpeech()
                }
            }

            override fun onFinalResult(text: String) {
                if (!active) return

                val cleanText = text.replace("(?i)^(hey\\s+)?jarvis[,\\s]*".toRegex(), "").trim()
                val rawText = if (cleanText.isBlank()) text.trim() else cleanText

                Log.d(TAG, "STT final result normalized (chars=${rawText.length})")
                if (active) {
                    listener.onFinalResult(rawText)
                    stopListening()
                }
            }

            override fun onError(message: String) {
                if (active) {
                    Log.e(TAG, "STT error reported (message redacted)")
                    listener.onError(message)
                    stopListening()
                }
            }
        })

        // 3. Monitor max utterance duration limit (15s)
        sttJob = scope.launch {
            while (active) {
                delay(500)
                val duration = System.currentTimeMillis() - sessionStartTimeMs
                if (duration >= maxUtteranceDurationMs) {
                    Log.w(TAG, "Reached max utterance duration limit (${maxUtteranceDurationMs}ms). Completing STT.")
                    speechToTextFallback.stopListening()
                    listener.onEndOfSpeech()
                    break
                }
            }
        }
    }

    override fun stopListening() {
        active = false
        sttJob?.cancel()
        sttJob = null
        speechToTextFallback.stopListening()
    }

    override fun destroy() {
        stopListening()
        speechToTextFallback.destroy()
    }

    override fun isListening(): Boolean = active
}
