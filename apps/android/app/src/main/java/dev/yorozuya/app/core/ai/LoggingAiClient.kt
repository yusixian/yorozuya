package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.data.db.RequestLogEntity
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * AI 请求日志装饰器：
 * 拦截所有模型列表拉取、连通性测试、流式解读/追问与 STT 请求，
 * 记录耗时、HTTP 状态码、Token 消耗、脱敏端点与错误详情；严禁落盘明文 API Key 与媒体 Base64。
 */
class LoggingAiClient(
    private val delegate: AiClient,
    private val onLogRecorded: suspend (RequestLogEntity) -> Unit,
) : AiClient {

    override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> = flow {
        val startMs = System.currentTimeMillis()
        val model = request.modelOverride?.takeIf { it.isNotBlank() } ?: request.profile.defaultModel
        val endpoint = resolveAnalyzeEndpoint(request.profile, model)
        val reqSummary = buildString {
            append("promptChars=${request.userPrompt.length}")
            if (request.attachments.isNotEmpty()) {
                val grouped = request.attachments.groupingBy { it.mimeType.substringBefore('/') }.eachCount()
                append(", attachments=${request.attachments.size}($grouped)")
            }
            if (request.history.isNotEmpty()) {
                append(", history=${request.history.size}")
            }
            val historyAttachmentList = request.historyAttachments.values.flatten()
            if (historyAttachmentList.isNotEmpty()) {
                val grouped = historyAttachmentList.groupingBy { it.mimeType.substringBefore('/') }.eachCount()
                append(", historyAttachments=${historyAttachmentList.size}($grouped)")
            }
        }

        val preview = StringBuilder()
        var recorded = false

        delegate.streamAnalyze(request, apiKey).collect { event ->
            when (event) {
                is AiStreamEvent.Delta -> {
                    if (preview.length < 240) {
                        preview.append(event.text.take(240 - preview.length))
                    }
                    emit(event)
                }
                is AiStreamEvent.Completed -> {
                    recorded = true
                    val latency = event.usage?.latencyMs?.takeIf { it > 0L }
                        ?: (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    val resolvedScene = resolveStreamScene(request)
                    val inTok = event.usage?.inputTokens
                    val outTok = event.usage?.outputTokens
                    safeRecord(
                        RequestLogEntity(
                            id = UuidV7.generate(),
                            providerName = request.profile.name,
                            protocol = request.profile.protocol.name.lowercase(),
                            operation = if (request.history.isEmpty()) "chat_stream" else "follow_up",
                            endpoint = sanitizeText(endpoint, apiKey),
                            model = model,
                            httpStatus = 200,
                            success = true,
                            latencyMs = latency,
                            inputTokens = inTok,
                            outputTokens = outTok,
                            requestSummary = reqSummary,
                            responseSummary = preview.toString().replace('\n', ' ').trim().ifBlank { "完成（空文本）" },
                            createdAt = TimeUtil.nowIsoUtc(),
                            source = if (request.profile.isCloudManaged) "cloud" else "local",
                            cloudProfileId = request.profile.cloudProfileId,
                            scene = resolvedScene,
                            estimatedCostMicroUsd = AiPricing.estimateCostMicroUsd(model, inTok, outTok),
                        ),
                    )
                    emit(event)
                }
                is AiStreamEvent.Error -> {
                    recorded = true
                    val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                    val sanitizedMsg = sanitizeText(event.message, apiKey)
                    val resolvedScene = resolveStreamScene(request)
                    safeRecord(
                        RequestLogEntity(
                            id = UuidV7.generate(),
                            providerName = request.profile.name,
                            protocol = request.profile.protocol.name.lowercase(),
                            operation = if (request.history.isEmpty()) "chat_stream" else "follow_up",
                            endpoint = sanitizeText(endpoint, apiKey),
                            model = model,
                            httpStatus = extractHttpStatus(sanitizedMsg),
                            success = false,
                            latencyMs = latency,
                            inputTokens = null,
                            outputTokens = null,
                            requestSummary = reqSummary,
                            responseSummary = sanitizedMsg.take(400),
                            createdAt = TimeUtil.nowIsoUtc(),
                            source = if (request.profile.isCloudManaged) "cloud" else "local",
                            cloudProfileId = request.profile.cloudProfileId,
                            scene = resolvedScene,
                            estimatedCostMicroUsd = 0L,
                        ),
                    )
                    emit(event)
                }
            }
        }

        if (!recorded) {
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val resolvedScene = resolveStreamScene(request)
            safeRecord(
                RequestLogEntity(
                    id = UuidV7.generate(),
                    providerName = request.profile.name,
                    protocol = request.profile.protocol.name.lowercase(),
                    operation = "chat_stream",
                    endpoint = sanitizeText(endpoint, apiKey),
                    model = model,
                    httpStatus = null,
                    success = false,
                    latencyMs = latency,
                    inputTokens = null,
                    outputTokens = null,
                    requestSummary = reqSummary,
                    responseSummary = "流式请求被中断或未正常结束",
                    createdAt = TimeUtil.nowIsoUtc(),
                    source = if (request.profile.isCloudManaged) "cloud" else "local",
                    cloudProfileId = request.profile.cloudProfileId,
                    scene = resolvedScene,
                    estimatedCostMicroUsd = 0L,
                ),
            )
        }
    }

    override suspend fun fetchModels(profile: ProviderProfile, apiKey: String): Result<List<String>> {
        val startMs = System.currentTimeMillis()
        val endpoint = resolveModelsEndpoint(profile)
        val result = delegate.fetchModels(profile, apiKey)
        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)

        result.fold(
            onSuccess = { models ->
                safeRecord(
                    RequestLogEntity(
                        id = UuidV7.generate(),
                        providerName = profile.name,
                        protocol = profile.protocol.name.lowercase(),
                        operation = "models",
                        endpoint = sanitizeText(endpoint, apiKey),
                        model = profile.defaultModel,
                        httpStatus = 200,
                        success = true,
                        latencyMs = latency,
                        inputTokens = null,
                        outputTokens = null,
                        requestSummary = "GET models",
                        responseSummary = "发现 ${models.size} 个模型",
                        createdAt = TimeUtil.nowIsoUtc(),
                    ),
                )
            },
            onFailure = { error ->
                val sanitized = sanitizeText(error.message ?: "拉取模型失败", apiKey)
                safeRecord(
                    RequestLogEntity(
                        id = UuidV7.generate(),
                        providerName = profile.name,
                        protocol = profile.protocol.name.lowercase(),
                        operation = "models",
                        endpoint = sanitizeText(endpoint, apiKey),
                        model = profile.defaultModel,
                        httpStatus = extractHttpStatus(sanitized),
                        success = false,
                        latencyMs = latency,
                        inputTokens = null,
                        outputTokens = null,
                        requestSummary = "GET models",
                        responseSummary = sanitized.take(400),
                        createdAt = TimeUtil.nowIsoUtc(),
                    ),
                )
            },
        )
        return result
    }

    override suspend fun testConnection(profile: ProviderProfile, apiKey: String): AiConnectionTestResult {
        val result = delegate.testConnection(profile, apiKey)
        val endpoint = resolveModelsEndpoint(profile)
        val sanitizedMsg = sanitizeText(result.message, apiKey)
        safeRecord(
            RequestLogEntity(
                id = UuidV7.generate(),
                providerName = profile.name,
                protocol = profile.protocol.name.lowercase(),
                operation = "test_connection",
                endpoint = sanitizeText(endpoint, apiKey),
                model = profile.defaultModel,
                httpStatus = if (result.ok) 200 else extractHttpStatus(sanitizedMsg),
                success = result.ok,
                latencyMs = result.latencyMs,
                inputTokens = null,
                outputTokens = null,
                requestSummary = "连通性测试",
                responseSummary = sanitizedMsg.take(400),
                createdAt = TimeUtil.nowIsoUtc(),
            ),
        )
        return result
    }

    override suspend fun transcribeAudio(
        profile: ProviderProfile,
        apiKey: String,
        audio: AiMediaAttachment,
        languageHint: String?,
    ): Result<String> {
        val startMs = System.currentTimeMillis()
        val endpoint = "${OpenAiCompatibleClient.normalizeBaseUrl(profile.baseUrl)}/audio/transcriptions"
        val model = profile.sttModel?.takeIf { it.isNotBlank() } ?: "whisper-1"
        val result = delegate.transcribeAudio(profile, apiKey, audio, languageHint)
        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val reqSummary = "file=${audio.fileName ?: "chunk.m4a"}, bytes=${audio.bytes.size}, lang=${languageHint ?: "auto"}"

        result.fold(
            onSuccess = { text ->
                safeRecord(
                    RequestLogEntity(
                        id = UuidV7.generate(),
                        providerName = profile.name,
                        protocol = profile.protocol.name.lowercase(),
                        operation = "audio_stt",
                        endpoint = sanitizeText(endpoint, apiKey),
                        model = model,
                        httpStatus = 200,
                        success = true,
                        latencyMs = latency,
                        inputTokens = null,
                        outputTokens = null,
                        requestSummary = reqSummary,
                        responseSummary = text.replace('\n', ' ').take(240),
                        createdAt = TimeUtil.nowIsoUtc(),
                        source = if (profile.isCloudManaged) "cloud" else "local",
                        cloudProfileId = profile.cloudProfileId,
                        scene = "audio",
                    ),
                )
            },
            onFailure = { error ->
                val sanitized = sanitizeText(error.message ?: "STT 失败", apiKey)
                safeRecord(
                    RequestLogEntity(
                        id = UuidV7.generate(),
                        providerName = profile.name,
                        protocol = profile.protocol.name.lowercase(),
                        operation = "audio_stt",
                        endpoint = sanitizeText(endpoint, apiKey),
                        model = model,
                        httpStatus = extractHttpStatus(sanitized),
                        success = false,
                        latencyMs = latency,
                        inputTokens = null,
                        outputTokens = null,
                        requestSummary = reqSummary,
                        responseSummary = sanitized.take(400),
                        createdAt = TimeUtil.nowIsoUtc(),
                        source = if (profile.isCloudManaged) "cloud" else "local",
                        cloudProfileId = profile.cloudProfileId,
                        scene = "audio",
                    ),
                )
            },
        )
        return result
    }

    private fun resolveStreamScene(request: AiRequest): String {
        if (request.scene != "other" && request.scene.isNotBlank()) return request.scene
        if (request.history.isNotEmpty()) return "follow_up"
        val hasImage = request.attachments.any { it.mimeType.startsWith("image/") }
        if (hasImage) return "vision"
        val hasAudio = request.attachments.any { it.mimeType.startsWith("audio/") }
        if (hasAudio) return "audio"
        return "other"
    }

    private suspend fun safeRecord(log: RequestLogEntity) {
        runCatching { onLogRecorded(log) }
    }

    private fun resolveModelsEndpoint(profile: ProviderProfile): String = when (profile.protocol) {
        ProviderProtocol.OPENAI_COMPATIBLE -> "${OpenAiCompatibleClient.normalizeBaseUrl(profile.baseUrl)}/models"
        ProviderProtocol.GEMINI_NATIVE -> "${GeminiNativeClient.normalizeBaseUrl(profile.baseUrl)}/v1beta/models"
    }

    private fun resolveAnalyzeEndpoint(profile: ProviderProfile, model: String): String = when (profile.protocol) {
        ProviderProtocol.OPENAI_COMPATIBLE -> "${OpenAiCompatibleClient.normalizeBaseUrl(profile.baseUrl)}/chat/completions"
        ProviderProtocol.GEMINI_NATIVE -> "${GeminiNativeClient.normalizeBaseUrl(profile.baseUrl)}/v1beta/models/$model:streamGenerateContent?alt=sse"
    }

    companion object {
        private val HTTP_CODE_REGEX = Regex("HTTP\\s+(\\d{3})")
        private val KEY_QUERY_REGEX = Regex("([?&]key=)[^&\\s]+", RegexOption.IGNORE_CASE)

        fun extractHttpStatus(message: String): Int? =
            HTTP_CODE_REGEX.find(message)?.groupValues?.getOrNull(1)?.toIntOrNull()

        fun sanitizeText(raw: String, apiKey: String): String {
            var cleaned = KEY_QUERY_REGEX.replace(raw, "$1***")
            if (apiKey.length >= 6) {
                cleaned = cleaned.replace(apiKey, "***")
            }
            return cleaned
        }
    }
}
