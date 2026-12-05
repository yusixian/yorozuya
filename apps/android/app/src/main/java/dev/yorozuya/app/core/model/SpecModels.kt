package dev.yorozuya.app.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 对应 packages/spec/schemas/provider.schema.json
 * 注意：绝不在此模型中持久化明文 API Key，仅保留 Keystore 引用 secretRef。
 */
@Serializable
data class ProviderProfile(
    val id: String,
    val name: String,
    val protocol: ProviderProtocol,
    val baseUrl: String,
    val defaultModel: String,
    val secretRef: String,
    val capabilities: ProviderCapabilities,
    val extraHeaders: Map<String, String> = emptyMap(),
    val isDefault: Boolean = false,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
enum class ProviderProtocol {
    @SerialName("gemini_native")
    GEMINI_NATIVE,

    @SerialName("openai_compatible")
    OPENAI_COMPATIBLE,
}

@Serializable
data class ProviderCapabilities(
    val vision: Boolean,
    val audio: Boolean,
    val streaming: Boolean,
)

/**
 * 对应 packages/spec/presets/prompts.json 与 schemas/prompt.schema.json
 */
@Serializable
data class PromptPresetCatalog(
    val schemaVersion: String,
    val presets: List<PromptPreset>,
)

@Serializable
data class PromptPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: PromptCategory,
    val supportedTools: List<ToolKind>,
    val iconKey: String,
    val systemPrompt: String,
    val userPromptTemplate: String,
    val outputContract: PromptOutputContract,
    val sortOrder: Int,
    val isBuiltin: Boolean,
    val version: Int,
)

@Serializable
enum class PromptCategory {
    @SerialName("bureaucracy")
    BUREAUCRACY,

    @SerialName("medical")
    MEDICAL,

    @SerialName("housing")
    HOUSING,

    @SerialName("dining")
    DINING,

    @SerialName("audio_general")
    AUDIO_GENERAL,

    @SerialName("freeform")
    FREEFORM,
}

@Serializable
enum class ToolKind {
    @SerialName("vision")
    VISION,

    @SerialName("audio")
    AUDIO,
}

@Serializable
data class PromptOutputContract(
    val format: String,
    val firstHeading: String,
)

/**
 * 对应 packages/spec/schemas/record.schema.json
 */
@Serializable
data class CaptureRecord(
    val id: String,
    val toolType: RecordToolType,
    val title: String,
    val promptPresetId: String? = null,
    val tags: List<String> = emptyList(),
    val mediaItems: List<MediaItem> = emptyList(),
    val analyses: List<AnalysisResult> = emptyList(),
    val followUps: List<FollowUpMessage> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
)

@Serializable
enum class RecordToolType {
    @SerialName("audio")
    AUDIO,

    @SerialName("vision")
    VISION,

    @SerialName("mixed")
    MIXED,
}

@Serializable
data class MediaItem(
    val id: String,
    val kind: MediaKind,
    val mimeType: String,
    val relativePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val durationMs: Long? = null,
    val chunkIndex: Int? = null,
    val width: Int? = null,
    val height: Int? = null,
    val capturedAt: String,
)

@Serializable
enum class MediaKind {
    @SerialName("audio_chunk")
    AUDIO_CHUNK,

    @SerialName("image")
    IMAGE,
}

@Serializable
data class AnalysisResult(
    val id: String,
    val providerProfileId: String,
    val model: String,
    val promptPresetId: String? = null,
    val promptSnapshot: String,
    val status: AnalysisStatus,
    val markdown: String,
    val errorMessage: String? = null,
    val usage: AnalysisUsage? = null,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
enum class AnalysisStatus {
    @SerialName("pending")
    PENDING,

    @SerialName("streaming")
    STREAMING,

    @SerialName("completed")
    COMPLETED,

    @SerialName("failed")
    FAILED,
}

@Serializable
data class AnalysisUsage(
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val latencyMs: Long = 0,
)

@Serializable
data class FollowUpMessage(
    val id: String,
    val analysisId: String,
    val role: FollowUpRole,
    val content: String,
    val createdAt: String,
)

@Serializable
enum class FollowUpRole {
    @SerialName("user")
    USER,

    @SerialName("assistant")
    ASSISTANT,
}
