package dev.yorozuya.app.core.search

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Brave Search Web API HTTP 客户端。
 * 注意：不手动设置 Accept-Encoding，由 OkHttp 自动透明处理 gzip 解压。
 */
class BraveSearchClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val baseUrl: String = BRAVE_SEARCH_BASE_URL,
) {
    suspend fun search(
        query: String,
        apiKey: String,
        count: Int = 5,
    ): Result<List<WebSearchResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanQuery = query.trim()
            require(cleanQuery.isNotEmpty()) { "搜索关键词不能为空" }
            require(apiKey.isNotBlank()) { "Brave Search API Key 不能为空" }

            val url = "${baseUrl.trimEnd('/')}/res/v1/web/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", cleanQuery)
                .addQueryParameter("count", count.coerceIn(1, 10).toString())
                .build()

            val req = Request.Builder()
                .url(url)
                .get()
                .header("X-Subscription-Token", apiKey.trim())
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw WebSearchHttpException(resp.code, extractBraveError(raw, resp.code))
                }
                val root = json.parseToJsonElement(raw).jsonObject
                val webObj = root["web"]?.jsonObject ?: return@use emptyList()
                val resultsArray = webObj["results"]?.jsonArray ?: return@use emptyList()
                resultsArray.take(count.coerceIn(1, 10)).mapNotNull { elem ->
                    val obj = elem.jsonObject
                    val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val resultUrl = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val snippet = obj["description"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (title.isBlank() || resultUrl.isBlank()) {
                        null
                    } else {
                        WebSearchResult(title = title, url = resultUrl, snippet = snippet)
                    }
                }
            }
        }
    }

    private fun extractBraveError(raw: String, code: Int): String {
        val msg = runCatching {
            val obj = json.parseToJsonElement(raw).jsonObject
            obj["error"]?.jsonObject?.get("detail")?.jsonPrimitive?.contentOrNull
                ?: obj["message"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        return msg?.takeIf { it.isNotBlank() } ?: when (code) {
            401, 403 -> "Brave Search API Key 无效或未授权 (HTTP $code)"
            429 -> "Brave Search 请求额度已达上限 (HTTP 429)"
            else -> "Brave Search 请求失败 (HTTP $code)"
        }
    }

    companion object {
        private const val BRAVE_SEARCH_BASE_URL = "https://api.search.brave.com"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}

class WebSearchHttpException(val code: Int, message: String) : IOException(message)
