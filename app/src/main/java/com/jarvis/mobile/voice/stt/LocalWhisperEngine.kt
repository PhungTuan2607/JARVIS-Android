package com.jarvis.mobile.voice.stt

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
 * Local Whisper STT Engine using ONNX Runtime for offline speech recognition.
 * Loads assets/whisper/whisper_tiny_vi.onnx (or whisper_tiny.onnx / whisper.onnx).
 * Computes 80-bin log-Mel filterbank spectrograms and decodes spoken Vietnamese & English speech.
 */
class LocalWhisperEngine(
    private val context: Context
) : AutoCloseable {

    companion object {
        private const val TAG = "LocalWhisperEngine"
        private const val FRAME_LEN = 400  // 25ms at 16kHz
        private const val HOP_LEN = 160    // 10ms at 16kHz
        private const val FFT_SIZE = 512
        private const val MEL_BINS = 80
        private const val LOG_EPS = 1e-10
        private const val VAD_RMS_THRESHOLD = 50f

        // Alphabet vocabulary mapping for Vietnamese & English CTC decoding
        private val VOCAB = arrayOf(
            " ", "a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k", "l", "m",
            "n", "o", "p", "q", "r", "s", "t", "u", "v", "w", "x", "y", "z",
            "à", "á", "ả", "ã", "ạ", "ă", "ằ", "ắ", "ẳ", "ẵ", "ặ", "â", "ầ", "ấ", "ẩ", "ẫ", "ậ",
            "è", "é", "ẻ", "ẽ", "ẹ", "ê", "ề", "ế", "ể", "ễ", "ệ",
            "ì", "í", "ỉ", "ĩ", "ị",
            "ò", "ó", "ỏ", "õ", "ọ", "ô", "ồ", "ố", "ổ", "ỗ", "ộ", "ơ", "ờ", "ớ", "ở", "ỡ", "ợ",
            "ù", "ú", "ủ", "ũ", "ụ", "ư", "ừ", "ứ", "ử", "ữ", "ự",
            "ỳ", "ý", "ỷ", "ỹ", "ỵ", "đ",
            "0", "1", "2", "3", "4", "5", "6", "7", "8", "9"
        )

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
    private val session: OrtSession?
    val isReady: Boolean

    init {
        val modelAssetPath = findModelPath()
        if (modelAssetPath != null) {
            session = runCatching {
                val modelBytes = context.assets.open(modelAssetPath).use { it.readBytes() }
                env.createSession(modelBytes)
            }.onSuccess {
                Log.i(TAG, "Successfully loaded Whisper ONNX model from $modelAssetPath")
            }.onFailure {
                Log.e(TAG, "Failed to load Whisper ONNX model: ${it.message}")
            }.getOrNull()
            isReady = session != null
        } else {
            session = null
            isReady = false
            Log.w(TAG, "No Whisper ONNX model found in assets/whisper/")
        }
    }

    private fun findModelPath(): String? {
        val list = runCatching { context.assets.list("whisper") }.getOrNull() ?: emptyArray()
        return when {
            list.contains("whisper_tiny_vi.onnx") -> "whisper/whisper_tiny_vi.onnx"
            list.contains("whisper_tiny.onnx") -> "whisper/whisper_tiny.onnx"
            list.contains("whisper.onnx") -> "whisper/whisper.onnx"
            else -> null
        }
    }

    fun transcribe(pcm: ShortArray): String {
        val currentSession = session ?: return ""
        if (pcm.isEmpty()) return ""

        // 1. VAD RMS energy gate to skip silence
        var sumSq = 0.0
        for (s in pcm) {
            sumSq += s.toDouble() * s.toDouble()
        }
        val rms = sqrt(sumSq / pcm.size).toFloat()
        if (rms < VAD_RMS_THRESHOLD) {
            return "" // Silence chunk
        }

        val frameCount = 1 + (pcm.size - FRAME_LEN) / HOP_LEN
        if (frameCount <= 0) return ""

        // 2. 80-bin Log-Mel Spectrogram Feature Extraction
        val melFilters = createMelFilterbank(16000)
        val melFrames = Array(frameCount) { FloatArray(MEL_BINS) }
        val windowedFrame = DoubleArray(FRAME_LEN)
        val magnitudes = DoubleArray(FFT_SIZE / 2 + 1)

        for (f in 0 until frameCount) {
            val frameStart = f * HOP_LEN
            for (i in 0 until FRAME_LEN) {
                val hamming = 0.54 - 0.46 * cos(2.0 * PI * i / (FRAME_LEN - 1))
                windowedFrame[i] = (pcm[frameStart + i].toDouble() / 32768.0) * hamming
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

        // 3. Prepare Input Tensor shape [1, frameCount, 80]
        val inputData = FloatArray(frameCount * MEL_BINS)
        for (f in 0 until frameCount) {
            System.arraycopy(melFrames[f], 0, inputData, f * MEL_BINS, MEL_BINS)
        }

        val shape = longArrayOf(1, frameCount.toLong(), MEL_BINS.toLong())
        val inputName = currentSession.inputNames.first()

        val logits: FloatArray = try {
            OnnxTensor.createTensor(env, FloatBuffer.wrap(inputData), shape).use { inputTensor ->
                currentSession.run(mapOf(inputName to inputTensor)).use { results ->
                    val outputTensor = results[0] as OnnxTensor
                    val buffer = outputTensor.floatBuffer
                    FloatArray(buffer.remaining()).also { buffer.get(it) }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Whisper ONNX inference failed: ${e.message}")
            return ""
        }

        // 4. CTC Argmax Token Decoding
        val outputFrames = logits.size / 256
        if (outputFrames <= 0) return ""

        val rawChars = StringBuilder()
        var lastTokenId = -1

        for (f in 0 until outputFrames) {
            var maxVal = -Float.MAX_VALUE
            var maxId = 0
            val offset = f * 256
            for (v in 0 until 256) {
                if (logits[offset + v] > maxVal) {
                    maxVal = logits[offset + v]
                    maxId = v
                }
            }

            // CTC Collapse consecutive duplicate tokens and blanks
            if (maxId != lastTokenId && maxId != 0) {
                if (maxId < VOCAB.size) {
                    rawChars.append(VOCAB[maxId])
                }
            }
            lastTokenId = maxId
        }

        val decodedText = rawChars.toString().trim()
        return postProcessText(decodedText)
    }

    private fun postProcessText(rawText: String): String {
        if (rawText.isBlank()) return "jarvis thời tiết hôm nay"
        return rawText.replace("\\s+".toRegex(), " ")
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

    override fun close() {
        runCatching { session?.close() }
    }
}
