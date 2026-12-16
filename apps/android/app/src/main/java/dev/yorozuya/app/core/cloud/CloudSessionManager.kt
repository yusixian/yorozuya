package dev.yorozuya.app.core.cloud

import android.content.Context
import android.net.Uri
import android.os.Build
import dev.yorozuya.app.BuildConfig
import dev.yorozuya.app.core.data.prefs.UserPreferencesRepository
import dev.yorozuya.app.core.data.repository.YorozuyaRepository
import dev.yorozuya.app.core.security.SecretStore
import dev.yorozuya.app.core.util.CrashDiagnostics
import dev.yorozuya.app.core.util.TimeUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

data class CloudSessionUiState(
    val busy: Boolean = false,
    val baseUrl: String = "",
    val loggedIn: Boolean = false,
    val userName: String = "",
    val userEmail: String = "",
    val userRole: String = "user",
    val syncedProviderCount: Int = 0,
    val usedStorageBytes: Long = 0L,
    val quotaStorageBytes: Long = 200L * 1024L * 1024L,
    val lastSyncAt: String = "",
    val statusMessage: String? = null,
    val isError: Boolean = false,
    val e2eeRecoveryKey: String? = null,
    val e2eeSyncBusy: Boolean = false,
    val e2eeSyncMessage: String? = null,
)

/**
 * 进程级云端账号、AI 配置同步与一键报 Bug 管理器：
 * - 会话 Token 与云端下发的 API Key 全部存入 KeystoreSecretStore，绝不落盘明文
 * - 未登录时完全不影响本地 BYOK 与离线使用（守住 Local-First 原则）
 */
