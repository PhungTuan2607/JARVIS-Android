package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.jarvis.mobile.data.local.entity.ChatMessageEntity
import com.jarvis.mobile.data.local.entity.QuickCallEntity
import com.jarvis.mobile.data.local.entity.SessionEntity

@Dao
interface ChatDao {

    // --- Sessions ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: SessionEntity): Long

    @Update
    suspend fun updateSession(session: SessionEntity)

    @Query("SELECT * FROM sessions ORDER BY lastAt DESC")
    suspend fun getAllSessions(): List<SessionEntity>

    @Query("SELECT * FROM sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: Long): SessionEntity?

    @Query("SELECT * FROM sessions WHERE title LIKE '%' || :query || '%' ORDER BY lastAt DESC")
    suspend fun searchSessions(query: String): List<SessionEntity>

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
