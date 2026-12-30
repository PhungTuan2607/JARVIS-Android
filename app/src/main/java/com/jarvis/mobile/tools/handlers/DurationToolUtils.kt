package com.jarvis.mobile.tools.handlers

/**
 * Pure duration parsing and Vietnamese formatting helpers extracted from ToolExecutor.
 */
object DurationToolUtils {

    private val HOUR_REGEX = Regex("""(\d+)\s*(giờ|h|hour|hours)""")
    private val MIN_REGEX = Regex("""(\d+)\s*(phút|p|m|min|minute|minutes)""")
    private val SEC_REGEX = Regex("""(\d+)\s*(giây|s|sec|second|seconds)""")

    fun parseDurationSeconds(raw: String): Int {
        val text = raw.trim().lowercase()
        if (text.isBlank()) return 0
        text.toIntOrNull()?.let { return it }

        var total = 0
        HOUR_REGEX.findAll(text).forEach { total += it.groupValues[1].toInt() * 3600 }
        MIN_REGEX.findAll(text).forEach { total += it.groupValues[1].toInt() * 60 }
        SEC_REGEX.findAll(text).forEach { total += it.groupValues[1].toInt() }
        return total
    }

    fun formatDurationVi(seconds: Int): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        val parts = mutableListOf<String>()
        if (h > 0) parts.add("$h giờ")
        if (m > 0) parts.add("$m phút")
        if (s > 0) parts.add("$s giây")
        return parts.joinToString(" ").ifBlank { "$seconds giây" }
    }
}
