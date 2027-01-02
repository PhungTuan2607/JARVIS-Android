package com.jarvis.mobile.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.jarvis.mobile.data.local.converter.AgentPlanConverter
import com.jarvis.mobile.data.local.converter.HealthStatusConverter
import com.jarvis.mobile.data.local.dao.ApiUsageDao
import com.jarvis.mobile.data.local.dao.ApprovalDao
import com.jarvis.mobile.data.local.dao.CapabilityGapDao
import com.jarvis.mobile.data.local.dao.ChatDao
import com.jarvis.mobile.data.local.dao.DocumentChunkDao
import com.jarvis.mobile.data.local.dao.DocumentDao
import com.jarvis.mobile.data.local.dao.HealthSnapshotDao
import com.jarvis.mobile.data.local.dao.ImprovementProposalDao
import com.jarvis.mobile.data.local.dao.LogDao
import com.jarvis.mobile.data.local.dao.OwnerConversationDao
import com.jarvis.mobile.data.local.dao.OwnerMemoryDao
import com.jarvis.mobile.data.local.dao.OwnerPreferencesDao
import com.jarvis.mobile.data.local.dao.ProposalHistoryDao
import com.jarvis.mobile.data.local.dao.MemoryDao
import com.jarvis.mobile.data.local.dao.MemoryEventDao
import com.jarvis.mobile.data.local.dao.NoteDao
import com.jarvis.mobile.data.local.dao.ProactiveRuleDao
import com.jarvis.mobile.data.local.dao.ReminderDao
import com.jarvis.mobile.data.local.dao.ResearchReportDao
import com.jarvis.mobile.data.local.dao.TaskDao
import com.jarvis.mobile.data.local.dao.TodoDao
import com.jarvis.mobile.data.local.dao.VocabularyDao
import com.jarvis.mobile.data.local.dao.VoiceProfileDao
import com.jarvis.mobile.data.local.dao.WorkflowDao
import com.jarvis.mobile.data.local.entity.ApiUsageEntity
import com.jarvis.mobile.data.local.entity.ApprovalEntity
import com.jarvis.mobile.data.local.entity.CapabilityGapEntity
import com.jarvis.mobile.data.local.entity.ChatMessageEntity
import com.jarvis.mobile.data.local.entity.DocumentChunkEntity
import com.jarvis.mobile.data.local.entity.DocumentEntity
import com.jarvis.mobile.data.local.entity.ImprovementProposalEntity
import com.jarvis.mobile.data.local.entity.OwnerConversationEntity
import com.jarvis.mobile.data.local.entity.OwnerMemoryEntity
import com.jarvis.mobile.data.local.entity.OwnerPreferenceEntity
import com.jarvis.mobile.data.local.entity.ProposalHistoryEntity
import com.jarvis.mobile.data.local.entity.ProactiveRuleEntity
import com.jarvis.mobile.data.local.entity.ResearchReportEntity
import com.jarvis.mobile.data.local.entity.SystemHealthSnapshot
import com.jarvis.mobile.data.local.entity.TaskEntity
import com.jarvis.mobile.data.local.entity.WorkflowEntity
import com.jarvis.mobile.data.local.entity.LogEntity
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.MemoryEventEntity
import com.jarvis.mobile.data.local.entity.MemoryFtsEntity
import com.jarvis.mobile.data.local.entity.NoteEntity
import com.jarvis.mobile.data.local.entity.QuickCallEntity
import com.jarvis.mobile.data.local.entity.ReminderEntity
import com.jarvis.mobile.data.local.entity.SessionEntity
import com.jarvis.mobile.data.local.entity.TodoEntity
import com.jarvis.mobile.data.local.entity.VocabularyEntity
import com.jarvis.mobile.data.local.entity.VoiceProfileEntity
import com.jarvis.mobile.data.security.DatabasePassphraseManager
import com.jarvis.mobile.data.security.DatabaseCorruptedException
import android.util.Log

@TypeConverters(AgentPlanConverter::class, HealthStatusConverter::class)
@Database(
    entities = [
        TodoEntity::class,
        NoteEntity::class,
        MemoryEntity::class,
        MemoryFtsEntity::class,
        LogEntity::class,
        VocabularyEntity::class,
        VoiceProfileEntity::class,
        ApiUsageEntity::class,
        ReminderEntity::class,
        ApprovalEntity::class,
        CapabilityGapEntity::class,
        MemoryEventEntity::class,
        SessionEntity::class,
        ChatMessageEntity::class,
        QuickCallEntity::class,
        DocumentEntity::class,
        DocumentChunkEntity::class,
        TaskEntity::class,
        WorkflowEntity::class,
        ProactiveRuleEntity::class,
        ResearchReportEntity::class,
        SystemHealthSnapshot::class,
        ImprovementProposalEntity::class,
        ProposalHistoryEntity::class,
        OwnerPreferenceEntity::class,
        OwnerMemoryEntity::class,
        OwnerConversationEntity::class
    ],
    version = 28,
    exportSchema = true
)
abstract class JarvisDatabase : RoomDatabase() {

