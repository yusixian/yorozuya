package dev.yorozuya.app.core.data.repository

import dev.yorozuya.app.core.data.db.AnalysisResultEntity
import dev.yorozuya.app.core.data.db.CaptureRecordEntity
import dev.yorozuya.app.core.data.db.CaptureRecordWithDetails
import dev.yorozuya.app.core.data.db.CustomPromptPresetEntity
import dev.yorozuya.app.core.data.db.FollowUpMessageEntity
import dev.yorozuya.app.core.data.db.MediaItemEntity
import dev.yorozuya.app.core.data.db.ProviderProfileEntity
import dev.yorozuya.app.core.data.db.RecordMarkEntity
import dev.yorozuya.app.core.data.db.RequestLogEntity
import dev.yorozuya.app.core.data.db.YorozuyaDatabase
import dev.yorozuya.app.core.model.AnalysisResult
import dev.yorozuya.app.core.model.AnalysisStatus
import dev.yorozuya.app.core.model.AnalysisUsage
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.ChunkStatus
import dev.yorozuya.app.core.model.FollowUpMessage
import dev.yorozuya.app.core.model.FollowUpRole
import dev.yorozuya.app.core.model.MediaItem
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.model.PromptCategory
import dev.yorozuya.app.core.model.PromptOutputContract
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.ProviderAudioMode
import dev.yorozuya.app.core.model.ProviderCapabilities
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import dev.yorozuya.app.core.model.ProviderSource
import dev.yorozuya.app.core.util.UuidV7
import dev.yorozuya.app.core.model.RecordMark
import dev.yorozuya.app.core.model.RecordStatus
import dev.yorozuya.app.core.model.RecordToolType
import dev.yorozuya.app.core.model.ToolKind
import dev.yorozuya.app.core.security.SecretStore
import dev.yorozuya.app.core.spec.SpecAssetLoader
import dev.yorozuya.app.core.util.TimeUtil
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class YorozuyaRepository(
    private val db: YorozuyaDatabase,
    private val secretStore: SecretStore,
    private val specAssetLoader: SpecAssetLoader,
    private val json: Json = SpecAssetLoader.DefaultSpecJson,
) {
    private val builtinPresetsCache: List<PromptPreset> by lazy {
        specAssetLoader.loadBuiltinPresets()
    }

    fun observeRecords(): Flow<List<CaptureRecord>> =
        db.captureRecordDao().observeAllActive().map { list -> list.map(::toDomain) }

    fun observeRecord(recordId: String): Flow<CaptureRecord?> =
        db.captureRecordDao().observeById(recordId).map { it?.let(::toDomain) }

    suspend fun getRecord(recordId: String): CaptureRecord? =
        db.captureRecordDao().getById(recordId)?.let(::toDomain)

    suspend fun getRetryableRecords(): List<CaptureRecord> =
        db.captureRecordDao().getRetryableRecords().map(::toDomain)

    suspend fun saveRecord(record: CaptureRecord) {
        db.captureRecordDao().upsertRecord(record.toEntity())
        if (record.mediaItems.isNotEmpty()) {
            db.captureRecordDao().upsertMediaItems(record.mediaItems.map { it.toEntity(record.id) })
        }
        record.marks.forEach { db.captureRecordDao().upsertMark(it.toEntity(record.id)) }
        record.analyses.forEach { db.captureRecordDao().upsertAnalysis(it.toEntity(record.id)) }
        record.followUps.forEach { db.captureRecordDao().upsertFollowUp(it.toEntity(record.id)) }
    }

    suspend fun addMediaItem(recordId: String, item: MediaItem) {
        db.captureRecordDao().upsertMediaItem(item.toEntity(recordId))
        db.captureRecordDao().updateStatus(recordId, RecordStatus.RECORDING.wireName(), TimeUtil.nowIsoUtc())
    }

    suspend fun addMark(recordId: String, mark: RecordMark) {
        db.captureRecordDao().upsertMark(mark.toEntity(recordId))
    }

    suspend fun updateRecordStatus(recordId: String, status: RecordStatus) {
        db.captureRecordDao().updateStatus(recordId, status.wireName(), TimeUtil.nowIsoUtc())
    }

    suspend fun updateRecordTitle(recordId: String, title: String) {
        db.captureRecordDao().updateTitle(recordId, title, TimeUtil.nowIsoUtc())
    }

    suspend fun updateRecordPromptPreset(recordId: String, presetId: String) {
        db.captureRecordDao().updatePromptPresetId(recordId, presetId, TimeUtil.nowIsoUtc())
    }

    suspend fun updateChunkResult(mediaId: String, status: ChunkStatus, transcript: String?) {
        db.captureRecordDao().updateChunkResult(mediaId, status.wireName(), transcript)
    }

    suspend fun upsertAnalysis(recordId: String, analysis: AnalysisResult) {
        db.captureRecordDao().upsertAnalysis(analysis.toEntity(recordId))
    }

    suspend fun addFollowUp(recordId: String, message: FollowUpMessage) {
        db.captureRecordDao().upsertFollowUp(message.toEntity(recordId))
    }

    suspend fun softDeleteRecord(recordId: String) {
        db.captureRecordDao().softDelete(recordId, TimeUtil.nowIsoUtc())
    }

    fun observeTrashRecords(): Flow<List<CaptureRecord>> =
        db.captureRecordDao().observeAllDeleted().map { list -> list.map(::toDomain) }

    suspend fun restoreRecord(recordId: String) {
        db.captureRecordDao().restore(recordId, TimeUtil.nowIsoUtc())
    }

    suspend fun permanentlyDeleteRecord(recordId: String, mediaRootDir: File) {
        db.captureRecordDao().hardDeleteRecord(recordId)
        runCatching { File(mediaRootDir, "records/$recordId").deleteRecursively() }
    }

    suspend fun emptyTrash(mediaRootDir: File) {
        val ids = db.captureRecordDao().getAllDeletedIds()
        ids.forEach { id -> permanentlyDeleteRecord(id, mediaRootDir) }
    }

    suspend fun purgeExpiredTrash(mediaRootDir: File, retentionDays: Long = 30L): Int {
        val cutoff = Instant.now().minus(retentionDays, ChronoUnit.DAYS).toString()
        val expiredIds = db.captureRecordDao().getDeletedIdsBefore(cutoff)
        expiredIds.forEach { id -> permanentlyDeleteRecord(id, mediaRootDir) }
        return expiredIds.size
    }

    // --- Provider Profiles (Keystore 隔离明文 API Key) ---

    fun observeProviders(): Flow<List<ProviderProfile>> =
        db.providerProfileDao().observeAll().map { list -> list.map(::toDomain) }

    suspend fun getProviders(): List<ProviderProfile> =
        db.providerProfileDao().getAll().map(::toDomain)

    suspend fun getDefaultProvider(): ProviderProfile? =
        getProviders().firstOrNull { it.isDefault } ?: getProviders().firstOrNull()

    suspend fun saveProvider(profile: ProviderProfile, plaintextApiKey: String?) {
        if (!plaintextApiKey.isNullOrBlank()) {
            secretStore.putSecret(profile.secretRef, plaintextApiKey.trim())
        }
        val existing = db.providerProfileDao().getAll()
        val shouldBeDefault = profile.isDefault || existing.isEmpty()
        if (shouldBeDefault) {
            db.providerProfileDao().clearDefault()
        }
        db.providerProfileDao().upsert(profile.copy(isDefault = shouldBeDefault).toEntity())
    }

    suspend fun setDefaultProvider(providerId: String) {
        db.providerProfileDao().clearDefault()
        db.providerProfileDao().markDefault(providerId, TimeUtil.nowIsoUtc())
    }

    suspend fun deleteProvider(profile: ProviderProfile) {
        secretStore.deleteSecret(profile.secretRef)
        db.providerProfileDao().deleteById(profile.id)
    }

    fun getProviderApiKey(profile: ProviderProfile): String? =
        secretStore.getSecret(profile.secretRef)

    fun hasProviderApiKey(profile: ProviderProfile): Boolean =
        secretStore.hasSecret(profile.secretRef)

    /**
     * 按 cloudProfileId 增量同步云端托管 AI 配置：
     * - 仅增删改 source == CLOUD_MANAGED 的记录，绝不触碰用户本地自建 BYOK 配置
     * - API Key 加密写入 KeystoreSecretStore，不落明文数据库
     */
    suspend fun syncCloudManagedProviders(
        remoteProfiles: List<dev.yorozuya.app.core.cloud.CloudAiProfileDto>,
    ): Int {
        val allExisting = getProviders()
        val existingCloudByRemoteId = allExisting
            .filter { it.isCloudManaged && !it.cloudProfileId.isNullOrBlank() }
            .associateBy { it.cloudProfileId!! }
        val hasLocalDefault = allExisting.any { !it.isCloudManaged && it.isDefault }
        val remoteIds = remoteProfiles.map { it.cloudProfileId }.toSet()

        // 清理服务端已取消分配或停用的云端配置
        for ((remoteId, localCopy) in existingCloudByRemoteId) {
            if (remoteId !in remoteIds) {
                secretStore.deleteSecret(localCopy.secretRef)
                db.providerProfileDao().deleteById(localCopy.id)
            }
        }

        val now = TimeUtil.nowIsoUtc()
        var syncedDefaultId: String? = null

        for (remote in remoteProfiles) {
            val prev = existingCloudByRemoteId[remote.cloudProfileId]
            val localId = prev?.id ?: UuidV7.generate()
            val secretRef = prev?.secretRef ?: "ks:cloud_${remote.cloudProfileId.replace(Regex("[^a-zA-Z0-9._-]"), "_")}"
            if (remote.apiKey.isNotBlank()) {
                secretStore.putSecret(secretRef, remote.apiKey.trim())
            }
            val shouldDefault = !hasLocalDefault && (remote.isDefault || remoteProfiles.size == 1)
            if (shouldDefault) {
                syncedDefaultId = localId
            }
            val profile = ProviderProfile(
                id = localId,
                name = remote.name,
                protocol = enumByWire(remote.protocol, ProviderProtocol.OPENAI_COMPATIBLE),
                baseUrl = remote.baseUrl.trim().trimEnd('/'),
                defaultModel = remote.defaultModel.trim(),
                secretRef = secretRef,
                capabilities = ProviderCapabilities(
                    vision = remote.capabilities.vision,
                    audio = remote.capabilities.audio,
                    streaming = remote.capabilities.streaming,
                    stt = remote.capabilities.stt,
                ),
                audioMode = enumByWire(remote.audioMode, ProviderAudioMode.OPENAI_INPUT_AUDIO),
                sttModel = remote.sttModel,
                extraHeaders = remote.extraHeaders,
                isDefault = prev?.isDefault ?: shouldDefault,
                source = ProviderSource.CLOUD_MANAGED,
                cloudProfileId = remote.cloudProfileId,
                createdAt = prev?.createdAt ?: now,
                updatedAt = now,
            )
            db.providerProfileDao().upsert(profile.toEntity())
        }

        val afterAll = getProviders()
        if (afterAll.none { it.isDefault } && afterAll.isNotEmpty()) {
            val pickId = syncedDefaultId ?: afterAll.first().id
            setDefaultProvider(pickId)
        }
        return remoteProfiles.size
    }

    suspend fun clearCloudManagedProviders() {
        val cloudProfiles = getProviders().filter { it.isCloudManaged }
        for (p in cloudProfiles) {
            secretStore.deleteSecret(p.secretRef)
            db.providerProfileDao().deleteById(p.id)
        }
        val remaining = getProviders()
        if (remaining.none { it.isDefault } && remaining.isNotEmpty()) {
            setDefaultProvider(remaining.first().id)
        }
    }

    suspend fun getRecentRequestLogs(limit: Int = 10): List<RequestLogEntity> =
        db.requestLogDao().getRecent(limit)

    // --- Prompt Presets (内置 SSOT 6 套 + 本地自定义) ---

    fun observePromptPresets(): Flow<List<PromptPreset>> =
        db.customPromptPresetDao().observeAll().map { customEntities ->
            val customPresets = customEntities.map(::toDomain)
            (builtinPresetsCache + customPresets).sortedBy { it.sortOrder }
        }

    fun getBuiltinPresets(): List<PromptPreset> = builtinPresetsCache

    suspend fun saveCustomPromptPreset(preset: PromptPreset) {
        require(!preset.isBuiltin) { "内置 SSOT 预设不可直接覆写，请先复制为自定义预设" }
        db.customPromptPresetDao().upsert(preset.toEntity())
    }

    suspend fun deleteCustomPromptPreset(id: String) {
        db.customPromptPresetDao().deleteById(id)
    }

    // --- Request Logs (本地脱敏请求流水，滚动保留最近 200 条) ---

    fun observeRequestLogs(limit: Int = 1000): Flow<List<RequestLogEntity>> =
        db.requestLogDao().observeRecent(limit)

    suspend fun recordRequestLog(log: RequestLogEntity) {
        db.requestLogDao().insert(log)
        db.requestLogDao().pruneOldest(2000)
    }

    suspend fun getPendingCloudUsageLogs(limit: Int = 50): List<RequestLogEntity> =
        db.requestLogDao().getPendingCloudUsage(limit)

    suspend fun markRequestLogsSynced(ids: List<String>) {
        if (ids.isNotEmpty()) {
            db.requestLogDao().markSyncedToCloud(ids)
        }
    }

    suspend fun clearRequestLogs() {
        db.requestLogDao().clearAll()
    }

    // --- Mapping helpers ---

    private fun toDomain(src: CaptureRecordWithDetails): CaptureRecord = CaptureRecord(
        id = src.record.id,
        toolType = enumByWire(src.record.toolType, RecordToolType.VISION),
        title = src.record.title,
        status = enumByWire(src.record.status, RecordStatus.PENDING),
        promptPresetId = src.record.promptPresetId,
        tags = runCatching { json.decodeFromString<List<String>>(src.record.tagsJson) }.getOrDefault(emptyList()),
        mediaItems = src.mediaItems
            .sortedWith(
                compareBy<MediaItemEntity>(
                    { it.chunkIndex ?: Int.MAX_VALUE },
                    { it.capturedAt },
                    { it.relativePath },
                ),
            )
            .map { m ->
                MediaItem(
                    id = m.id,
                    kind = enumByWire(m.kind, MediaKind.IMAGE),
                    mimeType = m.mimeType,
                    relativePath = m.relativePath,
                    sizeBytes = m.sizeBytes,
                    sha256 = m.sha256,
                    durationMs = m.durationMs,
                    chunkIndex = m.chunkIndex,
                    width = m.width,
                    height = m.height,
                    capturedAt = m.capturedAt,
                    chunkStatus = m.chunkStatus?.let { enumByWire(it, ChunkStatus.SAVED) },
                    chunkTranscript = m.chunkTranscript,
                )
            },
        marks = src.marks.sortedBy { it.offsetMs }.map { mk ->
            RecordMark(
                id = mk.id,
                offsetMs = mk.offsetMs,
                label = mk.label,
                createdAt = mk.createdAt,
            )
        },
        analyses = src.analyses.sortedByDescending { it.createdAt }.map { a ->
            AnalysisResult(
                id = a.id,
                providerProfileId = a.providerProfileId,
                model = a.model,
                promptPresetId = a.promptPresetId,
                promptSnapshot = a.promptSnapshot,
                status = enumByWire(a.status, AnalysisStatus.COMPLETED),
                markdown = a.markdown,
                errorMessage = a.errorMessage,
                usage = if (a.inputTokens != null || a.outputTokens != null || a.latencyMs != null) {
                    AnalysisUsage(
                        inputTokens = a.inputTokens ?: 0,
                        outputTokens = a.outputTokens ?: 0,
                        latencyMs = a.latencyMs ?: 0L,
                    )
                } else {
                    null
                },
                createdAt = a.createdAt,
                updatedAt = a.updatedAt,
            )
        },
        followUps = src.followUps.sortedBy { it.createdAt }.map { f ->
            FollowUpMessage(
                id = f.id,
                analysisId = f.analysisId,
                role = enumByWire(f.role, FollowUpRole.USER),
                content = f.content,
                createdAt = f.createdAt,
            )
        },
        createdAt = src.record.createdAt,
        updatedAt = src.record.updatedAt,
        deletedAt = src.record.deletedAt,
    )

    private fun CaptureRecord.toEntity(): CaptureRecordEntity = CaptureRecordEntity(
        id = id,
        toolType = toolType.wireName(),
        title = title,
        status = status.wireName(),
        promptPresetId = promptPresetId,
        tagsJson = json.encodeToString(tags),
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
    )

    private fun MediaItem.toEntity(recordId: String): MediaItemEntity = MediaItemEntity(
        id = id,
        recordId = recordId,
        kind = kind.wireName(),
        mimeType = mimeType,
        relativePath = relativePath,
        sizeBytes = sizeBytes,
        sha256 = sha256,
        durationMs = durationMs,
        chunkIndex = chunkIndex,
        width = width,
        height = height,
        capturedAt = capturedAt,
        chunkStatus = chunkStatus?.wireName(),
        chunkTranscript = chunkTranscript,
    )

    private fun RecordMark.toEntity(recordId: String): RecordMarkEntity = RecordMarkEntity(
        id = id,
        recordId = recordId,
        offsetMs = offsetMs,
        label = label,
        createdAt = createdAt,
    )

    private fun AnalysisResult.toEntity(recordId: String): AnalysisResultEntity = AnalysisResultEntity(
        id = id,
        recordId = recordId,
        providerProfileId = providerProfileId,
        model = model,
        promptPresetId = promptPresetId,
        promptSnapshot = promptSnapshot,
        status = status.wireName(),
        markdown = markdown,
        errorMessage = errorMessage,
        inputTokens = usage?.inputTokens,
        outputTokens = usage?.outputTokens,
        latencyMs = usage?.latencyMs,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun FollowUpMessage.toEntity(recordId: String): FollowUpMessageEntity = FollowUpMessageEntity(
        id = id,
        recordId = recordId,
        analysisId = analysisId,
        role = role.wireName(),
        content = content,
        createdAt = createdAt,
    )

    private fun toDomain(entity: ProviderProfileEntity): ProviderProfile = ProviderProfile(
        id = entity.id,
        name = entity.name,
        protocol = enumByWire(entity.protocol, ProviderProtocol.OPENAI_COMPATIBLE),
        baseUrl = entity.baseUrl,
        defaultModel = entity.defaultModel,
        secretRef = entity.secretRef,
        capabilities = ProviderCapabilities(
            vision = entity.capVision,
            audio = entity.capAudio,
            streaming = entity.capStreaming,
            stt = entity.capStt,
        ),
        audioMode = enumByWire(entity.audioMode, ProviderAudioMode.OPENAI_INPUT_AUDIO),
        sttModel = entity.sttModel,
        extraHeaders = runCatching { json.decodeFromString<Map<String, String>>(entity.extraHeadersJson) }
            .getOrDefault(emptyMap()),
        isDefault = entity.isDefault,
        source = enumByWire(entity.source, ProviderSource.LOCAL),
        cloudProfileId = entity.cloudProfileId,
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
    )

    private fun ProviderProfile.toEntity(): ProviderProfileEntity = ProviderProfileEntity(
        id = id,
        name = name,
        protocol = protocol.wireName(),
        baseUrl = baseUrl,
        defaultModel = defaultModel,
        secretRef = secretRef,
        capVision = capabilities.vision,
        capAudio = capabilities.audio,
        capStreaming = capabilities.streaming,
        capStt = capabilities.stt,
        audioMode = audioMode.wireName(),
        sttModel = sttModel,
        extraHeadersJson = json.encodeToString(extraHeaders),
        isDefault = isDefault,
        source = source.wireName(),
        cloudProfileId = cloudProfileId,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun toDomain(entity: CustomPromptPresetEntity): PromptPreset = PromptPreset(
        id = entity.id,
        title = entity.title,
        subtitle = entity.subtitle,
        category = enumByWire(entity.category, PromptCategory.FREEFORM),
        supportedTools = runCatching {
            json.decodeFromString<List<String>>(entity.supportedToolsJson)
                .map { enumByWire(it, ToolKind.VISION) }
        }.getOrDefault(listOf(ToolKind.VISION, ToolKind.AUDIO)),
        iconKey = entity.iconKey,
        systemPrompt = entity.systemPrompt,
        userPromptTemplate = entity.userPromptTemplate,
        outputContract = PromptOutputContract(format = "markdown", firstHeading = "## 核心结论与行动项"),
        sortOrder = entity.sortOrder,
        isBuiltin = false,
        version = entity.version,
    )

    private fun PromptPreset.toEntity(): CustomPromptPresetEntity = CustomPromptPresetEntity(
        id = id,
        title = title,
        subtitle = subtitle,
        category = category.wireName(),
        supportedToolsJson = json.encodeToString(supportedTools.map { it.wireName() }),
        iconKey = iconKey,
        systemPrompt = systemPrompt,
        userPromptTemplate = userPromptTemplate,
        sortOrder = sortOrder,
        version = version,
    )

    private fun RecordToolType.wireName() = name.lowercase()
    private fun RecordStatus.wireName() = name.lowercase()
    private fun MediaKind.wireName() = name.lowercase()
    private fun ChunkStatus.wireName() = name.lowercase()
    private fun AnalysisStatus.wireName() = name.lowercase()
    private fun FollowUpRole.wireName() = name.lowercase()
    private fun ProviderProtocol.wireName() = name.lowercase()
    private fun ProviderAudioMode.wireName() = name.lowercase()
    private fun ProviderSource.wireName() = name.lowercase()
    private fun PromptCategory.wireName() = name.lowercase()
    private fun ToolKind.wireName() = name.lowercase()

    private inline fun <reified T : Enum<T>> enumByWire(raw: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: fallback
}
