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
import com.jarvis.mobile.voice.audio.AudioUtils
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

    data class CalibrationPreview(
        val meanEmbedding: FloatArray,
        val wakeSimilarity: Float,
        val recommendedThreshold: Float,
        val backend: String,
        val dimension: Int
    )

    suspend fun previewCalibration(
        phrasesPcmList: List<List<ByteArray>>,
        testWakePcm: List<ByteArray>
    ): CalibrationPreview? = withContext(Dispatchers.IO) {
        val embeddings = phrasesPcmList.mapNotNull { chunks ->
            val emb = verifier.extractEmbedding(chunks)
            emb.takeIf { it.isNotEmpty() && it.any { v -> v != 0f } }
        }
        if (embeddings.isEmpty()) return@withContext null
        val mean = computeMeanEmbedding(embeddings)
        val testEmb = verifier.extractEmbedding(testWakePcm)
        if (testEmb.isEmpty() || testEmb.all { it == 0f }) return@withContext null
        val sim = verifier.calculateCosineSimilarity(testEmb, mean)
        val recommended = EnrollmentQualityEvaluator.computeRealWorldThreshold(sim, verifier.backendName)
        CalibrationPreview(
            meanEmbedding = mean,
            wakeSimilarity = sim,
            recommendedThreshold = recommended,
            backend = verifier.backendName,
            dimension = mean.size
        )
    }

    suspend fun enrollOwnerMultiPhrase(
        context: Context,
        speakersDb: SpeakersDatabase,
        phrasesPcmList: List<List<ByteArray>>,
        speakerName: String = "Chủ nhân 1",
        ownerId: Int = 1,
        qaAnswers: List<String> = emptyList(),
        thresholdOverride: Float? = null,
        noiseFloorRms: Double = 50.0
    ): Boolean = withContext(Dispatchers.IO) {
        if (phrasesPcmList.isEmpty() || ownerId !in 1..2) return@withContext false

        val phraseEmbeddings = mutableListOf<FloatArray>()
        for ((idx, phrasePcm) in phrasesPcmList.withIndex()) {
            val quality = EnrollmentQualityEvaluator.evaluatePhraseAudio(phrasePcm, noiseFloorRms)
            if (!quality.accepted) {
                Log.w(
                    "EnrollmentManager",
                    "Rejected enrollment phrase $idx: issue=${quality.issue} bytes=${quality.totalBytes} " +
                        "avgDbfs=${String.format("%.1f", quality.avgDbfs)} peakDbfs=${String.format("%.1f", quality.peakDbfs)} " +
                        "snrDb=${String.format("%.1f", quality.snrDb)} speechMs=${quality.speechDurationMs} " +
                        "voicedRatio=${String.format("%.2f", quality.voicedRatio)} clipping=${quality.isClipping}"
                )
                return@withContext false
            }

            val emb = verifier.extractEmbedding(phrasePcm)
            if (emb.isEmpty() || emb.all { it == 0f }) {
                Log.w("EnrollmentManager", "Rejected enrollment phrase $idx: extracted embedding is empty or all zeros")
                return@withContext false
            }
            phraseEmbeddings.add(emb)
        }

        if (phraseEmbeddings.size < phrasesPcmList.size) return@withContext false

        // Pairwise similarity check among phrase embeddings.
        // CAM++ cross-lingual embeddings (Vietnamese Q&A vs short English "hey jarvis")
        // naturally drop into the 0.35..0.55 range, so keep the floor realistic.
        val minPairwise = if (verifier.backendName == "CAMPP") 0.30f else 0.50f
        if (phraseEmbeddings.size > 1) {
            for (i in 0 until phraseEmbeddings.size) {
                for (j in i + 1 until phraseEmbeddings.size) {
                    val sim = verifier.calculateCosineSimilarity(phraseEmbeddings[i], phraseEmbeddings[j])
                    if (sim < minPairwise) {
                        Log.w("EnrollmentManager", "Rejected enrollment: pairwise similarity between sample $i and $j too low ($sim < $minPairwise)")
                        return@withContext false
                    }
                }
            }
        }

        val meanEmbedding = computeMeanEmbedding(phraseEmbeddings)

        // Compute score distribution: cosine similarity of each sample against cluster center
        val sampleScores = phraseEmbeddings.map { emb ->
            verifier.calculateCosineSimilarity(emb, meanEmbedding)
        }
        val minSampleScore = sampleScores.minOrNull() ?: 1.0f
        val baselineThreshold = thresholdOverride ?: if (verifier.backendName == "CAMPP") {
            (minSampleScore - 0.12f).coerceIn(0.32f, 0.72f)
        } else {
            (minSampleScore - 0.10f).coerceIn(0.60f, 0.90f)
        }

        Log.i(
            "EnrollmentManager",
            "Auto-calibrated threshold for ownerId=$ownerId: sampleScores=$sampleScores, min sample score=$minSampleScore -> baselineThreshold=$baselineThreshold, backend=${verifier.backendName}, dim=${meanEmbedding.size}"
        )

        val embeddingBytes = verifier.floatArrayToBytes(meanEmbedding)
        val encryptedBytes = cipher.encrypt(embeddingBytes)

        try {
            speakersDb.withTransaction {
                // Save to owner_templates with thresholdOverride, backend, and dimension
                speakersDb.ownerTemplateDao().insertTemplate(
                    OwnerTemplateEntity(
                        id = ownerId,
                        name = speakerName,
                        embedding = encryptedBytes,
                        createdAt = System.currentTimeMillis(),
                        thresholdOverride = baselineThreshold,
                        backend = verifier.backendName,
                        dimension = meanEmbedding.size
                    )
                )

                // Also enroll companion ECAPA-TDNN template for Stage 3 CAM++ + ECAPA ensemble.
                val secondaryBackend = verifier.secondaryBackendName
                if (secondaryBackend != null) {
                    val secondaryEmbeddings = phrasesPcmList.mapNotNull { chunks ->
                        val emb = verifier.extractSecondaryEmbedding(chunks)
                        emb.takeIf { it.isNotEmpty() && it.any { v -> v != 0f } }
                    }
                    if (secondaryEmbeddings.isNotEmpty()) {
                        val secMean = computeMeanEmbedding(secondaryEmbeddings)
                        val secScores = secondaryEmbeddings.map { verifier.calculateCosineSimilarity(it, secMean) }
                        val secMin = secScores.minOrNull() ?: 1.0f
                        val secThreshold = (secMin - 0.10f).coerceIn(0.60f, 0.90f)
                        val secEncrypted = cipher.encrypt(verifier.floatArrayToBytes(secMean))
                        speakersDb.ownerTemplateDao().insertTemplate(
                            OwnerTemplateEntity(
                                id = ownerId + ONNXSpeakerVerifier.ECAPA_TEMPLATE_ID_OFFSET,
                                name = speakerName,
                                embedding = secEncrypted,
                                createdAt = System.currentTimeMillis(),
                                thresholdOverride = secThreshold,
                                backend = secondaryBackend,
                                dimension = secMean.size
                            )
                        )
                        Log.i(
                            "EnrollmentManager",
                            "Enrolled companion $secondaryBackend template (id=${ownerId + ONNXSpeakerVerifier.ECAPA_TEMPLATE_ID_OFFSET}) " +
                                "for ownerId=$ownerId: dim=${secMean.size} threshold=$secThreshold"
                        )
                    }
                }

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
