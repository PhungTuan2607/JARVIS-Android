package com.jarvis.mobile.brain

import com.jarvis.mobile.domain.brain.ToolDef
import java.util.Locale

/**
 * Domain-based dynamic tool selector to reduce prompt token bloat and improve
 * LLM tool-calling accuracy by keeping only Core tools + relevant domain groups.
 */
object DynamicToolSelector {

    val CORE_TOOLS: Set<String> = setOf(
        "get_current_time",
        "remember",
        "recall",
        "recall_by_type",
        "knowledge_search",
        "web_search",
        "end_conversation",
        "report_missing_capability"
    )

    private data class ToolDomain(
        val keywords: Set<String>,
        val tools: Set<String>
    )

    private val DOMAINS: List<ToolDomain> = listOf(
        ToolDomain(
            keywords = setOf(
                "nhắc", "nhac", "lịch", "lich", "hẹn", "hen", "báo thức", "bao thuc",
                "hẹn giờ", "hen gio", "timer", "alarm", "event", "reminder", "todo",
                "việc", "viec", "danh sách", "mai", "hôm nay", "giờ", "phút", "sáng", "chiều", "tối"
            ),
            tools = setOf(
                "set_reminder", "cancel_reminder", "list_reminders",
                "set_alarm", "set_timer",
                "add_todo", "complete_todo", "delete_todo", "list_todos",
                "create_event", "get_events", "update_event", "delete_calendar_event"
            )
        ),
        ToolDomain(
            keywords = setOf(
                "ghi chú", "ghi chu", "note", "lưu", "luu", "nhớ", "nho", "tài liệu", "tai lieu", "từ vựng"
            ),
            tools = setOf(
                "add_note", "save_note", "list_notes", "update_note", "delete_note",
                "add_vocabulary", "list_vocabulary", "forget_memory"
            )
        ),
        ToolDomain(
            keywords = setOf(
                "màn hình", "man hinh", "dịch", "dich", "tóm tắt", "tom tat", "đọc màn",
                "screen", "translate", "summarize", "bấm", "vuốt", "cuộn", "chụp", "tự động hóa"
            ),
            tools = setOf(
                "read_screen_content", "analyze_screen", "run_automation", "automate_device"
            )
        ),
        ToolDomain(
            keywords = setOf(
                "mở", "mo", "ứng dụng", "app", "tìm trong", "youtube", "chrome", "facebook",
                "nhạc", "nhac", "phát", "dừng", "bật", "tắt", "âm lượng", "độ sáng", "đèn pin",
                "wifi", "bluetooth", "volume", "brightness", "flashlight", "media", "pin", "hệ thống"
            ),
            tools = setOf(
                "open_app", "open_and_search", "search_in_app",
                "control_media", "toggle_flashlight", "toggle_setting",
                "bixby_system_action", "set_channel_volume", "set_brightness", "set_voice"
            )
        ),
        ToolDomain(
            keywords = setOf(
                "gọi", "goi", "call", "điện thoại", "liên hệ", "nhắn", "nhan", "tin nhắn",
                "thông báo", "thong bao", "trả lời", "email", "mail", "zalo", "sms", "messenger"
            ),
            tools = setOf(
                "find_contact", "place_call", "send_email",
                "read_notifications", "reply_notification", "send_message"
            )
        ),
        ToolDomain(
            keywords = setOf(
                "sức khỏe", "suc khoe", "bước chân", "nhịp tim", "giấc ngủ", "health", "sleep", "heart"
            ),
            tools = setOf("read_health_summary")
        ),
        ToolDomain(
            keywords = setOf(
                "tự động", "tu dong", "quy trình", "workflow", "lệnh nhanh", "routine",
                "quy tắc", "rule", "pin yếu", "mất mạng", "nghiên cứu", "báo cáo"
            ),
            tools = setOf(
                "create_automation", "list_automations", "delete_automation",
                "create_workflow", "create_workflow_graph", "delete_workflow",
                "create_proactive_rule", "list_proactive_rules", "delete_proactive_rule",
                "list_quick_commands", "run_quick_command", "save_quick_command", "delete_quick_command",
                "execute_long_task"
            )
        ),
        ToolDomain(
            keywords = setOf("thời tiết", "thoi tiet", "mưa", "nắng", "nhiệt độ", "weather"),
            tools = setOf("get_weather")
        ),
        ToolDomain(
            keywords = setOf("bản tin", "ban tin", "tóm tắt hôm nay", "hôm nay có gì", "briefing"),
            tools = setOf("get_briefing")
        )
    )

    /**
     * Selects core tools plus any domain whose keywords match [userQuery].
     * If [userQuery] is blank or matches no domain (ambiguous/general request),
     * returns all tools unchanged so capability is never accidentally dropped.
     */
    fun selectTools(
        userQuery: String,
        allTools: List<ToolDef>,
        maxTools: Int = 24
    ): List<ToolDef> {
        if (allTools.isEmpty()) return allTools
        val normalized = userQuery.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return allTools

        val selectedNames = LinkedHashSet<String>()
        selectedNames.addAll(CORE_TOOLS)

        var matchedDomainCount = 0
        for (domain in DOMAINS) {
            if (domain.keywords.any { kw -> normalized.contains(kw) }) {
                selectedNames.addAll(domain.tools)
                matchedDomainCount++
            }
        }

        if (matchedDomainCount == 0) {
            return allTools
        }

        val filtered = allTools.filter { it.name in selectedNames }
        return if (filtered.isEmpty()) allTools else filtered.take(maxTools.coerceAtLeast(CORE_TOOLS.size))
    }
}
