package dev.yorozuya.app.core.cloud

import kotlinx.serialization.Serializable

@Serializable
data class CloudUserInfo(
    val id: String,
    val name: String,
    val email: String,
    val role: String = "user",
)

@Serializable
data class CloudStorageInfo(
    val usedBytes: Long = 0L,
    val quotaBytes: Long = 200L * 1024L * 1024L,
    val cloudBackupAvailable: Boolean = true,
)

@Serializable
data class CloudAiCapabilitiesDto(
    val vision: Boolean = true,
    val audio: Boolean = true,
    val streaming: Boolean = true,
    val stt: Boolean = false,
)

@Serializable
data class CloudAiProfileDto(
    val cloudProfileId: String,
    val name: String,
    val protocol: String,
    val baseUrl: String,
    val defaultModel: String,
    val audioMode: String = "openai_input_audio",
    val sttModel: String? = null,
    val capabilities: CloudAiCapabilitiesDto = CloudAiCapabilitiesDto(),
    val extraHeaders: Map<String, String> = emptyMap(),
    val apiKey: String,
    val isDefault: Boolean = false,
    val configVersion: Int = 1,
    val updatedAt: String = "",
)

@Serializable
data class CloudReleaseDto(
    val id: String,
    val channel: String = "stable",
    val versionName: String,
    val versionCode: Int,
    val gitSha: String = "",
    val title: String = "",
    val changelog: String = "",
    val fileName: String = "",
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val forceUpdate: Boolean = false,
    val publishedAt: String = "",
    val downloadPath: String = "",
    val downloadUrl: String = "",
)

@Serializable
data class CloudMapProfileDto(
    val cloudProfileId: String,
    val name: String,
    val providerType: String = "google_places_new",
    val fieldTier: String = "pro",
    val fallbackToOsm: Boolean = true,
    val apiKey: String,
    val isDefault: Boolean = false,
    val configVersion: Int = 1,
    val updatedAt: String = "",
)

@Serializable
data class CloudWebSearchProfileDto(
    val cloudProfileId: String,
    val name: String,
    val providerType: String = "brave",
    val resultCount: Int = 5,
    val apiKey: String,
    val isDefault: Boolean = false,
    val configVersion: Int = 1,
    val updatedAt: String = "",
)

@Serializable
data class CloudBootstrapResponse(
    val user: CloudUserInfo,
    val aiProfiles: List<CloudAiProfileDto> = emptyList(),
    val mapProfiles: List<CloudMapProfileDto> = emptyList(),
    val webSearchProfiles: List<CloudWebSearchProfileDto> = emptyList(),
    val latestRelease: CloudReleaseDto? = null,
    val storage: CloudStorageInfo = CloudStorageInfo(),
)

@Serializable
data class CloudAuthResult(
    val token: String,
    val user: CloudUserInfo,
    val expiresAt: String? = null,
)

@Serializable
data class CloudBugRequestLogDto(
    val operation: String,
    val protocol: String,
    val model: String? = null,
    val httpStatus: Int? = null,
    val success: Boolean,
    val latencyMs: Long,
    val summary: String,
    val createdAt: String,
)

@Serializable
data class CloudBugReportPayload(
    val category: String,
    val description: String,
    val appVersion: String,
    val versionCode: Int,
    val gitSha: String,
    val deviceInfo: String,
    val currentRoute: String = "",
    val crashReport: String = "",
    val recentRequestLogs: List<CloudBugRequestLogDto> = emptyList(),
    val screenshotObjectIds: List<String> = emptyList(),
)

@Serializable
data class CloudBugReportResponse(
    val id: String,
    val createdAt: String,
)

@Serializable
data class CloudScreenshotUploadResponse(
    val objectId: String,
    val sizeBytes: Long,
    val sha256: String = "",
)

@Serializable
data class CloudBackupSummaryDto(
    val id: String,
    val clientRecordId: String,
    val toolType: String,
    val title: String,
    val summary: String = "",
    val totalBytes: Long = 0L,
    val updatedAt: String = "",
)

@Serializable
data class CloudBackupUpsertPayload(
    val clientRecordId: String,
    val toolType: String,
    val title: String,
    val summary: String = "",
    val payloadJson: String,
)

/**
 * 脱敏云端 AI 用量上报事件（仅元数据，严禁包含 Prompt 或媒体正文）。
 */
@Serializable
data class CloudAiUsageEventDto(
    val id: String,
    val cloudProfileId: String? = null,
    val profileName: String = "",
    val protocol: String = "openai_compatible",
    val model: String? = null,
    val operation: String,
    val scene: String = "other",
    val success: Boolean,
    val httpStatus: Int? = null,
    val latencyMs: Long = 0L,
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val occurredAt: String,
)

@Serializable
data class CloudAiUsageBatchPayload(
    val events: List<CloudAiUsageEventDto>,
)

@Serializable
data class CloudAiUsageBatchResponse(
    val accepted: Int = 0,
)

@Serializable
data class CloudEncryptedSyncEnvelopeDto(
    val id: String,
    val entityType: String,
    val keyVersion: Int = 1,
    val ivBase64: String,
    val ciphertextBase64: String,
    val ciphertextSha256: String,
    val updatedAt: String,
    val deletedAt: String? = null,
    val serverSeq: String? = null,
)

@Serializable
data class CloudSyncPullResponse(
    val nextCursor: String = "0",
    val hasMore: Boolean = false,
    val items: List<CloudEncryptedSyncEnvelopeDto> = emptyList(),
)

@Serializable
data class CloudSyncPushPayload(
    val items: List<CloudEncryptedSyncEnvelopeDto>,
)

@Serializable
data class CloudSyncPushResponse(
    val accepted: Int = 0,
    val serverCursor: String = "0",
    val conflicts: List<String> = emptyList(),
)

@Serializable
data class CloudKeyHandoffUploadPayload(
    val code: String,
    val senderPublicKeyX963Base64: String,
    val ivBase64: String,
    val ciphertextBase64: String,
)

@Serializable
data class CloudKeyHandoffClaimResponse(
    val senderPublicKeyX963Base64: String,
    val ivBase64: String,
    val ciphertextBase64: String,
)
