package com.jarvis.mobile.domain.model

data class ChatMessage(
    val id: Long,
    val fromUser: Boolean,
    val text: String,
    val time: Long = 0L
)
