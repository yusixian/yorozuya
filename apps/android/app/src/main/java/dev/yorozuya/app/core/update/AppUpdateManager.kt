package dev.yorozuya.app.core.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class UpdateStatusKind {
    NEUTRAL,
    NEW_VERSION,
    UP_TO_DATE,
    ERROR,
}

sealed interface ApkDownloadState {
    data object Idle : ApkDownloadState

    data class Downloading(
        val tagName: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long,
    ) : ApkDownloadState {
        val fraction: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }

    data class Reconnecting(
        val tagName: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val attempt: Int,
        val maxRetries: Int,
        val waitSec: Int,
    ) : ApkDownloadState {
        val fraction: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }

    data class Paused(
        val tagName: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : ApkDownloadState {
        val fraction: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }

    data class Ready(
        val tagName: String,
        val apkFile: File,
        val sizeBytes: Long,
    ) : ApkDownloadState

    data class Failed(
        val tagName: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val message: String,
    ) : ApkDownloadState {
        val fraction: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
}

data class AppUpdateUiState(
    val checking: Boolean = false,
    val releaseInfo: ReleaseUpdateInfo? = null,
    val statusMessage: String? = null,
    val statusKind: UpdateStatusKind = UpdateStatusKind.NEUTRAL,
    val downloadState: ApkDownloadState = ApkDownloadState.Idle,
) {
    val isDownloadingOrRetrying: Boolean
        get() = downloadState is ApkDownloadState.Downloading || downloadState is ApkDownloadState.Reconnecting
}

/**
 * App 进程级应用更新管理器（脱离页面 Composable 生命周期）：
 * - 用户在 App 内任意切换 Tab、折叠/展开屏幕或切换设置分类，检查结果与 APK 下载任务均持续保留、绝不中断；
 * - 结合 [AppUpdater.downloadApkResumable] 实现 HTTP Range 断点续传、断流自动退避重连、暂停保留断点与已下载完整包秒装。
 */
class AppUpdateManager(
    private val updatesDir: File,
    private val updater: AppUpdater = AppUpdater(),
    private val installedApkFile: File? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    private val _state = MutableStateFlow(AppUpdateUiState())
    val state: StateFlow<AppUpdateUiState> = _state.asStateFlow()

    init {
        updatesDir.mkdirs()
    }

    fun checkForSelfHostedUpdate(
        cloudBaseUrl: String,
        currentVersionName: String,
    ) {
        if (_state.value.checking) return
        checkJob?.cancel()
        checkJob = scope.launch {
            _state.update {
                it.copy(
                    checking = true,
                    statusMessage = null,
                    statusKind = UpdateStatusKind.NEUTRAL,
                )
            }
            try {
                val res = updater.checkLatestSelfHostedRelease(
                    cloudBaseUrl = cloudBaseUrl,
                    currentVersionName = currentVersionName,
                    installedApkFile = installedApkFile,
                )
                applyCheckResult(res)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        checking = false,
                        statusMessage = "检查失败：${e.message ?: "未知异常"}",
                        statusKind = UpdateStatusKind.ERROR,
                    )
                }
            }
        }
    }

