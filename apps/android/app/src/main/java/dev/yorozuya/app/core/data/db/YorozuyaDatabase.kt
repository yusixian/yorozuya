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
    ],
    version = 3,
    exportSchema = false,
)
abstract class YorozuyaDatabase : RoomDatabase() {
    abstract fun captureRecordDao(): CaptureRecordDao
    abstract fun providerProfileDao(): ProviderProfileDao
    abstract fun customPromptPresetDao(): CustomPromptPresetDao
    abstract fun requestLogDao(): RequestLogDao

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

        fun create(context: Context): YorozuyaDatabase = Room.databaseBuilder(
            context.applicationContext,
            YorozuyaDatabase::class.java,
            "yorozuya.db",
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()
    }
}
