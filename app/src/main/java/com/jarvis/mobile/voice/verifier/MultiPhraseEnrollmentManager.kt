package com.jarvis.mobile.voice.verifier

import android.content.Context
import com.jarvis.mobile.data.local.SpeakersDatabase
import com.jarvis.mobile.data.local.entity.SpeakerEntity
import com.jarvis.mobile.data.security.SpeakerCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * Multi-Phrase Voice Enrollment Manager (Section 3.4 of JARVIS_PROJECT.md).
 * Collects 5-10 distinct PCM audio phrases, computes the L2-normalized mean embedding vector,
 * and saves encrypted owner profile to speakers.db for robust speaker verification.
 */
class MultiPhraseEnrollmentManager(
    private val verifier: ONNXSpeakerVerifier,
    private val cipher: SpeakerCipher = SpeakerCipher()
) {

    /**
     * Computes L2-normalized mean vector across a list of individual phrase embeddings.
     */
    fun computeMeanEmbedding(phraseEmbeddings: List<FloatArray>): FloatArray {
        if (phraseEmbeddings.isEmpty()) return FloatArray(0)
        val dim = phraseEmbeddings.first().size
        val meanVector = FloatArray(dim)

        for (emb in phraseEmbeddings) {
            for (i in 0 until minOf(dim, emb.size)) {
                meanVector[i] += emb[i]
            }
        }

        val count = phraseEmbeddings.size.toFloat()
        for (i in meanVector.indices) {
            meanVector[i] /= count
        }

        // L2-normalize average vector
        var sumSq = 0f
        for (v in meanVector) {
            sumSq += v * v
        }
        val norm = sqrt(sumSq)
        if (norm > 0f) {
            for (i in meanVector.indices) {
                meanVector[i] /= norm
            }
        }

        return meanVector
    }

    suspend fun enrollOwnerMultiPhrase(
        context: Context,
        speakersDb: SpeakersDatabase,
        phrasesPcmList: List<List<ByteArray>>,
        speakerName: String = "Chủ nhân"
    ): Boolean = withContext(Dispatchers.IO) {
        if (phrasesPcmList.isEmpty()) return@withContext false

        val phraseEmbeddings = mutableListOf<FloatArray>()
        for (phrasePcm in phrasesPcmList) {
            val emb = verifier.extractEmbedding(phrasePcm)
            if (emb.isNotEmpty()) {
                phraseEmbeddings.add(emb)
            }
        }

        if (phraseEmbeddings.isEmpty()) return@withContext false

        val meanEmbedding = computeMeanEmbedding(phraseEmbeddings)
        val embeddingBytes = verifier.floatArrayToBytes(meanEmbedding)
        val encryptedBytes = cipher.encrypt(embeddingBytes)

        speakersDb.speakerDao().deleteOwnerSpeaker()
        speakersDb.speakerDao().insertSpeaker(
            SpeakerEntity(
                name = speakerName,
                embeddingBlob = encryptedBytes,
                isOwner = true
            )
        )

        true
    }
}