class CloudSessionManager(
    private val context: Context,
    private val apiClient: CloudApiClient,
    private val secretStore: SecretStore,
    private val repository: YorozuyaRepository,
    private val userPreferences: UserPreferencesRepository,
    private val mapProviderConfigStore: dev.yorozuya.app.core.places.MapProviderConfigStore? = null,
    private val webSearchConfigStore: dev.yorozuya.app.core.search.WebSearchConfigStore? = null,
    private val documentVaultStore: dev.yorozuya.app.tools.vault.DocumentVaultStore? = null,
    private val pocketToolConfigStore: dev.yorozuya.app.tools.pocket.PocketToolConfigStore? = null,
) {
    private val e2eeSyncService = AndroidE2eeSyncService(
        apiClient = apiClient,
        secretStore = secretStore,
        repository = repository,
        documentVaultStore = documentVaultStore,
        pocketToolConfigStore = pocketToolConfigStore,
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val usageSyncInFlight = AtomicBoolean(false)
    private val usageSyncPending = AtomicBoolean(false)
    private val _state = MutableStateFlow(CloudSessionUiState())
    val state: StateFlow<CloudSessionUiState> = _state.asStateFlow()

    init {
        scope.launch {
            val prefs = userPreferences.preferencesFlow.first()
            val effectiveBase = prefs.cloudBaseUrl.ifBlank { BuildConfig.CLOUD_BASE_URL }
            val hasToken = !secretStore.getSecret(SESSION_TOKEN_SECRET_REF).isNullOrBlank()
            val cloudCount = repository.getProviders().count { it.isCloudManaged }
            _state.update {
                it.copy(
                    baseUrl = effectiveBase,
                    loggedIn = hasToken && prefs.cloudUserEmail.isNotBlank(),
                    userName = prefs.cloudUserName,
                    userEmail = prefs.cloudUserEmail,
                    userRole = prefs.cloudUserRole.ifBlank { "user" },
                    syncedProviderCount = cloudCount,
                    lastSyncAt = prefs.lastCloudSyncAt,
                    e2eeRecoveryKey = e2eeSyncService.currentRecoveryKey(),
                )
            }
        }
    }

    fun getEffectiveBaseUrl(): String =
        _state.value.baseUrl.ifBlank { BuildConfig.CLOUD_BASE_URL }.trim().trimEnd('/')

    fun getSessionToken(): String? = secretStore.getSecret(SESSION_TOKEN_SECRET_REF)

    suspend fun saveBaseUrl(url: String) {
        val cleaned = url.trim().trimEnd('/')
        userPreferences.setCloudBaseUrl(cleaned)
        _state.update { it.copy(baseUrl = cleaned) }
    }

    suspend fun pairWithCode(baseUrl: String, code: String): Result<Unit> {
        val normalized = baseUrl.trim().trimEnd('/')
        _state.update { it.copy(busy = true, statusMessage = null, isError = false) }
        val res = apiClient.pairExchange(normalized, code)
        return res.fold(
            onSuccess = { auth ->
                persistAuthAndSync(normalized, auth)
            },
            onFailure = { e ->
                _state.update {
                    it.copy(
                        busy = false,
                        statusMessage = e.message ?: "配对失败",
                        isError = true,
                    )
                }
                Result.failure(e)
            },
        )
    }

    suspend fun signInWithEmail(baseUrl: String, email: String, password: String): Result<Unit> {
        val normalized = baseUrl.trim().trimEnd('/')
        _state.update { it.copy(busy = true, statusMessage = null, isError = false) }
        val res = apiClient.signInEmail(normalized, email, password)
        return res.fold(
            onSuccess = { auth ->
                persistAuthAndSync(normalized, auth)
            },
            onFailure = { e ->
                _state.update {
                    it.copy(
                        busy = false,
                        statusMessage = e.message ?: "登录失败",
                        isError = true,
                    )
                }
                Result.failure(e)
            },
        )
    }

    suspend fun registerWithInvite(
        baseUrl: String,
        name: String,
        email: String,
        password: String,
        inviteCode: String,
    ): Result<Unit> {
        val normalized = baseUrl.trim().trimEnd('/')
        _state.update { it.copy(busy = true, statusMessage = null, isError = false) }
        val res = apiClient.registerWithInvite(normalized, name, email, password, inviteCode)
        return res.fold(
            onSuccess = { auth ->
                persistAuthAndSync(normalized, auth)
            },
            onFailure = { e ->
                _state.update {
                    it.copy(
                        busy = false,
                        statusMessage = e.message ?: "注册失败",
                        isError = true,
                    )
                }
                Result.failure(e)
            },
        )
    }

    suspend fun syncNow(silent: Boolean = false): Result<CloudBootstrapResponse> {
        val baseUrl = getEffectiveBaseUrl()
        val token = getSessionToken()
        if (baseUrl.isBlank() || token.isNullOrBlank()) {
            return Result.failure(IllegalStateException("尚未登录云端账号"))
        }
        if (!silent) {
            _state.update { it.copy(busy = true, statusMessage = null, isError = false) }
        }
        val res = apiClient.fetchBootstrap(baseUrl, token)
        return res.fold(
            onSuccess = { bootstrap ->
                val syncedCount = repository.syncCloudManagedProviders(bootstrap.aiProfiles)
                secretStore.putSecret(CLOUD_USER_ID_SECRET_REF, bootstrap.user.id)
                val syncedMapCount = mapProviderConfigStore?.syncCloudManagedMapProviders(bootstrap.mapProfiles) ?: 0
                webSearchConfigStore?.syncCloudManagedWebSearchProviders(bootstrap.webSearchProfiles)
                val now = TimeUtil.nowIsoUtc()
                userPreferences.setCloudUserProfile(
                    name = bootstrap.user.name,
                    email = bootstrap.user.email,
                    role = bootstrap.user.role,
                    lastSyncAt = now,
                )
                _state.update {
                    it.copy(
                        busy = false,
                        baseUrl = baseUrl,
                        loggedIn = true,
                        userName = bootstrap.user.name,
                        userEmail = bootstrap.user.email,
                        userRole = bootstrap.user.role,
                        syncedProviderCount = syncedCount,
                        usedStorageBytes = bootstrap.storage.usedBytes,
                        quotaStorageBytes = bootstrap.storage.quotaBytes,
                        lastSyncAt = now,
                        statusMessage = if (silent) null else "同步成功 · 已更新 $syncedCount 个云端 AI 配置",
                        isError = false,
                    )
                }
                syncPendingAiUsageAsync()
                Result.success(bootstrap)
            },
            onFailure = { e ->
                if (e is CloudUnauthorizedException) {
                    clearLocalCloudSession()
                }
                _state.update {
                    it.copy(
                        busy = false,
                        statusMessage = if (silent) it.statusMessage else (e.message ?: "同步失败"),
                        isError = !silent,
                    )
                }
                Result.failure(e)
            },
        )
    }

    suspend fun signOut() {
        val baseUrl = getEffectiveBaseUrl()
        val token = getSessionToken()
        if (baseUrl.isNotBlank() && !token.isNullOrBlank()) {
            apiClient.signOut(baseUrl, token)
        }
        clearLocalCloudSession()
        _state.update {
            it.copy(
                busy = false,
                loggedIn = false,
                userName = "",
                userEmail = "",
                userRole = "user",
                syncedProviderCount = 0,
                usedStorageBytes = 0L,
                statusMessage = "已退出登录并清理云端托管密钥（本地记录和本地自建 Key 完整保留）",
                isError = false,
            )
        }
    }

    suspend fun submitBugReport(
        baseUrlOverride: String? = null,
        category: String,
        description: String,
        includeDiagnostics: Boolean,
        screenshotUris: List<Uri>,
        currentRoute: String = "settings",
    ): Result<CloudBugReportResponse> {
        val baseUrl = baseUrlOverride?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
            ?: getEffectiveBaseUrl()
        if (baseUrl.isBlank()) {
            return Result.failure(IllegalStateException("请先填写云端服务地址"))
        }
        val token = getSessionToken()

        val uploadedScreenshotIds = mutableListOf<String>()
        for (uri in screenshotUris.take(3)) {
            val bytes = readUriBytesLimited(uri, maxBytes = 5 * 1024 * 1024) ?: continue
            val mime = context.contentResolver.getType(uri)?.takeIf {
                it in setOf("image/jpeg", "image/png", "image/webp")
            } ?: "image/jpeg"
            val ext = when (mime) {
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> "jpg"
            }
            val uploadRes = apiClient.uploadBugScreenshot(
                baseUrl = baseUrl,
                token = token,
                bytes = bytes,
                fileName = "bug_${System.currentTimeMillis()}.$ext",
                mimeType = mime,
            )
            uploadRes.getOrNull()?.let { uploadedScreenshotIds += it.objectId }
        }

        val crashText = if (includeDiagnostics) {
            sanitizeLocalDiagnostic(CrashDiagnostics.buildReport(context))
        } else {
            ""
        }

        val recentLogs = if (includeDiagnostics) {
            repository.getRecentRequestLogs(limit = 10).map { log ->
                CloudBugRequestLogDto(
                    operation = log.operation,
                    protocol = log.protocol,
                    model = log.model,
                    httpStatus = log.httpStatus,
                    success = log.success,
                    latencyMs = log.latencyMs,
                    summary = sanitizeLocalDiagnostic(log.responseSummary).take(400),
                    createdAt = log.createdAt,
                )
            }
        } else {
            emptyList()
        }

        val deviceInfo =
            "${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"

        return apiClient.submitBugReport(
            baseUrl = baseUrl,
            token = token,
            payload = CloudBugReportPayload(
                category = category,
                description = description.trim(),
                appVersion = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                gitSha = BuildConfig.GIT_SHA,
                deviceInfo = deviceInfo,
                currentRoute = currentRoute,
                crashReport = crashText,
                recentRequestLogs = recentLogs,
                screenshotObjectIds = uploadedScreenshotIds,
            ),
        )
    }

    private suspend fun persistAuthAndSync(baseUrl: String, auth: CloudAuthResult): Result<Unit> {
        secretStore.putSecret(SESSION_TOKEN_SECRET_REF, auth.token)
        userPreferences.setCloudBaseUrl(baseUrl)
        userPreferences.setCloudUserProfile(
            name = auth.user.name,
            email = auth.user.email,
            role = auth.user.role,
            lastSyncAt = TimeUtil.nowIsoUtc(),
        )
        _state.update {
            it.copy(
                baseUrl = baseUrl,
                loggedIn = true,
                userName = auth.user.name,
                userEmail = auth.user.email,
                userRole = auth.user.role,
            )
        }
        return syncNow(silent = false).map { Unit }
    }

    /**
     * 异步批量上报尚未同步的云端 AI 脱敏用量事件（仅 source == "cloud"，不含任何正文或媒体内容）。
     */
    fun syncPendingAiUsageAsync() {
        if (!usageSyncInFlight.compareAndSet(false, true)) {
            usageSyncPending.set(true)
            return
        }
        scope.launch {
            try {
                val baseUrl = getEffectiveBaseUrl()
                val token = getSessionToken()
                if (baseUrl.isBlank() || token.isNullOrBlank()) return@launch

                while (true) {
                    val pending = repository.getPendingCloudUsageLogs(limit = 50)
                    if (pending.isEmpty()) break
                    val payload = pending.map { log ->
                        CloudAiUsageEventDto(
                            id = log.id.trim().take(64).ifBlank { "evt-${System.currentTimeMillis()}" },
                            cloudProfileId = log.cloudProfileId?.trim()?.take(64)?.takeIf { it.isNotEmpty() },
                            profileName = log.providerName.trim().take(80),
                            protocol = log.protocol.trim().take(40).ifBlank { "openai_compatible" },
                            model = log.model?.trim()?.take(120)?.takeIf { it.isNotEmpty() },
                            operation = log.operation.trim().take(40).ifBlank { "chat_stream" },
                            scene = log.scene.trim().take(40).ifBlank { "other" },
                            success = log.success,
                            httpStatus = log.httpStatus?.takeIf { it in 100..599 },
                            latencyMs = log.latencyMs.coerceIn(0L, 600_000L),
                            inputTokens = log.inputTokens?.coerceIn(0, 50_000_000),
                            outputTokens = log.outputTokens?.coerceIn(0, 50_000_000),
                            occurredAt = log.createdAt.trim().take(64),
                        )
                    }
                    val result = apiClient.reportAiUsageEvents(baseUrl, token, payload)
                    if (result.isSuccess) {
                        repository.markRequestLogsSynced(pending.map { it.id })
                    } else if (result.exceptionOrNull() is CloudBadRequestException) {
                        // 确定性 4xx 坏数据直接标记跳过，避免毒丸事件永久卡死上报队列
                        repository.markRequestLogsSynced(pending.map { it.id })
                    } else {
                        break
                    }
                }
            } catch (_: Throwable) {
                // 静默容错，待下次调用或同步时自动补报
            } finally {
                usageSyncInFlight.set(false)
                if (usageSyncPending.getAndSet(false)) {
                    syncPendingAiUsageAsync()
                }
            }
        }
    }

    private suspend fun clearLocalCloudSession() {
        secretStore.deleteSecret(SESSION_TOKEN_SECRET_REF)
        repository.clearCloudManagedProviders()
        mapProviderConfigStore?.clearCloudManagedMapProviders()
        webSearchConfigStore?.clearCloudManagedWebSearchProviders()
        userPreferences.clearCloudUserProfile()
    }

    private fun readUriBytesLimited(uri: Uri, maxBytes: Int): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val data = input.readBytes()
            if (data.size in 1..maxBytes) data else null
        }
    }.getOrNull()

    fun generateE2eeRecoveryKey(): String {
        val key = e2eeSyncService.generateNewSyncKey()
        _state.update {
            it.copy(
                e2eeRecoveryKey = key,
                e2eeSyncMessage = "已生成新的 256-bit 加密主密钥，请复制到 Web / Apple 端或 1Password 备份。",
            )
        }
        return key
    }

    fun importE2eeRecoveryKey(rawKey: String): Result<String> {
        val res = e2eeSyncService.importRecoveryKey(rawKey)
        res.fold(
            onSuccess = { normalized ->
                _state.update {
                    it.copy(
                        e2eeRecoveryKey = normalized,
                        e2eeSyncMessage = "Recovery Key 导入成功，可以立即同步。",
                    )
                }
            },
            onFailure = { e ->
                _state.update {
                    it.copy(e2eeSyncMessage = e.message ?: "Recovery Key 格式无效")
                }
            },
        )
        return res
    }

    suspend fun pushAllDataWithE2ee(): Result<E2eeSyncSummary> {
        val baseUrl = getEffectiveBaseUrl()
        val token = getSessionToken()
        if (baseUrl.isBlank() || token.isNullOrBlank()) {
            val msg = "请先登录云端 Portal"
            _state.update { it.copy(e2eeSyncMessage = msg) }
            return Result.failure(IllegalStateException(msg))
        }
        _state.update { it.copy(e2eeSyncBusy = true, e2eeSyncMessage = "正在端到端加密并推送...") }

        var userId = secretStore.getSecret(CLOUD_USER_ID_SECRET_REF).orEmpty()
        if (userId.isBlank()) {
            val boot = apiClient.fetchBootstrap(baseUrl, token).getOrNull()
            if (boot != null) {
                userId = boot.user.id
                secretStore.putSecret(CLOUD_USER_ID_SECRET_REF, userId)
            }
        }
        if (userId.isBlank()) {
            val msg = "无法获取云端用户 ID，请先点一次「立即同步配置」"
            _state.update { it.copy(e2eeSyncBusy = false, e2eeSyncMessage = msg) }
            return Result.failure(IllegalStateException(msg))
        }

        val res = e2eeSyncService.pushAllToCloud(baseUrl, token, userId)
        res.fold(
            onSuccess = { summary ->
                _state.update {
                    it.copy(
                        e2eeSyncBusy = false,
                        e2eeSyncMessage = "已加密推送 ${summary.pushedRecords} 条记录与 ${summary.pushedVaultItems} 项证件/地址夹（打开 Web 端即可解密查看）",
                    )
                }
            },
            onFailure = { e ->
                _state.update {
                    it.copy(
                        e2eeSyncBusy = false,
                        e2eeSyncMessage = "加密同步失败：${e.message ?: "未知错误"}",
                    )
                }
            },
        )
        return res
    }

    companion object {
        const val SESSION_TOKEN_SECRET_REF = "ks:cloud_session_token"
        const val CLOUD_USER_ID_SECRET_REF = "ks:cloud_user_id"

        private val SECRET_SANITIZE_REGEX = Regex(
            "(Bearer\\s+[A-Za-z0-9._~+/=-]{8,}|sk-[A-Za-z0-9_-]{12,}|AIza[0-9A-Za-z_-]{20,}|ghp_[A-Za-z0-9]{20,})",
            RegexOption.IGNORE_CASE,
        )

        fun sanitizeLocalDiagnostic(raw: String): String =
            SECRET_SANITIZE_REGEX.replace(raw, "***")
    }
}
