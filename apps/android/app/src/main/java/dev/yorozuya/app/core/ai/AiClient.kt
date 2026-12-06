package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.model.AnalysisUsage
import dev.yorozuya.app.core.model.FollowUpMessage
import dev.yorozuya.app.core.model.ProviderProfile
import kotlinx.coroutines.flow.Flow

data class AiMediaAttachment(
    val mimeType: String,
    val bytes: ByteArray,
    val fileName: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AiMediaAttachment) return false
        return mimeType == other.mimeType && fileName == other.fileName && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + (fileName?.hashCode() ?: 0)
        return result
    }
}

data class AiRequest(
    val profile: ProviderProfile,
    val systemPrompt: String,
    val userPrompt: String,
    val attachments: List<AiMediaAttachment> = emptyList(),
    val history: List<FollowUpMessage> = emptyList(),
    val historyAttachments: Map<Int, List<AiMediaAttachment>> = emptyMap(),
    val modelOverride: String? = null,
    val scene: String = "other",
)

data class AiConnectionTestResult(
    val ok: Boolean,
    val latencyMs: Long,
    val message: String,
    val discoveredModels: List<String> = emptyList(),
)

sealed interface AiStreamEvent {
    data class Delta(val text: String) : AiStreamEvent
    data class Completed(val usage: AnalysisUsage? = null) : AiStreamEvent
    data class Error(val message: String, val cause: Throwable? = null) : AiStreamEvent
}

/**
 * 统一的多模态 AI 客户端协议接口，支持 SSE 流式输出、模型列表拉取、连通性测试与语音转写。
 */
interface AiClient {
    fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent>

    suspend fun fetchModels(profile: ProviderProfile, apiKey: String): Result<List<String>>

    suspend fun testConnection(profile: ProviderProfile, apiKey: String): AiConnectionTestResult

    suspend fun transcribeAudio(
        profile: ProviderProfile,
        apiKey: String,
        audio: AiMediaAttachment,
        languageHint: String? = "ja",
    ): Result<String> = Result.failure(UnsupportedOperationException("当前协议不支持独立 STT 转写端点"))
}
