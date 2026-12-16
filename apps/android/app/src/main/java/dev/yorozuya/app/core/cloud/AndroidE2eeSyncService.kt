package dev.yorozuya.app.core.cloud

import dev.yorozuya.app.core.data.repository.YorozuyaRepository
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.FollowUpRole
import dev.yorozuya.app.core.model.RecordToolType
import dev.yorozuya.app.core.security.E2eeSyncCrypto
import dev.yorozuya.app.core.security.SecretStore
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.tools.pocket.AddressProfile
import dev.yorozuya.app.tools.pocket.PocketToolConfigStore
import dev.yorozuya.app.tools.vault.DocumentVaultStore
import dev.yorozuya.app.tools.vault.VaultCardTheme
import dev.yorozuya.app.tools.vault.VaultDocumentItem
import dev.yorozuya.app.tools.vault.VaultItemKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class E2eeSyncSummary(
    val pushedRecords: Int,
    val pushedVaultItems: Int,
    val serverCursor: String,
)

/**
 * Android 端 E2EE 跨端同步服务：
 * - 主密钥 SMK 经 Android Keystore (AES-GCM) 加密保存，绝不明文落盘
 * - 将本地记录（Vision/Audio/Ask）、证件夹（Vault）与片假名地址夹加密为与 Web / Apple 完全一致的 JSON 信封推送至 Portal
 */
