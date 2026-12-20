package com.jarvis.mobile.domain.workflow

data class WorkflowStep(
    val id: String,
    val toolName: String,
    val args: String = "{}",
    val condition: String? = null,
    val nextStepIdIfTrue: String? = null,
    val nextStepIdIfFalse: String? = null
)
