package com.jarvis.mobile.domain.repository

import com.jarvis.mobile.data.local.entity.SessionEntity
import com.jarvis.mobile.domain.model.ChatMessage
import com.jarvis.mobile.domain.model.QuickCall
import com.jarvis.mobile.domain.model.SessionPreview
import com.jarvis.mobile.domain.model.SessionSummary
import kotlinx.coroutines.flow.StateFlow

interface ChatRepository {
    data class CleanupResult(
        val deletedSessions: Int,
        val deletedQuickCalls: Int,
        val deletedMessages: Int,
        val deletedLogs: Int
    )

    companion object {
        const val DEFAULT_SESSION_TITLE = "Đoạn chat mới"
        const val SESSION_INACTIVITY_MS = 30L * 60 * 1000 // 30 minutes
        const val THIRTY_DAYS_MS = 30L * 24 * 60 * 60 * 1000 // 30 days
        const val TWENTY_FOUR_HOURS_MS = 24L * 60 * 60 * 1000 // 24 hours
    }

    /** Increments whenever the active session changes (new, resumed, deleted, or expired). */
    val sessionVersion: StateFlow<Long>

    suspend fun getOrCreateActiveSession(now: Long = System.currentTimeMillis()): SessionEntity
    suspend fun startNewSession(): SessionSummary
    suspend fun addMessageOrQuickCall(
        question: String,
        answer: String,
        isForeground: Boolean,
        now: Long = System.currentTimeMillis()
    )
    suspend fun getActiveSessionMessages(): List<ChatMessage>
    suspend fun getRecentActiveMessages(limit: Int = 10, now: Long = System.currentTimeMillis()): List<ChatMessage>
    suspend fun getAllSessions(searchQuery: String = ""): List<SessionSummary>
    suspend fun getRecentQuickCalls(): List<QuickCall>
    suspend fun getSessionPreview(sessionId: Long): SessionPreview?
    suspend fun resumeSession(sessionId: Long): List<ChatMessage>
    suspend fun renameSession(sessionId: Long, newTitle: String)
    suspend fun deleteSession(sessionId: Long)
    suspend fun cleanupExpiredData(now: Long = System.currentTimeMillis()): CleanupResult
    suspend fun updateMemory(key: String, newValue: String, type: String = "fact", source: String = "user_stated")
    suspend fun deleteMemory(key: String, reason: String = "Xóa từ giao diện quản lý trí nhớ"): Int
}
