package dev.yorozuya.app.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CaptureRecordEntity::class,
        MediaItemEntity::class,
        RecordMarkEntity::class,
        AnalysisResultEntity::class,
        FollowUpMessageEntity::class,
        ProviderProfileEntity::class,
        CustomPromptPresetEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class YorozuyaDatabase : RoomDatabase() {
    abstract fun captureRecordDao(): CaptureRecordDao
    abstract fun providerProfileDao(): ProviderProfileDao
    abstract fun customPromptPresetDao(): CustomPromptPresetDao

    companion object {
        fun create(context: Context): YorozuyaDatabase = Room.databaseBuilder(
            context.applicationContext,
            YorozuyaDatabase::class.java,
            "yorozuya.db",
        ).build()
    }
}
