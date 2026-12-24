package com.jarvis.mobile.voice.stt

import android.content.Context
import android.util.Log
import com.jarvis.mobile.domain.model.SttEngineType
import com.jarvis.mobile.voice.audio.AudioPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Service STT Engine Implementation for background JarvisService.
 * Handles Whisper Local STT and Android SpeechToText fallback,
 * strips wake word prefix, and reports normalized recognition events.
 */
class ServiceSttEngine(
    private val context: Context,
    private val maxUtteranceDurationMs: Long = 30000L,
    private val sttEngineType: SttEngineType = SttEngineType.AUTO,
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

    private val whisperStt = WhisperStreamStt(
        context = context,
        fallbackStt = speechToTextFallback,
        sttEngineType = sttEngineType
    )

    override fun startListening(
        audioPipeline: AudioPipeline,
        startTimestampMs: Long,
        listener: SttEngine.Listener
    ) {
        if (active) return
        active = true
        sessionStartTimeMs = System.currentTimeMillis()

        Log.d(TAG, "Starting STT listening session (type=$sttEngineType) from timestamp=$startTimestampMs")

        listener.onReady()

        // Delegate recognition session to WhisperStreamStt (which auto-falls back to AndroidSpeechToText if needed)
        whisperStt.startListening(audioPipeline, startTimestampMs, object : SttEngine.Listener {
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
                    Log.e(TAG, "STT error reported: $message")
                    listener.onError(message)
                    stopListening()
                }
            }
        })

        // Monitor max utterance duration limit (30s)
        sttJob = scope.launch {
            while (active) {
                delay(500)
                val duration = System.currentTimeMillis() - sessionStartTimeMs
                if (duration >= maxUtteranceDurationMs) {
                    Log.w(TAG, "Reached max utterance duration limit (${maxUtteranceDurationMs}ms). Completing STT.")
                    whisperStt.stopListening()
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
        whisperStt.stopListening()
    }

    override fun destroy() {
        stopListening()
        whisperStt.destroy()
    }

    override fun isListening(): Boolean = active
}
