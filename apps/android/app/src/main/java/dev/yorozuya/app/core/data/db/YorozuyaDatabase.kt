package dev.yorozuya.app.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CaptureRecordEntity::class,
        MediaItemEntity::class,
        RecordMarkEntity::class,
        AnalysisResultEntity::class,
        FollowUpMessageEntity::class,
        ProviderProfileEntity::class,
        CustomPromptPresetEntity::class,
        RequestLogEntity::class,
        QuickEntryEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class YorozuyaDatabase : RoomDatabase() {
    abstract fun captureRecordDao(): CaptureRecordDao
    abstract fun providerProfileDao(): ProviderProfileDao
    abstract fun customPromptPresetDao(): CustomPromptPresetDao
    abstract fun requestLogDao(): RequestLogDao
    abstract fun quickEntryDao(): QuickEntryDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `request_logs` (
                        `id` TEXT NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `protocol` TEXT NOT NULL,
                        `operation` TEXT NOT NULL,
                        `endpoint` TEXT NOT NULL,
                        `model` TEXT,
                        `httpStatus` INTEGER,
                        `success` INTEGER NOT NULL,
                        `latencyMs` INTEGER NOT NULL,
                        `inputTokens` INTEGER,
                        `outputTokens` INTEGER,
                        `requestSummary` TEXT NOT NULL,
                        `responseSummary` TEXT NOT NULL,
                        `createdAt` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_request_logs_createdAt` ON `request_logs` (`createdAt`)")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `provider_profiles` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'local'")
                db.execSQL("ALTER TABLE `provider_profiles` ADD COLUMN `cloudProfileId` TEXT")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `request_logs` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'local'")
                db.execSQL("ALTER TABLE `request_logs` ADD COLUMN `cloudProfileId` TEXT")
                db.execSQL("ALTER TABLE `request_logs` ADD COLUMN `scene` TEXT NOT NULL DEFAULT 'other'")
                db.execSQL("ALTER TABLE `request_logs` ADD COLUMN `estimatedCostMicroUsd` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `request_logs` ADD COLUMN `syncedToCloud` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `quick_entries` (
                        `id` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `domain` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `attributesJson` TEXT NOT NULL,
                        `amountValue` REAL,
                        `amountCurrency` TEXT,
                        `amountCategory` TEXT,
                        `amountJpyEquivalent` REAL,
                        `dueAt` TEXT,
                        `completedAt` TEXT,
                        `placeRefJson` TEXT,
                        `sourceType` TEXT,
                        `sourceRecordId` TEXT,
                        `sourceMediaPath` TEXT,
                        `sourceSha256` TEXT,
                        `checklistJson` TEXT NOT NULL DEFAULT '[]',
                        `externalLinksJson` TEXT NOT NULL DEFAULT '{}',
                        `createdAt` TEXT NOT NULL,
                        `updatedAt` TEXT NOT NULL,
                        `deletedAt` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quick_entries_updatedAt` ON `quick_entries` (`updatedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quick_entries_kind` ON `quick_entries` (`kind`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quick_entries_deletedAt` ON `quick_entries` (`deletedAt`)")
            }
        }

        fun create(context: Context): YorozuyaDatabase = Room.databaseBuilder(
            context.applicationContext,
            YorozuyaDatabase::class.java,
            "yorozuya.db",
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .build()
    }
}
