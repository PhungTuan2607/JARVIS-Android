package com.jarvis.mobile.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import android.util.Log
import com.jarvis.mobile.data.local.dao.SpeakerDao
import com.jarvis.mobile.data.local.entity.SpeakerEntity
import com.jarvis.mobile.data.security.DatabaseCorruptedException

/**
 * Dedicated Room database file (speakers.db) storing speaker profile embeddings.
 * Excluded from Android Auto Backup.
 */
@Database(
    entities = [SpeakerEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SpeakersDatabase : RoomDatabase() {

    abstract fun speakerDao(): SpeakerDao

    companion object {
        @Volatile
        private var INSTANCE: SpeakersDatabase? = null

        fun getInstance(context: Context): SpeakersDatabase {
            return INSTANCE ?: synchronized(this) {
                try {
                    val instance = Room.databaseBuilder(
                        context.applicationContext,
                        SpeakersDatabase::class.java,
                        "speakers.db"
                    ).build()
                    INSTANCE = instance
                    instance
                } catch (e: DatabaseCorruptedException) {
                    Log.e("DatabaseInit", "Speaker database exists but passphrase is missing", e)
                    throw e
                }
            }
        }
    }
}
