package com.jarvis.mobile.voice.verifier

enum class VerificationDecision {
    OWNER,
    PUBLIC_ONLY
}

data class VerificationResult(
    val ownerId: Int? = null,
    val name: String? = null,
    val score: Float = 0f,
    val matchedTemplateId: Int? = null,
    val appliedThreshold: Float = 0.85f,
    val noiseFloorRms: Double = 0.0,
    val decision: VerificationDecision = VerificationDecision.PUBLIC_ONLY,
    val isTimedOut: Boolean = false,
    val isTooShort: Boolean = false
) {
    val isOwner: Boolean get() = decision == VerificationDecision.OWNER
    val similarityScore: Float get() = score
    val speakerName: String get() = name ?: "Người lạ"
}

/**
 * Interface abstraction for Neural Speaker Embedding Extraction & Verification.
 */
interface SpeakerVerifier {

    /**
     * Extracts L2-normalized speaker embedding vector from PCM audio stream chunks.
     */
    suspend fun extractEmbedding(pcmChunks: List<ByteArray>): FloatArray

    /**
     * Verifies PCM audio against stored Owner speaker embeddings in speakers.db.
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
