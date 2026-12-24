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
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * ECAPA-TDNN Neural Speaker Embedding Extraction (192-dimensional).
 * Preprocessing: 80 log-mel filterbank bins, 25ms frame window, 10ms hop, CMVN.
 * Model path: assets/ecapa.onnx
 */
class EcapaOnnxEmbedding(
    private val context: Context,
    private val modelAssetPath: String = "ecapa.onnx"
) : SpeakerEmbedding, AutoCloseable {

    companion object {
        private const val TAG = "EcapaOnnxEmbedding"
        private const val FRAME_LEN = 400  // 25ms at 16kHz
        private const val HOP_LEN = 160    // 10ms at 16kHz
        private const val FFT_SIZE = 512
        private const val MEL_BINS = 80
        private const val EMBEDDING_DIM = 192
        private const val LOG_EPS = 1e-10

        private val DFT_COS = Array(FFT_SIZE / 2 + 1) { bin ->
            DoubleArray(FRAME_LEN) { sample ->
                cos(2.0 * PI * bin * sample / FFT_SIZE)
            }
        }
        private val DFT_SIN = Array(FFT_SIZE / 2 + 1) { bin ->
            DoubleArray(FRAME_LEN) { sample ->
                sin(2.0 * PI * bin * sample / FFT_SIZE)
            }
        }
    }

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        // TODO: Place pre-exported ECAPA-TDNN ONNX model (~20MB) in app/src/main/assets/ecapa.onnx
        val modelBytes: ByteArray = context.assets.open(modelAssetPath).use { it.readBytes() }
        session = env.createSession(modelBytes)
        Log.i(TAG, "Successfully loaded ECAPA ONNX model from $modelAssetPath")
    }

    override fun extract(pcm: ShortArray, sampleRate: Int): FloatArray {
        val sampleCount = pcm.size
        if (sampleCount < FRAME_LEN) {
            Log.w(TAG, "Audio too short for ECAPA (samples=$sampleCount, minimum=$FRAME_LEN)")
            return FloatArray(EMBEDDING_DIM)
        }

        val frameCount = 1 + (sampleCount - FRAME_LEN) / HOP_LEN
        if (frameCount <= 0) return FloatArray(EMBEDDING_DIM)

        // 1. Compute 80-bin Log-Mel Spectrogram
        val melFilters = createMelFilterbank(sampleRate)
        val melFrames = Array(frameCount) { FloatArray(MEL_BINS) }
        val windowedFrame = DoubleArray(FRAME_LEN)
        val magnitudes = DoubleArray(FFT_SIZE / 2 + 1)
        val hammingWindow = DoubleArray(FRAME_LEN) { i ->
            (0.54 - 0.46 * cos(2.0 * PI * i / (FRAME_LEN - 1))) / 32768.0
        }

        for (f in 0 until frameCount) {
            val frameStart = f * HOP_LEN
            for (i in 0 until FRAME_LEN) {
                windowedFrame[i] = pcm[frameStart + i].toDouble() * hammingWindow[i]
            }

            for (binIndex in magnitudes.indices) {
                var real = 0.0
                var imaginary = 0.0
                for (i in 0 until FRAME_LEN) {
                    real += windowedFrame[i] * DFT_COS[binIndex][i]
                    imaginary -= windowedFrame[i] * DFT_SIN[binIndex][i]
                }
                magnitudes[binIndex] = sqrt(real * real + imaginary * imaginary)
            }

            for (filter in 0 until MEL_BINS) {
                var energy = 0.0
                for (binIndex in magnitudes.indices) {
                    energy += magnitudes[binIndex] * melFilters[filter][binIndex]
                }
                melFrames[f][filter] = ln(energy + LOG_EPS).toFloat()
            }
        }

        // 2. CMVN (Cepstral Mean and Variance Normalization across time)
        for (b in 0 until MEL_BINS) {
            var mean = 0f
            for (f in 0 until frameCount) {
                mean += melFrames[f][b]
            }
            mean /= frameCount

            var variance = 0f
            for (f in 0 until frameCount) {
                val diff = melFrames[f][b] - mean
                variance += diff * diff
            }
            val std = sqrt(variance / frameCount).coerceAtLeast(1e-5f)

            for (f in 0 until frameCount) {
                melFrames[f][b] = (melFrames[f][b] - mean) / std
            }
        }

        // 3. Prepare ONNX Input Tensor: shape [1, frameCount, 80]
        val inputData = FloatArray(frameCount * MEL_BINS)
        for (f in 0 until frameCount) {
            System.arraycopy(melFrames[f], 0, inputData, f * MEL_BINS, MEL_BINS)
        }

        val inputName = session.inputNames.first()
        val shape = longArrayOf(1, frameCount.toLong(), MEL_BINS.toLong())

        val rawOutput: FloatArray = try {
            OnnxTensor.createTensor(env, FloatBuffer.wrap(inputData), shape).use { inputTensor ->
                session.run(mapOf(inputName to inputTensor)).use { results ->
                    val outputTensor = results[0] as OnnxTensor
                    val buffer = outputTensor.floatBuffer
                    FloatArray(buffer.remaining()).also { buffer.get(it) }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to run ECAPA ONNX inference: ${e.message}", e)
            FloatArray(EMBEDDING_DIM)
        }

        val embedding = if (rawOutput.size >= EMBEDDING_DIM) {
            rawOutput.copyOf(EMBEDDING_DIM)
        } else {
            rawOutput
        }

        normalizeL2(embedding)
        return embedding
    }

    private fun createMelFilterbank(sampleRate: Int): Array<DoubleArray> {
        val minMel = hzToMel(20.0)
        val maxMel = hzToMel(sampleRate / 2.0)
        val melPoints = DoubleArray(MEL_BINS + 2) { index ->
            melToHz(minMel + (maxMel - minMel) * index / (MEL_BINS + 1))
        }
        val filters = Array(MEL_BINS) { DoubleArray(FFT_SIZE / 2 + 1) }

        for (filter in 0 until MEL_BINS) {
            val left = melPoints[filter]
            val center = melPoints[filter + 1]
            val right = melPoints[filter + 2]
            for (bin in filters[filter].indices) {
                val frequency = bin * sampleRate.toDouble() / FFT_SIZE
                val weight = when {
                    frequency < left || frequency > right -> 0.0
                    frequency <= center -> (frequency - left) / (center - left)
                    else -> (right - frequency) / (right - center)
                }
                filters[filter][bin] = weight.coerceAtLeast(0.0)
            }
        }
        return filters
    }

    private fun hzToMel(hz: Double): Double = 2595.0 * ln(1.0 + hz / 700.0)

    private fun melToHz(mel: Double): Double = 700.0 * (exp(mel / 2595.0) - 1.0)

    private fun normalizeL2(vector: FloatArray): FloatArray {
        var sumSq = 0f
        for (v in vector) {
            sumSq += v * v
        }
        val norm = sqrt(sumSq)
        if (norm > 0f) {
            for (i in vector.indices) {
                vector[i] /= norm
            }
        }
        return vector
    }

    override fun close() {
        runCatching { session.close() }
    }
}
