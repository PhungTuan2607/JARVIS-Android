package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.jarvis.mobile.data.local.entity.SystemHealthSnapshot

@Dao
interface HealthSnapshotDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(snapshot: SystemHealthSnapshot): Long

    @Query("SELECT * FROM system_health_snapshots ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatest(): SystemHealthSnapshot?

    @Query("SELECT * FROM system_health_snapshots ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 50): List<SystemHealthSnapshot>

    @Query("DELETE FROM system_health_snapshots")
    suspend fun clearAll()
}
