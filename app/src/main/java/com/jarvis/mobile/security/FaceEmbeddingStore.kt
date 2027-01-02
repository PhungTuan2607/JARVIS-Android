package com.jarvis.mobile.security

import android.content.Context
import android.util.Base64
import android.util.Log
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceLandmark
import com.jarvis.mobile.data.security.SpeakerCipher
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

data class FaceTemplate(
    val ownerId: Int,
    val label: String,
    val embedding: FloatArray,
    val backend: String,
    val dimension: Int,
    val createdAt: Long = 0L
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as FaceTemplate
        return ownerId == other.ownerId &&
            label == other.label &&
            embedding.contentEquals(other.embedding) &&
            backend == other.backend &&
            dimension == other.dimension &&
            createdAt == other.createdAt
    }

    override fun hashCode(): Int {
        var result = ownerId
        result = 31 * result + label.hashCode()
        result = 31 * result + embedding.contentHashCode()
        result = 31 * result + backend.hashCode()
        result = 31 * result + dimension
        result = 31 * result + createdAt.hashCode()
        return result
    }
}

data class FaceMatchResult(
    val ownerId: Int,
    val label: String,
    val score: Float,
    val backend: String,
    val threshold: Float
)

/**
 * Encrypted on-device face template store supporting up to 2 distinct Face IDs (ownerId = 1 or 2).
 * Supports both ONNX neural face embeddings ([BACKEND_ONNX]) and the legacy 12-dim ML Kit
 * landmark fallback ([BACKEND_LANDMARK_12]), preventing cross-backend vector comparisons.
 */
object FaceEmbeddingStore {
    private const val TAG = "FaceEmbeddingStore"
    private const val PREFS_NAME = "jarvis_face_auth"
    private const val LEGACY_KEY_EMBEDDING = "owner_face_template_v1"
    const val FACE_KEY_ALIAS = "jarvis_face_key"
    private const val LEGACY_SPEAKER_KEY_ALIAS = "jarvis_speaker_key"

    const val BACKEND_ONNX = OnnxFaceEmbedder.BACKEND_NAME
    const val BACKEND_LANDMARK_12 = "LANDMARK_12"

    const val ONNX_MATCH_THRESHOLD = 0.50f
    const val LANDMARK_MATCH_THRESHOLD = 0.96f
    const val MATCH_THRESHOLD = ONNX_MATCH_THRESHOLD

    val SUPPORTED_OWNER_IDS = listOf(1, 2)

    private fun keyEmbedding(ownerId: Int) = "owner_face_template_id_$ownerId"
    private fun keyLabel(ownerId: Int) = "owner_face_label_id_$ownerId"
    private fun keyBackend(ownerId: Int) = "owner_face_backend_id_$ownerId"
    private fun keyCreatedAt(ownerId: Int) = "owner_face_created_id_$ownerId"

    fun validateOwnerId(ownerId: Int): Int {
        require(ownerId in SUPPORTED_OWNER_IDS) {
            "ownerId must be 1 or 2 (got $ownerId)"
        }
        return ownerId
    }

    fun defaultLabel(ownerId: Int): String = "Hồ sơ $ownerId"

    fun getThresholdForBackend(backend: String): Float {
        return when (backend) {
            BACKEND_ONNX -> ONNX_MATCH_THRESHOLD
            else -> LANDMARK_MATCH_THRESHOLD
        }
    }

    fun isEnrolled(context: Context): Boolean = isAnyEnrolled(context)

    fun isAnyEnrolled(context: Context): Boolean {
        return SUPPORTED_OWNER_IDS.any { isEnrolled(context, it) }
    }

