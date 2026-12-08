package dev.yorozuya.app.core.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class CaptureRecordWithDetails(
    @Embedded val record: CaptureRecordEntity,
    @Relation(parentColumn = "id", entityColumn = "recordId")
    val mediaItems: List<MediaItemEntity>,
    @Relation(parentColumn = "id", entityColumn = "recordId")
    val marks: List<RecordMarkEntity>,
    @Relation(parentColumn = "id", entityColumn = "recordId")
    val analyses: List<AnalysisResultEntity>,
    @Relation(parentColumn = "id", entityColumn = "recordId")
    val followUps: List<FollowUpMessageEntity>,
)

@Dao
interface CaptureRecordDao {
    @Transaction
    @Query("SELECT * FROM capture_records WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
    fun observeAllActive(): Flow<List<CaptureRecordWithDetails>>

    @Transaction
    @Query("SELECT * FROM capture_records WHERE id = :recordId AND deletedAt IS NULL LIMIT 1")
    fun observeById(recordId: String): Flow<CaptureRecordWithDetails?>

    @Transaction
    @Query("SELECT * FROM capture_records WHERE id = :recordId AND deletedAt IS NULL LIMIT 1")
    suspend fun getById(recordId: String): CaptureRecordWithDetails?

    @Transaction
    @Query("SELECT * FROM capture_records WHERE deletedAt IS NULL AND status IN ('pending', 'partial_error', 'error')")
    suspend fun getRetryableRecords(): List<CaptureRecordWithDetails>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecord(record: CaptureRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMediaItems(items: List<MediaItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMediaItem(item: MediaItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMark(mark: RecordMarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnalysis(analysis: AnalysisResultEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFollowUp(followUp: FollowUpMessageEntity)

    @Query("UPDATE capture_records SET status = :status, updatedAt = :updatedAt WHERE id = :recordId")
    suspend fun updateStatus(recordId: String, status: String, updatedAt: String)

    @Query("UPDATE capture_records SET title = :title, updatedAt = :updatedAt WHERE id = :recordId")
    suspend fun updateTitle(recordId: String, title: String, updatedAt: String)

    @Query("UPDATE capture_records SET promptPresetId = :presetId, updatedAt = :updatedAt WHERE id = :recordId")
    suspend fun updatePromptPresetId(recordId: String, presetId: String, updatedAt: String)

    @Query("UPDATE capture_records SET deletedAt = :deletedAt, updatedAt = :deletedAt WHERE id = :recordId")
    suspend fun softDelete(recordId: String, deletedAt: String)

    @Transaction
    @Query("SELECT * FROM capture_records WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeAllDeleted(): Flow<List<CaptureRecordWithDetails>>

    @Query("SELECT id FROM capture_records WHERE deletedAt IS NOT NULL")
    suspend fun getAllDeletedIds(): List<String>

    @Query("SELECT id FROM capture_records WHERE deletedAt IS NOT NULL AND deletedAt < :cutoffIso")
    suspend fun getDeletedIdsBefore(cutoffIso: String): List<String>

    @Query("UPDATE capture_records SET deletedAt = NULL, updatedAt = :updatedAt WHERE id = :recordId")
    suspend fun restore(recordId: String, updatedAt: String)

    @Query("DELETE FROM capture_records WHERE id = :recordId")
    suspend fun hardDeleteRecord(recordId: String)

    @Query("UPDATE media_items SET chunkStatus = :status, chunkTranscript = :transcript WHERE id = :mediaId")
    suspend fun updateChunkResult(mediaId: String, status: String, transcript: String?)
}

@Dao
interface ProviderProfileDao {
    @Query("SELECT * FROM provider_profiles ORDER BY isDefault DESC, updatedAt DESC")
    fun observeAll(): Flow<List<ProviderProfileEntity>>

    @Query("SELECT * FROM provider_profiles ORDER BY isDefault DESC, updatedAt DESC")
    suspend fun getAll(): List<ProviderProfileEntity>

    @Query("SELECT * FROM provider_profiles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProviderProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ProviderProfileEntity)

    @Query("UPDATE provider_profiles SET isDefault = 0")
    suspend fun clearDefault()

    @Query("UPDATE provider_profiles SET isDefault = 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun markDefault(id: String, updatedAt: String)

    @Query("DELETE FROM provider_profiles WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface CustomPromptPresetDao {
    @Query("SELECT * FROM custom_prompt_presets ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<CustomPromptPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(preset: CustomPromptPresetEntity)

    @Query("DELETE FROM custom_prompt_presets WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface RequestLogDao {
    @Query("SELECT * FROM request_logs ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 1000): Flow<List<RequestLogEntity>>

    @Query("SELECT * FROM request_logs ORDER BY createdAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 20): List<RequestLogEntity>

    @Query(
        "SELECT * FROM request_logs " +
            "WHERE source = 'cloud' AND syncedToCloud = 0 AND operation IN ('chat_stream', 'follow_up', 'audio_stt') " +
            "ORDER BY createdAt ASC LIMIT :limit",
    )
    suspend fun getPendingCloudUsage(limit: Int = 50): List<RequestLogEntity>

    @Query("UPDATE request_logs SET syncedToCloud = 1 WHERE id IN (:ids)")
    suspend fun markSyncedToCloud(ids: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: RequestLogEntity)

    @Query(
        "DELETE FROM request_logs WHERE id NOT IN " +
            "(SELECT id FROM request_logs ORDER BY createdAt DESC LIMIT :keepCount)",
    )
    suspend fun pruneOldest(keepCount: Int = 2000)

    @Query("DELETE FROM request_logs")
    suspend fun clearAll()
}

@Dao
interface QuickEntryDao {
    @Query("SELECT * FROM quick_entries WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
    fun observeAllActive(): Flow<List<QuickEntryEntity>>

    @Query("SELECT * FROM quick_entries WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
    suspend fun getAllActive(): List<QuickEntryEntity>

    @Query("SELECT * FROM quick_entries WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeAllDeleted(): Flow<List<QuickEntryEntity>>

    @Query("SELECT * FROM quick_entries WHERE id = :id AND deletedAt IS NULL LIMIT 1")
    suspend fun getById(id: String): QuickEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: QuickEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<QuickEntryEntity>)

    @Query("UPDATE quick_entries SET completedAt = :completedAt, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateCompletedAt(id: String, completedAt: String?, updatedAt: String)

    @Query("UPDATE quick_entries SET deletedAt = :deletedAt, updatedAt = :deletedAt WHERE id = :id")
    suspend fun softDelete(id: String, deletedAt: String)

    @Query("UPDATE quick_entries SET deletedAt = NULL, updatedAt = :updatedAt WHERE id = :id")
    suspend fun restore(id: String, updatedAt: String)

    @Query("DELETE FROM quick_entries WHERE id = :id")
    suspend fun hardDelete(id: String)
}