    abstract fun todoDao(): TodoDao
    abstract fun noteDao(): NoteDao
    abstract fun memoryDao(): MemoryDao
    abstract fun ownerPreferencesDao(): OwnerPreferencesDao
    abstract fun ownerMemoryDao(): OwnerMemoryDao
    abstract fun ownerConversationDao(): OwnerConversationDao
    abstract fun logDao(): LogDao
    abstract fun vocabularyDao(): VocabularyDao
    abstract fun voiceProfileDao(): VoiceProfileDao
    abstract fun apiUsageDao(): ApiUsageDao
    abstract fun reminderDao(): ReminderDao
    abstract fun approvalDao(): ApprovalDao
    abstract fun capabilityGapDao(): CapabilityGapDao
    abstract fun memoryEventDao(): MemoryEventDao
    abstract fun chatDao(): ChatDao
    abstract fun documentDao(): DocumentDao
    abstract fun documentChunkDao(): DocumentChunkDao
    abstract fun taskDao(): TaskDao
    abstract fun workflowDao(): WorkflowDao
    abstract fun healthSnapshotDao(): HealthSnapshotDao
    abstract fun improvementProposalDao(): ImprovementProposalDao
    abstract fun proposalHistoryDao(): ProposalHistoryDao
    abstract fun proactiveRuleDao(): ProactiveRuleDao
    abstract fun researchReportDao(): ResearchReportDao

