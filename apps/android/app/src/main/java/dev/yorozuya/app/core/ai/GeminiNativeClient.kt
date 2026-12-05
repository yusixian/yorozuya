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

/**
 * Gemini Native 协议客户端（`/v1beta/models`、`streamGenerateContent?alt=sse`）。
 */
class GeminiNativeClient(
    private val httpClient: OkHttpClient = OpenAiCompatibleClient.defaultHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AiClient {

    override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> = flow {
        val targetModel = request.modelOverride ?: request.profile.defaultModel
        val endpoint = "${normalizeBaseUrl(request.profile.baseUrl)}/v1beta/models/$targetModel:streamGenerateContent?alt=sse"
        emit(
            AiStreamEvent.Error(
                message = "GeminiNativeClient SSE 流式管线将在 M2 接入（目标端点：$endpoint）",
            ),
        )
    }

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

    companion object {
        fun normalizeBaseUrl(raw: String): String =
            raw.trim().trimEnd('/').removeSuffix("/v1beta")
    }
}
