package com.jarvis.mobile.domain.proactive

import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.context.ContextSnapshot
import com.jarvis.mobile.domain.context.ContextSnapshotProvider
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.domain.repository.SettingsRepository
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

data class BriefingDataBundle(
    val calendarEvents: List<BriefingCalendarItem> = emptyList(),
    val todos: List<BriefingTodoItem> = emptyList(),
    val reminders: List<BriefingReminderItem> = emptyList(),
    val weather: BriefingWeatherInfo? = null
)

data class BriefingResult(
    val spoken: Boolean,
    val text: String?,
    val skipReason: String? = null,
    val usedFallback: Boolean = false
)

/**
 * Coordinates daily MORNING and EVENING briefings with strict guards:
 * - Max once per type per day (persisted via [SettingsRepository]).
 * - Respects quiet hours, hard mute, active phone calls, external media, and owner verification.
 * - Uses at most 1 LLM call (no tools, max 4 short sentences) and falls back to pre-built Vietnamese text on error.
 */
class BriefingEngine(
    private val contextSnapshotProvider: ContextSnapshotProvider,
    private val settingsRepository: SettingsRepository,
    private val brain: Brain? = null,
    private val dataLoader: suspend () -> BriefingDataBundle = { BriefingDataBundle() },
    private val isInCallProvider: () -> Boolean = { false },
    private val isExternalMediaPlayingProvider: () -> Boolean = { false },
    private val clock: Clock = Clock.system(ZoneId.of("Asia/Ho_Chi_Minh")),
    private val speakCallback: suspend (String) -> Unit = {}
) {

    companion object {
        const val MORNING_START_HOUR = 5
        const val MORNING_END_HOUR = 11
        private val STOP_PHRASES = listOf("thôi", "đủ rồi", "dừng lại", "dừng bản tin", "im đi")
    }

    private val zoneId = ZoneId.of("Asia/Ho_Chi_Minh")

    fun todayKey(): String = LocalDate.now(clock.withZone(zoneId)).toString()

    fun isStopCommand(text: String): Boolean {
        val normalized = text.trim().lowercase()
        return STOP_PHRASES.any { normalized.contains(it) }
    }

    suspend fun suppressToday() {
        settingsRepository.saveBriefingSuppressedDate(todayKey())
    }

    /**
     * Triggered when the owner is authenticated (e.g. first unlock/auth of the day in 05:00-11:00).
     */
    suspend fun onOwnerAuthenticated(
        isOwner: Boolean,
        addressTitle: String = "anh"
    ): BriefingResult {
        if (!isOwner) {
            return BriefingResult(spoken = false, text = null, skipReason = "not_owner")
        }
        val hour = ZonedDateTime.now(clock.withZone(zoneId)).hour
        if (hour !in MORNING_START_HOUR..MORNING_END_HOUR) {
            return BriefingResult(spoken = false, text = null, skipReason = "outside_morning_window")
        }
        return trigger(
            type = BriefingType.MORNING,
            isOwner = true,
            manual = false,
            addressTitle = addressTitle
        )
    }

    suspend fun trigger(
        type: BriefingType,
        isOwner: Boolean,
        manual: Boolean = false,
        addressTitle: String = "anh"
    ): BriefingResult {
        if (!isOwner) {
            return BriefingResult(spoken = false, text = null, skipReason = "not_owner")
        }
        if (isInCallProvider()) {
            return BriefingResult(spoken = false, text = null, skipReason = "in_call")
        }
        if (isExternalMediaPlayingProvider()) {
            return BriefingResult(spoken = false, text = null, skipReason = "media_playing")
        }

        val today = todayKey()
        if (!manual) {
            if (settingsRepository.isUserMuted()) {
                return BriefingResult(spoken = false, text = null, skipReason = "muted")
            }
            if (settingsRepository.getBriefingSuppressedDate() == today) {
                return BriefingResult(spoken = false, text = null, skipReason = "suppressed_today")
            }
            val lastRun = settingsRepository.getLastBriefingDate(type.name)
            if (lastRun == today) {
                return BriefingResult(spoken = false, text = null, skipReason = "already_run_today")
            }

            val currentHour = ZonedDateTime.now(clock.withZone(zoneId)).hour
            val (quietStart, quietEnd) = settingsRepository.getQuietHours()
            if (ContextSnapshot.isWithinQuietHours(quietStart, quietEnd, currentHour)) {
                return BriefingResult(spoken = false, text = null, skipReason = "quiet_hours")
            }
        }

        val snapshot = runCatching { contextSnapshotProvider.getSnapshot() }
            .getOrElse { ContextSnapshot() }
        val bundle = runCatching { dataLoader() }
            .getOrElse { BriefingDataBundle() }

        val content = BriefingComposer.compose(
            type = type,
            snapshot = snapshot,
            calendarEvents = bundle.calendarEvents,
            todos = bundle.todos,
            reminders = bundle.reminders,
            weather = bundle.weather,
            addressTitle = addressTitle
        )

        val (finalText, usedFallback) = phraseWithBrainOrFallback(content, addressTitle)

        if (!manual) {
            settingsRepository.saveLastBriefingDate(type.name, today)
        }
        runCatching { speakCallback(finalText) }

        return BriefingResult(
            spoken = true,
            text = finalText,
            usedFallback = usedFallback
        )
    }

    private suspend fun phraseWithBrainOrFallback(
        content: BriefingContent,
        addressTitle: String
    ): Pair<String, Boolean> {
        val activeBrain = brain ?: return content.fallbackText to true
        val sectionsText = if (content.sections.isEmpty()) {
            "(Không có mục nào)"
        } else {
            content.sections.joinToString("\n") { s ->
                "- ${s.title}: ${s.lines.joinToString("; ")}"
            }
        }
        val prompt = buildString {
            append("Hãy diễn đạt lại ${content.headline.lowercase()} sau bằng tiếng Việt tự nhiên theo phong cách JARVIS cho $addressTitle. ")
            append("Chỉ tối đa 4 câu ngắn, không markdown, không gọi công cụ, không bịa thêm dữ liệu:\n")
            append(sectionsText)
        }

        return try {
            val reply = activeBrain.ask(
                UserInput(
                    text = prompt,
                    source = "PROACTIVE",
                    channel = "background"
                )
            )
            val text = reply.text.trim()
            if (reply.isError || text.isBlank() || text.contains("Không thể kết nối")) {
                content.fallbackText to true
            } else {
                text to false
            }
        } catch (_: Exception) {
            content.fallbackText to true
        }
    }
}
