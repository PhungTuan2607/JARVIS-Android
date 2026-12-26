package com.jarvis.mobile.security

import android.content.Context
import android.util.Base64
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceLandmark
import com.jarvis.mobile.data.security.SpeakerCipher
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Lightweight encrypted on-device facial geometry embedding store.
 * Uses ML Kit Face landmarks (normalized scale/translation-invariant ratios)
 * encrypted via SpeakerCipher (AES-GCM) so face enrollment & verification
 * work offline with zero extra model downloads.
 */
object FaceEmbeddingStore {
    private const val PREFS_NAME = "jarvis_face_auth"
    private const val KEY_EMBEDDING = "owner_face_template_v1"
    const val MATCH_THRESHOLD = 0.96f

    fun isEnrolled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return !prefs.getString(KEY_EMBEDDING, null).isNullOrBlank()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_EMBEDDING)
            .apply()
    }

    fun saveTemplate(context: Context, embedding: FloatArray, cipher: SpeakerCipher = SpeakerCipher()): Boolean {
        if (embedding.isEmpty()) return false
        return try {
            val buf = ByteBuffer.allocate(embedding.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            embedding.forEach { buf.putFloat(it) }
            val encrypted = cipher.encrypt(buf.array())
            val b64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_EMBEDDING, b64)
                .apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun loadTemplate(context: Context, cipher: SpeakerCipher = SpeakerCipher()): FloatArray? {
        return try {
            val b64 = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_EMBEDDING, null) ?: return null
            val encrypted = Base64.decode(b64, Base64.NO_WRAP)
            val raw = cipher.decrypt(encrypted)
            val floats = FloatArray(raw.size / 4)
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
            floats
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Extracts a 12-dim L2-normalized geometric descriptor from ML Kit landmarks.
     * Requires both eyes, nose base, and mouth corners.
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
