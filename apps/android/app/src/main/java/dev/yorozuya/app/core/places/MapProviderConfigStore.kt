package dev.yorozuya.app.core.places

import dev.yorozuya.app.core.cloud.CloudMapProfileDto
import dev.yorozuya.app.core.security.SecretStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * 地图 / Places 配置本地仓库：
 * - 元数据持久化在 filesDir/map_providers.json
 * - API Key 经 KeystoreSecretStore (AES-GCM) 加密存放，仅通过 secretRef 引用
 * - 支持云端 Bootstrap 同步与本地个人 Key 覆盖
 */
class MapProviderConfigStore(
    private val storeFile: File,
    private val secretStore: SecretStore,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private val lock = Any()
    private val _profiles = MutableStateFlow(loadProfiles())
    val profiles: StateFlow<List<MapProviderProfile>> = _profiles.asStateFlow()

    fun getProfiles(): List<MapProviderProfile> = _profiles.value

    fun resolveActiveProfile(): MapProviderProfile? {
        val list = _profiles.value
        return list.firstOrNull { it.isDefault } ?: list.firstOrNull()
    }

    fun resolveApiKey(profile: MapProviderProfile?): String? {
        if (profile == null) return null
        return secretStore.getSecret(profile.secretRef)?.takeIf { it.isNotBlank() }
    }

    fun upsertLocalProfile(
        id: String? = null,
        name: String,
        providerType: MapProviderType,
        fieldTier: PlaceFieldTier,
        fallbackToOsm: Boolean,
        rawApiKey: String?,
        isDefault: Boolean,
    ): MapProviderProfile {
        val cleanId = id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val existing = _profiles.value.firstOrNull { it.id == cleanId }
        val secretRef = existing?.secretRef ?: "ks:map_${cleanId.replace("-", "").take(16)}"
        if (!rawApiKey.isNullOrBlank()) {
            secretStore.putSecret(secretRef, rawApiKey.trim())
        }
        val now = System.currentTimeMillis()
        val profile = MapProviderProfile(
            id = cleanId,
            name = name.trim(),
            providerType = providerType,
            secretRef = secretRef,
            fieldTier = fieldTier,
            fallbackToOsm = fallbackToOsm,
            isDefault = isDefault,
            source = "local",
            cloudProfileId = null,
            configVersion = (existing?.configVersion ?: 0) + 1,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        synchronized(lock) {
            val updated = _profiles.value
                .filterNot { it.id == cleanId }
                .map { if (isDefault) it.copy(isDefault = false) else it } + profile
            saveAndEmit(updated)
        }
        return profile
    }

    fun setDefault(profileId: String) {
        synchronized(lock) {
            val updated = _profiles.value.map { it.copy(isDefault = it.id == profileId) }
            saveAndEmit(updated)
        }
    }

    fun deleteProfile(profileId: String) {
        synchronized(lock) {
            val target = _profiles.value.firstOrNull { it.id == profileId }
            if (target != null && !target.isCloudManaged) {
                secretStore.deleteSecret(target.secretRef)
            }
            val remaining = _profiles.value.filterNot { it.id == profileId }
            val fixed = if (remaining.isNotEmpty() && remaining.none { it.isDefault }) {
                remaining.mapIndexed { idx, p -> if (idx == 0) p.copy(isDefault = true) else p }
            } else {
                remaining
            }
            saveAndEmit(fixed)
        }
    }

    fun syncCloudManagedMapProviders(dtos: List<CloudMapProfileDto>): Int {
        synchronized(lock) {
            val localOnes = _profiles.value.filterNot { it.isCloudManaged }
            val oldCloudOnes = _profiles.value.filter { it.isCloudManaged }
            val incomingIds = dtos.map { it.cloudProfileId }.toSet()
            oldCloudOnes.filter { it.cloudProfileId !in incomingIds }.forEach { removed ->
                secretStore.deleteSecret(removed.secretRef)
            }

            val now = System.currentTimeMillis()
            val hasLocalDefault = localOnes.any { it.isDefault }
            val synced = dtos.map { dto ->
                val secretRef = "ks:map_cloud_${dto.cloudProfileId.replace("-", "").take(16)}"
                if (dto.apiKey.isNotBlank()) {
                    secretStore.putSecret(secretRef, dto.apiKey.trim())
                }
                val type = if (dto.providerType == "photon_osm") {
                    MapProviderType.PHOTON_OSM
                } else {
                    MapProviderType.GOOGLE_PLACES_NEW
                }
                val tier = if (dto.fieldTier == "enterprise") {
                    PlaceFieldTier.ENTERPRISE
                } else {
                    PlaceFieldTier.PRO
                }
                MapProviderProfile(
                    id = "cloud:${dto.cloudProfileId}",
                    name = dto.name,
                    providerType = type,
                    secretRef = secretRef,
                    fieldTier = tier,
                    fallbackToOsm = dto.fallbackToOsm,
                    isDefault = !hasLocalDefault && dto.isDefault,
                    source = "cloud",
                    cloudProfileId = dto.cloudProfileId,
                    configVersion = dto.configVersion,
                    createdAt = now,
                    updatedAt = now,
                )
            }
            val combined = localOnes + synced
            val normalized = if (combined.isNotEmpty() && combined.none { it.isDefault }) {
                combined.mapIndexed { idx, p -> if (idx == 0) p.copy(isDefault = true) else p }
            } else {
                combined
            }
            saveAndEmit(normalized)
            return synced.size
        }
    }

    fun clearCloudManagedMapProviders() {
        synchronized(lock) {
            val (cloudOnes, localOnes) = _profiles.value.partition { it.isCloudManaged }
            cloudOnes.forEach { secretStore.deleteSecret(it.secretRef) }
            val fixed = if (localOnes.isNotEmpty() && localOnes.none { it.isDefault }) {
                localOnes.mapIndexed { idx, p -> if (idx == 0) p.copy(isDefault = true) else p }
            } else {
                localOnes
            }
            saveAndEmit(fixed)
        }
    }

    private fun loadProfiles(): List<MapProviderProfile> {
        if (!storeFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<MapProviderProfile>>(storeFile.readText())
        }.getOrDefault(emptyList())
    }

    private fun saveAndEmit(list: List<MapProviderProfile>) {
        storeFile.parentFile?.mkdirs()
        storeFile.writeText(json.encodeToString(list))
        _profiles.value = list
    }
}
