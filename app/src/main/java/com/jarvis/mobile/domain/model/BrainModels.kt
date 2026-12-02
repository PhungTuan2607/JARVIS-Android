
package com.jarvis.mobile.domain.model

import com.jarvis.mobile.domain.model.ChatMessage

data class UserInput(
    val text: String,
    val history: List<ChatMessage> = emptyList(),
    val speakerScore: Float = 1.0f,
    val isOwner: Boolean = true,
    val source: String = "UI"
)

data class BrainReply(
    val text: String,
    val executedTools: List<String> = emptyList()
)
