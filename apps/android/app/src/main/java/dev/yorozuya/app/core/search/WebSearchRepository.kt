package dev.yorozuya.app.core.search

import java.util.Locale

/**
 * 统一联网搜索仓库：
 * - 读取本地或云端下发的默认 Brave Search 配置
 * - 短时内存缓存（5 分钟）减少重复查询额度消耗
 */
class WebSearchRepository(
    private val configStore: WebSearchConfigStore,
    private val client: BraveSearchClient,
) {
    private val lock = Any()
    private val queryCache = object : LinkedHashMap<String, Pair<Long, List<WebSearchResult>>>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<WebSearchResult>>>?): Boolean = size > 32
    }

    fun isConfigured(): Boolean = configStore.hasActiveKey()

    suspend fun search(query: String, countOverride: Int? = null): WebSearchOutcome {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return WebSearchOutcome(emptyList(), "none")
        }
        val profile = configStore.resolveActiveProfile()
        val apiKey = configStore.resolveApiKey(profile)
        if (profile == null || apiKey.isNullOrBlank()) {
            return WebSearchOutcome(
                results = emptyList(),
                usedSource = "none",
                errorMessage = "尚未配置 Brave Search API Key",
            )
        }

        val count = (countOverride ?: profile.resultCount).coerceIn(1, 10)
        val cacheKey = "${clean.lowercase(Locale.ROOT)}:$count"
        val now = System.currentTimeMillis()
        synchronized(lock) {
            queryCache[cacheKey]?.let { (ts, cached) ->
                if (now - ts < CACHE_TTL_MS) {
                    return WebSearchOutcome(
                        results = cached,
                        usedSource = profile.providerType.wireName,
                        fromCache = true,
                    )
                }
            }
        }

        val res = client.search(query = clean, apiKey = apiKey, count = count)
        return res.fold(
            onSuccess = { list ->
                synchronized(lock) {
                    queryCache[cacheKey] = System.currentTimeMillis() to list
                }
                WebSearchOutcome(results = list, usedSource = profile.providerType.wireName)
            },
            onFailure = { err ->
                WebSearchOutcome(
                    results = emptyList(),
                    usedSource = profile.providerType.wireName,
                    errorMessage = err.message ?: "联网搜索失败",
                )
            },
        )
    }

    suspend fun testConnection(apiKey: String): Result<List<WebSearchResult>> {
        return client.search(query = "Tokyo weather", apiKey = apiKey, count = 1)
    }

    fun clearCache() {
        synchronized(lock) {
            queryCache.clear()
        }
    }

    companion object {
        private const val CACHE_TTL_MS = 5 * 60 * 1000L
    }
}
