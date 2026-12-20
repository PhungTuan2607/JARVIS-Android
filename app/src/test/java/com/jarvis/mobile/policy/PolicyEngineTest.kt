package com.jarvis.mobile.policy

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class PolicyEngineTest {

    private lateinit var policyEngine: PolicyEngine

    @Before
    fun setup() {
        policyEngine = PolicyEngine()
    }

    @Test
    fun unknownToolIsDenied() {
        val decision = policyEngine.evaluate("unknown_tool")
        assertEquals(Decision.DENY, decision)
    }

    @Test
    fun level0ToolsAreAllowed() {
        val weatherDecision = policyEngine.evaluate("get_weather", isOwner = true)
        assertEquals(Decision.ALLOW, weatherDecision)

        val listTodosDecision = policyEngine.evaluate("list_todos", isOwner = true)
        assertEquals(Decision.ALLOW, listTodosDecision)

        val recallDecision = policyEngine.evaluate("recall", isOwner = true)
        assertEquals(Decision.ALLOW, recallDecision)
    }

    @Test
    fun level1ToolsAreAllowed() {
        val addTodoDecision = policyEngine.evaluate("add_todo", isOwner = true)
        assertEquals(Decision.ALLOW, addTodoDecision)

        val rememberDecision = policyEngine.evaluate("remember", isOwner = true)
        assertEquals(Decision.ALLOW, rememberDecision)
    }

    @Test
    fun forgetMemoryWithoutConfirmationRequiresConfirmation() {
        val decision = policyEngine.evaluate("forget_memory", isOwner = true, isConfirmedArg = false, hasSessionConfirmation = false)
        assertEquals(Decision.CONFIRM_REQUIRED, decision)
    }

    @Test
    fun forgetMemoryWithConfirmedTrueButNoSessionConfirmationRequiresConfirmation() {
        val decision = policyEngine.evaluate("forget_memory", isOwner = true, isConfirmedArg = true, hasSessionConfirmation = false)
        assertEquals(Decision.CONFIRM_REQUIRED, decision)
    }

    @Test
    fun forgetMemoryWithConfirmedTrueAndSessionConfirmationIsAllowed() {
        val decision = policyEngine.evaluate("forget_memory", isOwner = true, isConfirmedArg = true, hasSessionConfirmation = true)
        assertEquals(Decision.ALLOW, decision)
    }

    @Test
    fun listRemindersAndCancelReminderRiskLevels() {
        assertEquals(RiskLevel.LEVEL_0_VIEW, policyEngine.getRiskLevel("list_reminders"))
        assertEquals(RiskLevel.LEVEL_1_MILD, policyEngine.getRiskLevel("cancel_reminder"))
        assertEquals(RiskLevel.LEVEL_2_SENSITIVE, policyEngine.getRiskLevel("read_health_summary"))
        assertEquals(RiskLevel.LEVEL_3_HIGH, policyEngine.getRiskLevel("wipe_data"))
    }

    @Test
    fun healthConnectToolPolicyEvaluation() {
        // Personal data check
        assertEquals(true, policyEngine.isPersonalDataTool("read_health_summary"))

        // Guest / Non-owner -> DENY
        val guestDecision = policyEngine.evaluateWithSpeakerVerification(
            toolName = "read_health_summary",
            similarityScore = 0f,
            isOwner = false
        )
        assertEquals(Decision.DENY, guestDecision)

        // Owner without confirmation -> CONFIRM_REQUIRED
        val ownerUnconfirmed = policyEngine.evaluateWithSpeakerVerification(
            toolName = "read_health_summary",
            similarityScore = 1.0f,
            isOwner = true,
            hasSessionConfirmation = false
        )
        assertEquals(Decision.CONFIRM_REQUIRED, ownerUnconfirmed)

        // Owner with confirmation -> ALLOW
        val ownerConfirmed = policyEngine.evaluateWithSpeakerVerification(
            toolName = "read_health_summary",
            similarityScore = 1.0f,
            isOwner = true,
            hasSessionConfirmation = true
        )
        assertEquals(Decision.ALLOW, ownerConfirmed)
    }

    @Test
    fun level3ToolsRequireTwoFactor() {
        assertEquals(RiskLevel.LEVEL_3_HIGH, policyEngine.getRiskLevel("wipe_data"))
        assertEquals(RiskLevel.LEVEL_3_HIGH, policyEngine.getRiskLevel("delete_all_memories"))

        // Unverified owner -> TWO_FACTOR
        val unverifiedDecision = policyEngine.evaluateWithSpeakerVerification(
            toolName = "wipe_data",
            similarityScore = 1.0f,
            isOwner = true,
            isPinVerified = false
        )
        assertEquals(Decision.TWO_FACTOR, unverifiedDecision)

        // Verified owner (isPinVerified = true) -> ALLOW
        val verifiedDecision = policyEngine.evaluateWithSpeakerVerification(
            toolName = "wipe_data",
            similarityScore = 1.0f,
            isOwner = true,
            isPinVerified = true
        )
        assertEquals(Decision.ALLOW, verifiedDecision)

        // Non-owner -> DENY
        val guestDecision = policyEngine.evaluateWithSpeakerVerification(
            toolName = "wipe_data",
            similarityScore = 1.0f,
            isOwner = false,
            isPinVerified = true
        )
        assertEquals(Decision.DENY, guestDecision)
    }

    @Test
    fun nonOwnerAccessControl() {
        // Level 0 non-personal tool allowed for guest
        val weatherDecision = policyEngine.evaluateWithSpeakerVerification(
            toolName = "get_weather",
            similarityScore = 0f,
            isOwner = false
        )
        assertEquals(Decision.ALLOW, weatherDecision)

        // Level 0 personal tool DENIED for guest
        val notesDecision = policyEngine.evaluateWithSpeakerVerification(
            toolName = "list_notes",
            similarityScore = 0f,
            isOwner = false
        )
        assertEquals(Decision.DENY, notesDecision)

        // Level 1 tool DENIED for guest
        val addTodoDecision = policyEngine.evaluateWithSpeakerVerification(
            toolName = "add_todo",
            similarityScore = 0f,
            isOwner = false
        )
        assertEquals(Decision.DENY, addTodoDecision)
    }

    @Test
    fun unauthenticatedDefaultsAreFailClosed() {
        assertEquals(Decision.DENY, policyEngine.evaluate("list_notes"))
        assertEquals(Decision.DENY, policyEngine.evaluate("add_todo"))
        assertEquals(Decision.ALLOW, policyEngine.evaluate("get_weather"))
    }

    @Test
    fun ownerCommandsAllowedAndDestructiveRequireConfirmation() {
        // Owner Level 0 & Level 1 tools -> ALLOW
        assertEquals(Decision.ALLOW, policyEngine.evaluateWithSpeakerVerification("set_reminder", 1.0f, isOwner = true))
        assertEquals(Decision.ALLOW, policyEngine.evaluateWithSpeakerVerification("remember", 1.0f, isOwner = true))
        assertEquals(Decision.ALLOW, policyEngine.evaluateWithSpeakerVerification("list_notes", 1.0f, isOwner = true))
        assertEquals(Decision.ALLOW, policyEngine.evaluateWithSpeakerVerification("list_todos", 1.0f, isOwner = true))
        assertEquals(Decision.ALLOW, policyEngine.evaluateWithSpeakerVerification("add_note", 1.0f, isOwner = true))

        // Owner Level 2 Destructive tools (delete_todo, forget_memory) -> CONFIRM_REQUIRED when unconfirmed, ALLOW when confirmed
        assertEquals(Decision.CONFIRM_REQUIRED, policyEngine.evaluateWithSpeakerVerification("delete_todo", 1.0f, isOwner = true, hasSessionConfirmation = false))
        assertEquals(Decision.ALLOW, policyEngine.evaluateWithSpeakerVerification("delete_todo", 1.0f, isOwner = true, hasSessionConfirmation = true))
        assertEquals(Decision.CONFIRM_REQUIRED, policyEngine.evaluateWithSpeakerVerification("forget_memory", 1.0f, isOwner = true, hasSessionConfirmation = false))
        assertEquals(Decision.ALLOW, policyEngine.evaluateWithSpeakerVerification("forget_memory", 1.0f, isOwner = true, hasSessionConfirmation = true))
    }

    @Test
    fun fullPermissionMatrixTestUserLevelsAndRiskLevels() {
        // 1. Owner tests
        // Level 0 non-personal -> ALLOW
        assertEquals(Decision.ALLOW, policyEngine.evaluateWithSpeakerVerification("get_current_time", 0.9f, isOwner = true))
        // Level 0 personal -> ALLOW
        assertEquals(Decision.ALLOW, policyEngine.evaluateWithSpeakerVerification("list_todos", 0.9f, isOwner = true))
        // Level 1 -> ALLOW
        assertEquals(Decision.ALLOW, policyEngine.evaluateWithSpeakerVerification("add_todo", 0.9f, isOwner = true))
        // Level 2 -> CONFIRM_REQUIRED (without session confirmation)
        assertEquals(Decision.CONFIRM_REQUIRED, policyEngine.evaluateWithSpeakerVerification("forget_memory", 0.9f, isOwner = true, hasSessionConfirmation = false))
        // Level 2 -> ALLOW (with session confirmation)
        assertEquals(Decision.ALLOW, policyEngine.evaluateWithSpeakerVerification("forget_memory", 0.9f, isOwner = true, hasSessionConfirmation = true))

        // 2. Non-Owner (Guest/Stranger) tests
        // Level 0 non-personal -> ALLOW
        assertEquals(Decision.ALLOW, policyEngine.evaluateWithSpeakerVerification("get_weather", 0.0f, isOwner = false))
        // Level 0 personal -> DENY
        assertEquals(Decision.DENY, policyEngine.evaluateWithSpeakerVerification("list_notes", 0.0f, isOwner = false))
        // Level 1 -> DENY
        assertEquals(Decision.DENY, policyEngine.evaluateWithSpeakerVerification("remember", 0.0f, isOwner = false))
        // Level 2 -> DENY
        assertEquals(Decision.DENY, policyEngine.evaluateWithSpeakerVerification("delete_todo", 0.0f, isOwner = false))
    }
}
