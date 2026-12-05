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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64

/**
 * Gemini Native 协议客户端：
 * - GET  /v1beta/models
 * - POST /v1beta/models/{model}:streamGenerateContent?alt=sse (多图/音频 inlineData + 多轮追问)
 */
class GeminiNativeClient(
    private val httpClient: OkHttpClient = OpenAiCompatibleClient.defaultHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AiClient {

    override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> = flow {
        val startMs = System.currentTimeMillis()
        val targetModel = request.modelOverride?.takeIf { it.isNotBlank() } ?: request.profile.defaultModel
        val endpoint = "${normalizeBaseUrl(request.profile.baseUrl)}/v1beta/models/$targetModel:streamGenerateContent?alt=sse&key=$apiKey"

        val payload = buildGeneratePayload(request)
        val reqBuilder = Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "text/event-stream")
            .header("Content-Type", "application/json")
        request.profile.extraHeaders.forEach { (k, v) ->
            if (k.isNotBlank()) reqBuilder.header(k.trim(), v.trim())
        }

        try {
            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val errBody = response.body?.string().orEmpty().take(300)
                    emit(AiStreamEvent.Error("Gemini HTTP ${response.code}: $errBody"))
                    return@flow
                }
                val body = response.body ?: run {
                    emit(AiStreamEvent.Error("Gemini 空响应体"))
                    return@flow
                }

                var usage: AnalysisUsage? = null
                body.charStream().buffered().use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val trimmed = line.trim()
                        if (!trimmed.startsWith("data:")) continue
                        val data = trimmed.removePrefix("data:").trim()
                        if (data.isEmpty() || data == "[DONE]") continue

                        val root = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
                        root["usageMetadata"]?.jsonObject?.let { u ->
                            usage = AnalysisUsage(
                                inputTokens = u["promptTokenCount"]?.jsonPrimitive?.intOrNull ?: 0,
                                outputTokens = u["candidatesTokenCount"]?.jsonPrimitive?.intOrNull ?: 0,
                                latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                            )
                        }
                        val parts = root["candidates"]?.jsonArray?.firstOrNull()
                            ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray.orEmpty()
                        parts.forEach { part ->
                            val text = part.jsonObject["text"]?.jsonPrimitive?.content
                            if (!text.isNullOrEmpty()) {
                                emit(AiStreamEvent.Delta(text))
                            }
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
            emit(AiStreamEvent.Error(e.message ?: "Gemini 网络请求异常，原始资料已保存在本地", e))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun fetchModels(profile: ProviderProfile, apiKey: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            val base = normalizeBaseUrl(profile.baseUrl)
            val endpoint = "$base/v1beta/models?key=$apiKey"
            val reqBuilder = Request.Builder()
                .url(endpoint)
                .get()
                .header("Accept", "application/json")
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
                    val models = root["models"]?.jsonArray.orEmpty().mapNotNull { item ->
                        item.jsonObject["name"]?.jsonPrimitive?.content
                            ?.removePrefix("models/")
                            ?.takeIf { it.isNotBlank() }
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
                    message = "Gemini 连接成功，发现 ${models.size} 个模型",
                    discoveredModels = models,
                )
            },
            onFailure = { error ->
                AiConnectionTestResult(
                    ok = false,
                    latencyMs = latency,
                    message = error.message ?: "Gemini 连接失败",
                )
            },
        )
    }

    private fun buildGeneratePayload(request: AiRequest): JsonObject = buildJsonObject {
        if (request.systemPrompt.isNotBlank()) {
            put(
                "systemInstruction",
                buildJsonObject {
                    put(
                        "parts",
                        buildJsonArray {
                            add(buildJsonObject { put("text", request.systemPrompt) })
                        },
                    )
                },
            )
        }
        put(
            "contents",
            buildJsonArray {
                request.history.forEach { msg ->
                    add(
                        buildJsonObject {
                            put("role", if (msg.role == FollowUpRole.USER) "user" else "model")
                            put(
                                "parts",
                                buildJsonArray {
                                    add(buildJsonObject { put("text", msg.content) })
                                },
                            )
                        },
                    )
                }
                add(
                    buildJsonObject {
                        put("role", "user")
                        put(
                            "parts",
                            buildJsonArray {
                                add(buildJsonObject { put("text", request.userPrompt) })
                                request.attachments.forEach { attachment ->
                                    val b64 = Base64.getEncoder().encodeToString(attachment.bytes)
                                    add(
                                        buildJsonObject {
                                            put(
                                                "inlineData",
                                                buildJsonObject {
                                                    put("mimeType", attachment.mimeType)
                                                    put("data", b64)
                                                },
                                            )
                                        },
                                    )
                                }
                            },
                        )
                    },
                )
            },
        )
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun normalizeBaseUrl(raw: String): String =
            raw.trim().trimEnd('/').removeSuffix("/v1beta")
    }
}
