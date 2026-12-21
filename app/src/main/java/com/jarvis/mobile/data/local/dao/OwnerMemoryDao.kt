package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.jarvis.mobile.data.local.entity.OwnerMemoryEntity

@Dao
interface OwnerMemoryDao {

    @Query("SELECT * FROM owner_memory WHERE ownerId = :ownerId ORDER BY timestamp DESC")
    suspend fun getMemoriesForOwner(ownerId: Int): List<OwnerMemoryEntity>

    @Query("SELECT * FROM owner_memory ORDER BY timestamp DESC")
    suspend fun getAllMemories(): List<OwnerMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(memory: OwnerMemoryEntity): Long

    @Query("DELETE FROM owner_memory WHERE ownerId = :ownerId")
    suspend fun deleteMemoriesForOwner(ownerId: Int)
}
