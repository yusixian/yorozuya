package dev.yorozuya.app.core.places

import android.net.Uri
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import kotlin.math.round

/**
 * 统一地点数据仓库（Google Places API New + Photon OSM 免费兜底 + 本地持久化缓存）：
 * - 优先使用有效配置的 Google Places API (New)
 * - 命中本地缓存（基础信息 30 天 / 营业时间详情 24 小时）直接零消耗返回
 * - 无 Key 或触发配额限制时无缝降级至 Photon (OSM)
 */
class PlaceRepository(
    private val configStore: MapProviderConfigStore,
    private val client: GooglePlacesClient,
    private val cacheFile: File,
    private val onUsageRecorded: ((cloudProfileId: String?, skuTier: String, scene: String, success: Boolean, httpStatus: Int?, latencyMs: Long) -> Unit)? = null,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val lock = Any()
    private val placeCache: MutableMap<String, PlaceSummary> = loadCache().toMutableMap()
    private val queryCache = object : LinkedHashMap<String, Pair<Long, List<PlaceSummary>>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<PlaceSummary>>>?): Boolean = size > 48
    }

    fun getCachedPlacesCount(): Int = synchronized(lock) { placeCache.size }

    fun clearCache() {
        synchronized(lock) {
            placeCache.clear()
            queryCache.clear()
            runCatching { cacheFile.delete() }
        }
    }

    suspend fun searchText(
        query: String,
        nearLat: Double? = null,
        nearLng: Double? = null,
        openNow: Boolean? = null,
        scene: String = "other",
        forceTier: PlaceFieldTier? = null,
    ): PlaceSearchOutcome {
        val clean = query.trim()
        if (clean.isEmpty()) return PlaceSearchOutcome(emptyList(), "none")
        val snapLat = nearLat?.let { snapCoord(it) }
        val snapLng = nearLng?.let { snapCoord(it) }
        val cacheKey = "text:${clean.lowercase(Locale.ROOT)}:$snapLat:$snapLng:$openNow:${forceTier?.wireName}"
        val now = System.currentTimeMillis()
        synchronized(lock) {
            queryCache[cacheKey]?.let { (ts, list) ->
                if (now - ts < QUERY_TTL_MS) {
                    return PlaceSearchOutcome(list, list.firstOrNull()?.source ?: "cache", fromCache = true)
                }
            }
        }

        val profile = configStore.resolveActiveProfile()
        val apiKey = configStore.resolveApiKey(profile)
        if (profile != null && profile.providerType == MapProviderType.GOOGLE_PLACES_NEW && !apiKey.isNullOrBlank()) {
            val tier = forceTier ?: profile.fieldTier
            val start = System.currentTimeMillis()
            val res = client.searchText(
                query = clean,
                apiKey = apiKey,
                nearLat = snapLat,
                nearLng = snapLng,
                openNow = openNow,
                fieldTier = tier,
            )
            val latency = System.currentTimeMillis() - start
            val err = res.exceptionOrNull()
            onUsageRecorded?.invoke(
                profile.cloudProfileId,
                tier.wireName,
                scene,
                res.isSuccess,
                (err as? PlacesHttpException)?.code,
                latency,
            )
            res.getOrNull()?.let { list ->
                cachePlaces(list)
                synchronized(lock) { queryCache[cacheKey] = System.currentTimeMillis() to list }
                return PlaceSearchOutcome(list, "google_places_new")
            }
            if (!profile.fallbackToOsm) {
                return PlaceSearchOutcome(emptyList(), "google_places_new", fallbackReason = err?.message)
            }
        }

        // 免费开源兜底 Photon (OSM)
        val osmStart = System.currentTimeMillis()
        val osmRes = client.searchPhoton(clean, snapLat, snapLng)
        onUsageRecorded?.invoke(
            null,
            "osm_fallback",
            scene,
            osmRes.isSuccess,
            null,
            System.currentTimeMillis() - osmStart,
        )
        val osmList = osmRes.getOrDefault(emptyList())
        if (osmList.isNotEmpty()) {
            cachePlaces(osmList)
            synchronized(lock) { queryCache[cacheKey] = System.currentTimeMillis() to osmList }
        }
        return PlaceSearchOutcome(
            places = osmList,
            usedSource = "photon_osm",
            fallbackReason = if (apiKey.isNullOrBlank()) "未配置 Places Key，已使用 OSM 免费底座" else "Google Places 暂不可用，已降级 OSM",
        )
    }

    suspend fun searchNearby(
        lat: Double,
        lng: Double,
        includedTypes: List<String> = emptyList(),
        openNow: Boolean = true,
        radiusMeters: Double = 1500.0,
        scene: String = "pocket_nearby",
    ): PlaceSearchOutcome {
        val snapLat = snapCoord(lat)
        val snapLng = snapCoord(lng)
        val cacheKey = "nearby:$snapLat:$snapLng:${includedTypes.joinToString(",")}:$openNow:$radiusMeters"
        val now = System.currentTimeMillis()
        synchronized(lock) {
            queryCache[cacheKey]?.let { (ts, list) ->
                if (now - ts < NEARBY_TTL_MS) {
                    return PlaceSearchOutcome(list, list.firstOrNull()?.source ?: "cache", fromCache = true)
                }
            }
        }

        val profile = configStore.resolveActiveProfile()
        val apiKey = configStore.resolveApiKey(profile)
        if (profile != null && profile.providerType == MapProviderType.GOOGLE_PLACES_NEW && !apiKey.isNullOrBlank()) {
            // openNow 需要 currentOpeningHours.openNow，按需使用 Enterprise 档
            val tier = if (openNow) PlaceFieldTier.ENTERPRISE else profile.fieldTier
            val start = System.currentTimeMillis()
            val res = client.searchNearby(
                lat = snapLat,
                lng = snapLng,
                apiKey = apiKey,
                radiusMeters = radiusMeters,
                includedTypes = includedTypes,
                openNow = openNow,
                fieldTier = tier,
            )
            val err = res.exceptionOrNull()
            onUsageRecorded?.invoke(
                profile.cloudProfileId,
                tier.wireName,
                scene,
                res.isSuccess,
                (err as? PlacesHttpException)?.code,
                System.currentTimeMillis() - start,
            )
            res.getOrNull()?.let { list ->
                cachePlaces(list)
                synchronized(lock) { queryCache[cacheKey] = System.currentTimeMillis() to list }
                return PlaceSearchOutcome(list, "google_places_new")
            }
        }

        // 无 Key 或失败时用 Photon 关键词兜底
        val fallbackQuery = includedTypes.firstOrNull()?.replace("_", " ") ?: "pharmacy"
        val osmList = client.searchPhoton(fallbackQuery, snapLat, snapLng).getOrDefault(emptyList())
        return PlaceSearchOutcome(
            places = osmList,
            usedSource = "photon_osm",
            fallbackReason = "已使用 OSM 免费底座（不保证实时营业状态）",
        )
    }

    suspend fun getPlaceDetails(placeId: String, scene: String = "detail_sheet"): Result<PlaceSummary> {
        val cleanId = placeId.trim()
        val now = System.currentTimeMillis()
        synchronized(lock) {
            placeCache[cleanId]?.let { cached ->
                val detailsAt = cached.detailsFetchedAt
                if (cached.hasRichDetails && detailsAt != null && now - detailsAt < DETAILS_TTL_MS) {
                    return Result.success(cached.copy(source = "cache"))
                }
                if (cleanId.startsWith("osm:")) {
                    return Result.success(cached)
                }
            }
        }

        val profile = configStore.resolveActiveProfile()
        val apiKey = configStore.resolveApiKey(profile)
        if (apiKey.isNullOrBlank()) {
            val fallback = synchronized(lock) { placeCache[cleanId] }
            return if (fallback != null) Result.success(fallback)
            else Result.failure(IllegalStateException("尚未配置 Google Places API Key"))
        }

        val start = System.currentTimeMillis()
        val res = client.getPlaceDetails(cleanId, apiKey)
        val err = res.exceptionOrNull()
        onUsageRecorded?.invoke(
            profile?.cloudProfileId,
            "enterprise",
            scene,
            res.isSuccess,
            (err as? PlacesHttpException)?.code,
            System.currentTimeMillis() - start,
        )
        res.getOrNull()?.let { detail ->
            cachePlaces(listOf(detail))
        }
        return res
    }

    suspend fun autocomplete(
        input: String,
        nearLat: Double? = null,
        nearLng: Double? = null,
        scene: String = "address_autocomplete",
    ): List<PlaceAutocompleteItem> {
        val clean = input.trim()
        if (clean.length < 2) return emptyList()
        val profile = configStore.resolveActiveProfile()
        val apiKey = configStore.resolveApiKey(profile)
        if (profile != null && profile.providerType == MapProviderType.GOOGLE_PLACES_NEW && !apiKey.isNullOrBlank()) {
            val start = System.currentTimeMillis()
            val res = client.autocomplete(clean, apiKey, nearLat, nearLng)
            onUsageRecorded?.invoke(
                profile.cloudProfileId,
                "autocomplete",
                scene,
                res.isSuccess,
                (res.exceptionOrNull() as? PlacesHttpException)?.code,
                System.currentTimeMillis() - start,
            )
            res.getOrNull()?.let { return it }
        }

        // Photon 免费联想兜底
        return client.searchPhoton(clean, nearLat, nearLng).getOrDefault(emptyList()).map {
            PlaceAutocompleteItem(
                placeId = it.placeId,
                primaryText = it.name,
                secondaryText = it.address,
                fullText = "${it.name} · ${it.address}",
                source = "photon_osm",
            )
        }
    }

    fun getCachedPlace(placeId: String): PlaceSummary? = synchronized(lock) { placeCache[placeId] }

    private fun cachePlaces(list: List<PlaceSummary>) {
        if (list.isEmpty()) return
        synchronized(lock) {
            list.forEach { item ->
                val existing = placeCache[item.placeId]
                val merged = if (existing != null && !item.hasRichDetails && existing.hasRichDetails) {
                    item.copy(
                        openNow = existing.openNow,
                        rating = existing.rating,
                        userRatingCount = existing.userRatingCount,
                        phoneNumber = existing.phoneNumber,
                        websiteUri = existing.websiteUri,
                        weekdayDescriptions = existing.weekdayDescriptions,
                        detailsFetchedAt = existing.detailsFetchedAt,
                    )
                } else {
                    item
                }
                placeCache[item.placeId] = merged
            }
            if (placeCache.size > 200) {
                val oldestKeys = placeCache.entries.sortedBy { it.value.cachedAt }.take(placeCache.size - 200).map { it.key }
                oldestKeys.forEach { placeCache.remove(it) }
            }
            runCatching {
                cacheFile.parentFile?.mkdirs()
                cacheFile.writeText(json.encodeToString(placeCache.values.toList()))
            }
        }
    }

    private fun loadCache(): Map<String, PlaceSummary> {
        if (!cacheFile.exists()) return emptyMap()
        val now = System.currentTimeMillis()
        return runCatching {
            json.decodeFromString<List<PlaceSummary>>(cacheFile.readText())
                .filter { now - it.cachedAt < BASE_CACHE_TTL_MS }
                .associateBy { it.placeId }
        }.getOrDefault(emptyMap())
    }

    private fun snapCoord(value: Double): Double = round(value * 1000.0) / 1000.0

    companion object {
        private const val QUERY_TTL_MS = 10 * 60 * 1000L
        private const val NEARBY_TTL_MS = 5 * 60 * 1000L
        private const val DETAILS_TTL_MS = 24 * 60 * 60 * 1000L
        private const val BASE_CACHE_TTL_MS = 30L * 24 * 60 * 60 * 1000L

        fun buildGoogleMapsUrl(place: PlaceSummary): String {
            val builder = Uri.parse("https://www.google.com/maps/search/").buildUpon()
                .appendQueryParameter("api", "1")
            if (place.latitude != null && place.longitude != null) {
                builder.appendQueryParameter("query", "${place.latitude},${place.longitude}")
            } else {
                builder.appendQueryParameter("query", "${place.name} ${place.address}".trim())
            }
            if (!place.placeId.startsWith("osm:") && place.placeId.isNotBlank()) {
                builder.appendQueryParameter("query_place_id", place.placeId)
            }
            return builder.build().toString()
        }

        fun buildGoogleMapsQueryUrl(query: String): String =
            Uri.parse("https://www.google.com/maps/search/").buildUpon()
                .appendQueryParameter("api", "1")
                .appendQueryParameter("query", query.trim())
                .build()
                .toString()
    }
}
