package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.jarvis.mobile.data.local.entity.ResearchReportEntity

@Dao
interface ResearchReportDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReport(report: ResearchReportEntity): Long

    @Query("SELECT * FROM research_reports ORDER BY createdAt DESC")
    suspend fun getAllReports(): List<ResearchReportEntity>

    @Query("SELECT * FROM research_reports WHERE id = :id")
    suspend fun getReportById(id: Long): ResearchReportEntity?

    @Query("DELETE FROM research_reports WHERE id = :id")
    suspend fun deleteReportById(id: Long)
}
