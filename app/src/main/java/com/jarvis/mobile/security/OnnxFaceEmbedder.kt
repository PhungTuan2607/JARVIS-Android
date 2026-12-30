package com.jarvis.mobile.security

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * ONNX Runtime face embedding extractor (supports standard MobileFaceNet / ArcFace / InsightFace
 * ONNX models placed at `app/src/main/assets/models/face_embedding.onnx` or in app filesDir).
 *
 * Automatically adapts to NCHW ([1, 3, H, W]) or NHWC ([1, H, W, 3]) input layouts and
 * L2-normalizes the output embedding vector.
 */
class OnnxFaceEmbedder(context: Context) {

    companion object {
        private const val TAG = "OnnxFaceEmbedder"
        const val ASSET_MODEL_PATH = "models/face_embedding.onnx"
        const val LOCAL_MODEL_FILENAME = "face_embedding.onnx"
        const val DEFAULT_INPUT_SIZE = 112
        const val BACKEND_NAME = "ONNX_FACE"
    }

    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var inputNames: List<String> = emptyList()
    private var isNchw: Boolean = true
    private var inputWidth: Int = DEFAULT_INPUT_SIZE
    private var inputHeight: Int = DEFAULT_INPUT_SIZE

    val isAvailable: Boolean
        get() = session != null && inputNames.isNotEmpty()

    init {
        loadModel(context.applicationContext)
    }

    private fun loadModel(context: Context) {
        try {
            val modelBytes = readModelBytes(context) ?: run {
                Log.w(TAG, "Face embedding ONNX model not found at assets/$ASSET_MODEL_PATH or filesDir/$LOCAL_MODEL_FILENAME")
                return
            }
            val ortEnv = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
            }
            val ortSession = ortEnv.createSession(modelBytes, opts)
            val firstInput = ortSession.inputInfo.entries.firstOrNull()
            if (firstInput == null) {
                ortSession.close()
                Log.w(TAG, "ONNX face model has no inputs")
                return
            }

            val tensorInfo = firstInput.value.info as? ai.onnxruntime.TensorInfo
            val shape = tensorInfo?.shape
            if (shape != null && shape.size == 4) {
                // Detect layout: [1, 3, H, W] vs [1, H, W, 3]
                if (shape[1] == 3L) {
                    isNchw = true
                    inputHeight = if (shape[2] > 0) shape[2].toInt() else DEFAULT_INPUT_SIZE
                    inputWidth = if (shape[3] > 0) shape[3].toInt() else DEFAULT_INPUT_SIZE
                } else if (shape[3] == 3L) {
                    isNchw = false
                    inputHeight = if (shape[1] > 0) shape[1].toInt() else DEFAULT_INPUT_SIZE
                    inputWidth = if (shape[2] > 0) shape[2].toInt() else DEFAULT_INPUT_SIZE
                }
            }

            env = ortEnv
            session = ortSession
            inputNames = ortSession.inputInfo.keys.toList()
            Log.i(
                TAG,
                "Loaded face embedding ONNX model: inputs=$inputNames layout=${if (isNchw) "NCHW" else "NHWC"} size=${inputWidth}x${inputHeight}"
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load face embedding ONNX model: ${e.message}", e)
            close()
        }
    }

