package com.jarvis.mobile.policy

enum class RiskLevel(val code: Int) {
    LEVEL_0_VIEW(0),
    LEVEL_1_MILD(1),
    LEVEL_2_SENSITIVE(2),
    LEVEL_3_HIGH(3),
    LEVEL_4_BLOCKED(4)
}

enum class Decision {
    ALLOW,
    CONFIRM_REQUIRED,
    TWO_FACTOR,
    DENY
}

/**
 * Authorization & Policy Engine for J.A.R.V.I.S.
 * Evaluates tool risk levels, speaker verification confidence scores, and PIN/Biometrics requirements.
 */
class PolicyEngine {

    companion object {
        private val TOOL_RISK_MAP = mapOf(
            "web_search" to RiskLevel.LEVEL_0_VIEW,
            "knowledge_search" to RiskLevel.LEVEL_0_VIEW,
            "get_system_health" to RiskLevel.LEVEL_0_VIEW,
            "list_improvement_proposals" to RiskLevel.LEVEL_0_VIEW,
            "report_missing_capability" to RiskLevel.LEVEL_0_VIEW,
            "execute_long_task" to RiskLevel.LEVEL_0_VIEW,
            "read_notifications" to RiskLevel.LEVEL_1_MILD,
            "list_workflows" to RiskLevel.LEVEL_0_VIEW,
            "create_workflow" to RiskLevel.LEVEL_2_SENSITIVE,
            "create_workflow_graph" to RiskLevel.LEVEL_2_SENSITIVE,
            "delete_workflow" to RiskLevel.LEVEL_2_SENSITIVE,
            "list_automations" to RiskLevel.LEVEL_0_VIEW,
            "create_automation" to RiskLevel.LEVEL_2_SENSITIVE,
            "delete_automation" to RiskLevel.LEVEL_2_SENSITIVE,
            "list_proactive_rules" to RiskLevel.LEVEL_0_VIEW,
            "create_proactive_rule" to RiskLevel.LEVEL_1_MILD,
            "delete_proactive_rule" to RiskLevel.LEVEL_2_SENSITIVE,
            "get_weather" to RiskLevel.LEVEL_0_VIEW,
            "get_briefing" to RiskLevel.LEVEL_0_VIEW,
            "get_current_time" to RiskLevel.LEVEL_0_VIEW,
            "get_current_location" to RiskLevel.LEVEL_0_VIEW,
            "get_battery_status" to RiskLevel.LEVEL_0_VIEW,
            "get_device_info" to RiskLevel.LEVEL_0_VIEW,
            "list_todos" to RiskLevel.LEVEL_0_VIEW,
            "list_notes" to RiskLevel.LEVEL_0_VIEW,
            "list_reminders" to RiskLevel.LEVEL_0_VIEW,
            "recall" to RiskLevel.LEVEL_0_VIEW,
            "recall_by_type" to RiskLevel.LEVEL_0_VIEW,
            "add_todo" to RiskLevel.LEVEL_1_MILD,
            "add_note" to RiskLevel.LEVEL_1_MILD,
            "update_note" to RiskLevel.LEVEL_1_MILD,
            "delete_note" to RiskLevel.LEVEL_2_SENSITIVE,
            "add_vocabulary" to RiskLevel.LEVEL_1_MILD,
            "list_vocabulary" to RiskLevel.LEVEL_0_VIEW,
            "remember" to RiskLevel.LEVEL_1_MILD,
            "complete_todo" to RiskLevel.LEVEL_1_MILD,
            "set_reminder" to RiskLevel.LEVEL_1_MILD,
            "cancel_reminder" to RiskLevel.LEVEL_1_MILD,
            "set_alarm" to RiskLevel.LEVEL_1_MILD,
            "set_timer" to RiskLevel.LEVEL_1_MILD,
            "toggle_flashlight" to RiskLevel.LEVEL_1_MILD,
            "toggle_setting" to RiskLevel.LEVEL_1_MILD,
            "control_media" to RiskLevel.LEVEL_1_MILD,
            "bixby_system_action" to RiskLevel.LEVEL_1_MILD,
            "set_channel_volume" to RiskLevel.LEVEL_1_MILD,
            "set_brightness" to RiskLevel.LEVEL_1_MILD,
            "read_screen_content" to RiskLevel.LEVEL_1_MILD,
            "analyze_screen" to RiskLevel.LEVEL_1_MILD,
            "list_quick_commands" to RiskLevel.LEVEL_0_VIEW,
            "run_quick_command" to RiskLevel.LEVEL_1_MILD,
            "save_quick_command" to RiskLevel.LEVEL_1_MILD,
            "delete_quick_command" to RiskLevel.LEVEL_2_SENSITIVE,
            "reply_notification" to RiskLevel.LEVEL_2_SENSITIVE,
            "send_message" to RiskLevel.LEVEL_2_SENSITIVE,
            "open_app" to RiskLevel.LEVEL_1_MILD,
            "open_and_search" to RiskLevel.LEVEL_1_MILD,
            "search_in_app" to RiskLevel.LEVEL_1_MILD,
            "run_automation" to RiskLevel.LEVEL_1_MILD,
            "automate_device" to RiskLevel.LEVEL_1_MILD,
            "set_voice" to RiskLevel.LEVEL_1_MILD,
            "find_contact" to RiskLevel.LEVEL_1_MILD,
            "get_events" to RiskLevel.LEVEL_1_MILD,
            "forget_memory" to RiskLevel.LEVEL_2_SENSITIVE,
            "delete_todo" to RiskLevel.LEVEL_2_SENSITIVE,
            "place_call" to RiskLevel.LEVEL_2_SENSITIVE,
            "send_email" to RiskLevel.LEVEL_2_SENSITIVE,
            "create_event" to RiskLevel.LEVEL_2_SENSITIVE,
            "delete_calendar_event" to RiskLevel.LEVEL_2_SENSITIVE,
            "update_event" to RiskLevel.LEVEL_2_SENSITIVE,
            "read_health_summary" to RiskLevel.LEVEL_2_SENSITIVE,
            "wipe_data" to RiskLevel.LEVEL_3_HIGH,
            "delete_all_memories" to RiskLevel.LEVEL_3_HIGH,
            "export_master_key" to RiskLevel.LEVEL_3_HIGH,
            "test_biometric_action" to RiskLevel.LEVEL_3_HIGH
        )

        private val PERSONAL_DATA_TOOLS = setOf(
            "list_notes",
            "add_note",
            "update_note",
            "delete_note",
            "list_todos",
            "list_reminders",
            "recall",
            "recall_by_type",
            "remember",
            "forget_memory",
            "delete_todo",
            "read_notifications",
            "find_contact",
            "get_events",
            "create_event",
            "update_event",
            "delete_calendar_event",
            "send_message",
            "reply_notification",
            "place_call",
            "send_email",
            "read_health_summary",
            "wipe_data",
            "delete_all_memories",
            "export_master_key",
            "test_biometric_action"
        )
    }

