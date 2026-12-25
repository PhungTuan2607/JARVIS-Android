package com.jarvis.mobile.voice.wakeword

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import com.jarvis.mobile.voice.audio.AudioUtils
import com.jarvis.mobile.voice.audio.AudioPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

data class WakeResult(
    val maxScore: Float,
    val winningModel: String,
    val isTriggered: Boolean,
    val appliedThreshold: Float,
    // Observability only: these scores do not affect the trigger decision.
    val scoreHey: Float = 0f,
    val scoreJarvis: Float = 0f,
    val scoreAssistant: Float = 0f,
    val heyTriggered: Boolean = false,
    val jarvisTriggered: Boolean = false,
    val assistantTriggered: Boolean = false
)

/**
 * Multi Wake Word Detector using openWakeWord (ONNX, offline, no AccessKey required).
 * Detects the two supported wake phrases "hey jarvis" and "jarvis" using a shared melspectrogram and embedding pipeline.
 */
class OpenWakeWordDetector(
    context: Context,
    private val threshold: Float = 0.40f,
    private val thresholdJarvis: Float = 0.50f,
    private val thresholdAssistant: Float = 0.55f,
    private val sensitivity: Float = 0.55f, // Sensitivity slider 0.1..0.9
    private val melModel: String = "oww/melspectrogram.onnx",
    private val embeddingModel: String = "oww/embedding_model.onnx",
    private val heyJarvisModel: String = "oww/hey_jarvis.onnx",
    private val jarvisModel: String = "oww/jarvis.onnx",
    private val assistantModel: String = "oww/assistant.onnx",
    /** Optional provider returning true if media (e.g. TikTok, YouTube) is actively playing on speaker. */
    private val isMediaPlayingProvider: (() -> Boolean)? = null,
    /** Callback invoked every 80 ms with current max score for HUD debug display. */
    private val onScore: ((Float) -> Unit)? = null
) : WakeWordDetector {

    companion object {
        private const val TAG = "OpenWakeWord"
        private const val CHUNK = 1280          // 80 ms @ 16 kHz
        private const val MEL_CONTEXT = 480     // 160 * 3 context samples for melspectrogram
        private const val MEL_BINS = 32
        private const val MEL_WINDOW = 76       // number of mel frames for 1 embedding
        private const val EMB_DIM = 96
        private const val EMB_WINDOW = 16       // number of embeddings for classifier
        private const val COOLDOWN_MS = 2000L
        private const val REQUIRED_CONSECUTIVE_FRAMES = 2 // Multi-frame verification (2x80ms = 160ms)
    }

    private val env = OrtEnvironment.getEnvironment()
    private val melSession: OrtSession
    private val embSession: OrtSession
    private val kwSession: OrtSession
    private var jarvisSession: OrtSession? = null
    private var assistantSession: OrtSession? = null

    private val history = FloatArray(CHUNK + MEL_CONTEXT)
    private val pending = FloatArray(CHUNK)
    private var pendingCount = 0
    private val melFrames = ArrayDeque<FloatArray>()
    private val embeddings = ArrayDeque<FloatArray>()
    private var loggedShapes = false

    private val triggerStreakByModel = IntArray(3) // 0=hey_jarvis, 1=jarvis, 2=assistant
    private var consecutiveWindSuspectFrames = 0
    private var lastWinningModel = "hey_jarvis"

    @Volatile private var isRunning = false
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var lastTriggerMs = 0L

    init {
        melSession = env.createSession(context.assets.open(melModel).use { it.readBytes() })
        embSession = env.createSession(context.assets.open(embeddingModel).use { it.readBytes() })
        kwSession = env.createSession(context.assets.open(heyJarvisModel).use { it.readBytes() })

        jarvisSession = runCatching {
            env.createSession(context.assets.open(jarvisModel).use { it.readBytes() })
        }.onSuccess {
            Log.i(TAG, "Successfully loaded dual classifier model 'jarvis.onnx'")
        }.getOrNull()

        // Only the two configured wake phrases are enabled. The experimental third
        // "assistant" classifier fired repeatedly on TikTok/Instagram speech and was removed.
        assistantSession = null

        val loadedModels = mutableListOf("hey_jarvis")
        if (jarvisSession != null) loadedModels.add("jarvis")
        if (assistantSession != null) loadedModels.add("assistant")
        Log.i(TAG, "OWW loaded: ${loadedModels.joinToString(", ")}. mel in=${melSession.inputInfo}, emb in=${embSession.inputInfo}, kw in=${kwSession.inputInfo}")
    }

    override fun startListening(audioPipeline: AudioPipeline, listener: WakeWordDetector.Listener) {
        if (isRunning) return
        isRunning = true
        resetBuffers()
        job = scope.launch {
            audioPipeline.pcmFlow.collect { chunk ->
                if (!isRunning) return@collect

                // Noise Gate: Skip wake detection when ambient noise floor is extremely high (> 1200.0 RMS)
                if (audioPipeline.ambientNoiseFloorRms > 1200.0) {
                    triggerStreakByModel.fill(0)
                    consecutiveWindSuspectFrames = 0
                    clearAcousticHistory()
                    Log.v(TAG, "Noise Gate ACTIVE: ambientNoiseFloorRms=${audioPipeline.ambientNoiseFloorRms} > 1200.0 (currentRms=${audioPipeline.currentRms}). Suppressing wake detection.")
                    return@collect
                }

                val shorts = ShortArray(chunk.data.size / 2)
                ByteBuffer.wrap(chunk.data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                for (s in shorts) {
                    pending[pendingCount++] = s.toFloat()   // openWakeWord uses raw int16 values
                    if (pendingCount == CHUNK) {
                        pendingCount = 0

                        // Wind / blowing noise check on raw chunk floats before running model
                        var sumSq = 0.0
                        var zcrCount = 0
                        for (i in pending.indices) {
                            val f = pending[i]
                            sumSq += f * f
                            if (i > 0 && ((pending[i - 1] >= 0 && f < 0) || (pending[i - 1] < 0 && f >= 0))) {
                                zcrCount++
                            }
                        }
                        val chunkRms = sqrt(sumSq / pending.size)
                        val chunkZcr = zcrCount.toDouble() / (pending.size - 1)

                        // The OWW classifier can emit a high score for zero/near-silence input.
                        // Keep a small frame-energy floor so silence never counts as wake evidence.
                        val lowEnergyGateRms = maxOf(45.0, audioPipeline.ambientNoiseFloorRms * 0.8)
                        if (chunkRms < lowEnergyGateRms) {
                            triggerStreakByModel.fill(0)
                            consecutiveWindSuspectFrames = 0
                            clearAcousticHistory()
                            continue
                        }

                        if (chunkRms > 400.0 && (chunkZcr > 0.40 || chunkZcr < 0.008)) {
                            triggerStreakByModel.fill(0)
                            consecutiveWindSuspectFrames = 0
                            clearAcousticHistory()
                            Log.d(TAG, "WAKE rejected wind/blowing noise: rms=$chunkRms, zcr=$chunkZcr, ambientNoiseFloorRms=${audioPipeline.ambientNoiseFloorRms}, currentRms=${audioPipeline.currentRms}, thresholdRms=400.0, zcrZone=0.008..0.40")
                            continue
                        }

                        val pendingShorts = ShortArray(pending.size) {
                            pending[it].toInt().coerceIn(-32768, 32767).toShort()
                        }
                        if (AudioUtils.isLikelyWindNoise(pendingShorts)) {
                            consecutiveWindSuspectFrames++
                        } else {
                            consecutiveWindSuspectFrames = 0
                        }
                        if (consecutiveWindSuspectFrames >= 2) {
                            triggerStreakByModel.fill(0)
                            clearAcousticHistory()
                            Log.d(TAG, "WAKE rejected sustained aperiodic wind: rms=$chunkRms, zcr=$chunkZcr, consecutiveWindFrames=$consecutiveWindSuspectFrames, ambientNoiseFloorRms=${audioPipeline.ambientNoiseFloorRms}")
                            continue
                        }

                        normalizeGain(pending, audioPipeline)

                        val result = processChunk() ?: continue
                        onScore?.invoke(result.maxScore)

                        val frameTriggered = booleanArrayOf(result.heyTriggered, result.jarvisTriggered, result.assistantTriggered)
                        for (i in 0..2) {
                            triggerStreakByModel[i] = if (frameTriggered[i]) triggerStreakByModel[i] + 1 else 0
                        }
                        // Keep the existing assistant > jarvis > hey priority, but require a
                        // consecutive streak from the SAME model (no cross-model accumulation).
                        val winningIndex = intArrayOf(2, 1, 0).firstOrNull {
                            triggerStreakByModel[it] >= REQUIRED_CONSECUTIVE_FRAMES
                        }

                        val now = chunk.timestampMs          // aligns with ring buffer timestamp
                        if (winningIndex != null && now - lastTriggerMs > COOLDOWN_MS) {
                            val actualConsecutiveFrames = triggerStreakByModel[winningIndex]
                            val winningModel = when (winningIndex) {
                                2 -> "assistant"
                                1 -> "jarvis"
                                else -> "hey_jarvis"
                            }
                            val winningScore = when (winningIndex) {
                                2 -> result.scoreAssistant
                                1 -> result.scoreJarvis
                                else -> result.scoreHey
                            }
                            val winningThreshold = when (winningIndex) {
                                2 -> (thresholdAssistant * (1.5f - sensitivity).coerceIn(0.6f, 1.3f)).coerceAtLeast(0.45f)
                                1 -> (thresholdJarvis * (1.5f - sensitivity).coerceIn(0.6f, 1.3f)).coerceAtLeast(0.42f)
                                else -> (threshold * (1.5f - sensitivity).coerceIn(0.6f, 1.3f)).coerceAtLeast(0.22f)
                            }
                            lastTriggerMs = now
                            lastWinningModel = winningModel
                            triggerStreakByModel.fill(0)
                            consecutiveWindSuspectFrames = 0
                            embeddings.clear()               // avoid double trigger for same utterance
                            Log.i(
                                TAG,
                                "WAKE source=OWW model=$winningModel score=$winningScore threshold=$winningThreshold " +
                                    "consecutiveFrames=$actualConsecutiveFrames requiredFrames=$REQUIRED_CONSECUTIVE_FRAMES lastWinningModel=$lastWinningModel " +
                                    "scoreHey=${result.scoreHey} scoreJarvis=${result.scoreJarvis} scoreAssistant=${result.scoreAssistant} " +
                                    "sensitivity=$sensitivity ambientNoiseFloorRms=${audioPipeline.ambientNoiseFloorRms} currentRms=${audioPipeline.currentRms} at $now"
                            )
                            listener.onWakeWordDetected(
                                detectedTimestampMs = now,
                                keywordStartTimestampMs = (now - 1500L).coerceAtLeast(0L)
                            )
                        }
                    }
                }
            }
        }
    }

    private fun normalizeGain(buffer: FloatArray, audioPipeline: AudioPipeline?) {
        var maxAmp = 0f
        var sumSq = 0.0
        var zeroCrossings = 0
        val noiseFloor = audioPipeline?.ambientNoiseFloorRms ?: 50.0

        for (i in buffer.indices) {
            val f = buffer[i]
            val a = abs(f)
            if (a > maxAmp) maxAmp = a
            sumSq += f * f
            if (i > 0 && ((buffer[i - 1] >= 0 && f < 0) || (buffer[i - 1] < 0 && f >= 0))) {
                zeroCrossings++
            }
        }
        val rms = sqrt(sumSq / buffer.size)
        val zcr = zeroCrossings.toDouble() / (buffer.size - 1)

        // Only apply a small makeup gain to quiet, clearly periodic voiced speech. Never boost
        // high-energy wind: the classifier is trained on raw int16-scale input, not amplified noise.
        if (rms < 300.0 && rms > maxOf(150.0, noiseFloor * 1.8) && zcr in 0.015..0.42 && maxAmp > 100f && maxAmp < 12000f) {
            val periodic = AudioUtils.computeVoicingPeriodicity(
                ShortArray(buffer.size) { buffer[it].toInt().coerceIn(-32768, 32767).toShort() }
            )
            if (periodic < 0.35) return
            val gain = (12000f / maxAmp).coerceAtMost(2.0f)
            for (i in buffer.indices) {
                buffer[i] *= gain
            }
        }
    }

    /** Returns WakeResult with max classifier score, or null if warm-up data is insufficient. */
    private fun processChunk(): WakeResult? {
        // Shift audio window
        System.arraycopy(history, CHUNK, history, 0, MEL_CONTEXT)
        System.arraycopy(pending, 0, history, MEL_CONTEXT, CHUNK)

        // 1. Melspectrogram
        val mel = run(melSession, history, longArrayOf(1, history.size.toLong()))
        val nFrames = mel.size / MEL_BINS
        if (!loggedShapes) {
            Log.i(TAG, "mel output frames per chunk = $nFrames")
            loggedShapes = true
        }
        for (f in 0 until nFrames) {
            melFrames.addLast(FloatArray(MEL_BINS) { b -> mel[f * MEL_BINS + b] / 10f + 2f })
        }
        while (melFrames.size > MEL_WINDOW) melFrames.removeFirst()
        if (melFrames.size < MEL_WINDOW) return null

        // 2. Embedding
        val melInput = FloatArray(MEL_WINDOW * MEL_BINS)
        melFrames.forEachIndexed { i, frame -> System.arraycopy(frame, 0, melInput, i * MEL_BINS, MEL_BINS) }
        val emb = run(embSession, melInput, longArrayOf(1, MEL_WINDOW.toLong(), MEL_BINS.toLong(), 1))
        embeddings.addLast(emb.copyOf(EMB_DIM))
        while (embeddings.size > EMB_WINDOW) embeddings.removeFirst()
        if (embeddings.size < EMB_WINDOW) return null

        // 3. Classifiers with sensitivity scaling
        val kwInput = FloatArray(EMB_WINDOW * EMB_DIM)
        embeddings.forEachIndexed { i, e -> System.arraycopy(e, 0, kwInput, i * EMB_DIM, EMB_DIM) }

        val sensitivityScale = (1.5f - sensitivity).coerceIn(0.6f, 1.3f)
        val isMediaPlaying = isMediaPlayingProvider?.invoke() == true
        val mediaOffset = if (isMediaPlaying) 0.25f else 0.0f
        val effectiveThresholdHey = (threshold * sensitivityScale + mediaOffset).coerceAtLeast(if (isMediaPlaying) 0.45f else 0.22f)
        val effectiveThresholdJarvis = (thresholdJarvis * sensitivityScale + mediaOffset).coerceAtLeast(if (isMediaPlaying) 0.55f else 0.30f)
        val effectiveThresholdAssistant = (thresholdAssistant * sensitivityScale + mediaOffset).coerceAtLeast(if (isMediaPlaying) 0.65f else 0.45f)

        val scoreHey = run(kwSession, kwInput, longArrayOf(1, EMB_WINDOW.toLong(), EMB_DIM.toLong()))[0]
        val scoreJarvis = jarvisSession?.let { session ->
            run(session, kwInput, longArrayOf(1, EMB_WINDOW.toLong(), EMB_DIM.toLong()))[0]
        } ?: 0f
        val scoreAssistant = assistantSession?.let { session ->
            run(session, kwInput, longArrayOf(1, EMB_WINDOW.toLong(), EMB_DIM.toLong()))[0]
        } ?: 0f

        if (scoreJarvis >= 0.20f) {
            Log.i(TAG, "WAKE source=OWW model=jarvis score=$scoreJarvis threshold=$effectiveThresholdJarvis")
        }
        if (scoreHey >= 0.10f) {
            Log.d(TAG, "WAKE source=OWW model=hey_jarvis score=$scoreHey threshold=$effectiveThresholdHey")
        }
        if (scoreAssistant >= 0.20f) {
            Log.i(TAG, "WAKE source=OWW model=assistant score=$scoreAssistant threshold=$effectiveThresholdAssistant")
        }

        val heyTriggered = scoreHey >= effectiveThresholdHey
        val jarvisTriggered = scoreJarvis >= effectiveThresholdJarvis
        val assistantTriggered = scoreAssistant >= effectiveThresholdAssistant

        val isTriggered = heyTriggered || jarvisTriggered || assistantTriggered
        val maxScore = maxOf(scoreHey, scoreJarvis, scoreAssistant)
        val winningModel = when {
            assistantTriggered || (maxScore == scoreAssistant && scoreAssistant > 0f) -> "assistant"
            jarvisTriggered || (maxScore == scoreJarvis && scoreJarvis > 0f) -> "jarvis"
            else -> "hey_jarvis"
        }
        val appliedThreshold = when (winningModel) {
            "assistant" -> effectiveThresholdAssistant
            "jarvis" -> effectiveThresholdJarvis
            else -> effectiveThresholdHey
        }

        return WakeResult(
            maxScore = maxScore,
            winningModel = winningModel,
            isTriggered = isTriggered,
            appliedThreshold = appliedThreshold,
            scoreHey = scoreHey,
            scoreJarvis = scoreJarvis,
            scoreAssistant = scoreAssistant,
            heyTriggered = heyTriggered,
            jarvisTriggered = jarvisTriggered,
            assistantTriggered = assistantTriggered
        )
    }

    private fun run(session: OrtSession, data: FloatArray, shape: LongArray): FloatArray {
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape).use { input ->
            session.run(mapOf(session.inputNames.first() to input)).use { result ->
                val out = (result[0] as OnnxTensor).floatBuffer
                return FloatArray(out.remaining()).also { out.get(it) }
            }
        }
    }

    private fun resetBuffers() {
        history.fill(0f)
        pendingCount = 0
        melFrames.clear()
        embeddings.clear()
        triggerStreakByModel.fill(0)
        consecutiveWindSuspectFrames = 0
    }

    private fun clearAcousticHistory() {
        // A skipped wind frame must not leave the pre-wind embeddings in the rolling classifier
        // window, otherwise a high score can keep replaying on subsequent silence frames.
        history.fill(0f)
        pendingCount = 0
        melFrames.clear()
        embeddings.clear()
    }

    override fun stopListening() {
        isRunning = false
        job?.cancel()
        job = null
    }

    override fun release() {
        stopListening()
        scope.cancel()
        runCatching {
            melSession.close()
            embSession.close()
            kwSession.close()
            jarvisSession?.close()
            assistantSession?.close()
        }
    }

    override fun isListening(): Boolean = isRunning
}

object WakeWordDetectorFactory {
    fun create(
        context: Context,
        porcupineKey: String?,
        threshold: Float = 0.3f,
        thresholdJarvis: Float = 0.35f,
        thresholdAssistant: Float = 0.55f,
        sensitivity: Float = 0.55f,
        isMediaPlayingProvider: (() -> Boolean)? = null,
        onScore: ((Float) -> Unit)? = null
    ): WakeWordDetector? {
        if (!porcupineKey.isNullOrBlank()) {
            runCatching { return PorcupineWakeWordDetector(context, porcupineKey) }
                .onFailure { Log.w("WakeWordFactory", "Porcupine unavailable: ${it.message}") }
        }
        return runCatching {
            OpenWakeWordDetector(
                context,
                threshold = threshold,
                thresholdJarvis = thresholdJarvis,
                thresholdAssistant = thresholdAssistant,
                sensitivity = sensitivity,
                isMediaPlayingProvider = isMediaPlayingProvider,
                onScore = onScore
            )
        }
            .onFailure { Log.w("WakeWordFactory", "openWakeWord unavailable, tap-only mode: ${it.message}") }
            .getOrNull()
    }
}
