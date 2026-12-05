package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import kotlinx.coroutines.flow.Flow

/**
 * 统一路由入口：按 ProviderProfile.protocol 自动分派至 OpenAI 兼容或 Gemini 原生客户端。
 */
class AiClientRouter(
    private val openAiClient: AiClient = OpenAiCompatibleClient(),
    private val geminiClient: AiClient = GeminiNativeClient(),
) : AiClient {

    private fun delegate(protocol: ProviderProtocol): AiClient = when (protocol) {
        ProviderProtocol.OPENAI_COMPATIBLE -> openAiClient
        ProviderProtocol.GEMINI_NATIVE -> geminiClient
    }

    override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> =
        delegate(request.profile.protocol).streamAnalyze(request, apiKey)

    override suspend fun fetchModels(profile: ProviderProfile, apiKey: String): Result<List<String>> =
        delegate(profile.protocol).fetchModels(profile, apiKey)

    override suspend fun testConnection(profile: ProviderProfile, apiKey: String): AiConnectionTestResult =
        delegate(profile.protocol).testConnection(profile, apiKey)

    override suspend fun transcribeAudio(
        profile: ProviderProfile,
        apiKey: String,
        audio: AiMediaAttachment,
        languageHint: String?,
    ): Result<String> = delegate(profile.protocol).transcribeAudio(profile, apiKey, audio, languageHint)
}
