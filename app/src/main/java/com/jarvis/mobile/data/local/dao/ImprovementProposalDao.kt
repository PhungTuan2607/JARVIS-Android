package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.jarvis.mobile.data.local.entity.ImprovementProposalEntity

@Dao
interface ImprovementProposalDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(proposal: ImprovementProposalEntity): Long

    @Query("SELECT * FROM improvement_proposals WHERE status = :status ORDER BY createdAt DESC")
    suspend fun getByStatus(status: String = "PENDING"): List<ImprovementProposalEntity>

    @Query("SELECT * FROM improvement_proposals ORDER BY createdAt DESC")
    suspend fun getAll(): List<ImprovementProposalEntity>

    @Query("SELECT * FROM improvement_proposals WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ImprovementProposalEntity?

    @Query("UPDATE improvement_proposals SET status = :status, reviewedAt = :reviewedAt WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, reviewedAt: Long = System.currentTimeMillis()): Int

    @Query("DELETE FROM improvement_proposals")
    suspend fun clearAll()
}
