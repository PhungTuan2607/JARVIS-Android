package com.jarvis.mobile.domain.repository

import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.domain.model.MemoryType

interface MemoryRepository {
    suspend fun getAll(): List<MemoryEntity>
    suspend fun getByKey(key: String): MemoryEntity?
    suspend fun getCoreMemories(): List<MemoryEntity>
    suspend fun getRecentMemories(limit: Int): List<MemoryEntity>
    suspend fun search(query: String): List<MemoryEntity>
    suspend fun upsert(memory: MemoryEntity)
    suspend fun updateMemory(key: String, newValue: String, type: String = "fact", source: String = "user_stated")
    suspend fun deleteMemory(key: String, reason: String = "Xóa từ giao diện quản lý trí nhớ")

    // V3.0 B2-21.3 Memory enhancements
    suspend fun addEpisodicMemory(subject: String, content: String, happenedAt: Long? = null)
    suspend fun addSemanticMemory(subject: String, content: String)
    suspend fun addPreference(subject: String, content: String, confidence: Float = 0.9f)
    suspend fun searchByType(query: String, type: MemoryType?): List<MemoryEntity>
    suspend fun getTopImportant(limit: Int): List<MemoryEntity>
    suspend fun applyRetentionPolicy(): Int
}
