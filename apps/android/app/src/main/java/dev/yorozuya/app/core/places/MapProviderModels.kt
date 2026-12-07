package dev.yorozuya.app.core.places

import kotlinx.serialization.Serializable

@Serializable
enum class MapProviderType(val wireName: String, val displayLabel: String) {
    GOOGLE_PLACES_NEW("google_places_new", "Google Places API (New)"),
    PHOTON_OSM("photon_osm", "Photon (OpenStreetMap 免费)"),
}

@Serializable
enum class PlaceFieldTier(val wireName: String, val displayLabel: String) {
    PRO("pro", "Pro 省流档（5,000 次/月免费）"),
    ENTERPRISE("enterprise", "Enterprise 全量档（1,000 次/月免费）"),
}

/**
 * 地图 / Places 服务配置（严格遵循 SSOT：只存 secretRef 引用，绝不持久化明文 API Key）。
 */
@Serializable
data class MapProviderProfile(
    val id: String,
    val name: String,
    val providerType: MapProviderType = MapProviderType.GOOGLE_PLACES_NEW,
    val secretRef: String,
    val fieldTier: PlaceFieldTier = PlaceFieldTier.PRO,
    val fallbackToOsm: Boolean = true,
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
data class PlaceSummary(
    val placeId: String,
    val name: String,
    val address: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val types: List<String> = emptyList(),
    val openNow: Boolean? = null,
    val rating: Double? = null,
    val userRatingCount: Int? = null,
    val phoneNumber: String? = null,
    val websiteUri: String? = null,
    val weekdayDescriptions: List<String> = emptyList(),
    val source: String = "google_places_new",
    val cachedAt: Long = System.currentTimeMillis(),
    val detailsFetchedAt: Long? = null,
) {
    val hasRichDetails: Boolean
        get() = phoneNumber != null || websiteUri != null || weekdayDescriptions.isNotEmpty() || openNow != null
}

@Serializable
data class PlaceAutocompleteItem(
    val placeId: String,
    val primaryText: String,
    val secondaryText: String,
    val fullText: String,
    val source: String = "google_places_new",
)

data class PlaceSearchOutcome(
    val places: List<PlaceSummary>,
    val usedSource: String,
    val fromCache: Boolean = false,
    val fallbackReason: String? = null,
)
