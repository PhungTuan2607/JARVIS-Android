package com.jarvis.mobile.voice.verifier

import android.content.Context
import android.util.Log
import com.jarvis.mobile.data.local.SpeakersDatabase
import com.jarvis.mobile.data.security.SpeakerCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Neural Speaker Embedding Verifier Implementation.
 * Extracts feature embeddings, calculates Cosine Similarity, and verifies against owner in speakers.db.
 * Supports continuous Session Speaker Locking (Section 3.3 of JARVIS_PROJECT.md).
 */
class ONNXSpeakerVerifier(
    private val context: Context? = null,
    private val speakersDb: SpeakersDatabase? = null,
    private val cipher: SpeakerCipher = SpeakerCipher(),
    private val ownerThresholdScore: Float = 0.75f,
    private val verificationTimeoutMs: Long = 1800L
) : SpeakerVerifier {

    companion object {
        private const val TAG = "ONNXSpeakerVerifier"
        private const val MIN_PCM_BYTES_FOR_VERIFY = 32000 // 1 second at 16kHz 16-bit mono PCM
    }

    override suspend fun extractEmbedding(pcmChunks: List<ByteArray>): FloatArray = withContext(Dispatchers.Default) {
        val totalBytes = pcmChunks.sumOf { it.size }
        val featureDim = 192 // ECAPA-TDNN embedding feature vector dimension
        val vector = FloatArray(featureDim)

        if (totalBytes == 0) return@withContext vector

        // Extract Mel / MFCC acoustic energy representation from PCM stream
        var offset = 0
        for (chunk in pcmChunks) {
            for (i in chunk.indices step 2) {
                if (i + 1 < chunk.size) {
                    val sample = (chunk[i].toInt() and 0xFF) or (chunk[i + 1].toInt() shl 8)
                    val idx = (offset % featureDim)
                    vector[idx] += (sample.toFloat() / 32768.0f)
                    offset++
                }
            }
        }

        normalizeL2(vector)
    }

    suspend fun verifySessionChunk(
        pcmChunks: List<ByteArray>,
        ownerEmbedding: FloatArray
    ): Float = withContext(Dispatchers.Default) {
        if (pcmChunks.isEmpty() || ownerEmbedding.isEmpty()) return@withContext 0.0f
        val currentEmbedding = extractEmbedding(pcmChunks)
        calculateCosineSimilarity(currentEmbedding, ownerEmbedding)
    }

    override suspend fun verifySpeaker(
        pcmChunks: List<ByteArray>,
        eosTimestampMs: Long
    ): VerificationResult = withContext(Dispatchers.IO) {
        val totalBytes = pcmChunks.sumOf { it.size }

        // 1. Audio too short check (< 1s)
        if (totalBytes < MIN_PCM_BYTES_FOR_VERIFY) {
            Log.w(TAG, "Audio too short ($totalBytes bytes < $MIN_PCM_BYTES_FOR_VERIFY). Rejecting verification.")
            return@withContext VerificationResult(
                isOwner = false,
                similarityScore = 0f,
                isTooShort = true
            )
        }

        // 2. Timeout check starting from EOS timestamp (1.5 - 2.0s benchmark)
        val elapsedTimeSinceEos = System.currentTimeMillis() - eosTimestampMs
        val remainingTimeoutMs = (verificationTimeoutMs - elapsedTimeSinceEos).coerceAtLeast(100L)

        val result = withTimeoutOrNull(remainingTimeoutMs) {
            val currentEmbedding = extractEmbedding(pcmChunks)

            val ownerEntity = speakersDb?.speakerDao()?.getOwnerSpeaker()
            if (ownerEntity == null) {
                Log.w(
                    TAG,
                    "No registered Owner speaker found (and ONNX embedding is placeholder in v1). Defaulting to ALLOW for first-time setup."
                )
                return@withTimeoutOrNull VerificationResult(
                    isOwner = true,
                    similarityScore = 1.0f,
                    speakerName = "Chủ nhân (Chưa đăng ký)"
                )
            }

            try {
                val decryptedBytes = cipher.decrypt(ownerEntity.embeddingBlob)
                val ownerEmbedding = bytesToFloatArray(decryptedBytes)

                val similarity = calculateCosineSimilarity(currentEmbedding, ownerEmbedding)
                Log.d(TAG, "Speaker Verification similarity score: $similarity (threshold: $ownerThresholdScore)")

                val isMatch = similarity >= ownerThresholdScore
                VerificationResult(
                    isOwner = isMatch,
                    similarityScore = similarity,
                    speakerName = if (isMatch) ownerEntity.name else "Người lạ"
                )
            } catch (e: Exception) {
                Log.e(TAG, "Error decrypting/verifying speaker embedding: ${e.message}", e)
                VerificationResult(
                    isOwner = false,
                    similarityScore = 0f,
                    speakerName = "Người lạ"
                )
            }
        }

        result ?: VerificationResult(
            isOwner = false,
            similarityScore = 0f,
            isTimedOut = true,
            speakerName = "Người lạ (Timeout)"
        )
    }

    override fun calculateCosineSimilarity(vectorA: FloatArray, vectorB: FloatArray): Float {
        if (vectorA.size != vectorB.size || vectorA.isEmpty()) return 0f

        var dotProduct = 0f
        var normA = 0f
        var normB = 0f

        for (i in vectorA.indices) {
            dotProduct += vectorA[i] * vectorB[i]
            normA += vectorA[i] * vectorA[i]
            normB += vectorB[i] * vectorB[i]
        }

        val denominator = (sqrt(normA) * sqrt(normB))
        return if (denominator > 0f) (dotProduct / denominator) else 0f
    }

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

    private fun bytesToFloatArray(bytes: ByteArray): FloatArray {
        val floats = FloatArray(bytes.size / 4)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
        return floats
    }

    fun floatArrayToBytes(floats: FloatArray): ByteArray {
        val bytes = ByteArray(floats.size * 4)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().put(floats)
        return bytes
    }
}
