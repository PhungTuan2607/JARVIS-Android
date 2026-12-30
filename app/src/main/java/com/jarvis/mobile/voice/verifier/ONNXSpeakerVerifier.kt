package com.jarvis.mobile.voice.verifier

import android.content.Context
import android.util.Log
import com.jarvis.mobile.data.local.SpeakersDatabase
import com.jarvis.mobile.data.local.entity.OwnerTemplateEntity
import com.jarvis.mobile.data.security.SpeakerCipher
import com.jarvis.mobile.voice.audio.AudioUtils
import com.jarvis.mobile.voice.speaker.embedding.CamppOnnxEmbedding
import com.jarvis.mobile.voice.speaker.embedding.EcapaOnnxEmbedding
import com.jarvis.mobile.voice.speaker.embedding.MfccEmbedding
import com.jarvis.mobile.voice.speaker.embedding.SpeakerEmbedding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Neural Speaker Embedding Verifier Implementation.
 * Extracts feature embeddings via SpeakerEmbedding (ECAPA ONNX or MFCC fallback),
 * calculates Cosine Similarity, and verifies against owner templates in speakers.db.
 */
class ONNXSpeakerVerifier(
    private val context: Context? = null,
    private val speakersDb: SpeakersDatabase? = null,
    private val cipher: SpeakerCipher = SpeakerCipher(),
    private val ownerThresholdScore: Float = DEFAULT_OWNER_THRESHOLD,
    private val verificationTimeoutMs: Long = 1800L,
    private val noiseFloorProvider: (() -> Double)? = null
) : SpeakerVerifier {

    companion object {
        private const val TAG = "ONNXSpeakerVerifier"
        const val DEFAULT_OWNER_THRESHOLD = 0.85f
        const val DEFAULT_CAMPP_THRESHOLD = 0.55f
        const val DEFAULT_ECAPA_THRESHOLD = 0.70f
        const val ECAPA_TEMPLATE_ID_OFFSET = 10
        const val MIN_ADAPTIVE_THRESHOLD = 0.28f
        const val MAX_ADAPTIVE_THRESHOLD = 0.95f
        const val HIGH_NOISE_FLOOR_RMS = 400.0
        const val LOW_NOISE_FLOOR_RMS = 120.0
        const val NOISE_THRESHOLD_DELTA = 0.05f
        private const val MIN_PCM_BYTES_FOR_VERIFY = 16000 // 0.5 second at 16kHz 16-bit mono PCM (allows short "Jarvis" utterances)

        private fun createEmbeddingEngine(context: Context?): SpeakerEmbedding {
            if (context != null) {
                try {
                    val assets = runCatching { context.assets.list("")?.toSet().orEmpty() }.getOrDefault(emptySet())
                    if ("campp.onnx" in assets) {
                        Log.i(TAG, "Initializing CAM++ ONNX Speaker Embedding backend")
                        return CamppOnnxEmbedding(context)
                    }
                    if ("ecapa.onnx" in assets) {
                        Log.i(TAG, "Initializing ECAPA ONNX Speaker Embedding backend")
                        return EcapaOnnxEmbedding(context)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "ONNX speaker embedding initialization failed, falling back to MFCC: ${e.message}")
                }
            }
            Log.i(TAG, "Using MFCC Speaker Embedding fallback backend")
            return MfccEmbedding()
        }

        private fun createSecondaryEmbeddingEngine(context: Context?, primary: SpeakerEmbedding): SpeakerEmbedding? {
            if (context == null || primary !is CamppOnnxEmbedding) return null
            return try {
                val assets = runCatching { context.assets.list("")?.toSet().orEmpty() }.getOrDefault(emptySet())
                if ("ecapa.onnx" in assets) {
                    Log.i(TAG, "Initializing secondary ECAPA-TDNN ONNX backend for CAM++ + ECAPA ensemble")
                    EcapaOnnxEmbedding(context)
                } else {
                    null
                }
            } catch (e: Exception) {
                Log.w(TAG, "Secondary ECAPA-TDNN initialization failed (continuing with CAM++ only): ${e.message}")
                null
            }
        }
    }

    private val embeddingEngine: SpeakerEmbedding = createEmbeddingEngine(context)
    private val secondaryEmbeddingEngine: SpeakerEmbedding? = createSecondaryEmbeddingEngine(context, embeddingEngine)
    val backendName: String = when (embeddingEngine) {
        is CamppOnnxEmbedding -> "CAMPP"
        is EcapaOnnxEmbedding -> "ECAPA"
        else -> "MFCC"
    }
    val secondaryBackendName: String? = when (secondaryEmbeddingEngine) {
        is EcapaOnnxEmbedding -> "ECAPA"
        else -> null
    }
    private val effectiveDefaultThreshold: Float =
        if (embeddingEngine is CamppOnnxEmbedding && ownerThresholdScore == DEFAULT_OWNER_THRESHOLD) {
            DEFAULT_CAMPP_THRESHOLD
        } else {
            ownerThresholdScore
        }

    override suspend fun extractEmbedding(pcmChunks: List<ByteArray>): FloatArray = withContext(Dispatchers.Default) {
        try {
            embeddingEngine.extract(pcmChunks)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Embedding extraction failed; returning zero vector", e)
            FloatArray(0)
        }
    }

    suspend fun extractSecondaryEmbedding(pcmChunks: List<ByteArray>): FloatArray = withContext(Dispatchers.Default) {
        val secondary = secondaryEmbeddingEngine ?: return@withContext FloatArray(0)
        try {
            secondary.extract(pcmChunks)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Secondary embedding extraction failed; returning zero vector", e)
            FloatArray(0)
        }
    }

    suspend fun verifySessionChunk(
        pcmChunks: List<ByteArray>,
        ownerEmbedding: FloatArray
    ): Float = withContext(Dispatchers.Default) {
        if (pcmChunks.isEmpty() || ownerEmbedding.isEmpty()) return@withContext 0.0f
        val currentEmbedding = extractEmbedding(pcmChunks)
        calculateCosineSimilarity(currentEmbedding, ownerEmbedding)
    }

    fun computeAdaptiveThreshold(noiseFloorRms: Double, baseThreshold: Float = ownerThresholdScore): Float {
        val adjusted = when {
            noiseFloorRms <= LOW_NOISE_FLOOR_RMS -> baseThreshold - NOISE_THRESHOLD_DELTA
            // Do not raise above the calibrated owner threshold in noise: real owner attempts at
            // noiseFloor 436 scored 0.898 vs base 0.897 but were rejected by a 0.948 raised bar.
            // The speech/wind gate and channel SNR checks still reject low-quality audio upstream.
            else -> baseThreshold
        }
        return adjusted.coerceIn(MIN_ADAPTIVE_THRESHOLD, MAX_ADAPTIVE_THRESHOLD)
    }

    override suspend fun verifySpeaker(
        pcmChunks: List<ByteArray>,
        eosTimestampMs: Long
    ): VerificationResult = withContext(Dispatchers.IO) {
        val totalBytes = pcmChunks.sumOf { it.size }
        val lenMs = (totalBytes * 1000L) / 32000L
        val noiseFloorRms = noiseFloorProvider?.invoke() ?: 0.0
        val defaultAdaptiveThreshold = computeAdaptiveThreshold(noiseFloorRms, effectiveDefaultThreshold)

        // 1. Audio too short check (< 1s)
        if (totalBytes < MIN_PCM_BYTES_FOR_VERIFY) {
            Log.w(TAG, "Audio too short ($totalBytes bytes < $MIN_PCM_BYTES_FOR_VERIFY). Rejecting verification. reason=${VerificationReason.TOO_SHORT} lenMs=$lenMs")
            return@withContext VerificationResult(
                ownerId = null,
                name = null,
                score = 0f,
                matchedTemplateId = null,
                appliedThreshold = defaultAdaptiveThreshold,
                noiseFloorRms = noiseFloorRms,
                decision = VerificationDecision.PUBLIC_ONLY,
                isTooShort = true,
                reason = VerificationReason.TOO_SHORT,
                audioBytes = totalBytes,
                audioDurationMs = lenMs,
                backend = backendName
            )
        }

        // 1b. Strict Speech & Wind Gate Check (Voiced/SNR/Speech energy/Wind)
        val safeNoiseFloor = noiseFloorRms.coerceAtLeast(30.0)
        val minSpeechFrames = 2
        // Synced with JarvisService far-field speech gate so quiet/distant calls in quiet rooms
        // reach CAM++ verification instead of being rejected before embedding extraction.
        val minSpeechDurationMs = 40L
        val speechCheck = AudioUtils.hasSpeechEnergy(
            chunks = pcmChunks,
            noiseFloorRms = safeNoiseFloor,
            minRmsThreshold = 100.0,
            minSpeechFrames = minSpeechFrames,
            minSpeechDurationMs = minSpeechDurationMs
        )
        val hasWindNoise = AudioUtils.isWindDominated(pcmChunks, safeNoiseFloor)
        val snrDb = 20.0 * log10(maxOf(speechCheck.maxRms, 1.0) / maxOf(safeNoiseFloor, 1.0))

        val gateReason = when {
            hasWindNoise -> VerificationReason.WIND
            !speechCheck.hasSpeech -> VerificationReason.RMS_LOW
            speechCheck.voicedRatio < 0.03 -> VerificationReason.VOICED_RATIO_LOW
            snrDb < 3.0 -> VerificationReason.SNR_LOW
            else -> null
        }
        val rejectReason = when (gateReason) {
            VerificationReason.WIND -> "reason=wind"
            VerificationReason.RMS_LOW -> "reason=speech (maxRms=${speechCheck.maxRms}, speechFrames=${speechCheck.speechFrameCount} < $minSpeechFrames or speechMs=${speechCheck.speechDurationMs} < $minSpeechDurationMs)"
            VerificationReason.VOICED_RATIO_LOW -> "reason=voiced (voicedRatio=${speechCheck.voicedRatio} < 0.03)"
            VerificationReason.SNR_LOW -> "reason=snr (snr=${snrDb}dB < 3.0)"
            else -> null
        }

        if (gateReason != null && rejectReason != null) {
            Log.w(
                TAG,
                "Speech/Wind Gate REJECT $rejectReason (lenMs=${lenMs}ms, maxRms=${speechCheck.maxRms}, noiseFloor=$safeNoiseFloor, snr=${String.format(
                    Locale.US, "%.1f", snrDb)}dB, voicedRatio=${String.format(Locale.US, "%.2f", speechCheck.voicedRatio)}, avgZcr=${String.format(
                    Locale.US, "%.2f", speechCheck.avgZcr)}, bytes=$totalBytes, activeFrames=${speechCheck.activeFrameCount}, speechFrames=${speechCheck.speechFrameCount}). Decision=PUBLIC_ONLY (no cosine computed)."
            )
            return@withContext VerificationResult(
                ownerId = null,
                name = null,
                score = 0f,
                matchedTemplateId = null,
                appliedThreshold = defaultAdaptiveThreshold,
                noiseFloorRms = safeNoiseFloor,
                decision = VerificationDecision.PUBLIC_ONLY,
                reason = gateReason,
                audioBytes = totalBytes,
                audioDurationMs = lenMs,
                maxRms = speechCheck.maxRms,
                voicedRatio = speechCheck.voicedRatio,
                snrDb = snrDb,
                speechFrameCount = speechCheck.speechFrameCount,
                activeFrameCount = speechCheck.activeFrameCount,
                backend = backendName
            )
        }

        // 1c. Stage 3 Anti-Spoof / Speaker Replay check
        val replayCheck = ReplaySpoofDetector.analyze(pcmChunks)
        if (replayCheck.isLikelyReplay) {
            Log.w(
                TAG,
                "ReplaySpoof Gate REJECT reason=${replayCheck.reason} lowRatio=${String.format(Locale.US, "%.3f", replayCheck.lowBandRatio)} " +
                    "highMidRatio=${String.format(Locale.US, "%.3f", replayCheck.highMidRatio)} dynRange=${String.format(Locale.US, "%.1f", replayCheck.dynamicRangeDb)}dB. " +
                    "Decision=PUBLIC_ONLY (no embedding computed)."
            )
            return@withContext VerificationResult(
                ownerId = null,
                name = null,
                score = 0f,
                matchedTemplateId = null,
                appliedThreshold = defaultAdaptiveThreshold,
                noiseFloorRms = safeNoiseFloor,
                decision = VerificationDecision.PUBLIC_ONLY,
                reason = VerificationReason.REPLAY_SUSPECT,
                audioBytes = totalBytes,
                audioDurationMs = lenMs,
                maxRms = speechCheck.maxRms,
                voicedRatio = speechCheck.voicedRatio,
                snrDb = snrDb,
                speechFrameCount = speechCheck.speechFrameCount,
                activeFrameCount = speechCheck.activeFrameCount,
                backend = backendName
            )
        }

        // 2. Timeout check starting from EOS timestamp (1.5 - 2.0s benchmark)
        val elapsedTimeSinceEos = System.currentTimeMillis() - eosTimestampMs
        val remainingTimeoutMs = (verificationTimeoutMs - elapsedTimeSinceEos).coerceAtLeast(100L)

        val result = withTimeoutOrNull(remainingTimeoutMs) {
            val currentEmbedding = extractEmbedding(pcmChunks)

            var templates = try {
                speakersDb?.ownerTemplateDao()?.getAllTemplates().orEmpty()
            } catch (_: Exception) {
                emptyList()
            }

            if (templates.isEmpty()) {
                delay(200)
                templates = try {
                    speakersDb?.ownerTemplateDao()?.getAllTemplates().orEmpty()
                } catch (_: Exception) {
                    emptyList()
                }
            }

            // Fallback / Auto-migrate legacy owner from speakerDao if owner_templates is empty
            if (templates.isEmpty() && speakersDb != null) {
                try {
                    val legacySpeaker = speakersDb.speakerDao().getOwnerSpeaker()
                    if (legacySpeaker != null) {
                        val migrated = OwnerTemplateEntity(
                            id = 1,
                            name = legacySpeaker.name,
                            embedding = legacySpeaker.embeddingBlob,
                            createdAt = legacySpeaker.createdAt,
                            backend = "UNKNOWN",
                            dimension = 0,
                            metadataTrusted = false
                        )
                        speakersDb.ownerTemplateDao().insertTemplate(migrated)
                        templates = listOf(migrated)
                        Log.i(TAG, "Auto-migrated legacy single owner speaker to owner_templates (id=1)")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error auto-migrating legacy speaker: ${e.message}", e)
                }
            }

            if (templates.isEmpty()) {
                Log.w(
                    TAG,
                    "VERIFY backend=$backendName score=0.0 threshold=$defaultAdaptiveThreshold base=$ownerThresholdScore noiseFloor=$noiseFloorRms decision=PUBLIC_ONLY reason=${VerificationReason.NO_TEMPLATES} bytes=$totalBytes lenMs=$lenMs maxRms=${speechCheck.maxRms} voicedRatio=${speechCheck.voicedRatio} snrDb=$snrDb (No registered owner templates)"
                )
                return@withTimeoutOrNull VerificationResult(
                    ownerId = null,
                    name = null,
                    score = 0.0f,
                    matchedTemplateId = null,
                    appliedThreshold = defaultAdaptiveThreshold,
                    noiseFloorRms = noiseFloorRms,
                    decision = VerificationDecision.PUBLIC_ONLY,
                    reason = VerificationReason.NO_TEMPLATES,
                    audioBytes = totalBytes,
                    audioDurationMs = lenMs,
                    maxRms = speechCheck.maxRms,
                    voicedRatio = speechCheck.voicedRatio,
                    snrDb = snrDb,
                    speechFrameCount = speechCheck.speechFrameCount,
                    activeFrameCount = speechCheck.activeFrameCount,
                    backend = backendName
                )
            }

            var bestScore = 0f
            var bestTemplate: OwnerTemplateEntity? = null
            var compatibleTemplateCount = 0
            var skippedTemplateCount = 0
            val secondaryTemplates = mutableListOf<OwnerTemplateEntity>()

            for (template in templates) {
                if (!template.metadataTrusted) {
                    skippedTemplateCount++
                    Log.w(TAG, "Skipping untrusted legacy template id=${template.id}: metadataTrusted=false; owner must re-enroll")
                    continue
                }
                if (secondaryBackendName != null && template.backend == secondaryBackendName) {
                    secondaryTemplates.add(template)
                    continue
                }
                try {
                    val decryptedBytes = cipher.decrypt(template.embedding)
                    val templateEmbedding = bytesToFloatArray(decryptedBytes)

                    if (template.backend != backendName || template.dimension != currentEmbedding.size || templateEmbedding.size != currentEmbedding.size) {
                        skippedTemplateCount++
                        Log.w(TAG, "Skipping invalid template id=${template.id}: backend/dimension mismatch (template: ${template.backend}/${template.dimension}, current: $backendName/${currentEmbedding.size})")
                        continue
                    }

                    compatibleTemplateCount++
                    val similarity = calculateCosineSimilarity(currentEmbedding, templateEmbedding)
                    if (similarity > bestScore) {
                        bestScore = similarity
                        bestTemplate = template
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error decrypting/verifying template id=${template.id}: ${e.message}", e)
                }
            }

            val baseThreshold = bestTemplate?.thresholdOverride ?: effectiveDefaultThreshold
            val effectiveThreshold = computeAdaptiveThreshold(noiseFloorRms, baseThreshold)
            var isMatch = bestScore >= effectiveThreshold && bestTemplate != null
            var reportedScore = bestScore
            var reportedBackend = backendName

            // Stage 3 Ensemble: when both CAM++ and ECAPA-TDNN are loaded AND the owner has enrolled
            // ECAPA templates, require BOTH models to agree (strict AND gate).
            if (secondaryEmbeddingEngine != null && secondaryBackendName != null) {
                if (secondaryTemplates.isEmpty()) {
                    Log.w(TAG, "ECAPA-TDNN ensemble active but 0 ECAPA templates enrolled; using $backendName until owner re-enrolls")
                } else {
                    val secondaryEmbedding = extractSecondaryEmbedding(pcmChunks)
                    var secBestScore = 0f
                    var secBestTemplate: OwnerTemplateEntity? = null
                    for (template in secondaryTemplates) {
                        try {
                            val decryptedBytes = cipher.decrypt(template.embedding)
                            val tplEmb = bytesToFloatArray(decryptedBytes)
                            if (template.dimension != secondaryEmbedding.size || tplEmb.size != secondaryEmbedding.size) continue
                            val sim = calculateCosineSimilarity(secondaryEmbedding, tplEmb)
                            if (sim > secBestScore) {
                                secBestScore = sim
                                secBestTemplate = template
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Error decrypting secondary ECAPA template id=${template.id}: ${e.message}", e)
                        }
                    }
                    val secBaseThreshold = secBestTemplate?.thresholdOverride ?: DEFAULT_ECAPA_THRESHOLD
                    val secThreshold = computeAdaptiveThreshold(noiseFloorRms, secBaseThreshold)
                    val secMatch = secBestScore >= secThreshold && secBestTemplate != null
                    isMatch = isMatch && secMatch
                    reportedScore = minOf(bestScore, secBestScore)
                    reportedBackend = "${backendName}+${secondaryBackendName}"
                    Log.i(
                        TAG,
                        "VERIFY_ENSEMBLE campp=${"%.3f".format(Locale.US, bestScore)}/${"%.3f".format(Locale.US, effectiveThreshold)} " +
                            "ecapa=${"%.3f".format(Locale.US, secBestScore)}/${"%.3f".format(Locale.US, secThreshold)} " +
                            "decision=${if (isMatch) "OWNER" else "PUBLIC_ONLY"}"
                    )
                }
            }

            val resultReason = when {
                isMatch && bestTemplate != null -> VerificationReason.OWNER_MATCH
                bestTemplate == null && currentEmbedding.isEmpty() -> VerificationReason.EMBEDDING_EMPTY
                bestTemplate == null -> VerificationReason.NO_COMPATIBLE_TEMPLATE
                else -> VerificationReason.BELOW_THRESHOLD
            }
            val commonObservation = arrayOf(
                "reason=$resultReason",
                "bytes=$totalBytes",
                "lenMs=$lenMs",
                "maxRms=${speechCheck.maxRms}",
                "voicedRatio=${String.format(Locale.US, "%.3f", speechCheck.voicedRatio)}",
                "snrDb=${String.format(Locale.US, "%.1f", snrDb)}",
                "activeFrames=${speechCheck.activeFrameCount}",
                "speechFrames=${speechCheck.speechFrameCount}",
                "templates=${templates.size}",
                "compatibleTemplates=$compatibleTemplateCount",
                "skippedTemplates=$skippedTemplateCount",
                "embeddingDim=${currentEmbedding.size}"
            ).joinToString(" ")

            if (isMatch && bestTemplate != null) {
                Log.i(
                    TAG,
                    "VERIFY backend=$reportedBackend score=$reportedScore threshold=$effectiveThreshold base=$baseThreshold noiseFloor=$noiseFloorRms decision=OWNER owner=${bestTemplate.name} (id=${bestTemplate.id}) $commonObservation"
                )
                VerificationResult(
                    ownerId = bestTemplate.id,
                    name = bestTemplate.name,
                    score = reportedScore,
                    matchedTemplateId = bestTemplate.id,
                    appliedThreshold = effectiveThreshold,
                    noiseFloorRms = noiseFloorRms,
                    decision = VerificationDecision.OWNER,
                    reason = resultReason,
                    audioBytes = totalBytes,
                    audioDurationMs = lenMs,
                    maxRms = speechCheck.maxRms,
                    voicedRatio = speechCheck.voicedRatio,
                    snrDb = snrDb,
                    speechFrameCount = speechCheck.speechFrameCount,
                    activeFrameCount = speechCheck.activeFrameCount,
                    templateCount = templates.size,
                    compatibleTemplateCount = compatibleTemplateCount,
                    skippedTemplateCount = skippedTemplateCount,
                    backend = reportedBackend,
                    embeddingDimension = currentEmbedding.size
                )
            } else {
                Log.i(
                    TAG,
                    "VERIFY backend=$reportedBackend score=$reportedScore threshold=$effectiveThreshold base=$baseThreshold noiseFloor=$noiseFloorRms decision=PUBLIC_ONLY $commonObservation"
                )
                VerificationResult(
                    ownerId = null,
                    name = null,
                    score = reportedScore,
                    matchedTemplateId = null,
                    appliedThreshold = effectiveThreshold,
                    noiseFloorRms = noiseFloorRms,
                    decision = VerificationDecision.PUBLIC_ONLY,
                    reason = resultReason,
                    audioBytes = totalBytes,
                    audioDurationMs = lenMs,
                    maxRms = speechCheck.maxRms,
                    voicedRatio = speechCheck.voicedRatio,
                    snrDb = snrDb,
                    speechFrameCount = speechCheck.speechFrameCount,
                    activeFrameCount = speechCheck.activeFrameCount,
                    templateCount = templates.size,
                    compatibleTemplateCount = compatibleTemplateCount,
                    skippedTemplateCount = skippedTemplateCount,
                    backend = reportedBackend,
                    embeddingDimension = currentEmbedding.size
                )
            }
        }

        result ?: VerificationResult(
            ownerId = null,
            name = null,
            score = 0f,
            matchedTemplateId = null,
            appliedThreshold = defaultAdaptiveThreshold,
            noiseFloorRms = noiseFloorRms,
            decision = VerificationDecision.PUBLIC_ONLY,
            isTimedOut = true,
            reason = VerificationReason.TIMEOUT,
            audioBytes = totalBytes,
            audioDurationMs = lenMs,
            maxRms = speechCheck.maxRms,
            voicedRatio = speechCheck.voicedRatio,
            snrDb = snrDb,
            speechFrameCount = speechCheck.speechFrameCount,
            activeFrameCount = speechCheck.activeFrameCount,
            backend = backendName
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
