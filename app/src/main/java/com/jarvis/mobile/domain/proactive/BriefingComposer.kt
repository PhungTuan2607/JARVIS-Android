package com.jarvis.mobile.domain.proactive

import com.jarvis.mobile.domain.context.ContextSnapshot

enum class BriefingType {
    MORNING,
    EVENING
}

enum class BriefingCategory {
    OVERDUE_TODOS,
    CALENDAR,
    REMINDERS,
    WEATHER,
    DEVICE,
    TODOS
}

data class BriefingCalendarItem(
    val title: String,
    val startTimeFormatted: String? = null,
    val minutesUntil: Int? = null
)

data class BriefingTodoItem(
    val title: String,
    val isOverdue: Boolean = false
)

data class BriefingReminderItem(
    val title: String,
    val timeFormatted: String? = null
)

data class BriefingWeatherInfo(
    val tempC: Double? = null,
    val summary: String? = null
)

data class BriefingSection(
    val category: BriefingCategory,
    val priority: Int,
    val title: String,
    val lines: List<String>
)

data class BriefingContent(
    val type: BriefingType,
    val headline: String,
    val sections: List<BriefingSection>,
    val fallbackText: String
)

/**
 * Pure Kotlin composer that turns a [ContextSnapshot] and structured domain items
 * into a prioritized [BriefingContent] without calling any LLM.
 */
object BriefingComposer {

    fun compose(
        type: BriefingType,
        snapshot: ContextSnapshot,
        calendarEvents: List<BriefingCalendarItem> = emptyList(),
        todos: List<BriefingTodoItem> = emptyList(),
        reminders: List<BriefingReminderItem> = emptyList(),
        weather: BriefingWeatherInfo? = null,
        addressTitle: String = "anh"
    ): BriefingContent {
        val sections = mutableListOf<BriefingSection>()

        val overdueTodos = todos.filter { it.isOverdue && it.title.isNotBlank() }
        val openTodos = todos.filter { !it.isOverdue && it.title.isNotBlank() }
        val validEvents = calendarEvents.filter { it.title.isNotBlank() }
        val validReminders = reminders.filter { it.title.isNotBlank() }

        // Priority 1: Overdue todos (highest urgency)
        if (overdueTodos.isNotEmpty()) {
            sections += BriefingSection(
                category = BriefingCategory.OVERDUE_TODOS,
                priority = 1,
                title = "Việc quá hạn",
                lines = overdueTodos.take(5).map { it.title.trim() }
            )
        } else if ((snapshot.overdueTodoCount ?: 0) > 0) {
            val count = snapshot.overdueTodoCount ?: 0
            sections += BriefingSection(
                category = BriefingCategory.OVERDUE_TODOS,
                priority = 1,
                title = "Việc quá hạn",
                lines = listOf("$count việc quá hạn")
            )
        }

        // Priority 2: Calendar events
        if (validEvents.isNotEmpty()) {
            sections += BriefingSection(
                category = BriefingCategory.CALENDAR,
                priority = 2,
                title = if (type == BriefingType.MORNING) "Lịch hôm nay" else "Lịch sắp tới",
                lines = validEvents.take(5).map { event ->
                    when {
                        !event.startTimeFormatted.isNullOrBlank() -> "${event.startTimeFormatted} - ${event.title.trim()}"
                        event.minutesUntil != null -> "còn ${event.minutesUntil.coerceAtLeast(0)} phút - ${event.title.trim()}"
                        else -> event.title.trim()
                    }
                }
            )
        } else if (snapshot.nextEvent != null) {
            val next = snapshot.nextEvent
            val mins = next.minutesUntil.coerceAtLeast(0)
            val label = if (next.title.isNotBlank()) "${next.title.trim()} (còn $mins phút)" else "Sự kiện sau $mins phút"
            sections += BriefingSection(
                category = BriefingCategory.CALENDAR,
                priority = 2,
                title = "Lịch kế tiếp",
                lines = listOf(label)
            )
        }

        // Priority 3: Upcoming reminders
        if (validReminders.isNotEmpty()) {
            sections += BriefingSection(
                category = BriefingCategory.REMINDERS,
                priority = 3,
                title = "Nhắc nhở",
                lines = validReminders.take(5).map { r ->
                    if (!r.timeFormatted.isNullOrBlank()) "${r.timeFormatted} - ${r.title.trim()}" else r.title.trim()
                }
            )
        } else if ((snapshot.upcomingRemindersCount2h ?: 0) > 0) {
            val count = snapshot.upcomingRemindersCount2h ?: 0
            sections += BriefingSection(
                category = BriefingCategory.REMINDERS,
                priority = 3,
                title = "Nhắc nhở",
                lines = listOf("$count nhắc nhở trong 2 giờ tới")
            )
        }

        // Priority 4: Cached weather
        val tempC = weather?.tempC ?: snapshot.weatherTempC
        val summary = weather?.summary?.takeIf { it.isNotBlank() } ?: snapshot.weatherSummary?.takeIf { it.isNotBlank() }
        if (tempC != null || summary != null) {
            val weatherLine = when {
                tempC != null && summary != null -> "${tempC.toInt()}°C, ${summary.trim()}"
                tempC != null -> "${tempC.toInt()}°C"
                else -> summary!!.trim()
            }
            sections += BriefingSection(
                category = BriefingCategory.WEATHER,
                priority = 4,
                title = "Thời tiết",
                lines = listOf(weatherLine)
            )
        }

        // Priority 5: Open (non-overdue) todos
        if (openTodos.isNotEmpty()) {
            sections += BriefingSection(
                category = BriefingCategory.TODOS,
                priority = 5,
                title = "Việc cần làm",
                lines = openTodos.take(5).map { it.title.trim() }
            )
        }

        // Priority 6: Notable low battery
        val battery = snapshot.batteryPercent
        if (battery != null && battery <= 20 && snapshot.isCharging != true) {
            sections += BriefingSection(
                category = BriefingCategory.DEVICE,
                priority = 6,
                title = "Thiết bị",
                lines = listOf("Pin còn $battery%")
            )
        }

        val sorted = sections.sortedBy { it.priority }
        val headline = if (type == BriefingType.MORNING) {
            "Bản tin sáng"
        } else {
            "Tóm tắt cuối ngày"
        }

        val fallbackText = buildFallbackText(type, sorted, addressTitle)
        return BriefingContent(
            type = type,
            headline = headline,
            sections = sorted,
            fallbackText = fallbackText
        )
    }

