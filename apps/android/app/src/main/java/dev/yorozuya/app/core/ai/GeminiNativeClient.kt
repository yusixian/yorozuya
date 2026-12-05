package dev.yorozuya.app.core.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import okhttp3.OkHttpClient

/**
 * Gemini Native 协议客户端骨架（`streamGenerateContent?alt=sse`）。
 * 后续阶段补充 multipart/inlineData 编码与 OkHttp SSE 解析逻辑。
 */
class GeminiNativeClient(
    @Suppress("unused")
    private val httpClient: OkHttpClient = OkHttpClient(),
) : AiClient {

    override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> = flow {
        val targetModel = request.modelOverride ?: request.profile.defaultModel
        val endpoint = "${request.profile.baseUrl.trimEnd('/')}/v1beta/models/$targetModel:streamGenerateContent?alt=sse"
        emit(
            AiStreamEvent.Error(
                message = "GeminiNativeClient SSE stub not yet wired to network ($endpoint)",
            ),
        )
    }
}
