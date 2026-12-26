package com.jarvis.mobile.voice.verifier

enum class VerificationDecision {
    OWNER,
    PUBLIC_ONLY
}

enum class VerificationReason {
    OWNER_MATCH,
    BELOW_THRESHOLD,
    TOO_SHORT,
    WIND,
    RMS_LOW,
    VOICED_RATIO_LOW,
    SNR_LOW,
    REPLAY_SUSPECT,
    NO_TEMPLATES,
    NO_COMPATIBLE_TEMPLATE,
    EMBEDDING_EMPTY,
    TIMEOUT,
    UNKNOWN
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
    val isTooShort: Boolean = false,
    // Observability only: callers must continue to authorize on `decision`, not on these fields.
    val reason: VerificationReason = VerificationReason.UNKNOWN,
    val audioBytes: Int = 0,
    val audioDurationMs: Long = 0L,
    val maxRms: Double = 0.0,
    val voicedRatio: Double = 0.0,
    val snrDb: Double = 0.0,
    val speechFrameCount: Int = 0,
    val activeFrameCount: Int = 0,
    val templateCount: Int = 0,
    val compatibleTemplateCount: Int = 0,
    val skippedTemplateCount: Int = 0,
    val backend: String? = null,
    val embeddingDimension: Int = 0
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
