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
    version = 5,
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
                    "ALTER TABLE `owner_templates` ADD COLUMN `backend` TEXT NOT NULL DEFAULT 'UNKNOWN'"
                )
                db.execSQL(
                    "ALTER TABLE `owner_templates` ADD COLUMN `dimension` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Rows created at v4 or earlier may have had ECAPA/192 stamped unconditionally.
                // Existing metadata cannot be trusted; new enrollments explicitly write true.
                db.execSQL(
                    "ALTER TABLE `owner_templates` ADD COLUMN `metadataTrusted` INTEGER NOT NULL DEFAULT 0"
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
            // Fail closed: never delete the only copy of owner templates because of a transient
            // open/migration error. Callers can show an error and the user can re-enroll explicitly.
            return createDatabaseInstance(appContext)
        }

        private fun createDatabaseInstance(context: Context): SpeakersDatabase {
            val passphrase = DatabasePassphraseManager.getOrCreatePassphrase(context)

            DatabasePassphraseManager.migratePlaintextToEncryptedIfNeeded(context, "speakers.db", passphrase)
            val factory = SupportFactory(passphrase)

            val instance = Room.databaseBuilder(
                context,
                SpeakersDatabase::class.java,
                "speakers.db"
                )
                .openHelperFactory(factory)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()

            // Verify writable DB access immediately
            instance.openHelper.writableDatabase
            return instance
        }

    }
}
