package com.jarvis.mobile.voice.verifier

data class VerificationResult(
    val isOwner: Boolean,
    val similarityScore: Float,
    val isTimedOut: Boolean = false,
    val isTooShort: Boolean = false,
    val speakerName: String = "Người lạ"
)

/**
 * Interface abstraction for Neural Speaker Embedding Extraction & Verification.
 */
interface SpeakerVerifier {

    /**
     * Extracts L2-normalized speaker embedding vector from PCM audio stream chunks.
     */
    suspend fun extractEmbedding(pcmChunks: List<ByteArray>): FloatArray

    /**
     * Verifies PCM audio against stored Owner speaker embedding in speakers.db.
     * Calculated starting from EOS timestamp with 1.5 - 2.0s verification timeout benchmark.
     */
    suspend fun verifySpeaker(
        pcmChunks: List<ByteArray>,
        eosTimestampMs: Long
    ): VerificationResult

    /**
     * Calculates Cosine Similarity between two L2-normalized embedding vectors:
     * cos(theta) = (A dot B) / (||A|| * ||B||)
     */
    fun calculateCosineSimilarity(vectorA: FloatArray, vectorB: FloatArray): Float
}
