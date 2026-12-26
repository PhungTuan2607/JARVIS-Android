package com.jarvis.mobile.voice.speaker.embedding

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 3D-Speaker CAM++ Neural Speaker Embedding Extraction (192-dimensional).
 *
 * Matches the official `3dspeaker_speech_campplus_sv_zh-cn_16k-common.onnx` metadata:
 * - sample_rate = 16000
 * - output_dim = 192
 * - feature_normalize_type = global-mean (per-bin mean subtraction, NO variance scaling)
 * - Kaldi 80-dim log-mel filterbank: 25ms frame, 10ms hop, DC removal, pre-emphasis 0.97,
 *   Povey window, 512-point power spectrum, HTK mel scale (1127 * ln(1 + f / 700)).
 */
class CamppOnnxEmbedding(
    private val context: Context,
    private val modelAssetPath: String = "campp.onnx"
) : SpeakerEmbedding, AutoCloseable {

    companion object {
        private const val TAG = "CamppOnnxEmbedding"
        private const val FRAME_LEN = 400       // 25ms @ 16 kHz
        private const val HOP_LEN = 160         // 10ms @ 16 kHz
        private const val FFT_SIZE = 512
        private const val NUM_BINS = FFT_SIZE / 2 + 1
        private const val MEL_BINS = 80
        private const val EMBEDDING_DIM = 192
        private const val PRE_EMPHASIS = 0.97f
        private const val LOG_EPS = 1e-10f

        // Precompute Povey window: hanning^0.85 (Kaldi default)
        private val POVEY_WINDOW = FloatArray(FRAME_LEN) { i ->
            val hann = 0.5 - 0.5 * cos(2.0 * PI * i / (FRAME_LEN - 1))
            hann.pow(0.85).toFloat()
        }

        // Precompute DFT cosine/sine tables for 512-point real FFT (only first 400 samples non-zero)
        private val DFT_COS = Array(NUM_BINS) { k ->
            FloatArray(FRAME_LEN) { n ->
                cos(2.0 * PI * k * n / FFT_SIZE).toFloat()
            }
        }
        private val DFT_SIN = Array(NUM_BINS) { k ->
            FloatArray(FRAME_LEN) { n ->
                sin(2.0 * PI * k * n / FFT_SIZE).toFloat()
            }
        }
    }

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inputName: String
    private var cachedSampleRate: Int = -1
    private var cachedMelFilters: Array<FloatArray>? = null

    init {
        val modelBytes: ByteArray = context.assets.open(modelAssetPath).use { it.readBytes() }
        session = env.createSession(modelBytes)
        inputName = session.inputNames.first()
        Log.i(TAG, "Successfully loaded CAM++ ONNX model from $modelAssetPath (input=$inputName)")
    }

    override fun extract(pcm: ShortArray, sampleRate: Int): FloatArray {
        val sampleCount = pcm.size
        if (sampleCount < FRAME_LEN) {
            Log.w(TAG, "Audio too short for CAM++ (samples=$sampleCount, min=$FRAME_LEN)")
            return FloatArray(EMBEDDING_DIM)
        }

        val frameCount = 1 + (sampleCount - FRAME_LEN) / HOP_LEN
        if (frameCount <= 0) return FloatArray(EMBEDDING_DIM)

        val melFilters = getMelFilterbank(sampleRate)
        val inputData = FloatArray(frameCount * MEL_BINS)
        val frame = FloatArray(FRAME_LEN)
        val powerSpec = FloatArray(NUM_BINS)
        val binMeans = FloatArray(MEL_BINS)

        // 1. Kaldi 80-dim Log-Mel Fbank (power spectrum, global-mean CMN)
        for (f in 0 until frameCount) {
            val start = f * HOP_LEN
            // Normalize int16 samples to [-1, 1] per model metadata (normalize_samples=1)
            var sum = 0f
            for (i in 0 until FRAME_LEN) {
                val s = pcm[start + i] / 32768.0f
                frame[i] = s
                sum += s
            }
            // DC offset removal
            val mean = sum / FRAME_LEN
            for (i in 0 until FRAME_LEN) {
                frame[i] -= mean
            }
            // Pre-emphasis (reverse loop so frame[i-1] is unmodified)
            for (i in FRAME_LEN - 1 downTo 1) {
                frame[i] -= PRE_EMPHASIS * frame[i - 1]
            }
            frame[0] *= (1.0f - PRE_EMPHASIS)
            // Povey window
            for (i in 0 until FRAME_LEN) {
                frame[i] *= POVEY_WINDOW[i]
            }
            // Power spectrum |DFT|^2
            for (k in 0 until NUM_BINS) {
                val cosRow = DFT_COS[k]
                val sinRow = DFT_SIN[k]
                var re = 0f
                var im = 0f
                for (n in 0 until FRAME_LEN) {
                    val v = frame[n]
                    re += v * cosRow[n]
                    im -= v * sinRow[n]
                }
                powerSpec[k] = re * re + im * im
            }
            // Mel filterbank energies + log
            val rowOffset = f * MEL_BINS
            for (m in 0 until MEL_BINS) {
                val filterRow = melFilters[m]
                var energy = 0f
                for (k in 0 until NUM_BINS) {
                    val w = filterRow[k]
                    if (w != 0f) energy += powerSpec[k] * w
                }
                val logVal = ln(max(energy, LOG_EPS))
                inputData[rowOffset + m] = logVal
                binMeans[m] += logVal
            }
        }

        // 2. Global mean normalization (per mel bin across time, matching feature_normalize_type=global-mean)
        val invFrames = 1.0f / frameCount
        for (m in 0 until MEL_BINS) {
            binMeans[m] *= invFrames
        }
        for (f in 0 until frameCount) {
            val rowOffset = f * MEL_BINS
            for (m in 0 until MEL_BINS) {
                inputData[rowOffset + m] -= binMeans[m]
            }
        }

        // 3. ONNX inference: input [1, frameCount, 80] -> output [1, 192]
        val shape = longArrayOf(1L, frameCount.toLong(), MEL_BINS.toLong())
        val rawOutput: FloatArray = try {
            OnnxTensor.createTensor(env, FloatBuffer.wrap(inputData), shape).use { inputTensor ->
                session.run(mapOf(inputName to inputTensor)).use { results ->
                    val outputTensor = results[0] as OnnxTensor
                    val buffer = outputTensor.floatBuffer
                    FloatArray(buffer.remaining()).also { buffer.get(it) }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to run CAM++ ONNX inference: ${e.message}", e)
            return FloatArray(EMBEDDING_DIM)
        }

        val embedding = if (rawOutput.size >= EMBEDDING_DIM) {
            rawOutput.copyOf(EMBEDDING_DIM)
        } else {
            rawOutput
        }
        normalizeL2(embedding)
        return embedding
    }

    private fun getMelFilterbank(sampleRate: Int): Array<FloatArray> {
        val cached = cachedMelFilters
        if (cached != null && cachedSampleRate == sampleRate) return cached

        val lowMel = hzToMel(20.0)
        val highMel = hzToMel(sampleRate / 2.0)
        val melPoints = DoubleArray(MEL_BINS + 2) { i ->
            melToHz(lowMel + (highMel - lowMel) * i / (MEL_BINS + 1))
        }
        val binPositions = DoubleArray(MEL_BINS + 2) { i ->
            melPoints[i] * FFT_SIZE / sampleRate
        }
        val filters = Array(MEL_BINS) { FloatArray(NUM_BINS) }
        for (m in 0 until MEL_BINS) {
            val left = binPositions[m]
            val center = binPositions[m + 1]
            val right = binPositions[m + 2]
            for (k in 0 until NUM_BINS) {
                val weight = when {
                    k < left || k > right -> 0.0
                    k <= center && center > left -> (k - left) / (center - left)
                    right > center -> (right - k) / (right - center)
                    else -> 0.0
                }
                filters[m][k] = weight.coerceAtLeast(0.0).toFloat()
            }
        }
        cachedSampleRate = sampleRate
        cachedMelFilters = filters
        return filters
    }

    // Kaldi/HTK natural-log mel scale: 1127 * ln(1 + f / 700)
    private fun hzToMel(hz: Double): Double = 1127.0 * ln(1.0 + hz / 700.0)
    private fun melToHz(mel: Double): Double = 700.0 * (exp(mel / 1127.0) - 1.0)

    private fun normalizeL2(vector: FloatArray): FloatArray {
        var sumSq = 0f
        for (v in vector) sumSq += v * v
        val norm = sqrt(sumSq)
        if (norm > 0f) {
            for (i in vector.indices) vector[i] /= norm
        }
        return vector
    }

    override fun close() {
        runCatching { session.close() }
    }
}