    fun getRiskLevel(toolName: String): RiskLevel? {
        return TOOL_RISK_MAP[toolName]
    }

    fun isPersonalDataTool(toolName: String): Boolean {
        return PERSONAL_DATA_TOOLS.contains(toolName)
    }

    fun evaluateWithSpeakerVerification(
        toolName: String,
        similarityScore: Float,
        isOwner: Boolean = false,
        isPinVerified: Boolean = false,
        isConfirmedArg: Boolean = false,
        hasSessionConfirmation: Boolean = false
    ): Decision {
        val riskLevel = TOOL_RISK_MAP[toolName] ?: return Decision.DENY
        val isPersonal = isPersonalDataTool(toolName)

        // Non-owner (isOwner = false): Only Level 0 non-personal tools allowed
        if (!isOwner) {
            if (riskLevel == RiskLevel.LEVEL_0_VIEW && !isPersonal) {
                return Decision.ALLOW
            }
            return Decision.DENY
        }

        // Low speaker confidence (< 0.75) attempting personal data -> Elevated requirement (PIN / Biometric)
        if (isPersonal && similarityScore < 0.75f && !isPinVerified) {
            return Decision.CONFIRM_REQUIRED
        }

        return when (riskLevel) {
            RiskLevel.LEVEL_0_VIEW,
            RiskLevel.LEVEL_1_MILD -> Decision.ALLOW

            RiskLevel.LEVEL_2_SENSITIVE -> {
                if (hasSessionConfirmation || isPinVerified) {
                    Decision.ALLOW
                } else {
                    Decision.CONFIRM_REQUIRED
                }
            }

            RiskLevel.LEVEL_3_HIGH -> {
                if (isPinVerified) {
                    Decision.ALLOW
                } else {
                    Decision.TWO_FACTOR
                }
            }

            RiskLevel.LEVEL_4_BLOCKED -> Decision.DENY
        }
    }

    fun evaluate(
        toolName: String,
        isOwner: Boolean = false,
        isConfirmedArg: Boolean = false,
        hasSessionConfirmation: Boolean = false
    ): Decision {
        return evaluateWithSpeakerVerification(
            toolName = toolName,
            similarityScore = 1.0f,
            isOwner = isOwner,
            isConfirmedArg = isConfirmedArg,
            hasSessionConfirmation = hasSessionConfirmation
        )
    }
}