class AndroidE2eeSyncService(
    private val apiClient: CloudApiClient,
    private val secretStore: SecretStore,
    private val repository: YorozuyaRepository,
    private val documentVaultStore: DocumentVaultStore?,
    private val pocketToolConfigStore: PocketToolConfigStore?,
) {
    fun currentRecoveryKey(): String? {
        val rawB64 = secretStore.getSecret(E2EE_SMK_SECRET_REF) ?: return null
        return runCatching {
            E2eeSyncCrypto.encodeRecoveryKey(E2eeSyncCrypto.fromBase64(rawB64))
        }.getOrNull()
    }

    fun generateNewSyncKey(): String {
        val smk = E2eeSyncCrypto.generateSyncMasterKey()
        secretStore.putSecret(E2EE_SMK_SECRET_REF, E2eeSyncCrypto.toBase64(smk))
        return E2eeSyncCrypto.encodeRecoveryKey(smk)
    }

    fun importRecoveryKey(recoveryKey: String): Result<String> = runCatching {
        val smk = E2eeSyncCrypto.decodeRecoveryKey(recoveryKey)
        secretStore.putSecret(E2EE_SMK_SECRET_REF, E2eeSyncCrypto.toBase64(smk))
        E2eeSyncCrypto.encodeRecoveryKey(smk)
    }

    suspend fun pushAllToCloud(
        baseUrl: String,
        token: String,
        userId: String,
    ): Result<E2eeSyncSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val smkB64 = secretStore.getSecret(E2EE_SMK_SECRET_REF)
                ?: error("尚未生成或导入 E2EE 同步主密钥")
            val smk = E2eeSyncCrypto.fromBase64(smkB64)
            val recordSubKey = E2eeSyncCrypto.deriveSubKey(smk, "record")
            val vaultSubKey = E2eeSyncCrypto.deriveSubKey(smk, "vault")

            val envelopes = mutableListOf<CloudEncryptedSyncEnvelopeDto>()
            var recordCount = 0
            var vaultCount = 0

            // 1. 加密全部本地记录（含 Vision / Audio / Ask 解读与追问）
            val records = repository.observeRecords().first()
            for (rec in records) {
                val payloadJson = serializeRecordForCrossPlatform(rec)
                val aad = E2eeSyncCrypto.buildSyncAad(userId, "record", rec.id, E2eeSyncCrypto.KEY_VERSION)
                val sealed = E2eeSyncCrypto.encrypt(
                    subKey = recordSubKey,
                    plaintext = payloadJson.toByteArray(Charsets.UTF_8),
                    aad = aad,
                )
                envelopes += CloudEncryptedSyncEnvelopeDto(
                    id = rec.id,
                    entityType = "record",
                    keyVersion = E2eeSyncCrypto.KEY_VERSION,
                    ivBase64 = E2eeSyncCrypto.toBase64(sealed.iv),
                    ciphertextBase64 = E2eeSyncCrypto.toBase64(sealed.ciphertext),
                    ciphertextSha256 = sealed.ciphertextSha256,
                    updatedAt = normalizeIso(rec.updatedAt),
                    deletedAt = rec.deletedAt?.let(::normalizeIso),
                )
                recordCount += 1
            }

            // 2. 加密证件夹（跳过示例卡片）
            val vaultItems = documentVaultStore?.stateFlow?.value?.items.orEmpty().filter { !it.isSample }
            for (item in vaultItems) {
                val payloadJson = serializeVaultItemForCrossPlatform(item)
                val aad = E2eeSyncCrypto.buildSyncAad(userId, "vault_item", item.id, E2eeSyncCrypto.KEY_VERSION)
                val sealed = E2eeSyncCrypto.encrypt(
                    subKey = vaultSubKey,
                    plaintext = payloadJson.toByteArray(Charsets.UTF_8),
                    aad = aad,
                )
                envelopes += CloudEncryptedSyncEnvelopeDto(
                    id = item.id,
                    entityType = "vault_item",
                    keyVersion = E2eeSyncCrypto.KEY_VERSION,
                    ivBase64 = E2eeSyncCrypto.toBase64(sealed.iv),
                    ciphertextBase64 = E2eeSyncCrypto.toBase64(sealed.ciphertext),
                    ciphertextSha256 = sealed.ciphertextSha256,
                    updatedAt = normalizeIso(item.updatedAt),
                    deletedAt = item.deletedAt?.let(::normalizeIso),
                )
                vaultCount += 1
            }

            // 3. 加密日本地址夹（Pocket Address Profiles）
            val pocketCfg = pocketToolConfigStore?.currentConfig()
            val profiles = pocketCfg?.addressProfiles.orEmpty()
            val nowIso = TimeUtil.nowIsoUtc()
            for (profile in profiles) {
                val entityId = "address-profile-${profile.id}"
                val payloadJson = serializeAddressProfileForCrossPlatform(entityId, profile, nowIso)
                val aad = E2eeSyncCrypto.buildSyncAad(userId, "vault_item", entityId, E2eeSyncCrypto.KEY_VERSION)
                val sealed = E2eeSyncCrypto.encrypt(
                    subKey = vaultSubKey,
                    plaintext = payloadJson.toByteArray(Charsets.UTF_8),
                    aad = aad,
                )
                envelopes += CloudEncryptedSyncEnvelopeDto(
                    id = entityId,
                    entityType = "vault_item",
                    keyVersion = E2eeSyncCrypto.KEY_VERSION,
                    ivBase64 = E2eeSyncCrypto.toBase64(sealed.iv),
                    ciphertextBase64 = E2eeSyncCrypto.toBase64(sealed.ciphertext),
                    ciphertextSha256 = sealed.ciphertextSha256,
                    updatedAt = nowIso,
                    deletedAt = null,
                )
                vaultCount += 1
            }

            var latestCursor = "0"
            for (batch in envelopes.chunked(50)) {
                val pushRes = apiClient.pushEncryptedSync(baseUrl, token, batch).getOrThrow()
                latestCursor = pushRes.serverCursor
            }

            E2eeSyncSummary(
                pushedRecords = recordCount,
                pushedVaultItems = vaultCount,
                serverCursor = latestCursor,
            )
        }
    }

    private fun serializeRecordForCrossPlatform(rec: CaptureRecord): String {
        val latestMarkdown = rec.analyses.lastOrNull { it.markdown.isNotBlank() }?.markdown
            ?: rec.analyses.lastOrNull()?.markdown
            ?: ""
        val toolTypeWire = when (rec.toolType) {
            RecordToolType.AUDIO -> "audio"
            RecordToolType.VISION -> "vision"
            RecordToolType.MIXED -> "ask"
        }
        val obj = buildJsonObject {
            put("id", rec.id)
            put("toolType", toolTypeWire)
            put("title", rec.title)
            put("summary", latestMarkdown.take(140))
            if (!rec.promptPresetId.isNullOrBlank()) {
                put("presetId", rec.promptPresetId)
            }
            put("markdownResult", latestMarkdown)
            put(
                "turns",
                buildJsonArray {
                    rec.followUps.forEach { fu ->
                        add(
                            buildJsonObject {
                                put("id", fu.id)
                                put("role", if (fu.role == FollowUpRole.USER) "user" else "assistant")
                                put("content", fu.content)
                                put("createdAt", normalizeIso(fu.createdAt))
                            },
                        )
                    }
                },
            )
            put("attachments", JsonArray(emptyList()))
            put("tags", buildJsonArray { rec.tags.forEach { add(JsonPrimitive(it)) } })
            put("createdAt", normalizeIso(rec.createdAt))
            put("updatedAt", normalizeIso(rec.updatedAt))
            if (rec.deletedAt != null) {
                put("deletedAt", normalizeIso(rec.deletedAt))
            } else {
                put("deletedAt", kotlinx.serialization.json.JsonNull)
            }
        }
        return obj.toString()
    }

    private fun serializeVaultItemForCrossPlatform(item: VaultDocumentItem): String {
        val mappedKind = when {
            item.kind == VaultItemKind.FILE -> "important_doc"
            item.cardTheme == VaultCardTheme.ZAIRYU -> "residence_card"
            item.cardTheme == VaultCardTheme.HOKEN -> "health_insurance"
            item.cardTheme == VaultCardTheme.PASSPORT -> "passport"
            item.cardTheme == VaultCardTheme.MYNUMBER -> "my_number"
            else -> "important_doc"
        }
        val obj = buildJsonObject {
            put("id", item.id)
            put("kind", mappedKind)
            put("title", item.title)
            put("subtitle", item.subtitle.ifBlank { item.kind.label })
            put(
                "fields",
                buildJsonArray {
                    if (item.codeNumber.isNotBlank()) {
                        add(
                            buildJsonObject {
                                put("key", "code_number")
                                put("label", "证件编号")
                                put("value", item.codeNumber)
                                put("sensitive", true)
                            },
                        )
                    }
                    if (item.expiryDate.isNotBlank()) {
                        add(
                            buildJsonObject {
                                put("key", "expiry_date")
                                put("label", "有效期")
                                put("value", item.expiryDate)
                                put("sensitive", false)
                            },
                        )
                    }
                    item.extractedFields.forEach { f ->
                        add(
                            buildJsonObject {
                                put("key", f.key)
                                put("label", f.label)
                                put("value", f.value)
                                put("sensitive", true)
                            },
                        )
                    }
                },
            )
            put("attachments", JsonArray(emptyList()))
            put("notes", item.aiSummary)
            put("createdAt", normalizeIso(item.createdAt))
            put("updatedAt", normalizeIso(item.updatedAt))
            if (item.deletedAt != null) {
                put("deletedAt", normalizeIso(item.deletedAt))
            } else {
                put("deletedAt", kotlinx.serialization.json.JsonNull)
            }
        }
        return obj.toString()
    }

    private fun serializeAddressProfileForCrossPlatform(
        entityId: String,
        profile: AddressProfile,
        nowIso: String,
    ): String {
        val card = profile.card
        val obj = buildJsonObject {
            put("id", entityId)
            put("kind", "address_card")
            put("title", profile.name.ifBlank { card.nameKanji })
            put("subtitle", if (profile.isSelf) "本人日本地址夹" else profile.relation.ifBlank { "联系人地址" })
            put(
                "fields",
                buildJsonArray {
                    fun addField(key: String, label: String, value: String, sensitive: Boolean = false) {
                        if (value.isNotBlank()) {
                            add(
                                buildJsonObject {
                                    put("key", key)
                                    put("label", label)
                                    put("value", value)
                                    put("sensitive", sensitive)
                                },
                            )
                        }
                    }
                    addField("name_kanji", "氏名", card.nameKanji)
                    addField("name_katakana", "フリガナ", card.nameKatakana)
                    addField("postal_code", "郵便番号", card.postalCode)
                    addField("address_ja", "住所", card.addressJa)
                    addField("building_ja", "建物・部屋番号", card.buildingJa)
                    addField("phone", "電話番号", card.phone, sensitive = true)
                    addField("emergency", "緊急連絡先", card.emergencyContact, sensitive = true)
                    addField("medical", "血液型・アレルギー", card.bloodAndAllergy, sensitive = true)
                    profile.extraFields.forEach { ef ->
                        addField("extra_${ef.id}", ef.tag.ifBlank { ef.kind.label }, ef.value, sensitive = true)
                    }
                },
            )
            put("attachments", JsonArray(emptyList()))
            put("notes", "由 Android 端地址夹加密同步")
            put("createdAt", nowIso)
            put("updatedAt", nowIso)
            put("deletedAt", kotlinx.serialization.json.JsonNull)
        }
        return obj.toString()
    }

    private fun normalizeIso(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.endsWith("Z") || Regex("[+-]\\d{2}:\\d{2}$").containsMatchIn(trimmed)) {
            return trimmed
        }
        return if (trimmed.isBlank()) TimeUtil.nowIsoUtc() else "${trimmed}Z"
    }

    companion object {
        const val E2EE_SMK_SECRET_REF = "e2ee_sync_master_key_v1"
    }
}
