package com.jarvis.mobile.voice.vad

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Offline neural Voice Activity Detector powered by Silero VAD v5 (ONNX, 16 kHz).
 * Filters out wind, door slams, knocks, fan noise, and non-speech ambient sounds
 * far more accurately than RMS/ZCR heuristics alone.
 */
class SileroVadDetector(
    context: Context,
    modelAssetPath: String = "silero_vad.onnx"
) {
    companion object {
        private const val TAG = "SileroVAD"
        const val SAMPLE_RATE = 16000L
        const val WINDOW_SAMPLES = 512     // 32 ms @ 16 kHz
        private const val CONTEXT_SAMPLES = 64
        private const val STATE_SIZE = 2 * 1 * 128
    }

    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession? = runCatching {
        env.createSession(context.assets.open(modelAssetPath).use { it.readBytes() })
    }.onSuccess {
        Log.i(TAG, "Loaded Silero VAD v5 ONNX from $modelAssetPath")
    }.onFailure {
        Log.w(TAG, "Failed to load Silero VAD ONNX: ${it.message}")
    }.getOrNull()

    private val state = FloatArray(STATE_SIZE)
    private val contextBuf = FloatArray(CONTEXT_SAMPLES)
    private val frameInput = FloatArray(CONTEXT_SAMPLES + WINDOW_SAMPLES)
    private val pending = FloatArray(WINDOW_SAMPLES)
    private var pendingCount = 0

    // Rolling recent speech probability (last ~12 frames = ~384 ms) so short consonants
    // inside "hey jarvis" keep VAD open.
    private val recentProbs = ArrayDeque<Float>()
    private val maxRecentFrames = 18 // ~576 ms window

    @Volatile
    var lastSpeechProb: Float = 0f
        private set

    val isAvailable: Boolean
        get() = session != null

    /**
     * Feeds raw int16-scale float samples and updates rolling speech probability.
     * Returns the latest maximum probability across the recent ~576 ms window.
     */
    @Synchronized
    fun processRawInt16Samples(samples: ShortArray): Float {
        val ortSession = session ?: return 1f // Fail-open if model missing
        // Samsung S24 Ultra VOICE_RECOGNITION stream is calibrated quietly (-50..-70 dBFS at 1-2 m).
        // Apply a gentle 3.0x linear preamp (soft-clamped to [-1, 1]) so distant speech reaches
        // Silero VAD's trained dynamic range while true room silence stays near 0.01-0.05.
        val preampGain = 3.0f
        for (s in samples) {
            pending[pendingCount++] = ((s / 32768f) * preampGain).coerceIn(-1f, 1f)
            if (pendingCount == WINDOW_SAMPLES) {
                pendingCount = 0
                val prob = runFrame(ortSession, pending)
                lastSpeechProb = prob
                recentProbs.addLast(prob)
                while (recentProbs.size > maxRecentFrames) recentProbs.removeFirst()
            }
        }
        return recentMaxProb()
    }

    @Synchronized
    fun recentMaxProb(): Float {
        if (session == null) return 1f
        return recentProbs.maxOrNull() ?: 0f
    }

    private fun runFrame(ortSession: OrtSession, window512: FloatArray): Float {
        return try {
            System.arraycopy(contextBuf, 0, frameInput, 0, CONTEXT_SAMPLES)
            System.arraycopy(window512, 0, frameInput, CONTEXT_SAMPLES, WINDOW_SAMPLES)
            System.arraycopy(window512, WINDOW_SAMPLES - CONTEXT_SAMPLES, contextBuf, 0, CONTEXT_SAMPLES)

            val inputShape = longArrayOf(1, frameInput.size.toLong())
            val stateShape = longArrayOf(2, 1, 128)
            val srShape = longArrayOf()

            OnnxTensor.createTensor(env, FloatBuffer.wrap(frameInput), inputShape).use { inTensor ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(state), stateShape).use { stateTensor ->
                    OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(SAMPLE_RATE)), srShape).use { srTensor ->
                        val inputs = mapOf(
                            "input" to inTensor,
                            "state" to stateTensor,
                            "sr" to srTensor
                        )
                        ortSession.run(inputs).use { result ->
                            val outBuf = (result[0] as OnnxTensor).floatBuffer
                            val prob = if (outBuf.remaining() > 0) outBuf.get(0) else 0f
                            val stateOut = (result[1] as OnnxTensor).floatBuffer
                            if (stateOut.remaining() == STATE_SIZE) {
                                stateOut.get(state)
                            }
                            prob
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Silero VAD inference error: ${e.message}")
            0f
        }
    }

    @Synchronized
    fun reset() {
        state.fill(0f)
        contextBuf.fill(0f)
        pendingCount = 0
        recentProbs.clear()
        lastSpeechProb = 0f
    }

    fun release() {
        reset()
        runCatching { session?.close() }
    }
}
