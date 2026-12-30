package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.jarvis.mobile.data.local.entity.ChatMessageEntity
import com.jarvis.mobile.data.local.entity.QuickCallEntity
import com.jarvis.mobile.data.local.entity.SessionEntity

data class SessionSummaryRow(
    val id: Long,
    val title: String,
    val startedAt: Long,
    val lastAt: Long,
    val expiresAt: Long,
    val titleGenerated: Boolean,
    val messageCount: Int,
    val lastMessageText: String?,
    val lastMessageFromUser: Boolean?
)

@Dao
interface ChatDao {

    // --- Sessions ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: SessionEntity): Long

    @Update
    suspend fun updateSession(session: SessionEntity)

    @Query("SELECT * FROM sessions ORDER BY lastAt DESC")
    suspend fun getAllSessions(): List<SessionEntity>

    @Query("SELECT * FROM sessions ORDER BY lastAt DESC LIMIT 1")
    suspend fun getLatestSession(): SessionEntity?

    @Query("SELECT * FROM sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: Long): SessionEntity?

    @Query("SELECT * FROM sessions WHERE title LIKE '%' || :query || '%' ORDER BY lastAt DESC")
    suspend fun searchSessions(query: String): List<SessionEntity>

    @Query(
        """
        SELECT
            s.id AS id,
            s.title AS title,
            s.startedAt AS startedAt,
            s.lastAt AS lastAt,
            s.expiresAt AS expiresAt,
            s.titleGenerated AS titleGenerated,
            (SELECT COUNT(*) FROM messages m WHERE m.sessionId = s.id) AS messageCount,
            (SELECT m.text FROM messages m WHERE m.sessionId = s.id ORDER BY m.time DESC, m.id DESC LIMIT 1) AS lastMessageText,
            (SELECT m.fromUser FROM messages m WHERE m.sessionId = s.id ORDER BY m.time DESC, m.id DESC LIMIT 1) AS lastMessageFromUser
        FROM sessions s
        ORDER BY s.lastAt DESC
        """
    )
    suspend fun getSessionSummaries(): List<SessionSummaryRow>

    @Query(
        """
        SELECT
            s.id AS id,
            s.title AS title,
            s.startedAt AS startedAt,
            s.lastAt AS lastAt,
            s.expiresAt AS expiresAt,
            s.titleGenerated AS titleGenerated,
            (SELECT COUNT(*) FROM messages m WHERE m.sessionId = s.id) AS messageCount,
            (SELECT m.text FROM messages m WHERE m.sessionId = s.id ORDER BY m.time DESC, m.id DESC LIMIT 1) AS lastMessageText,
            (SELECT m.fromUser FROM messages m WHERE m.sessionId = s.id ORDER BY m.time DESC, m.id DESC LIMIT 1) AS lastMessageFromUser
        FROM sessions s
        WHERE s.title LIKE '%' || :query || '%'
           OR EXISTS (
               SELECT 1 FROM messages m2
               WHERE m2.sessionId = s.id AND m2.text LIKE '%' || :query || '%'
           )
        ORDER BY s.lastAt DESC
        """
    )
    suspend fun searchSessionSummaries(query: String): List<SessionSummaryRow>

    @Query("SELECT COUNT(*) FROM messages WHERE sessionId IN (SELECT id FROM sessions WHERE expiresAt <= :now)")
    suspend fun countMessagesInExpiredSessions(now: Long = System.currentTimeMillis()): Int

    @Query("DELETE FROM sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: Long): Int

    @Query("DELETE FROM sessions WHERE expiresAt <= :now")
    suspend fun deleteExpiredSessions(now: Long = System.currentTimeMillis()): Int

    // --- Messages ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity): Long

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY time ASC")
    suspend fun getMessagesForSession(sessionId: Long): List<ChatMessageEntity>

    @Query("SELECT * FROM messages ORDER BY time ASC")
    suspend fun getAllMessages(): List<ChatMessageEntity>

    @Query("DELETE FROM messages WHERE time < :threshold")
    suspend fun deleteOldMessages(threshold: Long): Int

    @Query("DELETE FROM messages")
    suspend fun clearAllMessages()

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY time DESC LIMIT :limit")
    suspend fun getRecentMessagesForSession(sessionId: Long, limit: Int = 20): List<ChatMessageEntity>

    @Query("SELECT COUNT(*) FROM messages WHERE sessionId = :sessionId")
    suspend fun getMessageCountForSession(sessionId: Long): Int

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY time DESC LIMIT 1")
    suspend fun getLastMessageForSession(sessionId: Long): ChatMessageEntity?

    // --- Quick Calls ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuickCall(quickCall: QuickCallEntity): Long

    @Query("SELECT * FROM quick_calls WHERE at >= :since ORDER BY at DESC")
    suspend fun getRecentQuickCalls(since: Long = System.currentTimeMillis() - (24L * 60 * 60 * 1000)): List<QuickCallEntity>

    @Query("DELETE FROM quick_calls WHERE at < :threshold")
    suspend fun deleteOldQuickCalls(threshold: Long = System.currentTimeMillis() - (24L * 60 * 60 * 1000)): Int
}
