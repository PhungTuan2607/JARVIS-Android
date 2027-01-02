package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.jarvis.mobile.data.local.entity.ApiUsageEntity
import com.jarvis.mobile.data.local.entity.ApprovalEntity
import com.jarvis.mobile.data.local.entity.CapabilityGapEntity
import com.jarvis.mobile.data.local.entity.LogEntity
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.MemoryEventEntity
import com.jarvis.mobile.data.local.entity.NoteEntity
import com.jarvis.mobile.data.local.entity.ReminderEntity
import com.jarvis.mobile.data.local.entity.TodoEntity
import com.jarvis.mobile.data.local.entity.VocabularyEntity
import com.jarvis.mobile.data.local.entity.VoiceProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TodoDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(todo: TodoEntity): Long

    @Query("SELECT * FROM todos WHERE isCompleted = 0 ORDER BY createdAt DESC")
    suspend fun getPending(): List<TodoEntity>

    @Query("SELECT COUNT(*) FROM todos WHERE isCompleted = 0 AND dueAt IS NOT NULL AND dueAt < :nowMillis")
    suspend fun countOverdue(nowMillis: Long): Int

    @Query("SELECT * FROM todos ORDER BY createdAt DESC")
    fun getAll(): Flow<List<TodoEntity>>

    @Query("UPDATE todos SET isCompleted = 1 WHERE id = :id")
    suspend fun markCompleted(id: Long): Int

    @Query("DELETE FROM todos WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM todos WHERE title LIKE '%' || :title || '%'")
    suspend fun deleteByTitle(title: String): Int

    @Query("DELETE FROM todos")
    suspend fun clearAll()
}

@Dao
interface NoteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(note: NoteEntity): Long

    @Query("SELECT * FROM notes ORDER BY createdAt DESC")
    fun getAll(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): NoteEntity?

    @Query("UPDATE notes SET title = :title, content = :content WHERE id = :id")
    suspend fun updateById(id: Long, title: String, content: String): Int

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM notes WHERE title LIKE '%' || :title || '%'")
    suspend fun deleteByTitle(title: String): Int

    @Query("DELETE FROM notes")
    suspend fun clearAll()
}

