package dev.yorozuya.app.core.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import okhttp3.OkHttpClient

/**
 * OpenAI-Compatible 协议客户端骨架（`/v1/chat/completions` + `stream: true`）。
 * 后续阶段补充多模态 content parts 编码与 OkHttp SSE 解析逻辑。
 */
class OpenAiCompatibleClient(
    @Suppress("unused")
    private val httpClient: OkHttpClient = OkHttpClient(),
) : AiClient {

    override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> = flow {
        val endpoint = "${request.profile.baseUrl.trimEnd('/')}/v1/chat/completions"
        emit(
            AiStreamEvent.Error(
                message = "OpenAiCompatibleClient SSE stub not yet wired to network ($endpoint)",
            ),
        )
    }
}
