package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.model.AnalysisUsage
import dev.yorozuya.app.core.model.ProviderProfile
import kotlinx.coroutines.flow.Flow

data class AiMediaAttachment(
    val mimeType: String,
    val bytes: ByteArray,
    val fileName: String? = null,
)

data class AiRequest(
    val profile: ProviderProfile,
    val systemPrompt: String,
    val userPrompt: String,
    val attachments: List<AiMediaAttachment> = emptyList(),
    val modelOverride: String? = null,
)

sealed interface AiStreamEvent {
    data class Delta(val text: String) : AiStreamEvent
    data class Completed(val usage: AnalysisUsage? = null) : AiStreamEvent
    data class Error(val message: String, val cause: Throwable? = null) : AiStreamEvent
}

/**
 * 统一的多模态 AI 客户端协议接口，支持 SSE 流式输出。
 */
interface AiClient {
    fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent>
}