@Dao
interface MemoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(memory: MemoryEntity)

    @Query("SELECT * FROM memories WHERE `key` LIKE '%' || :query || '%' OR `value` LIKE '%' || :query || '%' ORDER BY updatedAt DESC")
    suspend fun search(query: String): List<MemoryEntity>

    @Query("""
        SELECT memories.* FROM memories
        JOIN memories_fts ON memories.`key` = memories_fts.`key`
        WHERE memories_fts MATCH :sanitizedMatch
          AND memories.supersededBy = ''
          AND memories.confidence >= 0.4
        ORDER BY memories.importance DESC, memories.confidence DESC, memories.updatedAt DESC
        LIMIT 10
    """)
    suspend fun searchFts(sanitizedMatch: String): List<MemoryEntity>

    @Query("""
        SELECT memories.* FROM memories
        JOIN memories_fts ON memories.`key` = memories_fts.`key`
        WHERE memories_fts MATCH :sanitizedMatch
          AND (:includeHistory = 1 OR memories.supersededBy = '')
          AND memories.confidence >= 0.4
        ORDER BY memories.importance DESC, memories.confidence DESC, memories.updatedAt DESC
        LIMIT 10
    """)
    suspend fun searchFtsWithHistory(sanitizedMatch: String, includeHistory: Boolean = false): List<MemoryEntity>

    @Query("""
        SELECT memories.* FROM memories
        JOIN memories_fts ON memories.`key` = memories_fts.`key`
        WHERE memories_fts MATCH :sanitizedMatch
          AND memories.ownerId = :ownerId
          AND (:includeHistory = 1 OR memories.supersededBy = '')
          AND memories.confidence >= 0.4
        ORDER BY memories.importance DESC, memories.confidence DESC, memories.updatedAt DESC
        LIMIT 10
    """)
    suspend fun searchFtsWithHistoryForOwner(
        sanitizedMatch: String,
        ownerId: Int,
        includeHistory: Boolean = false
    ): List<MemoryEntity>

    @Query("""
        SELECT * FROM memories
        WHERE (:includeHistory = 1 OR memories.supersededBy = '')
          AND (memories.`key` LIKE '%' || :query || '%' OR memories.`value` LIKE '%' || :query || '%')
        ORDER BY updatedAt DESC
    """)
    suspend fun searchWithHistory(query: String, includeHistory: Boolean = false): List<MemoryEntity>

    @Query("""
        SELECT * FROM memories
        WHERE ownerId = :ownerId
          AND (:includeHistory = 1 OR memories.supersededBy = '')
          AND (memories.`key` LIKE '%' || :query || '%' OR memories.`value` LIKE '%' || :query || '%')
        ORDER BY updatedAt DESC
    """)
    suspend fun searchWithHistoryForOwner(
        query: String,
        ownerId: Int,
        includeHistory: Boolean = false
    ): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE tier = 'core' AND supersededBy = '' ORDER BY importance DESC LIMIT 10")
    suspend fun getCoreMemories(): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE ownerId = :ownerId AND tier = 'core' AND supersededBy = '' ORDER BY importance DESC LIMIT 10")
    suspend fun getCoreMemoriesForOwner(ownerId: Int): List<MemoryEntity>

    @Query("SELECT * FROM memories ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun getRecentMemories(limit: Int): List<MemoryEntity>

    @Query("SELECT * FROM memories ORDER BY updatedAt DESC")
    suspend fun getAll(): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE supersededBy = '' ORDER BY updatedAt DESC")
    suspend fun getValidMemories(): List<MemoryEntity>

    @Query("SELECT * FROM memories WHERE `key` = :memoryKey LIMIT 1")
    suspend fun getByKey(memoryKey: String): MemoryEntity?

    @Query("DELETE FROM memories WHERE `key` = :memoryKey")
    suspend fun deleteByKey(memoryKey: String): Int

    @Query("DELETE FROM memories")
    suspend fun deleteAll(): Int

    @Query("""
        SELECT * FROM memories
        WHERE supersededBy = ''
          AND (:typeStr IS NULL OR :typeStr = '' OR type = :typeStr)
          AND (:query = '' OR `key` LIKE '%' || :query || '%' OR `value` LIKE '%' || :query || '%')
        ORDER BY updatedAt DESC
    """)
    suspend fun searchByType(query: String, typeStr: String?): List<MemoryEntity>

    @Query("""
        SELECT * FROM memories
        WHERE supersededBy = ''
          AND ownerId = :ownerId
          AND (:typeStr IS NULL OR :typeStr = '' OR type = :typeStr)
          AND (:query = '' OR `key` LIKE '%' || :query || '%' OR `value` LIKE '%' || :query || '%')
        ORDER BY updatedAt DESC
    """)
    suspend fun searchByTypeForOwner(query: String, typeStr: String?, ownerId: Int): List<MemoryEntity>

    @Query("""
        SELECT * FROM memories
        WHERE supersededBy = ''
        ORDER BY (importance * confidence) DESC, updatedAt DESC
        LIMIT :limit
    """)
    suspend fun getTopImportant(limit: Int): List<MemoryEntity>

    @Query("""
        DELETE FROM memories
        WHERE (expiresAt IS NOT NULL AND expiresAt <= :nowMillis)
           OR (importance < 0.3 AND updatedAt <= :staleCutoffMillis)
    """)
    suspend fun deleteExpiredOrStale(nowMillis: Long, staleCutoffMillis: Long): Int

    @Query("DELETE FROM memories")
    suspend fun clearAll()
}

@Dao
interface CapabilityGapDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(gap: CapabilityGapEntity): Long

    @Query("SELECT * FROM capability_gaps ORDER BY lastOccurredAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 50): List<CapabilityGapEntity>

    @Query("SELECT * FROM capability_gaps WHERE capabilityName = :capabilityName LIMIT 1")
    suspend fun getByName(capabilityName: String): CapabilityGapEntity?

    @Query("SELECT * FROM capability_gaps ORDER BY lastOccurredAt DESC")
    suspend fun getAll(): List<CapabilityGapEntity>

    @Query("DELETE FROM capability_gaps")
    suspend fun clearAll()
}

