package com.jarvis.mobile.data.repository

import com.jarvis.mobile.brain.Brain
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.entity.ChatMessageEntity
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.MemoryEventEntity
import com.jarvis.mobile.data.local.entity.QuickCallEntity
import com.jarvis.mobile.data.local.entity.SessionEntity
import com.jarvis.mobile.domain.model.ChatMessage
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.ui.home.QuickCall
import com.jarvis.mobile.ui.home.SessionPreview
import com.jarvis.mobile.ui.home.SessionSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ChatRepository(
    private val db: JarvisDatabase,
    private var brain: Brain? = null
) {
    companion object {
        const val SESSION_INACTIVITY_MS = 30L * 60 * 1000 // 30 minutes
        const val THIRTY_DAYS_MS = 30L * 24 * 60 * 60 * 1000 // 30 days
        const val TWENTY_FOUR_HOURS_MS = 24L * 60 * 60 * 1000 // 24 hours
    }

    @Volatile
    private var activeSessionId: Long? = null

    fun setBrain(brain: Brain) {
        this.brain = brain
    }

    suspend fun getOrCreateActiveSession(now: Long = System.currentTimeMillis()): SessionEntity = withContext(Dispatchers.IO) {
        activeSessionId?.let { id ->
            val existing = db.chatDao().getSessionById(id)
            if (existing != null && (now - existing.lastAt) < SESSION_INACTIVITY_MS) {
                return@withContext existing
            }
        }

        val allSessions = db.chatDao().getAllSessions()
        val latest = allSessions.firstOrNull()

        if (latest != null && (now - latest.lastAt) < SESSION_INACTIVITY_MS) {
            activeSessionId = latest.id
            return@withContext latest
        }

        // Create new session
        val newSession = SessionEntity(
            title = "Đoạn chat mới",
            startedAt = now,
            lastAt = now,
            expiresAt = now + THIRTY_DAYS_MS,
            titleGenerated = false
        )
        val newId = db.chatDao().insertSession(newSession)
        val created = newSession.copy(id = newId)
        activeSessionId = newId
        created
    }

    suspend fun startNewSession(): SessionSummary = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val newSession = SessionEntity(
            title = "Đoạn chat mới",
            startedAt = now,
            lastAt = now,
            expiresAt = now + THIRTY_DAYS_MS,
            titleGenerated = false
        )
        val newId = db.chatDao().insertSession(newSession)
        activeSessionId = newId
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

    suspend fun addMessageOrQuickCall(
        question: String,
        answer: String,
        isForeground: Boolean,
        now: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        if (!isForeground) {
            // Wake word in background -> quick_calls table
            db.chatDao().insertQuickCall(
                QuickCallEntity(
                    question = question,
                    answer = answer,
                    at = now
                )
            )
            return@withContext
        }

        val session = getOrCreateActiveSession(now)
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

        val count = db.chatDao().getMessageCountForSession(sessionId)
        var newTitle = session.title
        var titleGen = session.titleGenerated

        if (!titleGen) {
            if (count >= 4 && brain != null) {
                try {
                    val prompt = "Hãy tóm tắt chủ đề chính của câu hỏi sau thành một tiêu đề ngắn dưới 6 từ bằng tiếng Việt. Không dùng dấu ngoặc hay ký tự đặc biệt: \"$question\""
                    val reply = brain?.ask(UserInput(text = prompt))
                    val generated = reply?.text?.trim()?.removeSurrounding("\"")
                    if (!generated.isNullOrBlank() && generated.length <= 40) {
                        newTitle = generated
                        titleGen = true
                    }
                } catch (_: Exception) {
                    newTitle = if (question.length > 25) question.take(25) + "..." else question
                }
            } else {
                newTitle = if (question.length > 25) question.take(25) + "..." else question
            }
        }

        val updatedSession = session.copy(
            title = newTitle,
            lastAt = now + 1,
            expiresAt = (now + 1) + THIRTY_DAYS_MS,
            titleGenerated = titleGen
        )
        db.chatDao().updateSession(updatedSession)
    }

    suspend fun getActiveSessionMessages(): List<ChatMessage> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val session = getOrCreateActiveSession(now)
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

    suspend fun getAllSessions(searchQuery: String = ""): List<SessionSummary> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val currentSession = getOrCreateActiveSession(now)
        val entities = if (searchQuery.isBlank()) {
            db.chatDao().getAllSessions()
        } else {
            db.chatDao().searchSessions(searchQuery.trim())
        }

        entities.map { s ->
            val count = db.chatDao().getMessageCountForSession(s.id)
            val lastMsg = db.chatDao().getLastMessageForSession(s.id)
            val previewText = if (lastMsg != null) {
                val prefix = if (lastMsg.fromUser) "Bạn: " else "JARVIS: "
                prefix + lastMsg.text
            } else ""

            SessionSummary(
                id = s.id,
                title = s.title,
                preview = previewText,
                startedAt = s.startedAt,
                lastAt = s.lastAt,
                messageCount = count,
                isCurrent = (s.id == currentSession.id),
                expiresAt = s.expiresAt
            )
        }
    }

    suspend fun getRecentQuickCalls(): List<QuickCall> = withContext(Dispatchers.IO) {
        val entities = db.chatDao().getRecentQuickCalls()
        entities.map {
            QuickCall(id = it.id, question = it.question, answer = it.answer, at = it.at)
        }
    }

    suspend fun getSessionPreview(sessionId: Long): SessionPreview? = withContext(Dispatchers.IO) {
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

    suspend fun resumeSession(sessionId: Long): List<ChatMessage> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val session = db.chatDao().getSessionById(sessionId) ?: return@withContext emptyList()
        val updated = session.copy(
            lastAt = now,
            expiresAt = now + THIRTY_DAYS_MS
        )
        db.chatDao().updateSession(updated)
        activeSessionId = sessionId

        val recentEntities = db.chatDao().getRecentMessagesForSession(sessionId, 20).reversed()
        recentEntities.map {
            ChatMessage(id = it.id, fromUser = it.fromUser, text = it.text, time = it.time)
        }
    }

    suspend fun renameSession(sessionId: Long, newTitle: String) = withContext(Dispatchers.IO) {
        val session = db.chatDao().getSessionById(sessionId) ?: return@withContext
        val updated = session.copy(
            title = newTitle.trim(),
            titleGenerated = true
        )
        db.chatDao().updateSession(updated)
    }

    suspend fun deleteSession(sessionId: Long) = withContext(Dispatchers.IO) {
        db.chatDao().deleteSession(sessionId)
        if (activeSessionId == sessionId) {
            activeSessionId = null
        }
    }

    suspend fun cleanupExpiredData(now: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        val deletedSessions = db.chatDao().deleteExpiredSessions(now)
        val deletedQuickCalls = db.chatDao().deleteOldQuickCalls(now - TWENTY_FOUR_HOURS_MS)
        deletedSessions to deletedQuickCalls
    }

    suspend fun updateMemory(key: String, newValue: String, type: String = "fact", source: String = "user_stated") = withContext(Dispatchers.IO) {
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
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteMemory(key: String, reason: String = "Xóa từ giao diện quản lý trí nhớ") = withContext(Dispatchers.IO) {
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
