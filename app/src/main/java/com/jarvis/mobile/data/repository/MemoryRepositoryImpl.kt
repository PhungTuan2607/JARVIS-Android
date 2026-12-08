package com.jarvis.mobile.data.repository

import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.MemoryEventEntity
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
}