    companion object {
        @Volatile
        private var INSTANCE: JarvisDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `vocabulary` (`term` TEXT NOT NULL, `spokenForms` TEXT NOT NULL, `category` TEXT NOT NULL, PRIMARY KEY(`term`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `voice_profiles` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `speed` REAL NOT NULL, `pitch` REAL NOT NULL, `isDefault` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `api_usage` (`dateStr` TEXT NOT NULL, `callCount` INTEGER NOT NULL, `totalPromptTokens` INTEGER NOT NULL, `totalThoughtTokens` INTEGER NOT NULL, `totalCandidateTokens` INTEGER NOT NULL, `totalLatencyMs` INTEGER NOT NULL, `lastLatencyMs` INTEGER NOT NULL, `lastGeminiLatencyMs` INTEGER NOT NULL, `estimatedCostUsd` REAL NOT NULL, PRIMARY KEY(`dateStr`))"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reminders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `targetEpochMillis` INTEGER NOT NULL, `isAlarm` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `approvals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `toolName` TEXT NOT NULL, `details` TEXT NOT NULL, `expiresAt` INTEGER NOT NULL, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `vocabulary_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `term` TEXT NOT NULL, `spokenForms` TEXT NOT NULL, `category` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "INSERT INTO `vocabulary_new` (`term`, `spokenForms`, `category`, `createdAt`) SELECT `term`, `spokenForms`, `category`, CAST((julianday('now') - 2440587.5)*86400000 AS INTEGER) FROM `vocabulary`"
                )
                db.execSQL("DROP TABLE IF EXISTS `vocabulary`")
                db.execSQL("ALTER TABLE `vocabulary_new` RENAME TO `vocabulary`")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `capability_gaps` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `description` TEXT NOT NULL, `failCount` INTEGER NOT NULL, `exampleInput` TEXT NOT NULL, `priority` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `memory_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memoryKey` TEXT NOT NULL, `action` TEXT NOT NULL, `reason` TEXT NOT NULL, `timestamp` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `memories_new` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, `type` TEXT NOT NULL, `confidence` REAL NOT NULL, `source` TEXT NOT NULL, `tier` TEXT NOT NULL, `importance` REAL NOT NULL, `supersededBy` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`key`))"
                )
                db.execSQL(
                    "INSERT INTO `memories_new` (`key`, `value`, `type`, `confidence`, `source`, `tier`, `importance`, `supersededBy`, `updatedAt`) SELECT `key`, `value`, 'fact', 0.9, 'user_stated', 'archive', 0.5, '', `updatedAt` FROM `memories`"
                )
                db.execSQL("DROP TABLE IF EXISTS `memories`")
                db.execSQL("ALTER TABLE `memories_new` RENAME TO `memories`")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // No-op: schemas v6 and v7 are identical
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `lastAt` INTEGER NOT NULL, `expiresAt` INTEGER NOT NULL, `titleGenerated` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sessionId` INTEGER NOT NULL, `fromUser` INTEGER NOT NULL, `text` TEXT NOT NULL, `time` INTEGER NOT NULL, FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_messages_sessionId_time` ON `messages` (`sessionId`, `time`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `quick_calls` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `question` TEXT NOT NULL, `answer` TEXT NOT NULL, `at` INTEGER NOT NULL)"
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `memories_fts` USING FTS4(`key` TEXT NOT NULL, `value` TEXT NOT NULL, content=`memories`, tokenize=unicode61)"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_memories_fts_BEFORE_UPDATE BEFORE UPDATE ON `memories` BEGIN DELETE FROM `memories_fts` WHERE docid=OLD.rowid; END;"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_memories_fts_BEFORE_DELETE BEFORE DELETE ON `memories` BEGIN DELETE FROM `memories_fts` WHERE docid=OLD.rowid; END;"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_memories_fts_AFTER_UPDATE AFTER UPDATE ON `memories` BEGIN INSERT INTO `memories_fts`(docid, `key`, `value`) VALUES (NEW.rowid, NEW.`key`, NEW.`value`); END;"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_memories_fts_AFTER_INSERT AFTER INSERT ON `memories` BEGIN INSERT INTO `memories_fts`(docid, `key`, `value`) VALUES (NEW.rowid, NEW.`key`, NEW.`value`); END;"
                )
                db.execSQL(
                    "INSERT INTO `memories_fts`(`memories_fts`) VALUES('rebuild')"
                )
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `logs` ADD COLUMN `promptVersion` TEXT NOT NULL DEFAULT 'unknown'")
                db.execSQL("ALTER TABLE `logs` ADD COLUMN `modelId` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `memories` ADD COLUMN `provenance` TEXT NOT NULL DEFAULT 'user_stated'")
                db.execSQL("ALTER TABLE `memories` ADD COLUMN `provenanceDetail` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `memories` SET `provenance` = 'inferred' WHERE `source` = 'inferred'")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `documents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `filePath` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `document_chunks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `documentId` INTEGER NOT NULL, `content` TEXT NOT NULL, `embeddingBlob` BLOB NOT NULL, `chunkIndex` INTEGER NOT NULL)"
                )
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tasks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `status` TEXT NOT NULL, `progress` INTEGER NOT NULL, `result` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `workflows` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `triggerTime` TEXT NOT NULL DEFAULT '08:00', `cronExpression` TEXT NOT NULL DEFAULT '08:00', `toolName` TEXT NOT NULL DEFAULT 'web_search', `toolArgs` TEXT NOT NULL DEFAULT '{}', `promptTemplate` TEXT NOT NULL DEFAULT '', `isEnabled` INTEGER NOT NULL, `lastRunAt` INTEGER NOT NULL DEFAULT 0, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `approvals` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'text'")
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `plan` TEXT")
            }
        }

        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `proactive_rules` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `eventType` TEXT NOT NULL, `condition` TEXT NOT NULL, `actionSpeakText` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL, `lastTriggeredAt` INTEGER NOT NULL, `cooldownMinutes` INTEGER NOT NULL, `quietHoursStart` INTEGER NOT NULL, `quietHoursEnd` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
            }
        }

        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `research_reports` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `query` TEXT NOT NULL, `reportMarkdown` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
            }
        }

        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `workflows` ADD COLUMN `graphJson` TEXT")
            }
        }

        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `memories` ADD COLUMN `happenedAt` INTEGER")
                db.execSQL("ALTER TABLE `memories` ADD COLUMN `expiresAt` INTEGER")
                db.execSQL("ALTER TABLE `memories` ADD COLUMN `lastAccessedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `memories` ADD COLUMN `accessCount` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `system_health_snapshots` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp` INTEGER NOT NULL, `cpuUsage` REAL NOT NULL, `ramUsedMb` INTEGER NOT NULL, `ramTotalMb` INTEGER NOT NULL, `batteryPercent` INTEGER NOT NULL, `thermalStatus` INTEGER NOT NULL, `networkStatus` TEXT NOT NULL, `activeProvider` TEXT NOT NULL, `errorRate` REAL NOT NULL, `lastError` TEXT NOT NULL, `healthStatus` TEXT NOT NULL)"
                )
                db.execSQL("DROP TABLE IF EXISTS `capability_gaps`")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `capability_gaps` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `capabilityName` TEXT NOT NULL, `description` TEXT NOT NULL, `frequency` INTEGER NOT NULL, `lastOccurredAt` INTEGER NOT NULL, `severity` TEXT NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `improvement_proposals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `evidenceJson` TEXT NOT NULL, `impact` TEXT NOT NULL, `cost` TEXT NOT NULL, `requiredPermissions` TEXT NOT NULL, `testPlan` TEXT NOT NULL, `rollbackPlan` TEXT NOT NULL, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `reviewedAt` INTEGER)"
                )
            }
        }

        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `ownerId` TEXT NOT NULL DEFAULT 'owner'")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `accessPolicy` TEXT NOT NULL DEFAULT 'PRIVATE'")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `version` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE `document_chunks` ADD COLUMN `ownerId` TEXT NOT NULL DEFAULT 'owner'")
                db.execSQL("ALTER TABLE `document_chunks` ADD COLUMN `accessPolicy` TEXT NOT NULL DEFAULT 'PRIVATE'")
            }
        }

        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `improvement_proposals` ADD COLUMN `version` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `improvement_proposals` ADD COLUMN `parentProposalId` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `improvement_proposals` ADD COLUMN `implementationStartedAt` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `improvement_proposals` ADD COLUMN `implementationCompletedAt` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `improvement_proposals` ADD COLUMN `rollbackTriggeredAt` INTEGER DEFAULT NULL")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `proposal_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `proposalId` INTEGER NOT NULL, `changeType` TEXT NOT NULL, `changedAt` INTEGER NOT NULL, `changedBy` TEXT NOT NULL, `notes` TEXT NOT NULL)"
                )
            }
        }

        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `system_health_snapshots` ADD COLUMN `isCharging` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `owner_preferences` (`ownerId` INTEGER NOT NULL, `key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`ownerId`, `key`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `owner_memory` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `ownerId` INTEGER NOT NULL, `content` TEXT NOT NULL, `timestamp` INTEGER NOT NULL)"
                )
            }
        }

        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `owner_conversation_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `ownerId` INTEGER NOT NULL, `role` TEXT NOT NULL, `content` TEXT NOT NULL, `timestamp` INTEGER NOT NULL)"
                )
            }
        }

        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Null means legacy/unscoped memory; identified owners only read their own rows.
                db.execSQL("ALTER TABLE `memories` ADD COLUMN `ownerId` INTEGER DEFAULT NULL")
            }
        }

        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `todos` ADD COLUMN `dueAt` INTEGER DEFAULT NULL")
            }
        }

        fun getInstance(context: Context): JarvisDatabase {
            return INSTANCE ?: synchronized(this) {
                try {
                    val passphrase = DatabasePassphraseManager.getOrCreatePassphrase(context)
                    DatabasePassphraseManager.migratePlaintextToEncryptedIfNeeded(context, "jarvis_database", passphrase)
                    val factory = DatabasePassphraseManager.createSupportOpenHelperFactory(passphrase)

                    val instance = Room.databaseBuilder(
                        context.applicationContext,
                        JarvisDatabase::class.java,
                        "jarvis_database"
                    )
                        .openHelperFactory(factory)
                        .addMigrations(
                            MIGRATION_1_2,
                            MIGRATION_2_3,
                            MIGRATION_3_4,
                            MIGRATION_4_5,
                            MIGRATION_5_6,
                            MIGRATION_6_7,
                            MIGRATION_7_8,
                            MIGRATION_8_9,
                            MIGRATION_9_10,
                            MIGRATION_10_11,
                            MIGRATION_11_12,
                            MIGRATION_12_13,
                            MIGRATION_13_14,
                            MIGRATION_14_15,
                            MIGRATION_15_16,
                            MIGRATION_16_17,
                            MIGRATION_17_18,
                            MIGRATION_18_19,
                            MIGRATION_19_20,
                            MIGRATION_20_21,
                            MIGRATION_21_22,
                            MIGRATION_22_23,
                            MIGRATION_23_24,
                            MIGRATION_24_25,
                            MIGRATION_25_26,
                            MIGRATION_26_27,
                            MIGRATION_27_28
                        )
                        .build()
                    runCatching {
                        instance.openHelper.writableDatabase
                            .query("PRAGMA wal_autocheckpoint = 1000")
                            .close()
                    }.onFailure { error ->
                        Log.w("DatabaseInit", "Could not configure WAL auto-checkpoint", error)
                    }
                    INSTANCE = instance
                    instance
                } catch (e: DatabaseCorruptedException) {
                    Log.e("DatabaseInit", "Main database exists but passphrase is missing", e)
                    throw e
                }
            }
        }
    }
}
