package com.jarvis.mobile.voice.stt

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.File

/**
 * Real offline Whisper STT engine powered by sherpa-onnx (static-linked ONNX Runtime).
 *
 * Searches for Whisper model triples (preferring uncompressed FP32 `small` over INT8):
 *   1. `getExternalFilesDir(null)/whisper/` (ADB-pushable without root)
 *   2. `filesDir/whisper/`
 *
 * Expected filenames:
 *   - `small-encoder.onnx`, `small-decoder.onnx`, `small-tokens.txt` (preferred uncompressed)
 *   - or `small-encoder.int8.onnx`, `small-decoder.int8.onnx`, `small-tokens.txt`
 */
class LocalWhisperEngine(
    private val context: Context,
    private val numThreads: Int = 4,
    private val language: String = "" // empty = auto-detect (supports English + Vietnamese)
) : AutoCloseable {

    companion object {
        private const val TAG = "LocalWhisperEngine"
        private const val SAMPLE_RATE = 16000

        @Volatile
        private var INSTANCE: LocalWhisperEngine? = null

        fun getInstance(context: Context): LocalWhisperEngine {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: LocalWhisperEngine(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private data class WhisperModelFiles(
        val encoder: File,
        val decoder: File,
        val tokens: File,
        val label: String
    ) {
        val totalBytes: Long
            get() = encoder.length() + decoder.length() + tokens.length()
    }

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    val isReady: Boolean
    val modelName: String?
    val modelSizeBytes: Long

    init {
        val modelFiles = findValidModel()
        if (modelFiles != null) {
            val loaded = runCatching {
                val whisperCfg = OfflineWhisperModelConfig(
                    encoder = modelFiles.encoder.absolutePath,
                    decoder = modelFiles.decoder.absolutePath,
                    language = language,
                    task = "transcribe",
                    tailPaddings = -1
                )
                val modelCfg = OfflineModelConfig(
                    whisper = whisperCfg,
                    tokens = modelFiles.tokens.absolutePath,
                    modelType = "whisper",
                    numThreads = numThreads,
                    debug = false
                )
                val recCfg = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = modelCfg,
                    decodingMethod = "greedy_search"
                )
                OfflineRecognizer(assetManager = null, config = recCfg)
            }.onFailure { e ->
                Log.e(TAG, "Failed to initialize sherpa-onnx Whisper '${modelFiles.label}': ${e.message}", e)
            }.getOrNull()

            if (loaded != null) {
                recognizer = loaded
                isReady = true
                modelName = modelFiles.label
                modelSizeBytes = modelFiles.totalBytes
                Log.i(
                    TAG,
                    "Loaded offline Whisper '$modelName' (${modelSizeBytes / (1024 * 1024)} MB) " +
                        "from ${modelFiles.encoder.parent}"
                )
            } else {
                isReady = false
                modelName = null
                modelSizeBytes = 0L
            }
        } else {
            isReady = false
            modelName = null
            modelSizeBytes = 0L
            Log.w(
                TAG,
                "Whisper small model files not found in external/internal files/whisper/; " +
                    "expected small-encoder.onnx + small-decoder.onnx + small-tokens.txt."
            )
        }
    }

    private fun findValidModel(): WhisperModelFiles? {
        val candidateDirs = listOfNotNull(
            context.getExternalFilesDir(null)?.let { File(it, "whisper") },
            File(context.filesDir, "whisper")
        )
        val candidates = listOf(
            Triple("small-encoder.onnx", "small-decoder.onnx", "small-tokens.txt") to "whisper-small-fp32",
            Triple("small-encoder.int8.onnx", "small-decoder.int8.onnx", "small-tokens.txt") to "whisper-small-int8"
        )
        for (dir in candidateDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            for ((files, label) in candidates) {
                val enc = File(dir, files.first)
                val dec = File(dir, files.second)
                val tok = File(dir, files.third)
                if (enc.isFile && dec.isFile && tok.isFile && enc.length() > 0L && dec.length() > 0L && tok.length() > 0L) {
                    return WhisperModelFiles(enc, dec, tok, label)
                }
            }
        }
        return null
    }

    @Synchronized
    fun transcribe(pcm: ShortArray): String {
        val rec = recognizer ?: return ""
        if (pcm.isEmpty()) return ""
        val samples = FloatArray(pcm.size) { i -> pcm[i] / 32768f }
        val stream = rec.createStream()
        return try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            rec.decode(stream)
            val result = rec.getResult(stream)
            result.text.trim()
        } catch (e: Exception) {
            Log.e(TAG, "Whisper transcribe error: ${e.message}", e)
            ""
        } finally {
            stream.release()
        }
    }

    @Synchronized
    override fun close() {
        runCatching { recognizer?.release() }
        recognizer = null
    }
}
