package com.jarvis.mobile.brain

import android.content.Context
import android.util.Log
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.domain.brain.ToolDef
import com.llamatik.core.platform.LlamaBridge
import java.io.File

data class ModelBenchmarkReport(
    val modelId: String,
    val modelFileExists: Boolean,
    val loadTimeMs: Long = 0L,
    val peakRamMb: Long = 0L,
    val approxTokensPerSec: Double = 0.0,
    val succeededCommands: Int = 0,
    val totalCommands: Int = 0,
    val verbatimLoadError: String? = null
)

/**
 * Debug-only benchmark helper for testing whether a GGUF model (e.g. Qwen3-4B)
 * loads under the bundled `com.llamatik:core:2.5.2` engine and measuring load time,
 * token/s, peak JVM RAM, and verbatim architecture/OOM errors.
 */
object LocalModelBenchmarkRunner {

    private const val TAG = "ModelBenchmark"

    fun run(context: Context, config: LocalModelConfig, samplePrompts: List<String> = emptyList()): ModelBenchmarkReport {
        if (!BuildConfig.DEBUG) {
            return ModelBenchmarkReport(
                modelId = config.id,
                modelFileExists = false,
                verbatimLoadError = "Benchmark chỉ khả dụng trên bản debug."
            )
        }
        val appCtx = context.applicationContext
        val modelFile = File(appCtx.filesDir, config.relativeAssetPath)
        if (!modelFile.exists() || modelFile.length() == 0L) {
            return ModelBenchmarkReport(
                modelId = config.id,
                modelFileExists = false,
                verbatimLoadError = "Không tìm thấy file model tại ${modelFile.absolutePath}"
            )
        }

        val rt = Runtime.getRuntime()
        val beforeRam = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        var peakRam = beforeRam
        val loadStart = System.currentTimeMillis()
        val initResult = try {
            LlamaBridge.updateGenerateParams(
                temperature = 0.2f,
                maxTokens = 256,
                topP = 0.9f,
                topK = 40,
                repeatPenalty = 1.1f,
                contextLength = config.contextLength,
                numThreads = 6,
                useMmap = true,
                flashAttention = true,
                batchSize = 512,
                gpuLayers = 99
            )
            LlamaBridge.initGenerateModel(modelFile.absolutePath)
        } catch (t: Throwable) {
            Log.e(TAG, "Model load failed verbatim for ${config.id}: ${t.stackTraceToString()}")
            return ModelBenchmarkReport(
                modelId = config.id,
                modelFileExists = true,
                loadTimeMs = System.currentTimeMillis() - loadStart,
                peakRamMb = peakRam,
                verbatimLoadError = "${t.javaClass.name}: ${t.message}"
            )
        }

        val loadTimeMs = System.currentTimeMillis() - loadStart
        peakRam = maxOf(peakRam, (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L))
        if (!initResult) {
            return ModelBenchmarkReport(
                modelId = config.id,
                modelFileExists = true,
                loadTimeMs = loadTimeMs,
                peakRamMb = peakRam,
                verbatimLoadError = "LlamaBridge.initGenerateModel trả về false (kiểm tra logcat native để xem lỗi kiến trúc/tensor)."
            )
        }

        var totalChars = 0
        var totalGenMs = 0L
        var succeeded = 0
        val prompts = samplePrompts.ifEmpty { listOf("Mấy giờ rồi?", "Tóm tắt ngắn vai trò của JARVIS.") }
        try {
            for (p in prompts) {
                val prompt = if (config.isQwen3) "/no_think\n$p" else p
                val t0 = System.currentTimeMillis()
                val out = runCatching { LlamaBridge.generate(prompt) }.getOrNull()
                totalGenMs += (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                peakRam = maxOf(peakRam, (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L))
                if (!out.isNullOrBlank()) {
                    succeeded++
                    totalChars += out.length
                }
            }
        } finally {
            runCatching { LlamaBridge.shutdown() }
        }

        val approxTokens = (totalChars / 4.0)
        val tokPerSec = if (totalGenMs > 0L) approxTokens / (totalGenMs / 1000.0) else 0.0
        return ModelBenchmarkReport(
            modelId = config.id,
            modelFileExists = true,
            loadTimeMs = loadTimeMs,
            peakRamMb = peakRam,
            approxTokensPerSec = tokPerSec,
            succeededCommands = succeeded,
            totalCommands = prompts.size
        )
    }
}
