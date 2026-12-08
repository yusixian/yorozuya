package dev.yorozuya.app.core.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "capture_records")
data class CaptureRecordEntity(
    @PrimaryKey val id: String,
    val toolType: String,
    val title: String,
    val status: String,
    val promptPresetId: String?,
    val tagsJson: String,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
)

@Entity(
    tableName = "media_items",
    foreignKeys = [
        ForeignKey(
            entity = CaptureRecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["recordId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("recordId")],
)
data class MediaItemEntity(
    @PrimaryKey val id: String,
    val recordId: String,
    val kind: String,
    val mimeType: String,
    val relativePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val durationMs: Long?,
    val chunkIndex: Int?,
    val width: Int?,
    val height: Int?,
    val capturedAt: String,
    val chunkStatus: String?,
    val chunkTranscript: String?,
)

@Entity(
    tableName = "record_marks",
    foreignKeys = [
        ForeignKey(
            entity = CaptureRecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["recordId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("recordId")],
)
data class RecordMarkEntity(
    @PrimaryKey val id: String,
    val recordId: String,
    val offsetMs: Long,
    val label: String?,
    val createdAt: String,
)

@Entity(
    tableName = "analysis_results",
    foreignKeys = [
        ForeignKey(
            entity = CaptureRecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["recordId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("recordId")],
)
data class AnalysisResultEntity(
    @PrimaryKey val id: String,
    val recordId: String,
    val providerProfileId: String,
    val model: String,
    val promptPresetId: String?,
    val promptSnapshot: String,
    val status: String,
    val markdown: String,
    val errorMessage: String?,
    val inputTokens: Int?,
    val outputTokens: Int?,
    val latencyMs: Long?,
    val createdAt: String,
    val updatedAt: String,
)

@Entity(
    tableName = "follow_up_messages",
    foreignKeys = [
        ForeignKey(
            entity = CaptureRecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["recordId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("recordId"), Index("analysisId")],
)
data class FollowUpMessageEntity(
    @PrimaryKey val id: String,
    val recordId: String,
    val analysisId: String,
    val role: String,
    val content: String,
    val createdAt: String,
)

@Entity(tableName = "provider_profiles")
data class ProviderProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val protocol: String,
    val baseUrl: String,
    val defaultModel: String,
    val secretRef: String,
    val capVision: Boolean,
    val capAudio: Boolean,
    val capStreaming: Boolean,
    val capStt: Boolean,
    val audioMode: String,
    val sttModel: String?,
    val extraHeadersJson: String,
    val isDefault: Boolean,
    val source: String = "local",
    val cloudProfileId: String? = null,
    val createdAt: String,
    val updatedAt: String,
)

@Entity(tableName = "custom_prompt_presets")
data class CustomPromptPresetEntity(
    @PrimaryKey val id: String,
    val title: String,
    val subtitle: String,
    val category: String,
    val supportedToolsJson: String,
    val iconKey: String,
    val systemPrompt: String,
    val userPromptTemplate: String,
    val sortOrder: Int,
    val version: Int,
)

/**
 * 脱敏后的本地 AI 请求流水日志（严禁存储明文 API Key 与媒体原始 Base64）。
 */
@Entity(
    tableName = "request_logs",
    indices = [Index("createdAt")],
)
data class RequestLogEntity(
    @PrimaryKey val id: String,
    val providerName: String,
    val protocol: String,
    val operation: String,
    val endpoint: String,
    val model: String?,
    val httpStatus: Int?,
    val success: Boolean,
    val latencyMs: Long,
    val inputTokens: Int?,
    val outputTokens: Int?,
    val requestSummary: String,
    val responseSummary: String,
    val createdAt: String,
    val source: String = "local",
    val cloudProfileId: String? = null,
    val scene: String = "other",
    val estimatedCostMicroUsd: Long = 0L,
    val syncedToCloud: Boolean = false,
)

/**
 * 全量 AI 万事记条目（待办 / 记账 / 笔记 / 任意生活碎片，UUIDv7 主键 + 软删除 + 外部扩展槽）。
 */
@Entity(
    tableName = "quick_entries",
    indices = [
        Index("updatedAt"),
        Index("kind"),
        Index("deletedAt"),
    ],
)
data class QuickEntryEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val domain: String,
    val title: String,
    val body: String,
    val attributesJson: String,
    val amountValue: Double? = null,
    val amountCurrency: String? = null,
    val amountCategory: String? = null,
    val amountJpyEquivalent: Double? = null,
    val dueAt: String? = null,
    val completedAt: String? = null,
    val placeRefJson: String? = null,
    val sourceType: String? = null,
    val sourceRecordId: String? = null,
    val sourceMediaPath: String? = null,
    val sourceSha256: String? = null,
    val checklistJson: String = "[]",
    val externalLinksJson: String = "{}",
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
)
