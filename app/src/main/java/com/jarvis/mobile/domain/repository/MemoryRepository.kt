package com.jarvis.mobile.domain.repository

import com.jarvis.mobile.data.local.entity.MemoryEntity

interface MemoryRepository {
    suspend fun getAll(): List<MemoryEntity>
    suspend fun getByKey(key: String): MemoryEntity?
    suspend fun getCoreMemories(): List<MemoryEntity>
    suspend fun getRecentMemories(limit: Int): List<MemoryEntity>
    suspend fun search(query: String): List<MemoryEntity>
    suspend fun upsert(memory: MemoryEntity)
    suspend fun updateMemory(key: String, newValue: String, type: String = "fact", source: String = "user_stated")
    suspend fun deleteMemory(key: String, reason: String = "Xóa từ giao diện quản lý trí nhớ")
}
