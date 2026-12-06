package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.model.ProviderProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class CachedProviderModels(
    val providerId: String,
    val models: List<String>,
    val fetchedAtMs: Long,
)

/**
 * 全 App 共享的 Provider 模型列表拉取与缓存中心：
 * - 复用 AiClient.fetchModels()，支持 OpenAI 兼容与 Gemini 原生协议。
 * - 默认 10 分钟内复用内存缓存，避免在不同功能入口间反复请求 /models。
 * - 汇率 AI 顾问、屏幕翻译快速模型、自动重命名模型等入口统一共享。
 */
class ProviderModelCatalog(
    private val aiClient: AiClient,
    private val getApiKey: suspend (ProviderProfile) -> String?,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
) {
    private val _cache = MutableStateFlow<Map<String, CachedProviderModels>>(emptyMap())
    val cache: StateFlow<Map<String, CachedProviderModels>> = _cache.asStateFlow()

    fun cachedFor(providerId: String): CachedProviderModels? = _cache.value[providerId]

    suspend fun fetchModels(
        profile: ProviderProfile,
        forceRefresh: Boolean = false,
    ): Result<List<String>> {
        val now = nowMs()
        val existing = _cache.value[profile.id]
        if (!forceRefresh && existing != null && existing.models.isNotEmpty() && (now - existing.fetchedAtMs) < cacheTtlMs) {
            return Result.success(existing.models)
        }
        val apiKey = getApiKey(profile).orEmpty().trim()
        if (apiKey.isBlank()) {
            return Result.failure(IllegalStateException("当前接口「${profile.name}」尚未配置 API Key"))
        }
        val result = aiClient.fetchModels(profile, apiKey)
        result.onSuccess { list ->
            val distinct = list.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            _cache.update { prev ->
                prev + (profile.id to CachedProviderModels(profile.id, distinct, nowMs()))
            }
        }
        return result.map { list -> list.map { it.trim() }.filter { it.isNotBlank() }.distinct() }
    }

    companion object {
        const val DEFAULT_CACHE_TTL_MS: Long = 10 * 60 * 1000L
    }
}
