package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.jarvis.mobile.data.local.entity.ProposalHistoryEntity

@Dao
interface ProposalHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(history: ProposalHistoryEntity): Long

    @Query("SELECT * FROM proposal_history WHERE proposalId = :proposalId ORDER BY changedAt DESC")
    suspend fun getHistoryByProposalId(proposalId: Long): List<ProposalHistoryEntity>

    @Query("DELETE FROM proposal_history WHERE proposalId = :proposalId")
    suspend fun deleteByProposalId(proposalId: Long)

    @Query("DELETE FROM proposal_history")
    suspend fun clearAll()
}
