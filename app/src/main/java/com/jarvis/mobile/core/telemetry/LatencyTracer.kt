package com.jarvis.mobile.core.telemetry

import android.os.SystemClock
import android.util.Log
import com.jarvis.mobile.BuildConfig
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Lightweight debug-only latency tracer for measuring voice pipeline milestones:
 * SPEECH_END -> STT_TEXT_READY -> LLM_REQUEST_SENT -> LLM_FIRST_TOKEN -> TTS_START -> TTS_END.
 * Completely disabled in release builds ([BuildConfig.DEBUG] == false).
 */
object LatencyTracer {

    const val TAG = "LatencyTracer"

    enum class Milestone {
        SPEECH_END,
        STT_TEXT_READY,
        LLM_REQUEST_SENT,
        LLM_FIRST_TOKEN,
        TTS_START,
        TTS_END
    }

    private val turnCounter = AtomicLong(0L)
    private val activeTurnId = AtomicLong(0L)
    private val turnMarks = ConcurrentHashMap<Long, MutableMap<Milestone, Long>>()

    fun startTurn(nowMs: Long = elapsedRealtime()): Long {
        if (!BuildConfig.DEBUG) return 0L
        val id = turnCounter.incrementAndGet()
        activeTurnId.set(id)
        turnMarks[id] = mutableMapOf(Milestone.SPEECH_END to nowMs)
        return id
    }

    fun currentTurnId(): Long = activeTurnId.get()

    fun mark(
        milestone: Milestone,
        turnId: Long = activeTurnId.get(),
        nowMs: Long = elapsedRealtime()
    ) {
        if (!BuildConfig.DEBUG || turnId <= 0L) return
        val map = turnMarks.getOrPut(turnId) { mutableMapOf() }
        synchronized(map) {
            if (!map.containsKey(milestone)) {
                map[milestone] = nowMs
            }
            if (milestone == Milestone.TTS_END || map.size == Milestone.entries.size) {
                val summary = formatSummary(turnId, map)
                Log.d(TAG, summary)
                turnMarks.remove(turnId)
            }
        }
    }

    internal fun formatSummary(turnId: Long, marks: Map<Milestone, Long>): String {
        fun diff(from: Milestone, to: Milestone): String {
            val a = marks[from] ?: return "n/a"
            val b = marks[to] ?: return "n/a"
            return "${(b - a).coerceAtLeast(0L)}ms"
        }
        return "turn=$turnId stt=${diff(Milestone.SPEECH_END, Milestone.STT_TEXT_READY)} " +
            "llm_ttft=${diff(Milestone.LLM_REQUEST_SENT, Milestone.LLM_FIRST_TOKEN)} " +
            "to_tts=${diff(Milestone.LLM_FIRST_TOKEN, Milestone.TTS_START)} " +
            "tts=${diff(Milestone.TTS_START, Milestone.TTS_END)} " +
            "total=${diff(Milestone.SPEECH_END, Milestone.TTS_END)}"
    }

    private fun elapsedRealtime(): Long = runCatching { SystemClock.elapsedRealtime() }
        .getOrElse { System.currentTimeMillis() }
}
