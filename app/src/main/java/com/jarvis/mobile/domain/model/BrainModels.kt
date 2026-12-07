
package com.jarvis.mobile.domain.model

import com.jarvis.mobile.domain.model.ChatMessage

data class UserInput(
    val text: String,
    val history: List<ChatMessage> = emptyList(),
    val speakerScore: Float = 1.0f,
    // Authentication is established by the caller (for example, the voice
    // verification/session layer). An input is never trusted as owner by
    // default.
    val isOwner: Boolean = false,
    val source: String = "UI"
)

data class BrainReply(
    val text: String,
    val executedTools: List<String> = emptyList(),
    val isError: Boolean = false,
    val requiresConfirmation: Boolean = false,
    val pendingActionName: String? = null
)
