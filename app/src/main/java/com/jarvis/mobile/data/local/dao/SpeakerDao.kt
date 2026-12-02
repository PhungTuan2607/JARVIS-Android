package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.jarvis.mobile.data.local.entity.SpeakerEntity

@Dao
interface SpeakerDao {

    @Query("SELECT * FROM speakers WHERE isOwner = 1 LIMIT 1")
    suspend fun getOwnerSpeaker(): SpeakerEntity?

    @Query("SELECT * FROM speakers ORDER BY id DESC")
    suspend fun getAllSpeakers(): List<SpeakerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSpeaker(speaker: SpeakerEntity): Long

    @Query("DELETE FROM speakers WHERE isOwner = 1")
    suspend fun deleteOwnerSpeaker()

    @Query("DELETE FROM speakers")
    suspend fun deleteAllSpeakers()
}
