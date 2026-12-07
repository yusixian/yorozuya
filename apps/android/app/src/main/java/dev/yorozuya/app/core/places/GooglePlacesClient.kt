package dev.yorozuya.app.core.places

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Google Places API (New) 与 Photon (OpenStreetMap) 免费兜底 HTTP 客户端。
 * 严格控制 X-Goog-FieldMask，避免不必要的 Enterprise SKU 计费。
 */
class GooglePlacesClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    suspend fun searchText(
        query: String,
        apiKey: String,
        nearLat: Double? = null,
        nearLng: Double? = null,
        openNow: Boolean? = null,
        fieldTier: PlaceFieldTier = PlaceFieldTier.PRO,
        maxResults: Int = 5,
        languageCode: String = "ja",
    ): Result<List<PlaceSummary>> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildJsonObject {
                put("textQuery", query.trim())
                put("languageCode", languageCode)
                put("pageSize", maxResults.coerceIn(1, 10))
                if (openNow == true) put("openNow", true)
                if (nearLat != null && nearLng != null) {
                    put(
                        "locationBias",
                        buildJsonObject {
                            put(
                                "circle",
                                buildJsonObject {
                                    put(
                                        "center",
                                        buildJsonObject {
                                            put("latitude", nearLat)
                                            put("longitude", nearLng)
                                        },
                                    )
                                    put("radius", 3000.0)
                                },
                            )
                        },
                    )
                }
            }

            val req = Request.Builder()
                .url("$PLACES_BASE_URL/places:searchText")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("X-Goog-Api-Key", apiKey)
                .header("X-Goog-FieldMask", listFieldMask(fieldTier))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw PlacesHttpException(resp.code, extractGoogleError(raw, resp.code))
                }
                val root = json.parseToJsonElement(raw).jsonObject
                root["places"]?.jsonArray?.mapNotNull { parseGooglePlace(it.jsonObject) }.orEmpty()
            }
        }
    }

    suspend fun searchNearby(
        lat: Double,
        lng: Double,
        apiKey: String,
        radiusMeters: Double = 1200.0,
        includedTypes: List<String> = emptyList(),
        openNow: Boolean? = null,
        fieldTier: PlaceFieldTier = PlaceFieldTier.PRO,
        maxResults: Int = 6,
        languageCode: String = "ja",
    ): Result<List<PlaceSummary>> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildJsonObject {
                put("languageCode", languageCode)
                put("maxResultCount", maxResults.coerceIn(1, 10))
                if (includedTypes.isNotEmpty()) {
                    put("includedTypes", buildJsonArray { includedTypes.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
                }
                put(
                    "locationRestriction",
                    buildJsonObject {
                        put(
                            "circle",
                            buildJsonObject {
                                put(
                                    "center",
                                    buildJsonObject {
                                        put("latitude", lat)
                                        put("longitude", lng)
                                    },
                                )
                                put("radius", radiusMeters.coerceIn(100.0, 20000.0))
                            },
                        )
                    },
                )
            }

            val req = Request.Builder()
                .url("$PLACES_BASE_URL/places:searchNearby")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("X-Goog-Api-Key", apiKey)
                .header("X-Goog-FieldMask", listFieldMask(fieldTier))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw PlacesHttpException(resp.code, extractGoogleError(raw, resp.code))
                }
                val root = json.parseToJsonElement(raw).jsonObject
                val parsed = root["places"]?.jsonArray?.mapNotNull { parseGooglePlace(it.jsonObject) }.orEmpty()
                if (openNow == true && parsed.any { it.openNow != null }) {
                    parsed.filter { it.openNow != false }
                } else {
                    parsed
                }
            }
        }
    }

    suspend fun getPlaceDetails(
        placeId: String,
        apiKey: String,
        languageCode: String = "ja",
    ): Result<PlaceSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$PLACES_BASE_URL/places/${placeId.trim()}".toHttpUrl().newBuilder()
                .addQueryParameter("languageCode", languageCode)
                .build()
            val req = Request.Builder()
                .url(url)
                .get()
                .header("X-Goog-Api-Key", apiKey)
                .header("X-Goog-FieldMask", DETAIL_FIELD_MASK)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw PlacesHttpException(resp.code, extractGoogleError(raw, resp.code))
                }
                val obj = json.parseToJsonElement(raw).jsonObject
                parseGooglePlace(obj, detailsFetched = true)
                    ?: throw IOException("Places 详情解析失败")
            }
        }
    }

    suspend fun autocomplete(
        input: String,
        apiKey: String,
        nearLat: Double? = null,
        nearLng: Double? = null,
        languageCode: String = "ja",
    ): Result<List<PlaceAutocompleteItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildJsonObject {
                put("input", input.trim())
                put("languageCode", languageCode)
                if (nearLat != null && nearLng != null) {
                    put(
                        "locationBias",
                        buildJsonObject {
                            put(
                                "circle",
                                buildJsonObject {
                                    put(
                                        "center",
                                        buildJsonObject {
                                            put("latitude", nearLat)
                                            put("longitude", nearLng)
                                        },
                                    )
                                    put("radius", 15000.0)
                                },
                            )
                        },
                    )
                }
            }
            val req = Request.Builder()
                .url("$PLACES_BASE_URL/places:autocomplete")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("X-Goog-Api-Key", apiKey)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw PlacesHttpException(resp.code, extractGoogleError(raw, resp.code))
                }
                val root = json.parseToJsonElement(raw).jsonObject
                root["suggestions"]?.jsonArray?.mapNotNull { item ->
                    val pred = item.jsonObject["placePrediction"]?.jsonObject ?: return@mapNotNull null
                    val pid = pred["placeId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val full = pred["text"]?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
                    val struct = pred["structuredFormat"]?.jsonObject
                    val main = struct?.get("mainText")?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull ?: full
                    val sec = struct?.get("secondaryText")?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
                    PlaceAutocompleteItem(
                        placeId = pid,
                        primaryText = main,
                        secondaryText = sec,
                        fullText = full.ifBlank { listOf(main, sec).filter { it.isNotBlank() }.joinToString(" · ") },
                        source = "google_places_new",
                    )
                }.orEmpty()
            }
        }
    }

    /**
     * 免费开源兜底：Photon (OpenStreetMap) 检索。
     */
    suspend fun searchPhoton(
        query: String,
        nearLat: Double? = null,
        nearLng: Double? = null,
        limit: Int = 5,
    ): Result<List<PlaceSummary>> = withContext(Dispatchers.IO) {
        runCatching {
            val builder = "$PHOTON_BASE_URL/api".toHttpUrl().newBuilder()
                .addQueryParameter("q", query.trim())
                .addQueryParameter("limit", limit.coerceIn(1, 10).toString())
            if (nearLat != null && nearLng != null) {
                builder.addQueryParameter("lat", nearLat.toString())
                builder.addQueryParameter("lon", nearLng.toString())
            }
            val req = Request.Builder()
                .url(builder.build())
                .header("User-Agent", "YorozuyaAndroid/1.0")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Photon HTTP ${resp.code}")
                parsePhotonFeatures(resp.body?.string().orEmpty())
            }
        }
    }

    private fun parsePhotonFeatures(raw: String): List<PlaceSummary> {
        val root = json.parseToJsonElement(raw).jsonObject
        val features = root["features"]?.jsonArray ?: JsonArray(emptyList())
        return features.mapNotNull { el ->
            val obj = el.jsonObject
            val props = obj["properties"]?.jsonObject ?: return@mapNotNull null
            val coords = obj["geometry"]?.jsonObject?.get("coordinates")?.jsonArray
            val lon = coords?.getOrNull(0)?.jsonPrimitive?.doubleOrNull
            val lat = coords?.getOrNull(1)?.jsonPrimitive?.doubleOrNull
            val name = props["name"]?.jsonPrimitive?.contentOrNull
                ?: props["street"]?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null
            val addrParts = listOfNotNull(
                props["postcode"]?.jsonPrimitive?.contentOrNull,
                props["state"]?.jsonPrimitive?.contentOrNull,
                props["city"]?.jsonPrimitive?.contentOrNull,
                props["district"]?.jsonPrimitive?.contentOrNull,
                props["street"]?.jsonPrimitive?.contentOrNull,
                props["housenumber"]?.jsonPrimitive?.contentOrNull,
            ).distinct()
            val osmId = props["osm_id"]?.jsonPrimitive?.contentOrNull ?: "${lat}_${lon}"
            PlaceSummary(
                placeId = "osm:$osmId",
                name = name,
                address = addrParts.joinToString(" ").ifBlank { name },
                latitude = lat,
                longitude = lon,
                types = listOfNotNull(props["osm_value"]?.jsonPrimitive?.contentOrNull),
                source = "photon_osm",
            )
        }
    }

    private fun parseGooglePlace(obj: JsonObject, detailsFetched: Boolean = false): PlaceSummary? {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val name = obj["displayName"]?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull ?: return null
        val address = obj["formattedAddress"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val loc = obj["location"]?.jsonObject
        val lat = loc?.get("latitude")?.jsonPrimitive?.doubleOrNull
        val lng = loc?.get("longitude")?.jsonPrimitive?.doubleOrNull
        val types = obj["types"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val currentOpen = obj["currentOpeningHours"]?.jsonObject?.get("openNow")?.jsonPrimitive?.booleanOrNull
        val weekdays = obj["regularOpeningHours"]?.jsonObject?.get("weekdayDescriptions")?.jsonArray
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val rating = obj["rating"]?.jsonPrimitive?.doubleOrNull
        val ratingCount = obj["userRatingCount"]?.jsonPrimitive?.intOrNull
        val phone = obj["nationalPhoneNumber"]?.jsonPrimitive?.contentOrNull
        val website = obj["websiteUri"]?.jsonPrimitive?.contentOrNull
        return PlaceSummary(
            placeId = id,
            name = name,
            address = address,
            latitude = lat,
            longitude = lng,
            types = types,
            openNow = currentOpen,
            rating = rating,
            userRatingCount = ratingCount,
            phoneNumber = phone,
            websiteUri = website,
            weekdayDescriptions = weekdays,
            source = "google_places_new",
            detailsFetchedAt = if (detailsFetched || weekdays.isNotEmpty() || phone != null) System.currentTimeMillis() else null,
        )
    }

    private fun listFieldMask(tier: PlaceFieldTier): String = when (tier) {
        PlaceFieldTier.PRO -> PRO_LIST_MASK
        PlaceFieldTier.ENTERPRISE -> ENT_LIST_MASK
    }

    private fun extractGoogleError(raw: String, code: Int): String {
        val msg = runCatching {
            json.parseToJsonElement(raw).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        return msg?.take(160) ?: "Places HTTP $code"
    }

    companion object {
        private const val PLACES_BASE_URL = "https://places.googleapis.com/v1"
        private const val PHOTON_BASE_URL = "https://photon.komoot.io"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private const val PRO_LIST_MASK =
            "places.id,places.displayName,places.formattedAddress,places.location,places.types"
        private const val ENT_LIST_MASK =
            "places.id,places.displayName,places.formattedAddress,places.location,places.types,places.currentOpeningHours.openNow,places.regularOpeningHours.weekdayDescriptions,places.nationalPhoneNumber,places.rating,places.userRatingCount,places.websiteUri"
        private const val DETAIL_FIELD_MASK =
            "id,displayName,formattedAddress,location,types,currentOpeningHours.openNow,regularOpeningHours.weekdayDescriptions,nationalPhoneNumber,rating,userRatingCount,websiteUri"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}

class PlacesHttpException(val code: Int, override val message: String) : IOException(message)
