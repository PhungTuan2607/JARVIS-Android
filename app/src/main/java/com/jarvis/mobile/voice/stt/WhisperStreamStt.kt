package com.jarvis.mobile.voice.stt

import android.content.Context
import android.util.Log
import com.jarvis.mobile.domain.model.SttEngineType
import com.jarvis.mobile.voice.audio.AudioPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Local Whisper Stream Speech-To-Text implementation using ONNX Runtime
 * with automatic fallback to AndroidSpeechToText (Google STT).
 *
 * Verifies real Whisper ONNX model (>35MB). If model is missing, cleanly logs and
 * delegates recognition to Google SpeechToText.
 */
class WhisperStreamStt(
    private val context: Context,
    private val fallbackStt: SttEngine = AndroidSpeechToText(context),
    private val sttEngineType: SttEngineType = SttEngineType.AUTO,
    private val forceWhisper: Boolean = false
) : SttEngine {

    companion object {
        private const val TAG = "WhisperStreamStt"
        private const val CHUNK_DURATION_MS = 2500L
    }

    @Volatile private var isListeningActive = false
    private var job: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default)

    private val localEngine: LocalWhisperEngine? by lazy {
        if (sttEngineType == SttEngineType.GOOGLE && !forceWhisper) {
            null
        } else {
            val freeMemRatio = (Runtime.getRuntime().freeMemory().toFloat() / Runtime.getRuntime().maxMemory().toFloat())
            if (freeMemRatio < 0.05f) {
                Log.w(TAG, "Low heap memory ($freeMemRatio free ratio), fallback to Google STT")
                null
            } else {
                runCatching { LocalWhisperEngine.getInstance(context) }
                    .onSuccess { engine ->
                        if (engine.isReady) {
                            Log.i(TAG, "LocalWhisperEngine initialized successfully (${engine.modelSizeBytes / (1024 * 1024)} MB)")
                        } else {
                            Log.i(TAG, "LocalWhisperEngine unavailable (no real model >35MB found)")
                        }
                    }
                    .onFailure { Log.w(TAG, "LocalWhisperEngine init failed: ${it.message}") }
                    .getOrNull()
            }
        }
    }

    val isWhisperModelAvailable: Boolean
        get() = localEngine?.isReady == true

    override fun startListening(listener: SttEngine.Listener) {
        val useWhisper = (sttEngineType == SttEngineType.WHISPER_LOCAL || (sttEngineType == SttEngineType.AUTO && isWhisperModelAvailable)) || forceWhisper
        val engine = localEngine

        if (!useWhisper || engine == null || !engine.isReady) {
            Log.i(TAG, "STT engine=google, delegating to AndroidSpeechToText (Whisper local model missing [>35MB])")
            fallbackStt.startListening(listener)
            return
        }

        isListeningActive = true
        listener.onReady()
        Log.i(TAG, "STT engine=whisper, starting local Whisper STT built-in session")
    }

    override fun startListening(
        audioPipeline: AudioPipeline,
        startTimestampMs: Long,
        listener: SttEngine.Listener
    ) {
        val useWhisper = (sttEngineType == SttEngineType.WHISPER_LOCAL || (sttEngineType == SttEngineType.AUTO && isWhisperModelAvailable)) || forceWhisper
        val engine = localEngine

        if (!useWhisper || engine == null || !engine.isReady || !audioPipeline.isRunning()) {
            val reason = when {
                !audioPipeline.isRunning() -> "audioPipeline stopped/released"
                else -> "Whisper local model missing [>35MB]"
            }
            Log.i(TAG, "STT engine=google, delegating to AndroidSpeechToText ($reason)")
            fallbackStt.startListening(listener)
            return
        }

        isListeningActive = true
        listener.onReady()

        val pcmBuffer = ArrayList<Short>()
        var lastSpeechTime = System.currentTimeMillis()
        var accumulatedText = ""

        job = scope.launch {
            audioPipeline.pcmFlow.collect { chunk ->
                if (!isListeningActive) return@collect

                val shorts = ShortArray(chunk.data.size / 2)
                ByteBuffer.wrap(chunk.data)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .asShortBuffer()
                    .get(shorts)

                for (s in shorts) {
                    pcmBuffer.add(s)
                }

                val currentDurationMs = (pcmBuffer.size * 1000L) / 16000L
                if (currentDurationMs >= CHUNK_DURATION_MS) {
                    val pcmArray = pcmBuffer.toShortArray()
                    pcmBuffer.clear()

                    val t0 = System.currentTimeMillis()
                    val decoded = engine.transcribe(pcmArray)
                    val latencyMs = System.currentTimeMillis() - t0

                    Log.i(TAG, "STT engine=whisper, chunkMs=$currentDurationMs, latencyMs=$latencyMs, textLen=${decoded.length}")

                    if (decoded.isNotBlank()) {
                        accumulatedText = if (accumulatedText.isBlank()) decoded else "$accumulatedText $decoded"
                        lastSpeechTime = System.currentTimeMillis()
                        listener.onPartialResult(accumulatedText)
                    } else if (accumulatedText.isNotBlank() && System.currentTimeMillis() - lastSpeechTime > 1500L) {
                        listener.onFinalResult(accumulatedText)
                        listener.onEndOfSpeech()
                        stopListening()
                    }
                }
            }
        }
    }

    override fun stopListening() {
        isListeningActive = false
        job?.cancel()
        job = null
        fallbackStt.stopListening()
    }

    override fun cancel() {
        isListeningActive = false
        job?.cancel()
        job = null
        fallbackStt.cancel()
    }

    override fun destroy() {
        stopListening()
        scope.cancel()
        runCatching { localEngine?.close() }
        fallbackStt.destroy()
    }

    override fun resetRecognizer() {
        fallbackStt.resetRecognizer()
    }

    override fun isListening(): Boolean = isListeningActive || fallbackStt.isListening()
}