@Dao
interface MemoryEventDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: MemoryEventEntity): Long

    @Query("SELECT * FROM memory_events ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 50): List<MemoryEventEntity>

    @Query("SELECT * FROM memory_events ORDER BY timestamp DESC")
    suspend fun getAll(): List<MemoryEventEntity>

    @Query("DELETE FROM memory_events")
    suspend fun clearAll()
}

@Dao
interface LogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: LogEntity): Long

    @Query("SELECT * FROM logs ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<LogEntity>

    @Query("SELECT * FROM logs WHERE action LIKE 'PROACTIVE_%' ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getProactiveLogs(limit: Int = 20): List<LogEntity>

    @Query("SELECT * FROM logs ORDER BY timestamp DESC")
    suspend fun getAll(): List<LogEntity>

    @Query("DELETE FROM logs WHERE timestamp < :threshold")
    suspend fun deleteOldLogs(threshold: Long): Int

    @Query("DELETE FROM logs")
    suspend fun clearAll()
}

@Dao
interface VocabularyDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: VocabularyEntity)

    @Query("SELECT * FROM vocabulary")
    suspend fun getAll(): List<VocabularyEntity>

    @Query("DELETE FROM vocabulary")
    suspend fun clearAll()
}

@Dao
interface VoiceProfileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: VoiceProfileEntity)

    @Query("SELECT * FROM voice_profiles WHERE isDefault = 1 LIMIT 1")
    suspend fun getDefaultProfile(): VoiceProfileEntity?

    @Query("SELECT * FROM voice_profiles")
    suspend fun getAll(): List<VoiceProfileEntity>

    @Query("DELETE FROM voice_profiles")
    suspend fun clearAll()
}

@Dao
interface ApiUsageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(usage: ApiUsageEntity)

    @Query("SELECT * FROM api_usage WHERE dateStr = :dateStr LIMIT 1")
    suspend fun getByDate(dateStr: String): ApiUsageEntity?

    @Query("SELECT * FROM api_usage ORDER BY dateStr DESC")
    suspend fun getAll(): List<ApiUsageEntity>

    @Query("DELETE FROM api_usage")
    suspend fun clearAll()
}

@Dao
interface ReminderDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(reminder: ReminderEntity): Long

    @Query("SELECT * FROM reminders WHERE isCompleted = 0 ORDER BY targetEpochMillis ASC")
    suspend fun getPending(): List<ReminderEntity>

    @Query("SELECT * FROM reminders ORDER BY targetEpochMillis DESC")
    fun getAll(): Flow<List<ReminderEntity>>

    @Query("UPDATE reminders SET isCompleted = 1 WHERE id = :id")
    suspend fun markCompleted(id: Long)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM reminders")
    suspend fun clearAll()
}

@Dao
interface ApprovalDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(approval: ApprovalEntity): Long

    @Query("SELECT * FROM approvals WHERE status = 'PENDING' AND expiresAt > :now ORDER BY createdAt DESC")
    suspend fun getPendingActive(now: Long = System.currentTimeMillis()): List<ApprovalEntity>

    @Query("UPDATE approvals SET status = 'EXPIRED' WHERE status = 'PENDING' AND expiresAt <= :now")
    suspend fun expireOld(now: Long = System.currentTimeMillis())

    @Query("SELECT * FROM approvals WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ApprovalEntity?

    @Query("UPDATE approvals SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String)

    @Query("UPDATE approvals SET status = 'APPROVED' WHERE id = :id AND status = 'PENDING' AND expiresAt > :now")
    suspend fun claimPending(id: Long, now: Long = System.currentTimeMillis()): Int

    @Query("SELECT * FROM approvals ORDER BY createdAt DESC")
    suspend fun getAll(): List<ApprovalEntity>

    @Query("DELETE FROM approvals")
    suspend fun clearAll()
}
