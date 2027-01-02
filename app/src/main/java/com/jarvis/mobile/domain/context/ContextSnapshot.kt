package com.jarvis.mobile.domain.context

enum class PartOfDay(val labelVi: String) {
    MORNING("buổi sáng"),
    AFTERNOON("buổi chiều"),
    EVENING("buổi tối"),
    NIGHT("ban đêm")
}

enum class AudioRoute(val labelVi: String) {
    SPEAKER("loa ngoài"),
    HEADSET("tai nghe dây"),
    BLUETOOTH("Bluetooth")
}

data class NextCalendarEvent(
    val title: String,
    val minutesUntil: Int
)

/**
 * Pure Kotlin snapshot describing the owner's current situation.
 * Contains only non-sensitive environmental metadata (no person names or notification contents).
 */
data class ContextSnapshot(
    val timestampMillis: Long? = null,
    val timeFormatted: String? = null,
    val partOfDay: PartOfDay? = null,
    val dayOfWeek: String? = null,
    val batteryPercent: Int? = null,
    val isCharging: Boolean? = null,
    val audioRoute: AudioRoute? = null,
    val nextEvent: NextCalendarEvent? = null,
    val overdueTodoCount: Int? = null,
    val upcomingRemindersCount2h: Int? = null,
    val isQuietHours: Boolean? = null,
    val weatherTempC: Double? = null,
    val weatherSummary: String? = null
) {
    /**
     * Formats present fields into concise Vietnamese lines for LLM system prompts.
     * - At most [maxLines] lines (default 3; pass 1 for compact on-device prompts).
     * - Strictly shorter than [maxChars] characters (default 300).
     */
    fun toPromptLine(maxLines: Int = 3, maxChars: Int = 300): String {
        if (maxLines <= 0 || maxChars <= 1) return ""
        val hardLimit = maxChars - 1

        val timeParts = buildList {
            dayOfWeek?.takeIf { it.isNotBlank() }?.let { add(it) }
            timeFormatted?.takeIf { it.isNotBlank() }?.let { add(it) }
            partOfDay?.let { add(it.labelVi) }
            if (isQuietHours == true) add("giờ yên lặng")
        }

        val deviceParts = buildList {
            batteryPercent?.let { pct ->
                val chargingText = when (isCharging) {
                    true -> " (đang sạc)"
                    false -> ""
                    null -> ""
                }
                add("Pin ${pct}%$chargingText")
            } ?: if (isCharging == true) {
                add("Đang sạc")
            } else {
                Unit
            }
            audioRoute?.let { add("Âm thanh: ${it.labelVi}") }
            val weatherPart = when {
                weatherTempC != null && !weatherSummary.isNullOrBlank() ->
                    "Thời tiết: ${weatherTempC.toInt()}°C, ${weatherSummary.trim()}"
                weatherTempC != null ->
                    "Thời tiết: ${weatherTempC.toInt()}°C"
                !weatherSummary.isNullOrBlank() ->
                    "Thời tiết: ${weatherSummary.trim()}"
                else -> null
            }
            weatherPart?.let { add(it) }
        }

        val scheduleParts = buildList {
            nextEvent?.let { event ->
                val safeTitle = sanitize(event.title, 48)
                val mins = event.minutesUntil.coerceAtLeast(0)
                if (safeTitle.isNotBlank()) {
                    add("Lịch kế tiếp: $safeTitle (còn $mins phút)")
                } else {
                    add("Lịch kế tiếp sau $mins phút")
                }
            }
            overdueTodoCount?.takeIf { it > 0 }?.let { add("Việc quá hạn: $it") }
            upcomingRemindersCount2h?.takeIf { it > 0 }?.let { add("Nhắc nhở 2h tới: $it") }
        }

        val rawLines = listOf(
            timeParts.joinToString(", "),
            deviceParts.joinToString(", "),
            scheduleParts.joinToString(", ")
        ).filter { it.isNotBlank() }

        if (rawLines.isEmpty()) return ""

        val result = if (maxLines == 1) {
            rawLines.joinToString(" | ")
        } else {
            rawLines.take(maxLines).joinToString("\n")
        }

        return if (result.length > hardLimit) {
            truncateSafely(result, hardLimit)
        } else {
            result
        }
    }

    private fun sanitize(input: String, maxLen: Int): String =
        input
            .replace("\r", " ")
            .replace("\n", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(maxLen)

    private fun truncateSafely(text: String, maxLen: Int): String {
        if (text.length <= maxLen) return text
        if (maxLen <= 1) return text.take(maxLen)
        return text.take(maxLen - 1).trimEnd() + "…"
    }

    companion object {
        fun partOfDayForHour(hourOfDay: Int): PartOfDay = when (hourOfDay) {
            in 5..11 -> PartOfDay.MORNING
            in 12..17 -> PartOfDay.AFTERNOON
            in 18..21 -> PartOfDay.EVENING
            else -> PartOfDay.NIGHT
        }

        fun dayOfWeekVi(isoDayOfWeek: Int): String? = when (isoDayOfWeek) {
            1 -> "Thứ Hai"
            2 -> "Thứ Ba"
            3 -> "Thứ Tư"
            4 -> "Thứ Năm"
            5 -> "Thứ Sáu"
            6 -> "Thứ Bảy"
            7 -> "Chủ Nhật"
            else -> null
        }

        fun isWithinQuietHours(startHour: Int, endHour: Int, currentHour: Int): Boolean {
            if (startHour < 0 || endHour < 0) return false
            if (startHour == 0 && endHour >= 23) return true
            return if (startHour < endHour) {
                currentHour in startHour until endHour
            } else if (startHour > endHour) {
                currentHour >= startHour || currentHour < endHour
            } else {
                false
            }
        }
    }
}

interface ContextSnapshotProvider {
    suspend fun getSnapshot(): ContextSnapshot
}
