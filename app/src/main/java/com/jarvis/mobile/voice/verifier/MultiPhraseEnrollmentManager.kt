package com.jarvis.mobile.voice.verifier

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.SpeakersDatabase
import com.jarvis.mobile.data.local.entity.OwnerPreferenceEntity
import com.jarvis.mobile.data.local.entity.OwnerTemplateEntity
import com.jarvis.mobile.data.local.entity.SpeakerEntity
import com.jarvis.mobile.data.security.SpeakerCipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * Multi-Phrase Voice Enrollment Manager.
 * Collects distinct PCM audio phrases (Q&A answers), computes the L2-normalized mean embedding vector,
 * auto-calibrates the threshold baseline, saves encrypted owner template to speakers.db (max 2 owners),
 * and persists personalization Q&A preferences to JarvisDatabase.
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
        speakerName: String = "Chủ nhân 1",
        ownerId: Int = 1,
        qaAnswers: List<String> = emptyList()
    ): Boolean = withContext(Dispatchers.IO) {
        if (phrasesPcmList.isEmpty() || ownerId !in 1..2) return@withContext false

        val phraseEmbeddings = mutableListOf<FloatArray>()
        for (phrasePcm in phrasesPcmList) {
            val emb = verifier.extractEmbedding(phrasePcm)
            if (emb.isEmpty() || emb.all { it == 0f }) {
                Log.w("EnrollmentManager", "Rejected enrollment phrase: extracted embedding is empty or all zeros")
                return@withContext false
            }
            phraseEmbeddings.add(emb)
        }

        if (phraseEmbeddings.isEmpty()) return@withContext false

        val meanEmbedding = computeMeanEmbedding(phraseEmbeddings)

        // Compute score distribution: cosine similarity of each sample against cluster center
        val sampleScores = phraseEmbeddings.map { emb ->
            verifier.calculateCosineSimilarity(emb, meanEmbedding)
        }
        val minSampleScore = sampleScores.minOrNull() ?: 1.0f
        val baselineThreshold = (minSampleScore - 0.10f).coerceIn(0.75f, 0.90f)

        Log.i(
            "EnrollmentManager",
            "Auto-calibrated threshold for ownerId=$ownerId: min sample score=$minSampleScore -> baselineThreshold=$baselineThreshold"
        )

        val embeddingBytes = verifier.floatArrayToBytes(meanEmbedding)
        val encryptedBytes = cipher.encrypt(embeddingBytes)

        try {
            speakersDb.withTransaction {
                // Save to owner_templates with thresholdOverride
                speakersDb.ownerTemplateDao().insertTemplate(
                    OwnerTemplateEntity(
                        id = ownerId,
                        name = speakerName,
                        embedding = encryptedBytes,
                        createdAt = System.currentTimeMillis(),
                        thresholdOverride = baselineThreshold
                    )
                )

                // Backward-compatibility: if ownerId == 1, update legacy speakers table
                if (ownerId == 1) {
                    speakersDb.speakerDao().deleteOwnerSpeaker()
                    speakersDb.speakerDao().insertSpeaker(
                        SpeakerEntity(
                            name = speakerName,
                            embeddingBlob = encryptedBytes,
                            isOwner = true
                        )
                    )
                }
            }
            Log.i("EnrollmentManager", "Owner template saved for id=$ownerId name=$speakerName threshold=$baselineThreshold")

            // Save Q&A personalization preferences to owner_preferences
            if (qaAnswers.isNotEmpty()) {
                try {
                    val jdb = JarvisDatabase.getInstance(context)
                    qaAnswers.forEachIndexed { idx, answer ->
                        if (answer.isNotBlank()) {
                            jdb.ownerPreferencesDao().insertPreference(
                                OwnerPreferenceEntity(
                                    ownerId = ownerId,
                                    key = "qa_${idx + 1}",
                                    value = answer.trim()
                                )
                            )
                        }
                    }
                } catch (e: Exception) {
                    Log.w("EnrollmentManager", "Could not save Q&A preferences: ${e.message}")
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e("EnrollmentManager", "Failed to save owner speaker profile for ownerId=$ownerId", e)
            return@withContext false
        }

        true
    }
}
