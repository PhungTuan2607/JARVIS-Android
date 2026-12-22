package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.jarvis.mobile.data.local.entity.OwnerConversationEntity

@Dao
interface OwnerConversationDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversation(entity: OwnerConversationEntity): Long

    @Query("SELECT * FROM owner_conversation_history WHERE ownerId = :ownerId AND timestamp >= :minTimestamp ORDER BY timestamp ASC LIMIT :limit")
    suspend fun getRecentHistory(ownerId: Int, minTimestamp: Long, limit: Int = 200): List<OwnerConversationEntity>

    @Query("DELETE FROM owner_conversation_history WHERE timestamp < :minTimestamp")
    suspend fun deleteOldHistory(minTimestamp: Long): Int

    @Query("DELETE FROM owner_conversation_history WHERE ownerId = :ownerId AND id NOT IN (SELECT id FROM owner_conversation_history WHERE ownerId = :ownerId ORDER BY timestamp DESC LIMIT :maxCount)")
    suspend fun trimExcessOwnerHistory(ownerId: Int, maxCount: Int = 200): Int
}
