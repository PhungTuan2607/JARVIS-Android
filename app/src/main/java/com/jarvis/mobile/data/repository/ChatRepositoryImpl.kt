package com.jarvis.mobile.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.entity.ChatMessageEntity
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.MemoryEventEntity
import com.jarvis.mobile.data.local.entity.QuickCallEntity
import com.jarvis.mobile.data.local.entity.SessionEntity
import com.jarvis.mobile.domain.model.ChatMessage
import com.jarvis.mobile.domain.model.QuickCall
import com.jarvis.mobile.domain.model.SessionPreview
import com.jarvis.mobile.domain.model.SessionSummary
import com.jarvis.mobile.domain.repository.ChatRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ChatRepositoryImpl(
    private val db: JarvisDatabase
) : ChatRepository {
    companion object {
        const val DEFAULT_SESSION_TITLE = ChatRepository.DEFAULT_SESSION_TITLE
        const val SESSION_INACTIVITY_MS = ChatRepository.SESSION_INACTIVITY_MS
        const val THIRTY_DAYS_MS = ChatRepository.THIRTY_DAYS_MS
        const val TWENTY_FOUR_HOURS_MS = ChatRepository.TWENTY_FOUR_HOURS_MS

        fun computeFallbackTitle(question: String, currentTitle: String, titleGenerated: Boolean): String {
            if (titleGenerated || currentTitle != DEFAULT_SESSION_TITLE) return currentTitle
            val trimmed = question.trim()
            if (trimmed.isEmpty()) return currentTitle
            return if (trimmed.length > 25) trimmed.take(25) + "..." else trimmed
        }
    }

    private val sessionMutex = Mutex()
    private val _sessionVersion = MutableStateFlow(0L)
    override val sessionVersion: StateFlow<Long> = _sessionVersion.asStateFlow()

    @Volatile
    private var activeSessionId: Long? = null

    private fun bumpSessionVersion() {
        _sessionVersion.value = _sessionVersion.value + 1L
    }

    private suspend fun resolveActiveSessionLocked(now: Long): SessionEntity? {
        activeSessionId?.let { id ->
            val existing = db.chatDao().getSessionById(id)
            if (existing != null && existing.expiresAt > now && (now - existing.lastAt) < SESSION_INACTIVITY_MS) {
                return existing
            }
        }

        val latest = db.chatDao().getLatestSession()
        if (latest != null && latest.expiresAt > now && (now - latest.lastAt) < SESSION_INACTIVITY_MS) {
            if (activeSessionId != latest.id) {
                activeSessionId = latest.id
                bumpSessionVersion()
            }
            return latest
        }

        activeSessionId = null
        return null
    }

    private suspend fun getOrCreateActiveSessionLocked(now: Long): SessionEntity {
        resolveActiveSessionLocked(now)?.let { return it }

        val newSession = SessionEntity(
            title = DEFAULT_SESSION_TITLE,
            startedAt = now,
            lastAt = now,
            expiresAt = now + THIRTY_DAYS_MS,
            titleGenerated = false
        )
        val newId = db.chatDao().insertSession(newSession)
        val created = newSession.copy(id = newId)
        activeSessionId = newId
        bumpSessionVersion()
        return created
    }

    override suspend fun getOrCreateActiveSession(now: Long): SessionEntity = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            getOrCreateActiveSessionLocked(now)
        }
    }

    override suspend fun startNewSession(): SessionSummary = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            val now = System.currentTimeMillis()
            val newSession = SessionEntity(
                title = DEFAULT_SESSION_TITLE,
                startedAt = now,
                lastAt = now,
                expiresAt = now + THIRTY_DAYS_MS,
                titleGenerated = false
            )
            val newId = db.chatDao().insertSession(newSession)
            activeSessionId = newId
            bumpSessionVersion()
            SessionSummary(
                id = newId,
                title = newSession.title,
                preview = "",
                startedAt = now,
                lastAt = now,
                messageCount = 0,
                isCurrent = true,
                expiresAt = newSession.expiresAt
            )
        }
    }

    override suspend fun addMessageOrQuickCall(
        question: String,
        answer: String,
        isForeground: Boolean,
        now: Long
    ) = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            db.withTransaction {
                if (!isForeground) {
                    db.chatDao().insertQuickCall(
                        QuickCallEntity(
                            question = question,
                            answer = answer,
                            at = now
                        )
                    )
                }

                val session = getOrCreateActiveSessionLocked(now)
                val sessionId = session.id

                db.chatDao().insertMessage(
                    ChatMessageEntity(
                        sessionId = sessionId,
                        fromUser = true,
                        text = question,
                        time = now
                    )
                )
                db.chatDao().insertMessage(
                    ChatMessageEntity(
                        sessionId = sessionId,
                        fromUser = false,
                        text = answer,
                        time = now + 1
                    )
                )

                val newTitle = computeFallbackTitle(
                    question = question,
                    currentTitle = session.title,
                    titleGenerated = session.titleGenerated
                )

                val updatedSession = session.copy(
                    title = newTitle,
                    lastAt = now + 1,
                    expiresAt = (now + 1) + THIRTY_DAYS_MS
                )
                db.chatDao().updateSession(updatedSession)
            }
        }

        Log.i("ChatRepository", "addMessageOrQuickCall: isForeground=$isForeground, saved to messages+sessions")
        Unit
    }

    override suspend fun getActiveSessionMessages(): List<ChatMessage> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val session = sessionMutex.withLock { resolveActiveSessionLocked(now) } ?: return@withContext emptyList()
        val entities = db.chatDao().getMessagesForSession(session.id)
        entities.map {
            ChatMessage(
                id = it.id,
                fromUser = it.fromUser,
                text = it.text,
                time = it.time
            )
        }
    }

    override suspend fun getRecentActiveMessages(limit: Int, now: Long): List<ChatMessage> = withContext(Dispatchers.IO) {
        val session = sessionMutex.withLock { resolveActiveSessionLocked(now) } ?: return@withContext emptyList()
        db.chatDao().getRecentMessagesForSession(session.id, limit.coerceAtLeast(1))
            .reversed()
            .map {
                ChatMessage(
                    id = it.id,
                    fromUser = it.fromUser,
                    text = it.text,
                    time = it.time
                )
            }
    }

    override suspend fun getAllSessions(searchQuery: String): List<SessionSummary> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val currentSessionId = sessionMutex.withLock { resolveActiveSessionLocked(now)?.id }
        val rows = if (searchQuery.isBlank()) {
            db.chatDao().getSessionSummaries()
        } else {
            db.chatDao().searchSessionSummaries(searchQuery.trim())
        }

        rows.map { row ->
            val previewText = if (row.lastMessageText != null) {
                val prefix = if (row.lastMessageFromUser == true) "Bạn: " else "JARVIS: "
                prefix + row.lastMessageText
            } else ""

            SessionSummary(
                id = row.id,
                title = row.title,
                preview = previewText,
                startedAt = row.startedAt,
                lastAt = row.lastAt,
                messageCount = row.messageCount,
                isCurrent = (row.id == currentSessionId),
                expiresAt = row.expiresAt
            )
        }
    }

    override suspend fun getRecentQuickCalls(): List<QuickCall> = withContext(Dispatchers.IO) {
        val entities = db.chatDao().getRecentQuickCalls()
        entities.map {
            QuickCall(id = it.id, question = it.question, answer = it.answer, at = it.at)
        }
    }

    override suspend fun getSessionPreview(sessionId: Long): SessionPreview? = withContext(Dispatchers.IO) {
        val session = db.chatDao().getSessionById(sessionId) ?: return@withContext null
        val count = db.chatDao().getMessageCountForSession(sessionId)
        val lastMsg = db.chatDao().getLastMessageForSession(sessionId)
        val previewText = if (lastMsg != null) {
            val prefix = if (lastMsg.fromUser) "Bạn: " else "JARVIS: "
            prefix + lastMsg.text
        } else ""

        val summary = SessionSummary(
            id = session.id,
            title = session.title,
            preview = previewText,
            startedAt = session.startedAt,
            lastAt = session.lastAt,
            messageCount = count,
            isCurrent = (session.id == activeSessionId),
            expiresAt = session.expiresAt
        )

        val messages = db.chatDao().getMessagesForSession(sessionId).map {
            ChatMessage(id = it.id, fromUser = it.fromUser, text = it.text, time = it.time)
        }

        SessionPreview(session = summary, messages = messages)
    }

    override suspend fun resumeSession(sessionId: Long): List<ChatMessage> = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            val now = System.currentTimeMillis()
            val session = db.chatDao().getSessionById(sessionId) ?: return@withLock emptyList()
            val updated = session.copy(
                lastAt = now,
                expiresAt = now + THIRTY_DAYS_MS
            )
            db.chatDao().updateSession(updated)
            activeSessionId = sessionId
            bumpSessionVersion()

            val recentEntities = db.chatDao().getRecentMessagesForSession(sessionId, 20).reversed()
            recentEntities.map {
                ChatMessage(id = it.id, fromUser = it.fromUser, text = it.text, time = it.time)
            }
        }
    }

    override suspend fun renameSession(sessionId: Long, newTitle: String) = withContext(Dispatchers.IO) {
        val session = db.chatDao().getSessionById(sessionId) ?: return@withContext
        val updated = session.copy(
            title = newTitle.trim(),
            titleGenerated = true
        )
        db.chatDao().updateSession(updated)
    }

    override suspend fun deleteSession(sessionId: Long) = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            db.chatDao().deleteSession(sessionId)
            if (activeSessionId == sessionId) {
                activeSessionId = null
                bumpSessionVersion()
            }
        }
    }

    override suspend fun cleanupExpiredData(now: Long) = withContext(Dispatchers.IO) {
        val thirtyDaysAgo = now - THIRTY_DAYS_MS
        sessionMutex.withLock {
            val result = db.withTransaction {
                val activeExpired = activeSessionId?.let { id ->
                    val s = db.chatDao().getSessionById(id)
                    s != null && s.expiresAt <= now
                } ?: false

                val deletedMessages = db.chatDao().countMessagesInExpiredSessions(now)
                val deletedSessions = db.chatDao().deleteExpiredSessions(now)
                val deletedQuickCalls = db.chatDao().deleteOldQuickCalls(now - TWENTY_FOUR_HOURS_MS)
                val deletedLogs = db.logDao().deleteOldLogs(thirtyDaysAgo)

                if (activeExpired) {
                    activeSessionId = null
                    bumpSessionVersion()
                }

                ChatRepository.CleanupResult(
                    deletedSessions = deletedSessions,
                    deletedQuickCalls = deletedQuickCalls,
                    deletedMessages = deletedMessages,
                    deletedLogs = deletedLogs
                )
            }
            Log.i(
                "ChatRepository",
                "Cleanup: ${result.deletedSessions} sessions, ${result.deletedQuickCalls} quick calls, ${result.deletedMessages} messages, ${result.deletedLogs} logs removed."
            )
            result
        }
    }

    override suspend fun updateMemory(key: String, newValue: String, type: String, source: String) = withContext(Dispatchers.IO) {
        val existing = db.memoryDao().getByKey(key)
        db.memoryEventDao().insert(
            MemoryEventEntity(
                memoryKey = key,
                action = if (existing != null) "UPDATE_SUPERSEDE" else "INSERT",
                reason = "Sửa đổi từ giao diện quản lý trí nhớ"
            )
        )
        db.memoryDao().upsert(
            MemoryEntity(
                key = key,
                value = newValue,
                type = type,
                source = source,
                provenance = if (source == "inferred") "inferred" else "user_stated",
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun deleteMemory(key: String, reason: String) = withContext(Dispatchers.IO) {
        db.memoryEventDao().insert(
            MemoryEventEntity(
                memoryKey = key,
                action = "DELETE",
                reason = reason
            )
        )
        db.memoryDao().deleteByKey(key)
    }
}
