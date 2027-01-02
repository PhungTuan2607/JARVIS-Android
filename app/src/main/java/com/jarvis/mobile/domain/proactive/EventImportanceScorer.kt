package com.jarvis.mobile.domain.proactive

import com.jarvis.mobile.domain.context.ContextSnapshot

enum class ProactiveDecision {
    SPEAK_NOW,
    GROUP,
    SKIP
}

data class ScoredEventResult(
    val score: Int,
    val decision: ProactiveDecision,
    val cooldownMs: Long,
    val reason: String,
    val suggestionOnly: Boolean = false,
    val suggestedAction: String? = null
)

/**
 * Pure Kotlin importance scorer replacing fixed 15-minute cooldowns.
 * Evaluates eventType, value, optional [ContextSnapshot], and recent repetition count
 * into a 0..100 score and routing decision (SPEAK_NOW / GROUP / SKIP).
 */
object EventImportanceScorer {

    const val GROUP_WINDOW_MS = 10 * 60 * 1000L // 10 minutes
    const val SPEAK_NOW_THRESHOLD = 70
    const val GROUP_THRESHOLD = 35
    const val HIGH_SCORE_BYPASS_COOLDOWN_THRESHOLD = 85

    /** Default base scores per event type (0..100). */
    val BASE_SCORES: Map<String, Int> = mapOf(
        "BATTERY_CRITICAL" to 96,
        "THERMAL_CRITICAL" to 95,
        "BATTERY_LOW" to 55,
        "THERMAL_HIGH" to 78,
        "CALENDAR_UPCOMING" to 75,
        "NETWORK_LOST" to 60,
        "NOTIFICATION_TRANSACTION_IN" to 88,
        "NOTIFICATION_TRANSACTION_OUT" to 88,
        "NOTIFICATION_MISSED_CALL" to 86,
        "NOTIFICATION_REAL_MESSAGE" to 80,
        "NOTIFICATION_ADVERTISEMENT" to 0,
        "NOTIFICATION" to 45,
        "BLUETOOTH_CONNECTED" to 28,
        "BLUETOOTH_DISCONNECTED" to 32,
        "POWER_CONNECTED" to 25,
        "POWER_DISCONNECTED" to 30
    )

    /** Default per-type cooldowns in milliseconds. */
    val TYPE_COOLDOWNS_MS: Map<String, Long> = mapOf(
        "BATTERY_CRITICAL" to 2 * 60 * 1000L,
        "THERMAL_CRITICAL" to 2 * 60 * 1000L,
        "BATTERY_LOW" to 10 * 60 * 1000L,
        "THERMAL_HIGH" to 5 * 60 * 1000L,
        "CALENDAR_UPCOMING" to 5 * 60 * 1000L,
        "NETWORK_LOST" to 8 * 60 * 1000L,
        "NOTIFICATION_TRANSACTION_IN" to 60 * 1000L,
        "NOTIFICATION_TRANSACTION_OUT" to 60 * 1000L,
        "NOTIFICATION_MISSED_CALL" to 2 * 60 * 1000L,
        "NOTIFICATION_REAL_MESSAGE" to 2 * 60 * 1000L,
        "NOTIFICATION_ADVERTISEMENT" to 30 * 60 * 1000L,
        "NOTIFICATION" to 10 * 60 * 1000L,
        "BLUETOOTH_CONNECTED" to 15 * 60 * 1000L,
        "BLUETOOTH_DISCONNECTED" to 15 * 60 * 1000L,
        "POWER_CONNECTED" to 20 * 60 * 1000L,
        "POWER_DISCONNECTED" to 20 * 60 * 1000L
    )

    private const val DEFAULT_COOLDOWN_MS = 15 * 60 * 1000L