    fun isEnrolled(context: Context, ownerId: Int): Boolean {
        val id = validateOwnerId(ownerId)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getString(keyEmbedding(id), null).isNullOrBlank()) {
            return true
        }
        return id == 1 && !prefs.getString(LEGACY_KEY_EMBEDDING, null).isNullOrBlank()
    }

    fun clear(context: Context) {
        clearAll(context)
    }

    fun clearAll(context: Context) {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        for (id in SUPPORTED_OWNER_IDS) {
            editor.remove(keyEmbedding(id))
                .remove(keyLabel(id))
                .remove(keyBackend(id))
                .remove(keyCreatedAt(id))
        }
        editor.remove(LEGACY_KEY_EMBEDDING).commit()
    }

    fun clear(context: Context, ownerId: Int) {
        val id = validateOwnerId(ownerId)
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .remove(keyEmbedding(id))
            .remove(keyLabel(id))
            .remove(keyBackend(id))
            .remove(keyCreatedAt(id))
        if (id == 1) {
            editor.remove(LEGACY_KEY_EMBEDDING)
        }
        editor.commit()
    }

    /**
     * Backward-compatible save into ownerId = 1.
     */
    fun saveTemplate(
        context: Context,
        embedding: FloatArray,
        cipher: SpeakerCipher = SpeakerCipher(FACE_KEY_ALIAS)
    ): Boolean {
        return saveTemplate(
            context = context,
            ownerId = 1,
            embedding = embedding,
            backend = BACKEND_LANDMARK_12,
            label = defaultLabel(1),
            cipher = cipher
        )
    }

    fun saveTemplate(
        context: Context,
        ownerId: Int,
        embedding: FloatArray,
        backend: String,
        label: String = defaultLabel(ownerId),
        cipher: SpeakerCipher = SpeakerCipher(FACE_KEY_ALIAS)
    ): Boolean {
        val id = validateOwnerId(ownerId)
        if (embedding.isEmpty()) return false
        return try {
            val normalized = l2Normalize(embedding)
            val buf = ByteBuffer.allocate(normalized.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            normalized.forEach { buf.putFloat(it) }
            val encrypted = cipher.encrypt(buf.array())
            val b64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
            val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(keyEmbedding(id), b64)
                .putString(keyLabel(id), label.ifBlank { defaultLabel(id) })
                .putString(keyBackend(id), backend)
                .putLong(keyCreatedAt(id), System.currentTimeMillis())
            if (id == 1) {
                editor.remove(LEGACY_KEY_EMBEDDING)
            }
            editor.commit()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save face template for profile $id: ${e.message}", e)
            false
        }
    }

    /**
     * Backward-compatible loader returning ownerId = 1's raw embedding.
     */
    fun loadTemplate(context: Context, cipher: SpeakerCipher = SpeakerCipher(FACE_KEY_ALIAS)): FloatArray? {
        return loadTemplate(context, ownerId = 1, cipher = cipher)?.embedding
    }

    fun loadTemplate(
        context: Context,
        ownerId: Int,
        cipher: SpeakerCipher = SpeakerCipher(FACE_KEY_ALIAS)
    ): FaceTemplate? {
        val id = validateOwnerId(ownerId)
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val versionedB64 = prefs.getString(keyEmbedding(id), null)
            val b64 = versionedB64 ?: if (id == 1) prefs.getString(LEGACY_KEY_EMBEDDING, null) else null
            if (b64.isNullOrBlank()) return null

            val encrypted = Base64.decode(b64, Base64.NO_WRAP)
            val raw = try {
                cipher.decrypt(encrypted)
            } catch (primaryErr: Exception) {
                // Backward-compatibility for templates encrypted with legacy speaker key alias
                try {
                    SpeakerCipher(LEGACY_SPEAKER_KEY_ALIAS).decrypt(encrypted)
                } catch (_: Exception) {
                    throw primaryErr
                }
            }
            val floats = FloatArray(raw.size / 4)
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
            if (floats.isEmpty()) return null

            val backend = if (versionedB64 != null) {
                prefs.getString(keyBackend(id), BACKEND_LANDMARK_12) ?: BACKEND_LANDMARK_12
            } else {
                BACKEND_LANDMARK_12
            }
            val label = prefs.getString(keyLabel(id), null)?.ifBlank { null } ?: defaultLabel(id)
            val createdAt = prefs.getLong(keyCreatedAt(id), 0L)

            FaceTemplate(
                ownerId = id,
                label = label,
                embedding = floats,
                backend = backend,
                dimension = floats.size,
                createdAt = createdAt
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load face template for profile $id: ${e.message}", e)
            null
        }
    }

    fun loadAllTemplates(
        context: Context,
        cipher: SpeakerCipher = SpeakerCipher(FACE_KEY_ALIAS)
    ): List<FaceTemplate> {
        return SUPPORTED_OWNER_IDS.mapNotNull { id ->
            loadTemplate(context, ownerId = id, cipher = cipher)
        }
    }

    /**
     * Pure matching helper (easy to unit test without Android framework).
     * Never compares vectors with different backends or dimensions.
     */
    fun findBestMatch(
        templates: List<FaceTemplate>,
        queryEmbedding: FloatArray,
        queryBackend: String,
        thresholdOverride: Float? = null
    ): FaceMatchResult? {
        if (templates.isEmpty() || queryEmbedding.isEmpty()) return null
        val threshold = thresholdOverride ?: getThresholdForBackend(queryBackend)
        var best: FaceMatchResult? = null
        for (tpl in templates) {
            if (tpl.backend != queryBackend) continue
            if (tpl.embedding.size != queryEmbedding.size) continue
            val score = cosineSimilarity(queryEmbedding, tpl.embedding)
            if (best == null || score > best.score) {
                best = FaceMatchResult(
                    ownerId = tpl.ownerId,
                    label = tpl.label,
                    score = score,
                    backend = tpl.backend,
                    threshold = threshold
                )
            }
        }
        return best
    }

    /**
     * Fallback 12-dim L2-normalized geometric descriptor from ML Kit landmarks.
     * Used only when the ONNX face embedding model is not yet bundled.
     */
    fun extractDescriptor(face: Face): FloatArray? {
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position ?: return null
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position ?: return null
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position ?: return null
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position ?: return null
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position ?: return null
        val mouthBottom = face.getLandmark(FaceLandmark.MOUTH_BOTTOM)?.position ?: return null

        val eyeMidX = (leftEye.x + rightEye.x) * 0.5f
        val eyeMidY = (leftEye.y + rightEye.y) * 0.5f
        val eyeDist = dist(leftEye.x, leftEye.y, rightEye.x, rightEye.y)
        if (eyeDist < 10f) return null

        val features = floatArrayOf(
            dist(leftEye.x, leftEye.y, nose.x, nose.y) / eyeDist,
            dist(rightEye.x, rightEye.y, nose.x, nose.y) / eyeDist,
            dist(eyeMidX, eyeMidY, nose.x, nose.y) / eyeDist,
            dist(mouthLeft.x, mouthLeft.y, mouthRight.x, mouthRight.y) / eyeDist,
            dist(nose.x, nose.y, mouthBottom.x, mouthBottom.y) / eyeDist,
            dist(nose.x, nose.y, mouthLeft.x, mouthLeft.y) / eyeDist,
            dist(nose.x, nose.y, mouthRight.x, mouthRight.y) / eyeDist,
            dist(leftEye.x, leftEye.y, mouthLeft.x, mouthLeft.y) / eyeDist,
            dist(rightEye.x, rightEye.y, mouthRight.x, mouthRight.y) / eyeDist,
            dist(eyeMidX, eyeMidY, mouthBottom.x, mouthBottom.y) / eyeDist,
            face.boundingBox.width().toFloat() / eyeDist,
            face.boundingBox.height().toFloat() / eyeDist
        )
        return l2Normalize(features)
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        val denom = sqrt(na) * sqrt(nb)
        return if (denom > 1e-6f) dot / denom else 0f
    }

    private fun dist(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x1 - x2
        val dy = y1 - y2
        return sqrt(dx * dx + dy * dy)
    }

    private fun l2Normalize(v: FloatArray): FloatArray {
        var sumSq = 0f
        for (x in v) sumSq += x * x
        val norm = sqrt(sumSq)
        if (norm < 1e-6f) return v
        return FloatArray(v.size) { v[it] / norm }
    }
}
