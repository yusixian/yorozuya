package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.model.AnalysisUsage
import dev.yorozuya.app.core.model.FollowUpRole
import dev.yorozuya.app.core.model.ProviderProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * OpenAI-Compatible 协议客户端：
 * - GET  /v1/models
 * - POST /v1/chat/completions (stream: true SSE + 多图 image_url + 原生 input_audio + 多轮 history)
 * - POST /v1/audio/transcriptions (Whisper 两段式 STT)
 */
class OpenAiCompatibleClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AiClient {

    override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> = flow {
        val startMs = System.currentTimeMillis()
        val endpoint = "${normalizeBaseUrl(request.profile.baseUrl)}/chat/completions"
        val targetModel = request.modelOverride?.takeIf { it.isNotBlank() } ?: request.profile.defaultModel

        val payload = buildChatPayload(request, targetModel)
        val reqBuilder = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "text/event-stream")
            .header("Content-Type", "application/json")
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }
        request.profile.extraHeaders.forEach { (k, v) ->
            if (k.isNotBlank()) reqBuilder.header(k.trim(), v.trim())
        }

        try {
            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val errBody = response.body?.string().orEmpty().take(300)
                    emit(AiStreamEvent.Error("HTTP ${response.code}: $errBody"))
                    return@flow
                }
                val body = response.body ?: run {
                    emit(AiStreamEvent.Error("空响应体"))
                    return@flow
                }

                val contentType = response.header("Content-Type").orEmpty()
                if (contentType.contains("application/json", ignoreCase = true) &&
                    !contentType.contains("event-stream", ignoreCase = true)
                ) {
                    // 兼容部分中转站忽略 stream=true 直接返回完整 JSON 的情况
                    val raw = body.string()
                    val root = json.parseToJsonElement(raw).jsonObject
                    val content = root["choices"]?.jsonArray?.firstOrNull()
                        ?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.content.orEmpty()
                    if (content.isNotEmpty()) emit(AiStreamEvent.Delta(content))
                    emit(AiStreamEvent.Completed(parseUsage(root, startMs)))
                    return@flow
                }

                var usage: AnalysisUsage? = null
                body.charStream().buffered().use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val trimmed = line.trim()
                        if (!trimmed.startsWith("data:")) continue
                        val data = trimmed.removePrefix("data:").trim()
                        if (data.isEmpty()) continue
                        if (data == "[DONE]") break

                        val chunk = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
                        chunk["usage"]?.let { usage = parseUsage(chunk, startMs) }
                        val choices = chunk["choices"]?.jsonArray.orEmpty()
                        val deltaObj = choices.firstOrNull()?.jsonObject?.get("delta")?.jsonObject
                        val deltaText = deltaObj?.get("content")?.jsonPrimitive?.content
                        if (!deltaText.isNullOrEmpty()) {
                            emit(AiStreamEvent.Delta(deltaText))
                        }
                    }
                }
                emit(
                    AiStreamEvent.Completed(
                        usage ?: AnalysisUsage(latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)),
                    ),
                )
            }
        } catch (e: Exception) {
            emit(AiStreamEvent.Error(e.message ?: "网络请求异常，原始资料已安全保存在本地", e))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun fetchModels(profile: ProviderProfile, apiKey: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            val endpoint = "${normalizeBaseUrl(profile.baseUrl)}/models"
            val reqBuilder = Request.Builder()
                .url(endpoint)
                .get()
                .header("Accept", "application/json")
            if (apiKey.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer $apiKey")
            }
            profile.extraHeaders.forEach { (k, v) ->
                if (k.isNotBlank()) reqBuilder.header(k.trim(), v.trim())
            }

            try {
                httpClient.newCall(reqBuilder.build()).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(
                            IOException("HTTP ${response.code}: ${bodyStr.take(200)}"),
                        )
                    }
                    val root = json.parseToJsonElement(bodyStr).jsonObject
                    val data = root["data"]?.jsonArray.orEmpty()
                    val models = data.mapNotNull { item ->
                        item.jsonObject["id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    }.distinct().sorted()
                    Result.success(models)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun testConnection(profile: ProviderProfile, apiKey: String): AiConnectionTestResult {
        val start = System.currentTimeMillis()
        val result = fetchModels(profile, apiKey)
        val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        return result.fold(
            onSuccess = { models ->
                AiConnectionTestResult(
                    ok = true,
                    latencyMs = latency,
                    message = "连接成功，发现 ${models.size} 个可用模型",
                    discoveredModels = models,
                )
            },
            onFailure = { error ->
                AiConnectionTestResult(
                    ok = false,
                    latencyMs = latency,
                    message = error.message ?: "连接失败，请检查 Base URL 或 API Key",
                )
            },
        )
    }

    override suspend fun transcribeAudio(
        profile: ProviderProfile,
        apiKey: String,
        audio: AiMediaAttachment,
        languageHint: String?,
    ): Result<String> = withContext(Dispatchers.IO) {
        val endpoint = "${normalizeBaseUrl(profile.baseUrl)}/audio/transcriptions"
        val sttModel = profile.sttModel?.takeIf { it.isNotBlank() } ?: "whisper-1"
        val fileName = audio.fileName ?: "chunk.m4a"
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                fileName,
                audio.bytes.toRequestBody(audio.mimeType.toMediaType()),
            )
            .addFormDataPart("model", sttModel)
            .apply {
                if (!languageHint.isNullOrBlank()) {
                    addFormDataPart("language", languageHint)
                }
            }
            .build()

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .post(multipart)
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }
        profile.extraHeaders.forEach { (k, v) ->
            if (k.isNotBlank()) reqBuilder.header(k.trim(), v.trim())
        }

        try {
            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IOException("STT HTTP ${response.code}: ${raw.take(200)}"))
                }
                val parsed = runCatching {
                    json.parseToJsonElement(raw).jsonObject["text"]?.jsonPrimitive?.content
                }.getOrNull()
                Result.success(parsed ?: raw)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun buildChatPayload(request: AiRequest, targetModel: String): JsonObject = buildJsonObject {
        put("model", targetModel)
        put("stream", true)
        put("messages", buildMessagesArray(request))
    }

    private fun buildMessagesArray(request: AiRequest): JsonArray = buildJsonArray {
        if (request.systemPrompt.isNotBlank()) {
            add(
                buildJsonObject {
                    put("role", "system")
                    put("content", request.systemPrompt)
                },
            )
        }
        request.history.forEach { msg ->
            add(
                buildJsonObject {
                    put("role", if (msg.role == FollowUpRole.USER) "user" else "assistant")
                    put("content", msg.content)
                },
            )
        }
        if (request.attachments.isEmpty()) {
            add(
                buildJsonObject {
                    put("role", "user")
                    put("content", request.userPrompt)
                },
            )
        } else {
            add(
                buildJsonObject {
                    put("role", "user")
                    put(
                        "content",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "text")
                                    put("text", request.userPrompt)
                                },
                            )
                            request.attachments.forEach { attachment ->
                                val b64 = Base64.getEncoder().encodeToString(attachment.bytes)
                                when {
                                    attachment.mimeType.startsWith("image/") -> {
                                        add(
                                            buildJsonObject {
                                                put("type", "image_url")
                                                put(
                                                    "image_url",
                                                    buildJsonObject {
                                                        put("url", "data:${attachment.mimeType};base64,$b64")
                                                    },
                                                )
                                            },
                                        )
                                    }
                                    attachment.mimeType.startsWith("audio/") -> {
                                        val format = when {
                                            attachment.mimeType.contains("wav") -> "wav"
                                            attachment.mimeType.contains("mpeg") || attachment.mimeType.contains("mp3") -> "mp3"
                                            else -> "mp4"
                                        }
                                        add(
                                            buildJsonObject {
                                                put("type", "input_audio")
                                                put(
                                                    "input_audio",
                                                    buildJsonObject {
                                                        put("data", b64)
                                                        put("format", format)
                                                    },
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        },
                    )
                },
            )
        }
    }

    private fun parseUsage(root: JsonObject, startMs: Long): AnalysisUsage {
        val usageObj = root["usage"]?.jsonObject
        return AnalysisUsage(
            inputTokens = usageObj?.get("prompt_tokens")?.jsonPrimitive?.intOrNull ?: 0,
            outputTokens = usageObj?.get("completion_tokens")?.jsonPrimitive?.intOrNull ?: 0,
            latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
        )
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            return if (trimmed.endsWith("/v1")) trimmed else "$trimmed/v1"
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
