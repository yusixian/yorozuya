package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.model.ProviderProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * OpenAI-Compatible 协议客户端（`/v1/models`、`/v1/chat/completions`、`/v1/audio/transcriptions`）。
 */
class OpenAiCompatibleClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AiClient {

    override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> = flow {
        val endpoint = "${normalizeBaseUrl(request.profile.baseUrl)}/chat/completions"
        emit(
            AiStreamEvent.Error(
                message = "OpenAiCompatibleClient SSE 流式管线将在 M2 接入（目标端点：$endpoint）",
            ),
        )
    }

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

    companion object {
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