    fun checkForUpdate(
        repoSlug: String,
        currentVersionName: String,
        githubToken: String?,
    ) {
        if (_state.value.checking) return
        checkJob?.cancel()
        checkJob = scope.launch {
            _state.update {
                it.copy(
                    checking = true,
                    statusMessage = null,
                    statusKind = UpdateStatusKind.NEUTRAL,
                )
            }
            try {
                val res = updater.checkLatestRelease(
                    repoSlug = repoSlug,
                    currentVersionName = currentVersionName,
                    githubToken = githubToken,
                    installedApkFile = installedApkFile,
                )
                applyCheckResult(res)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        checking = false,
                        statusMessage = "检查失败：${e.message ?: "未知异常"}",
                        statusKind = UpdateStatusKind.ERROR,
                    )
                }
            }
        }
    }

    private fun applyCheckResult(res: Result<ReleaseUpdateInfo>) {
        res.fold(
            onSuccess = { info ->
                _state.update { cur ->
                    val keepCurrentDownload = cur.isDownloadingOrRetrying &&
                        cur.releaseInfo?.tagName == info.tagName
                    val resolvedDownloadState = if (keepCurrentDownload) {
                        cur.downloadState
                    } else {
                        detectLocalDownloadState(info)
                    }
                    cur.copy(
                        checking = false,
                        releaseInfo = info,
                        statusMessage = if (info.isNewer) {
                            "发现新版本 ${info.tagName}"
                        } else {
                            "已是最新（${info.tagName}）"
                        },
                        statusKind = if (info.isNewer) UpdateStatusKind.NEW_VERSION else UpdateStatusKind.UP_TO_DATE,
                        downloadState = resolvedDownloadState,
                    )
                }
            },
            onFailure = { e ->
                _state.update {
                    it.copy(
                        checking = false,
                        statusMessage = "检查失败：${e.message ?: "网络超时或配置有误"}",
                        statusKind = UpdateStatusKind.ERROR,
                    )
                }
            },
        )
    }

    /**
     * 开始或从断点续传下载 APK（在 App 级后台协程中运行，切页面不会中断）。
     */
    fun startOrResumeDownload(
        info: ReleaseUpdateInfo,
        githubToken: String?,
        resetExisting: Boolean = false,
    ) {
        if (_state.value.isDownloadingOrRetrying && !resetExisting) return
        downloadJob?.cancel()
        downloadJob = scope.launch {
            if (resetExisting) {
                updater.clearTargetFiles(updatesDir, info)
            }
            // 先检查完整本地缓存
            if (!resetExisting) {
                updater.findCachedApk(updatesDir, info)?.let { cached ->
                    _state.update {
                        it.copy(
                            releaseInfo = info,
                            downloadState = ApkDownloadState.Ready(
                                tagName = info.tagName,
                                apkFile = cached,
                                sizeBytes = cached.length(),
                            ),
                        )
                    }
                    return@launch
                }
            }

            val initialBytes = updater.getPartialBytes(updatesDir, info)
            val expectedTotal = info.effectiveDownloadSizeBytes
            _state.update {
                it.copy(
                    releaseInfo = info,
                    downloadState = ApkDownloadState.Downloading(
                        tagName = info.tagName,
                        downloadedBytes = initialBytes,
                        totalBytes = expectedTotal,
                        speedBytesPerSec = 0L,
                    ),
                )
            }

            try {
                val res = updater.downloadApkResumable(
                    updatesDir = updatesDir,
                    info = info,
                    githubToken = githubToken,
                    installedApkFile = installedApkFile,
                    onProgress = { snap ->
                        _state.update { cur ->
                            val resolvedTotal = if (snap.totalBytes > 0L) snap.totalBytes else expectedTotal
                            val nextDownload = if (snap.retryAttempt > 0) {
                                ApkDownloadState.Reconnecting(
                                    tagName = info.tagName,
                                    downloadedBytes = snap.downloadedBytes,
                                    totalBytes = resolvedTotal,
                                    attempt = snap.retryAttempt,
                                    maxRetries = snap.maxRetries,
                                    waitSec = snap.retryWaitSec,
                                )
                            } else {
                                ApkDownloadState.Downloading(
                                    tagName = info.tagName,
                                    downloadedBytes = snap.downloadedBytes,
                                    totalBytes = resolvedTotal,
                                    speedBytesPerSec = snap.speedBytesPerSec,
                                )
                            }
                            cur.copy(downloadState = nextDownload)
                        }
                    },
                )
                res.fold(
                    onSuccess = { file ->
                        _state.update {
                            it.copy(
                                downloadState = ApkDownloadState.Ready(
                                    tagName = info.tagName,
                                    apkFile = file,
                                    sizeBytes = file.length(),
                                ),
                            )
                        }
                    },
                    onFailure = { e ->
                        val partial = updater.getPartialBytes(updatesDir, info)
                        _state.update {
                            it.copy(
                                downloadState = ApkDownloadState.Failed(
                                    tagName = info.tagName,
                                    downloadedBytes = partial,
                                    totalBytes = expectedTotal,
                                    message = e.message ?: "下载中断，请重试",
                                ),
                            )
                        }
                    },
                )
            } catch (e: CancellationException) {
                val partial = updater.getPartialBytes(updatesDir, info)
                _state.update {
                    it.copy(
                        downloadState = if (partial > 0L) {
                            ApkDownloadState.Paused(
                                tagName = info.tagName,
                                downloadedBytes = partial,
                                totalBytes = expectedTotal,
                            )
                        } else {
                            ApkDownloadState.Idle
                        },
                    )
                }
                throw e
            }
        }
    }

    /**
     * 暂停当前下载并完整保留本地 `.part` 断点文件，随时可一键续传。
     */
    fun pauseDownload() {
        val info = _state.value.releaseInfo
        downloadJob?.cancel()
        downloadJob = null
        if (info != null) {
            val partial = updater.getPartialBytes(updatesDir, info)
            _state.update {
                it.copy(
                    downloadState = if (partial > 0L) {
                        ApkDownloadState.Paused(
                            tagName = info.tagName,
                            downloadedBytes = partial,
                            totalBytes = info.effectiveDownloadSizeBytes,
                        )
                    } else {
                        ApkDownloadState.Idle
                    },
                )
            }
        }
    }

    fun setStatusNotice(message: String, kind: UpdateStatusKind = UpdateStatusKind.ERROR) {
        _state.update { it.copy(statusMessage = message, statusKind = kind) }
    }

    private fun detectLocalDownloadState(info: ReleaseUpdateInfo): ApkDownloadState {
        if (!info.isNewer) return ApkDownloadState.Idle
        updater.findCachedApk(updatesDir, info)?.let { cached ->
            return ApkDownloadState.Ready(
                tagName = info.tagName,
                apkFile = cached,
                sizeBytes = cached.length(),
            )
        }
        val partial = updater.getPartialBytes(updatesDir, info)
        return if (partial > 0L) {
            ApkDownloadState.Paused(
                tagName = info.tagName,
                downloadedBytes = partial,
                totalBytes = info.effectiveDownloadSizeBytes,
            )
        } else {
            ApkDownloadState.Idle
        }
    }
}
