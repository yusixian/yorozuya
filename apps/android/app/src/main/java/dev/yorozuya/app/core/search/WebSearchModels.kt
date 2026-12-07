package dev.yorozuya.app.core.search

import kotlinx.serialization.Serializable

@Serializable
enum class WebSearchProviderType(val wireName: String, val displayLabel: String) {
    BRAVE("brave", "Brave Search API"),
}

/**
 * 联网搜索服务配置（严格遵循 SSOT：只存 secretRef 引用，绝不持久化明文 API Key）。
 */
@Serializable
data class WebSearchProviderProfile(
    val id: String,
    val name: String,
    val providerType: WebSearchProviderType = WebSearchProviderType.BRAVE,
    val secretRef: String,
    val resultCount: Int = 5,
    val isDefault: Boolean = false,
    val source: String = "local",
    val cloudProfileId: String? = null,
    val configVersion: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val isCloudManaged: Boolean get() = source == "cloud"
}

@Serializable
data class WebSearchResult(
    val title: String,
    val url: String,
    val snippet: String,
)

data class WebSearchOutcome(
    val results: List<WebSearchResult>,
    val usedSource: String,
    val fromCache: Boolean = false,
    val errorMessage: String? = null,
)
