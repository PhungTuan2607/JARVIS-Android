package com.jarvis.mobile.data.repository

import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.MemoryEventEntity
import com.jarvis.mobile.domain.model.MemoryType
import com.jarvis.mobile.domain.repository.MemoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MemoryRepositoryImpl(private val db: JarvisDatabase) : MemoryRepository {

    override suspend fun getAll(): List<MemoryEntity> = withContext(Dispatchers.IO) {
        db.memoryDao().getAll()
    }

    override suspend fun getByKey(key: String): MemoryEntity? = withContext(Dispatchers.IO) {
        db.memoryDao().getByKey(key)
    }

    override suspend fun getCoreMemories(): List<MemoryEntity> = withContext(Dispatchers.IO) {
        db.memoryDao().getCoreMemories()
    }

    override suspend fun getRecentMemories(limit: Int): List<MemoryEntity> = withContext(Dispatchers.IO) {
        db.memoryDao().getRecentMemories(limit)
    }

    override suspend fun search(query: String): List<MemoryEntity> = withContext(Dispatchers.IO) {
        db.memoryDao().search(query)
    }

    override suspend fun upsert(memory: MemoryEntity) = withContext(Dispatchers.IO) {
        db.memoryDao().upsert(memory)
    }

    override suspend fun updateMemory(
        key: String,
        newValue: String,
        type: String,
        source: String
    ) = withContext(Dispatchers.IO) {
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

    override suspend fun deleteMemory(key: String, reason: String) {
        withContext(Dispatchers.IO) {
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

    override suspend fun addEpisodicMemory(subject: String, content: String, happenedAt: Long?) = withContext(Dispatchers.IO) {
        val entity = MemoryEntity(
            key = subject,
            value = content,
            type = MemoryType.EPISODE.value,
            source = "user_stated",
            confidence = 0.9f,
            importance = 0.6f,
            happenedAt = happenedAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        db.memoryDao().upsert(entity)
    }

    override suspend fun addSemanticMemory(subject: String, content: String) = withContext(Dispatchers.IO) {
        val entity = MemoryEntity(
            key = subject,
            value = content,
            type = MemoryType.SEMANTIC.value,
            source = "inferred",
            confidence = 0.85f,
            importance = 0.6f,
            updatedAt = System.currentTimeMillis()
        )
        db.memoryDao().upsert(entity)
    }

    override suspend fun addPreference(subject: String, content: String, confidence: Float) = withContext(Dispatchers.IO) {
        val entity = MemoryEntity(
            key = subject,
            value = content,
            type = MemoryType.PREFERENCE.value,
            source = "user_stated",
            confidence = confidence,
            importance = 0.8f,
            updatedAt = System.currentTimeMillis()
        )
        db.memoryDao().upsert(entity)
    }

    override suspend fun searchByType(query: String, type: MemoryType?): List<MemoryEntity> = withContext(Dispatchers.IO) {
        db.memoryDao().searchByType(query, type?.value)
    }

    override suspend fun getTopImportant(limit: Int): List<MemoryEntity> = withContext(Dispatchers.IO) {
        db.memoryDao().getTopImportant(limit)
    }

    override suspend fun applyRetentionPolicy(): Int = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val ninetyDaysMs = 90L * 24 * 60 * 60 * 1000L
        val staleCutoff = now - ninetyDaysMs
        db.memoryDao().deleteExpiredOrStale(now, staleCutoff)
    }
}
