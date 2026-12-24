package com.jarvis.mobile.voice.wakeword

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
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

data class WakeResult(
    val maxScore: Float,
    val winningModel: String,
    val isTriggered: Boolean,
    val appliedThreshold: Float
)

/**
 * Multi Wake Word Detector using openWakeWord (ONNX, offline, no AccessKey required).
 * Detects "hey jarvis", "jarvis", and "assistant" in parallel using shared melspectrogram and embedding pipeline.
 */
class OpenWakeWordDetector(
    context: Context,
    private val threshold: Float = 0.3f,
    private val thresholdJarvis: Float = 0.30f,
    private val thresholdAssistant: Float = 0.35f,
    private val sensitivity: Float = 0.55f, // Sensitivity slider 0.1..0.9
    private val melModel: String = "oww/melspectrogram.onnx",
    private val embeddingModel: String = "oww/embedding_model.onnx",
    private val heyJarvisModel: String = "oww/hey_jarvis.onnx",
    private val jarvisModel: String = "oww/jarvis.onnx",
    private val assistantModel: String = "oww/assistant.onnx",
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

        assistantSession = runCatching {
            env.createSession(context.assets.open(assistantModel).use { it.readBytes() })
        }.onSuccess {
            Log.i(TAG, "Successfully loaded wake phrase 3 model 'assistant.onnx'")
        }.getOrNull()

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
                val shorts = ShortArray(chunk.data.size / 2)
                ByteBuffer.wrap(chunk.data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                for (s in shorts) {
                    pending[pendingCount++] = s.toFloat()   // openWakeWord uses raw int16 values
                    if (pendingCount == CHUNK) {
                        pendingCount = 0

                        normalizeGain(pending)

                        val result = processChunk() ?: continue
                        onScore?.invoke(result.maxScore)
                        val now = chunk.timestampMs          // aligns with ring buffer timestamp
                        if (result.isTriggered && now - lastTriggerMs > COOLDOWN_MS) {
                            lastTriggerMs = now
                            embeddings.clear()               // avoid double trigger for same utterance
                            Log.i(TAG, "WAKE source=OWW model=${result.winningModel} score=${result.maxScore} threshold=${result.appliedThreshold} at $now")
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

    private fun normalizeGain(buffer: FloatArray) {
        var maxAmp = 0f
        for (f in buffer) {
            val a = abs(f)
            if (a > maxAmp) maxAmp = a
        }

        if (maxAmp > 100f && maxAmp < 12000f) {
            val gain = (12000f / maxAmp).coerceAtMost(3.5f)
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

        val sensitivityScale = (1.5f - sensitivity).coerceIn(0.4f, 1.5f)
        val effectiveThresholdHey = (threshold * sensitivityScale).coerceAtLeast(0.25f)
        val effectiveThresholdJarvis = (thresholdJarvis * sensitivityScale).coerceAtLeast(0.25f)
        val effectiveThresholdAssistant = (thresholdAssistant * sensitivityScale).coerceAtLeast(0.25f)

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
        if (scoreHey >= 0.20f) {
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
            appliedThreshold = appliedThreshold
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
        sensitivity: Float = 0.55f,
        onScore: ((Float) -> Unit)? = null
    ): WakeWordDetector? {
        if (!porcupineKey.isNullOrBlank()) {
            runCatching { return PorcupineWakeWordDetector(context, porcupineKey) }
                .onFailure { Log.w("WakeWordFactory", "Porcupine unavailable: ${it.message}") }
        }
        return runCatching { OpenWakeWordDetector(context, threshold = threshold, sensitivity = sensitivity, onScore = onScore) }
            .onFailure { Log.w("WakeWordFactory", "openWakeWord unavailable, tap-only mode: ${it.message}") }
            .getOrNull()
    }
}
