package com.jarvis.mobile.domain.model

import java.util.UUID

enum class StepStatus {
    PENDING,
    RUNNING,
    SUCCESS,
    FAILED,
    NEEDS_RECONCILIATION
}

data class AgentStep(
    val id: String = UUID.randomUUID().toString(),
    val toolName: String,
    val args: Map<String, Any?> = emptyMap(),
    val preconditions: List<String> = emptyList(),
    val postconditions: List<String> = emptyList(),
    val status: StepStatus = StepStatus.PENDING,
    val result: String? = null
)

data class AgentPlan(
    val goal: String,
    val steps: List<AgentStep> = emptyList(),
    val currentStepIndex: Int = 0,
    val attempts: Int = 0
)