    private fun buildFallbackText(
        type: BriefingType,
        sections: List<BriefingSection>,
        addressTitle: String
    ): String {
        val greeting = if (type == BriefingType.MORNING) {
            "Chào buổi sáng $addressTitle."
        } else {
            "Tóm tắt cuối ngày cho $addressTitle."
        }

        if (sections.isEmpty()) {
            return if (type == BriefingType.MORNING) {
                "$greeting Hôm nay $addressTitle chưa có lịch, việc cần làm hay nhắc nhở nào."
            } else {
                "$greeting Hôm nay $addressTitle không còn mục tồn đọng nào cần lưu ý."
            }
        }

        val sentences = sections.take(3).map { section ->
            when (section.category) {
                BriefingCategory.OVERDUE_TODOS ->
                    "Có ${section.lines.size} việc quá hạn, nổi bật là ${section.lines.first()}."
                BriefingCategory.CALENDAR ->
                    if (section.lines.size == 1) {
                        "Lịch kế tiếp: ${section.lines.first()}."
                    } else {
                        "Có ${section.lines.size} sự kiện lịch, gần nhất là ${section.lines.first()}."
                    }
                BriefingCategory.REMINDERS ->
                    if (section.lines.size == 1) {
                        "Có nhắc nhở: ${section.lines.first()}."
                    } else {
                        "Có ${section.lines.size} nhắc nhở, gần nhất là ${section.lines.first()}."
                    }
                BriefingCategory.WEATHER ->
                    "Thời tiết hiện tại ${section.lines.first()}."
                BriefingCategory.TODOS ->
                    "Có ${section.lines.size} việc cần làm, đầu tiên là ${section.lines.first()}."
                BriefingCategory.DEVICE ->
                    "Lưu ý thiết bị: ${section.lines.first()}."
            }
        }

        return (listOf(greeting) + sentences).joinToString(" ")
    }
}
