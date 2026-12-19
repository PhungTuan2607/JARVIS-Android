package com.jarvis.mobile.voice.verifier

import android.content.Context
import android.util.Log
import com.jarvis.mobile.data.local.SpeakersDatabase
import com.jarvis.mobile.data.security.SpeakerCipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.PI
import kotlin.math.sin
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
        private const val EMBEDDING_TAG = "SpeakerEmbedding"
        private const val MIN_PCM_BYTES_FOR_VERIFY = 32000 // 1 second at 16kHz 16-bit mono PCM
        private const val SAMPLE_RATE_HZ = 16000
        private const val FRAME_LENGTH = SAMPLE_RATE_HZ * 25 / 1000
        private const val HOP_LENGTH = SAMPLE_RATE_HZ * 10 / 1000
        private const val FFT_SIZE = 512
        private const val MEL_FILTER_COUNT = 26
        private const val MFCC_COUNT = 13
        private const val EMBEDDING_DIMENSION = MFCC_COUNT * 2
        private const val LOG_EPSILON = 1e-10

        private val DFT_COS = Array(FFT_SIZE / 2 + 1) { bin ->
            DoubleArray(FRAME_LENGTH) { sample ->
                cos(2.0 * PI * bin * sample / FFT_SIZE)
            }
        }
        private val DFT_SIN = Array(FFT_SIZE / 2 + 1) { bin ->
            DoubleArray(FRAME_LENGTH) { sample ->
                sin(2.0 * PI * bin * sample / FFT_SIZE)
            }
        }
    }

    override suspend fun extractEmbedding(pcmChunks: List<ByteArray>): FloatArray = withContext(Dispatchers.Default) {
        val zeroEmbedding = FloatArray(EMBEDDING_DIMENSION)
        try {
            val totalBytes = pcmChunks.sumOf { it.size }
            if (pcmChunks.isEmpty() || totalBytes < FRAME_LENGTH * 2) {
                Log.w(EMBEDDING_TAG, "Audio too short for MFCC (bytes=$totalBytes, minimum=${FRAME_LENGTH * 2})")
                return@withContext zeroEmbedding
            }

            val sampleCount = pcmChunks.sumOf { it.size / 2 }
            val samples = ShortArray(sampleCount)
            var sampleIndex = 0
            pcmChunks.forEach { chunk ->
                var byteIndex = 0
                while (byteIndex + 1 < chunk.size) {
                    val sample = (chunk[byteIndex].toInt() and 0xFF) or
                        (chunk[byteIndex + 1].toInt() shl 8)
                    samples[sampleIndex++] = sample.toShort()
                    byteIndex += 2
                }
            }

            val frameCount = if (sampleCount < FRAME_LENGTH) 0
            else 1 + (sampleCount - FRAME_LENGTH) / HOP_LENGTH
            if (frameCount == 0) {
                Log.w(EMBEDDING_TAG, "No MFCC frames after PCM concatenation (samples=$sampleCount)")
                return@withContext zeroEmbedding
            }

            val melFilters = createMelFilterbank()
            val mfccFrames = ArrayList<DoubleArray>(frameCount)
            val windowedFrame = DoubleArray(FRAME_LENGTH)
            val magnitudes = DoubleArray(FFT_SIZE / 2 + 1)
            val melEnergies = DoubleArray(MEL_FILTER_COUNT)

            for (frameIndex in 0 until frameCount) {
                val frameStart = frameIndex * HOP_LENGTH
                for (i in 0 until FRAME_LENGTH) {
                    val hamming = 0.54 - 0.46 * cos(2.0 * PI * i / (FRAME_LENGTH - 1))
                    windowedFrame[i] = (samples[frameStart + i].toDouble() / 32768.0) * hamming
                }

                for (binIndex in magnitudes.indices) {
                    val bin = binIndex.coerceIn(0, FFT_SIZE / 2)
                    var real = 0.0
                    var imaginary = 0.0
                    for (i in 0 until FRAME_LENGTH) {
                        real += windowedFrame[i] * DFT_COS[bin][i]
                        imaginary -= windowedFrame[i] * DFT_SIN[bin][i]
                    }
                    magnitudes[bin] = sqrt(real * real + imaginary * imaginary)
                }

                for (filter in 0 until MEL_FILTER_COUNT) {
                    var energy = 0.0
                    for (binIndex in magnitudes.indices) {
                        val bin = binIndex.coerceIn(0, FFT_SIZE / 2)
                        energy += magnitudes[bin] * melFilters[filter][bin]
                    }
                    melEnergies[filter] = ln(energy + LOG_EPSILON)
                }

                val mfcc = DoubleArray(MFCC_COUNT)
                for (coefficient in 0 until MFCC_COUNT) {
                    var value = 0.0
                    for (filter in 0 until MEL_FILTER_COUNT) {
                        value += melEnergies[filter] *
                            cos(PI * coefficient * (filter + 0.5) / MEL_FILTER_COUNT)
                    }
                    mfcc[coefficient] = value
                }
                mfccFrames += mfcc
            }

            val embedding = FloatArray(EMBEDDING_DIMENSION)
            for (coefficient in 0 until MFCC_COUNT) {
                var mean = 0.0
                for (frame in mfccFrames) mean += frame[coefficient]
                mean /= frameCount

                var variance = 0.0
                for (frame in mfccFrames) {
                    val difference = frame[coefficient] - mean
                    variance += difference * difference
                }
                val standardDeviation = sqrt(variance / frameCount)
                embedding[coefficient] = mean.toFloat()
                embedding[MFCC_COUNT + coefficient] = standardDeviation.toFloat()
            }

            val normBefore = l2Norm(embedding)
            normalizeL2(embedding)
            val normAfter = l2Norm(embedding)
            if (normAfter == 0.0) {
                Log.w(EMBEDDING_TAG, "Embedding norm is zero (dimension=${embedding.size}, frames=$frameCount)")
                return@withContext zeroEmbedding
            }
            Log.i(
                EMBEDDING_TAG,
                "dimension=${embedding.size} frames=$frameCount normBefore=$normBefore normAfter=$normAfter"
            )
            embedding
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.e(EMBEDDING_TAG, "MFCC embedding extraction failed; returning zero vector", e)
            zeroEmbedding
        }
    }

    private fun createMelFilterbank(): Array<DoubleArray> {
        val minMel = hzToMel(0.0)
        val maxMel = hzToMel(SAMPLE_RATE_HZ / 2.0)
        val melPoints = DoubleArray(MEL_FILTER_COUNT + 2) { index ->
            melToHz(minMel + (maxMel - minMel) * index / (MEL_FILTER_COUNT + 1))
        }
        val filters = Array(MEL_FILTER_COUNT) { DoubleArray(FFT_SIZE / 2 + 1) }

        for (filter in 0 until MEL_FILTER_COUNT) {
            val left = melPoints[filter]
            val center = melPoints[filter + 1]
            val right = melPoints[filter + 2]
            for (bin in filters[filter].indices) {
                val clampedBin = bin.coerceIn(0, FFT_SIZE / 2)
                val frequency = clampedBin * SAMPLE_RATE_HZ.toDouble() / FFT_SIZE
                val weight = when {
                    frequency < left || frequency > right -> 0.0
                    frequency <= center -> (frequency - left) / (center - left)
                    else -> (right - frequency) / (right - center)
                }
                filters[filter][clampedBin] = weight.coerceAtLeast(0.0)
            }
        }
        return filters
    }

    private fun hzToMel(hz: Double): Double = 2595.0 * ln(1.0 + hz / 700.0)

    private fun melToHz(mel: Double): Double = 700.0 * (kotlin.math.exp(mel / 2595.0) - 1.0)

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

            var ownerEntity = speakersDb?.speakerDao()?.getOwnerSpeaker()
            if (ownerEntity == null) {
                delay(200)
                ownerEntity = speakersDb?.speakerDao()?.getOwnerSpeaker()
            }

            Log.d(
                TAG,
                "verifySpeaker: owner=${ownerEntity?.name}, dbReady=${speakersDb != null}"
            )

            if (ownerEntity == null) {
                Log.w(
                    TAG,
                    "No registered Owner speaker found after retry. Rejecting owner verification until enrollment completes."
                )
                return@withTimeoutOrNull VerificationResult(
                    isOwner = false,
                    similarityScore = 0.0f,
                    speakerName = "Người lạ (Chưa đăng ký)"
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

    private fun l2Norm(vector: FloatArray): Double {
        var sumSq = 0.0
        for (value in vector) sumSq += value.toDouble() * value
        return sqrt(sumSq)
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
