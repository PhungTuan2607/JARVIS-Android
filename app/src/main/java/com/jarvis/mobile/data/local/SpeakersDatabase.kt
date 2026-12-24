package com.jarvis.mobile.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import android.util.Log
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.jarvis.mobile.data.local.dao.OwnerTemplateDao
import com.jarvis.mobile.data.local.dao.SpeakerDao
import com.jarvis.mobile.data.local.entity.OwnerTemplateEntity
import com.jarvis.mobile.data.local.entity.SpeakerEntity
import com.jarvis.mobile.data.security.DatabasePassphraseManager
import net.sqlcipher.database.SupportFactory

/**
 * Dedicated Room database file (speakers.db) storing speaker profile embeddings.
 * Excluded from Android Auto Backup.
 */
@Database(
    entities = [SpeakerEntity::class, OwnerTemplateEntity::class],
    version = 4,
    exportSchema = false
)
abstract class SpeakersDatabase : RoomDatabase() {

    abstract fun speakerDao(): SpeakerDao
    abstract fun ownerTemplateDao(): OwnerTemplateDao

    companion object {
        @Volatile
        private var INSTANCE: SpeakersDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `owner_templates` (`id` INTEGER PRIMARY KEY NOT NULL, `name` TEXT NOT NULL, `embedding` BLOB NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "INSERT OR REPLACE INTO `owner_templates` (`id`, `name`, `embedding`, `createdAt`) SELECT 1, name, embeddingBlob, createdAt FROM `speakers` WHERE isOwner = 1 LIMIT 1"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `owner_templates` ADD COLUMN `thresholdOverride` REAL DEFAULT NULL"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `owner_templates` ADD COLUMN `backend` TEXT NOT NULL DEFAULT 'ECAPA'"
                )
                db.execSQL(
                    "ALTER TABLE `owner_templates` ADD COLUMN `dimension` INTEGER NOT NULL DEFAULT 192"
                )
            }
        }

        fun getInstance(context: Context): SpeakersDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildEncryptedDatabase(context).also { INSTANCE = it }
            }
        }

        private fun buildEncryptedDatabase(context: Context): SpeakersDatabase {
            val appContext = context.applicationContext
            return try {
                createDatabaseInstance(appContext)
            } catch (e: Exception) {
                Log.w("DatabaseInit", "Failed to open encrypted speakers.db, recreating clean database", e)
                deleteDatabaseFiles(appContext)
                try {
                    createDatabaseInstance(appContext)
                } catch (e2: Exception) {
                    Log.e("DatabaseInit", "Failed second attempt to create speakers.db", e2)
                    throw e2
                }
            }
        }

        private fun createDatabaseInstance(context: Context): SpeakersDatabase {
            val passphrase = try {
                DatabasePassphraseManager.getOrCreatePassphrase(context)
            } catch (e: Exception) {
                Log.w("DatabaseInit", "Passphrase missing for speakers.db, deleting database files to reset", e)
                deleteDatabaseFiles(context)
                DatabasePassphraseManager.getOrCreatePassphrase(context)
            }

            DatabasePassphraseManager.migratePlaintextToEncryptedIfNeeded(context, "speakers.db", passphrase)
            val factory = SupportFactory(passphrase)

            val instance = Room.databaseBuilder(
                context,
                SpeakersDatabase::class.java,
                "speakers.db"
            )
                .openHelperFactory(factory)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()

            // Verify writable DB access immediately
            instance.openHelper.writableDatabase
            return instance
        }

        private fun deleteDatabaseFiles(context: Context) {
            try {
                val dbFile = context.getDatabasePath("speakers.db")
                val journalFile = context.getDatabasePath("speakers.db-journal")
                val walFile = context.getDatabasePath("speakers.db-wal")
                val shmFile = context.getDatabasePath("speakers.db-shm")

                if (dbFile.exists()) dbFile.delete()
                if (journalFile.exists()) journalFile.delete()
                if (walFile.exists()) walFile.delete()
                if (shmFile.exists()) shmFile.delete()
            } catch (e: Exception) {
                Log.e("DatabaseInit", "Error deleting speakers.db files: ${e.message}", e)
            }
        }
    }
}
