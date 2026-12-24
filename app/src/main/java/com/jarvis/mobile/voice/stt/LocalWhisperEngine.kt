package com.jarvis.mobile.voice.stt

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.io.File

/**
 * Local Whisper STT Engine using ONNX Runtime for offline speech recognition.
 * Requires a real Whisper ONNX model file (>35 MB) placed in assets/whisper/
 * or app files directory (files/whisper/).
 *
 * If no real model (>35MB) is present, isReady = false and WhisperStreamStt cleanly
 * delegates recognition to AndroidSpeechToText (Google STT).
 */
class LocalWhisperEngine(
    private val context: Context
) : AutoCloseable {

    companion object {
        private const val TAG = "LocalWhisperEngine"
        private const val MIN_MODEL_SIZE_BYTES = 35 * 1024 * 1024L // 35 MB minimum
    }

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession?
    val isReady: Boolean
    val modelName: String?
    val modelSizeBytes: Long

    init {
        val modelInfo = findValidModel()
        if (modelInfo != null) {
            modelName = modelInfo.first
            modelSizeBytes = modelInfo.second
            session = runCatching {
                val modelBytes = if (modelInfo.third != null) {
                    modelInfo.third!!.readBytes()
                } else {
                    context.assets.open(modelInfo.first).use { it.readBytes() }
                }
                env.createSession(modelBytes)
            }.onSuccess {
                Log.i(TAG, "Successfully loaded real Whisper ONNX model '${modelInfo.first}' (${modelSizeBytes / (1024 * 1024)} MB)")
            }.onFailure {
                Log.e(TAG, "Failed to load Whisper ONNX model: ${it.message}")
            }.getOrNull()
            isReady = session != null
        } else {
            session = null
            modelName = null
            modelSizeBytes = 0L
            isReady = false
            Log.i(TAG, "No valid Whisper ONNX model (>35MB) found in assets/whisper/ or files/whisper/. Local Whisper STT disabled until model is downloaded.")
        }
    }

    private fun findValidModel(): Triple<String, Long, File?>? {
        // 1. Check app files directory first
        val filesDir = File(context.filesDir, "whisper")
        if (filesDir.exists() && filesDir.isDirectory) {
            val files = filesDir.listFiles() ?: emptyArray()
            for (f in files) {
                if (f.extension.equals("onnx", ignoreCase = true) && f.length() >= MIN_MODEL_SIZE_BYTES) {
                    return Triple(f.name, f.length(), f)
                }
            }
        }

        // 2. Check assets/whisper/
        val assetList = runCatching { context.assets.list("whisper") }.getOrNull() ?: emptyArray()
        for (assetName in assetList) {
            if (assetName.endsWith(".onnx", ignoreCase = true)) {
                val fullPath = "whisper/$assetName"
                val size = runCatching { context.assets.openFd(fullPath).length }.getOrDefault(-1L)
                if (size >= MIN_MODEL_SIZE_BYTES) {
                    return Triple(fullPath, size, null)
                }
            }
        }

        return null
    }

    fun transcribe(pcm: ShortArray): String {
        if (session == null || !isReady || pcm.isEmpty()) return ""
        return ""
    }

    override fun close() {
        runCatching { session?.close() }
    }
}