    private fun readModelBytes(context: Context): ByteArray? {
        // 1. Prefer app-downloaded/updated model in filesDir/models/face_embedding.onnx
        val localFile = File(context.filesDir, "models/$LOCAL_MODEL_FILENAME")
        if (localFile.exists() && localFile.length() > 0L) {
            return localFile.readBytes()
        }
        // 2. Fallback to root filesDir/face_embedding.onnx
        val rootLocalFile = File(context.filesDir, LOCAL_MODEL_FILENAME)
        if (rootLocalFile.exists() && rootLocalFile.length() > 0L) {
            return rootLocalFile.readBytes()
        }
        // 3. Fallback to bundled asset
        return try {
            context.assets.open(ASSET_MODEL_PATH).use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Crops the face region from [bitmap] (adding a small margin), resizes to model input size,
     * runs ONNX inference, and returns an L2-normalized embedding vector.
     */
    fun extractEmbedding(bitmap: Bitmap, boundingBox: Rect): FloatArray? {
        val ortEnv = env ?: return null
        val ortSession = session ?: return null
        val names = inputNames
        if (names.isEmpty()) return null

        var cropped: Bitmap? = null
        var resized: Bitmap? = null
        return try {
            val cropRect = expandRect(boundingBox, bitmap.width, bitmap.height, marginRatio = 0.12f)
            if (cropRect.width() < 20 || cropRect.height() < 20) return null

            cropped = Bitmap.createBitmap(bitmap, cropRect.left, cropRect.top, cropRect.width(), cropRect.height())
            resized = Bitmap.createScaledBitmap(cropped, inputWidth, inputHeight, true)

            val floatBuffer = bitmapToNormalizedBuffer(resized, isNchw)
            val shape = if (isNchw) {
                longArrayOf(1L, 3L, inputHeight.toLong(), inputWidth.toLong())
            } else {
                longArrayOf(1L, inputHeight.toLong(), inputWidth.toLong(), 3L)
            }

            OnnxTensor.createTensor(ortEnv, floatBuffer, shape).use { inputTensor ->
                // Supports both single-input (e.g., InsightFace) and dual-input Siamese models
                // (e.g., Qualcomm AI Hub MobileFaceNet with img1 & img2).
                val feed = names.associateWith { inputTensor }
                ortSession.run(feed).use { results ->
                    val rawOutput = results[0].value
                    val vector = flattenToFloatArray(rawOutput) ?: return null
                    if (vector.isEmpty()) return null
                    l2Normalize(vector)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Face embedding inference failed: ${e.message}", e)
            null
        } finally {
            if (resized != null && resized !== cropped) resized.recycle()
            cropped?.recycle()
        }
    }

    private fun expandRect(rect: Rect, maxW: Int, maxH: Int, marginRatio: Float): Rect {
        val padX = (rect.width() * marginRatio).toInt()
        val padY = (rect.height() * marginRatio).toInt()
        return Rect(
            max(0, rect.left - padX),
            max(0, rect.top - padY),
            min(maxW, rect.right + padX),
            min(maxH, rect.bottom + padY)
        )
    }

    private fun bitmapToNormalizedBuffer(bitmap: Bitmap, nchw: Boolean): FloatBuffer {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val buffer = FloatBuffer.allocate(3 * w * h)
        if (nchw) {
            val channelSize = w * h
            val data = FloatArray(3 * channelSize)
            for (i in 0 until channelSize) {
                val p = pixels[i]
                val r = ((p shr 16) and 0xFF)
                val g = ((p shr 8) and 0xFF)
                val b = (p and 0xFF)
                // Qualcomm MobileFaceNet expects RGB float32 in [0.0, 1.0] (applies ImageNet mean/std internally).
                data[i] = r / 255.0f
                data[channelSize + i] = g / 255.0f
                data[2 * channelSize + i] = b / 255.0f
            }
            buffer.put(data)
        } else {
            for (p in pixels) {
                val r = ((p shr 16) and 0xFF)
                val g = ((p shr 8) and 0xFF)
                val b = (p and 0xFF)
                buffer.put(r / 255.0f)
                buffer.put(g / 255.0f)
                buffer.put(b / 255.0f)
            }
        }
        buffer.rewind()
        return buffer
    }

    private fun flattenToFloatArray(value: Any?): FloatArray? {
        return when (value) {
            is FloatArray -> value.copyOf()
            is Array<*> -> flattenToFloatArray(value.firstOrNull())
            else -> null
        }
    }

    private fun l2Normalize(v: FloatArray): FloatArray {
        var sumSq = 0f
        for (x in v) sumSq += x * x
        val norm = sqrt(sumSq)
        if (norm < 1e-6f) return v
        return FloatArray(v.size) { v[it] / norm }
    }

    fun close() {
        runCatching { session?.close() }
        session = null
        inputNames = emptyList()
    }
}