    fun score(
        eventType: String,
        value: String = "",
        snapshot: ContextSnapshot? = null,
        recentRepeatCount: Int = 0,
        millisSinceLastSameType: Long = Long.MAX_VALUE
    ): ScoredEventResult {
        val normalizedType = eventType.substringBefore(":").uppercase()
        var s = BASE_SCORES[normalizedType] ?: 40
        val reasons = mutableListOf<String>("base=$s")
        var suggestionOnly = false
        var suggestedAction: String? = null

        when (normalizedType) {
            "BATTERY_LOW" -> {
                val pct = value.toIntOrNull()
                if (pct != null) {
                    when {
                        pct < 5 -> {
                            s = 95
                            reasons += "critical_battery(${pct}%)"
                        }
                        pct <= 10 -> {
                            s += 25
                            reasons += "very_low(${pct}%)"
                        }
                        pct <= 15 -> {
                            s += 15
                            reasons += "low(${pct}%)"
                        }
                    }
                }
                if (snapshot?.isCharging == true) {
                    s -= 35
                    reasons += "charging_penalty"
                } else {
                    suggestionOnly = true
                    suggestedAction = "bật tiết kiệm pin"
                }
            }
            "BATTERY_CRITICAL" -> {
                if (snapshot?.isCharging == true) {
                    s -= 30
                    reasons += "charging_penalty"
                } else {
                    suggestionOnly = true
                    suggestedAction = "bật tiết kiệm pin"
                }
            }
            "THERMAL_HIGH", "THERMAL_CRITICAL" -> {
                suggestionOnly = true
                suggestedAction = "tạm đóng ứng dụng nặng"
            }
            "CALENDAR_UPCOMING" -> {
                val mins = snapshot?.nextEvent?.minutesUntil
                if (mins != null && mins <= 15) {
                    s += 15
                    reasons += "imminent_event(${mins}m)"
                }
            }
            "POWER_CONNECTED", "POWER_DISCONNECTED" -> {
                if (snapshot?.nextEvent != null && snapshot.nextEvent.minutesUntil <= 30) {
                    s += 10
                    reasons += "upcoming_event_boost"
                }
            }
        }

        // General context boost: upcoming calendar event within 30 minutes
        if (normalizedType != "CALENDAR_UPCOMING" &&
            normalizedType != "POWER_CONNECTED" &&
            normalizedType != "POWER_DISCONNECTED" &&
            snapshot?.nextEvent != null &&
            snapshot.nextEvent.minutesUntil <= 30 &&
            normalizedType in setOf("BATTERY_LOW", "NETWORK_LOST")
        ) {
            s += 10
            reasons += "upcoming_event_boost"
        }

        // Repetition penalty
        if (recentRepeatCount > 0) {
            val penalty = (recentRepeatCount * 10).coerceAtMost(35)
            s -= penalty
            reasons += "repeat(-$penalty)"
        }

        val clampedScore = s.coerceIn(0, 100)
        val cooldownMs = TYPE_COOLDOWNS_MS[normalizedType] ?: DEFAULT_COOLDOWN_MS
        val inCooldown = millisSinceLastSameType < cooldownMs

        val decision = when {
            clampedScore >= HIGH_SCORE_BYPASS_COOLDOWN_THRESHOLD -> {
                reasons += "high_score_bypass"
                ProactiveDecision.SPEAK_NOW
            }
            inCooldown -> {
                if (clampedScore >= GROUP_THRESHOLD) {
                    reasons += "cooldown_group"
                    ProactiveDecision.GROUP
                } else {
                    reasons += "cooldown_skip"
                    ProactiveDecision.SKIP
                }
            }
            clampedScore >= SPEAK_NOW_THRESHOLD -> {
                reasons += "speak_now"
                ProactiveDecision.SPEAK_NOW
            }
            clampedScore >= GROUP_THRESHOLD -> {
                reasons += "group"
                ProactiveDecision.GROUP
            }
            else -> {
                reasons += "low_score_skip"
                ProactiveDecision.SKIP
            }
        }

        return ScoredEventResult(
            score = clampedScore,
            decision = decision,
            cooldownMs = cooldownMs,
            reason = reasons.joinToString(","),
            suggestionOnly = suggestionOnly,
            suggestedAction = suggestedAction
        )
    }

    /** Formats a batch of low-priority events within the 10-minute window into one concise sentence. */
    fun summarizeGroupedEvents(eventTypes: List<String>, addressTitle: String = "anh"): String {
        if (eventTypes.isEmpty()) return ""
        val counts = eventTypes.groupingBy { it.substringBefore(":").uppercase() }.eachCount()
        val parts = counts.entries.map { (type, count) ->
            val label = when (type) {
                "BATTERY_LOW" -> "cảnh báo pin yếu"
                "NETWORK_LOST" -> "mất kết nối mạng"
                "NOTIFICATION" -> "thông báo mới"
                "BLUETOOTH_CONNECTED" -> "kết nối Bluetooth"
                "BLUETOOTH_DISCONNECTED" -> "ngắt kết nối Bluetooth"
                "POWER_CONNECTED" -> "cắm sạc"
                "POWER_DISCONNECTED" -> "rút sạc"
                else -> type.lowercase().replace('_', ' ')
            }
            if (count > 1) "$count lần $label" else label
        }
        return "$addressTitle, trong 10 phút qua có ${parts.joinToString(", ")}."
    }
}
