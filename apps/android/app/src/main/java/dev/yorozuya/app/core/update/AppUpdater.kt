package dev.yorozuya.app.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ReleaseUpdateInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val assetName: String,
    val assetApiUrl: String,
    val assetSizeBytes: Long,
    val isNewer: Boolean,
    val sha256: String? = null,
    val requiresAuthHeader: Boolean = true,
    val deltaAssetName: String? = null,
    val deltaAssetApiUrl: String? = null,
    val deltaAssetSizeBytes: Long = 0L,
) {
    val hasDeltaPatch: Boolean
        get() = !deltaAssetApiUrl.isNullOrBlank() &&
            deltaAssetSizeBytes > 0L &&
            (assetSizeBytes <= 0L || deltaAssetSizeBytes < assetSizeBytes)

    val effectiveDownloadSizeBytes: Long
        get() = if (hasDeltaPatch) deltaAssetSizeBytes else assetSizeBytes
}

data class DownloadProgressSnapshot(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long = 0L,
    val retryAttempt: Int = 0,
    val maxRetries: Int = 0,
    val retryWaitSec: Int = 0,
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * 基于 GitHub Releases API 的应用内更新引擎（支持私有仓库只读 PAT）：
 * - 下载私有 Release APK 时采用两步安全重定向：先用 Token 换取 302 签名直链，再剥离 Authorization 头下载文件，
 *   避免向第三方对象存储泄露 Token 或触发 S3 400 拒绝。
 * - 支持 HTTP Range 断点续传（`.part` 临时文件 + 完整性校验 + 原子 rename）与断流后自动重新换取签名直链并指数退避重连。
 */
class AppUpdater(
    private val apiBaseUrl: String = "https://api.github.com",
    private val httpClient: OkHttpClient = defaultClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val maxAutoRetries: Int = 6,
    private val retryDelaysMs: List<Long> = listOf(1_500L, 3_000L, 5_000L, 8_000L, 12_000L, 15_000L),
) {
    private val checkClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val noRedirectClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    suspend fun checkLatestRelease(
        repoSlug: String,
        currentVersionName: String,
        githubToken: String?,
        installedApkFile: File? = null,
    ): Result<ReleaseUpdateInfo> = withContext(Dispatchers.IO) {
        try {
            val slug = repoSlug.trim().trim('/')
            if (!slug.contains('/')) {
                return@withContext Result.failure(IllegalArgumentException("仓库格式应为 owner/repo"))
            }
            val cleanToken = githubToken?.replace(Regex("\\s+"), "").orEmpty()
            val url = "${apiBaseUrl.trimEnd('/')}/repos/$slug/releases?per_page=10"
            val reqBuilder = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", "Yorozuya-Android")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
            if (cleanToken.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $cleanToken")
            }

            checkClient.newCall(reqBuilder.build()).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val hint = when (response.code) {
                        401, 403 -> "（私有仓库需要只读 Contents: Read Token）"
                        404 -> "（未找到仓库或 Token 无权访问）"
                        else -> ""
                    }
                    return@withContext Result.failure(IOException("HTTP ${response.code}$hint"))
                }
                val releases = json.parseToJsonElement(raw).jsonArray
                for (elem in releases) {
                    val obj = elem.jsonObject
                    val draft = obj["draft"]?.jsonPrimitive?.content == "true"
                    if (draft) continue
                    val tag = obj["tag_name"]?.jsonPrimitive?.content.orEmpty()
                    val title = obj["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: tag
                    val notes = obj["body"]?.jsonPrimitive?.content.orEmpty()
                    val assets = obj["assets"]?.jsonArray.orEmpty()
                    val apkAsset = selectBestApkAsset(assets) ?: continue

                    val assetName = apkAsset["name"]?.jsonPrimitive?.content ?: "update.apk"
                    val assetApiUrl = apkAsset["url"]?.jsonPrimitive?.content
                        ?: apkAsset["browser_download_url"]?.jsonPrimitive?.content
                        ?: continue
                    val size = apkAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L
                    val baseSha8 = installedApkFile
                        ?.takeIf { it.exists() && it.isFile && it.canRead() }
                        ?.let { runCatching { ApkDeltaPatcher.sha256Hex(it).take(8) }.getOrNull() }
                    val deltaAsset = selectBestDeltaAsset(
                        assets = assets,
                        currentVersionName = currentVersionName,
                        baseApkSha8 = baseSha8,
                    )
                    val deltaName = deltaAsset?.get("name")?.jsonPrimitive?.content
                    val deltaApiUrl = deltaAsset?.get("url")?.jsonPrimitive?.content
                        ?: deltaAsset?.get("browser_download_url")?.jsonPrimitive?.content
                    val deltaSize = deltaAsset?.get("size")?.jsonPrimitive?.longOrNull ?: 0L

                    return@withContext Result.success(
                        ReleaseUpdateInfo(
                            tagName = tag,
                            title = title,
                            notes = notes,
                            assetName = assetName,
                            assetApiUrl = assetApiUrl,
                            assetSizeBytes = size,
                            isNewer = isNewerVersion(tag, currentVersionName),
                            deltaAssetName = deltaName,
                            deltaAssetApiUrl = deltaApiUrl,
                            deltaAssetSizeBytes = deltaSize,
                        ),
                    )
                }
                Result.failure(IOException("Release 中未找到 .apk 安装包"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 基于自托管万事屋 Portal 的版本检查（无需 GitHub PAT，适配亲友一键更新）：
     * GET <cloudBaseUrl>/api/v1/releases/latest?channel=stable
     */
    suspend fun checkLatestSelfHostedRelease(
        cloudBaseUrl: String,
        currentVersionName: String,
        channel: String = "stable",
        installedApkFile: File? = null,
    ): Result<ReleaseUpdateInfo> = withContext(Dispatchers.IO) {
        try {
            val cleanBase = cloudBaseUrl.trim().trimEnd('/')
            if (!cleanBase.startsWith("http://") && !cleanBase.startsWith("https://")) {
                return@withContext Result.failure(IllegalArgumentException("云端服务地址需以 https:// 或 http:// 开头"))
            }
            val url = "$cleanBase/api/v1/releases/latest?channel=$channel"
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", "Yorozuya-Android")
                .build()

            checkClient.newCall(req).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val hint = if (response.code == 404) "（尚未在后台发布任何 APK）" else ""
                    return@withContext Result.failure(IOException("HTTP ${response.code}$hint"))
                }
                val obj = json.parseToJsonElement(raw).jsonObject
                val versionName = obj["versionName"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (versionName.isBlank()) {
                    return@withContext Result.failure(IOException("版本响应缺少 versionName"))
                }
                val tag = if (versionName.startsWith("v", ignoreCase = true)) versionName else "v$versionName"
                val title = obj["title"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: tag
                val notes = obj["changelog"]?.jsonPrimitive?.content.orEmpty()
                val fileName = obj["fileName"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: "yorozuya-$tag.apk"
                val downloadPath = obj["downloadPath"]?.jsonPrimitive?.content.orEmpty()
                val downloadUrl = obj["downloadUrl"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: "$cleanBase$downloadPath"
                val size = obj["sizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L
                val sha256 = obj["sha256"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                val baseSha8 = installedApkFile
                    ?.takeIf { it.exists() && it.isFile && it.canRead() }
                    ?.let { runCatching { ApkDeltaPatcher.sha256Hex(it).take(8) }.getOrNull() }
                val deltaList = obj["deltas"]?.let { runCatching { it.jsonArray }.getOrNull() }?.toList().orEmpty()
                val deltaAsset = selectBestDeltaAsset(
                    assets = deltaList,
                    currentVersionName = currentVersionName,
                    baseApkSha8 = baseSha8,
                )
                val deltaName = deltaAsset?.get("fileName")?.jsonPrimitive?.content
                    ?: deltaAsset?.get("name")?.jsonPrimitive?.content
                val deltaUrl = deltaAsset?.get("downloadUrl")?.jsonPrimitive?.content
                val deltaSize = deltaAsset?.get("sizeBytes")?.jsonPrimitive?.longOrNull ?: 0L

                Result.success(
                    ReleaseUpdateInfo(
                        tagName = tag,
                        title = title,
                        notes = notes,
                        assetName = fileName,
                        assetApiUrl = downloadUrl,
                        assetSizeBytes = size,
                        isNewer = isNewerVersion(tag, currentVersionName),
                        sha256 = sha256,
                        deltaAssetName = deltaName,
                        deltaAssetApiUrl = deltaUrl,
                        deltaAssetSizeBytes = deltaSize,
                        requiresAuthHeader = false,
                    ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 查找本地已完整下载并校验通过的目标版本 APK。
     */
    fun findCachedApk(updatesDir: File, info: ReleaseUpdateInfo): File? {
        val target = resolveFinalApkFile(updatesDir, info)
        if (!target.exists() || !target.isFile) return null
        val len = target.length()
        if (len <= 0L) return null
        if (info.assetSizeBytes > 0L && len != info.assetSizeBytes) return null
        return target
    }

    /**
     * 查询目标版本未完成的 `.part` 断点文件已下载字节数（优先返回增量补丁断点，否则返回全量断点）。
     */
    fun getPartialBytes(updatesDir: File, info: ReleaseUpdateInfo): Long {
        if (info.hasDeltaPatch) {
            val deltaPart = resolveDeltaPartFile(updatesDir, info)
            if (deltaPart != null && deltaPart.exists() && deltaPart.isFile) {
                val len = deltaPart.length()
                if (info.deltaAssetSizeBytes > 0L && len > info.deltaAssetSizeBytes) {
                    deltaPart.delete()
                } else if (len > 0L) {
                    return len
                }
            }
        }
        val part = resolvePartFile(updatesDir, info)
        if (!part.exists() || !part.isFile) return 0L
        val len = part.length()
        if (info.assetSizeBytes > 0L && len > info.assetSizeBytes) {
            part.delete()
            return 0L
        }
        return len.coerceAtLeast(0L)
    }

    /**
     * 清理目标版本的本地缓存与断点文件（用于用户主动“重新下载”）。
     */
    fun clearTargetFiles(updatesDir: File, info: ReleaseUpdateInfo) {
        resolveFinalApkFile(updatesDir, info).delete()
        resolvePartFile(updatesDir, info).delete()
        resolveDeltaFile(updatesDir, info)?.delete()
        resolveDeltaPartFile(updatesDir, info)?.delete()
    }

    /**
     * 支持增量补丁（YDP1）优先 + HTTP Range 断点续传 + 断流自动重连 + 补丁失败自动回退全量下载。
     * - 协程取消（用户暂停/取消）时会完整保留 `.part` 文件并重新抛出 `CancellationException`。
     */
    suspend fun downloadApkResumable(
        updatesDir: File,
        info: ReleaseUpdateInfo,
        githubToken: String?,
        installedApkFile: File? = null,
        onProgress: (DownloadProgressSnapshot) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        updatesDir.mkdirs()
        val finalFile = resolveFinalApkFile(updatesDir, info)

        // 1. 命中完整本地缓存直接秒装
        findCachedApk(updatesDir, info)?.let { cached ->
            onProgress(
                DownloadProgressSnapshot(
                    downloadedBytes = cached.length(),
                    totalBytes = cached.length(),
                ),
            )
            return@withContext Result.success(cached)
        }

        val cleanToken = githubToken?.replace(Regex("\\s+"), "").orEmpty()

        // 2. 若 Release 提供了匹配的增量补丁且本机基准 APK 可读，优先走增量下载 + 本地流式合成
        val deltaUrl = info.deltaAssetApiUrl
        val deltaFile = resolveDeltaFile(updatesDir, info)
        val deltaPartFile = resolveDeltaPartFile(updatesDir, info)
        if (info.hasDeltaPatch &&
            !deltaUrl.isNullOrBlank() &&
            deltaFile != null &&
            deltaPartFile != null &&
            installedApkFile != null &&
            installedApkFile.exists() &&
            installedApkFile.isFile &&
            installedApkFile.canRead()
        ) {
            val deltaRes = downloadAssetResumable(
                assetApiUrl = deltaUrl,
                expectedSizeBytes = info.deltaAssetSizeBytes,
                requiresAuthHeader = info.requiresAuthHeader,
                partFile = deltaPartFile,
                finalFile = deltaFile,
                updatesDir = updatesDir,
                cleanToken = cleanToken,
                cleanupOtherFiles = false,
                onProgress = onProgress,
            )
            val downloadedPatch = deltaRes.getOrNull()
            if (downloadedPatch != null) {
                val patched = runCatching {
                    ApkDeltaPatcher.applyPatch(
                        baseApk = installedApkFile,
                        patchFile = downloadedPatch,
                        outputApk = finalFile,
                    )
                }.getOrNull()
                downloadedPatch.delete()
                deltaPartFile.delete()
                if (patched != null && patched.exists() && patched.length() > 0L) {
                    cleanupOldUpdateFiles(updatesDir, finalFile)
                    onProgress(
                        DownloadProgressSnapshot(
                            downloadedBytes = patched.length(),
                            totalBytes = patched.length(),
                        ),
                    )
                    return@withContext Result.success(patched)
                }
                finalFile.delete()
            } else {
                deltaFile.delete()
                deltaPartFile.delete()
            }
        }

        // 3. 全量断点续传下载（兜底 & 无补丁时的主路径）
        downloadAssetResumable(
            assetApiUrl = info.assetApiUrl,
            expectedSizeBytes = info.assetSizeBytes,
            requiresAuthHeader = info.requiresAuthHeader,
            partFile = resolvePartFile(updatesDir, info),
            finalFile = finalFile,
            updatesDir = updatesDir,
            cleanToken = cleanToken,
            cleanupOtherFiles = true,
            onProgress = onProgress,
        )
    }

    private suspend fun downloadAssetResumable(
        assetApiUrl: String,
        expectedSizeBytes: Long,
        requiresAuthHeader: Boolean,
        partFile: File,
        finalFile: File,
        updatesDir: File,
        cleanToken: String,
        cleanupOtherFiles: Boolean,
        onProgress: (DownloadProgressSnapshot) -> Unit,
    ): Result<File> {
        var consecutiveFailures = 0
        var finalResult: Result<File>? = null

        while (finalResult == null) {
            currentCoroutineContext().ensureActive()
            val existingBytes = if (partFile.exists() && partFile.isFile) {
                val len = partFile.length()
                if (expectedSizeBytes > 0L && len > expectedSizeBytes) {
                    partFile.delete()
                    0L
                } else {
                    len.coerceAtLeast(0L)
                }
            } else {
                0L
            }

            if (expectedSizeBytes > 0L && existingBytes == expectedSizeBytes) {
                finalizeFile(partFile, finalFile, updatesDir, cleanupOtherFiles)
                onProgress(DownloadProgressSnapshot(existingBytes, expectedSizeBytes))
                finalResult = Result.success(finalFile)
                break
            }

            if (existingBytes > 0L) {
                onProgress(
                    DownloadProgressSnapshot(
                        downloadedBytes = existingBytes,
                        totalBytes = expectedSizeBytes,
                    ),
                )
            }

            val bytesBeforeAttempt = existingBytes
            try {
                val attemptResult = downloadOnce(
                    assetApiUrl = assetApiUrl,
                    expectedSizeBytes = expectedSizeBytes,
                    requiresAuthHeader = requiresAuthHeader,
                    cleanToken = cleanToken,
                    partFile = partFile,
                    existingBytes = existingBytes,
                    onProgress = onProgress,
                )
                when (attemptResult) {
                    AttemptOutcome.Completed -> {
                        val finalLen = partFile.length()
                        if (expectedSizeBytes > 0L && finalLen < expectedSizeBytes) {
                            throw IOException("连接提前结束（已收 ${formatBytes(finalLen)} / ${formatBytes(expectedSizeBytes)}）")
                        }
                        if (expectedSizeBytes > 0L && finalLen > expectedSizeBytes) {
                            partFile.delete()
                            throw IOException("安装包大小异常，准备重新下载")
                        }
                        finalizeFile(partFile, finalFile, updatesDir, cleanupOtherFiles)
                        onProgress(
                            DownloadProgressSnapshot(
                                downloadedBytes = finalFile.length(),
                                totalBytes = finalFile.length(),
                            ),
                        )
                        finalResult = Result.success(finalFile)
                    }
                    AttemptOutcome.ResetAndRetryImmediately -> {
                        partFile.delete()
                        consecutiveFailures++
                        if (consecutiveFailures > maxAutoRetries) {
                            finalResult = Result.failure(IOException("断点校验失败次数过多，请重试"))
                        }
                    }
                    is AttemptOutcome.FatalFailure -> {
                        finalResult = Result.failure(IOException(attemptResult.message))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val bytesNow = if (partFile.exists()) partFile.length() else 0L
                if (bytesNow > bytesBeforeAttempt) {
                    consecutiveFailures = 1
                } else {
                    consecutiveFailures++
                }
                if (consecutiveFailures > maxAutoRetries) {
                    finalResult = Result.failure(
                        IOException("${e.message ?: "网络连接中断"}（已保留 ${formatBytes(bytesNow)}，可随时继续）", e),
                    )
                } else {
                    val delayMs = retryDelaysMs[(consecutiveFailures - 1).coerceAtMost(retryDelaysMs.lastIndex)]
                    val waitSec = ((delayMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                    onProgress(
                        DownloadProgressSnapshot(
                            downloadedBytes = bytesNow,
                            totalBytes = expectedSizeBytes,
                            speedBytesPerSec = 0L,
                            retryAttempt = consecutiveFailures,
                            maxRetries = maxAutoRetries,
                            retryWaitSec = waitSec,
                        ),
                    )
                    delay(delayMs)
                }
            }
        }
        return finalResult ?: Result.failure(IOException("下载未完成"))
    }

    /**
     * 兼容旧签名的便捷包装。
     */
    suspend fun downloadApk(
        cacheDir: File,
        info: ReleaseUpdateInfo,
        githubToken: String?,
        onProgress: (Float) -> Unit,
    ): Result<File> = downloadApkResumable(
        updatesDir = File(cacheDir, "updates"),
        info = info,
        githubToken = githubToken,
        onProgress = { snap -> onProgress(snap.fraction) },
    )

    private sealed interface AttemptOutcome {
        data object Completed : AttemptOutcome
        data object ResetAndRetryImmediately : AttemptOutcome
        data class FatalFailure(val message: String) : AttemptOutcome
    }

    private suspend fun downloadOnce(
        assetApiUrl: String,
        expectedSizeBytes: Long,
        requiresAuthHeader: Boolean,
        cleanToken: String,
        partFile: File,
        existingBytes: Long,
        onProgress: (DownloadProgressSnapshot) -> Unit,
    ): AttemptOutcome {
        // 第一步：每次都向下载入口换取新鲜的 302 签名直链（避免旧签名 URL 过期）
        val step1Req = Request.Builder()
            .url(assetApiUrl)
            .get()
            .header("User-Agent", "Yorozuya-Android")
            .header("Accept", "application/octet-stream")
            .apply {
                if (requiresAuthHeader && cleanToken.isNotEmpty()) {
                    header("Authorization", "Bearer $cleanToken")
                }
                if (existingBytes > 0L) {
                    // 某些直连场景不走 302 直接在第一步返回文件，提前带上 Range
                    header("Range", "bytes=$existingBytes-")
                }
            }
            .build()

        noRedirectClient.newCall(step1Req).execute().use { step1Resp ->
            if (step1Resp.code in listOf(301, 302, 303, 307, 308)) {
                val redirectUrl = step1Resp.header("Location")
                    ?: return AttemptOutcome.FatalFailure("缺少重定向下载链接")
                // 第二步：剥离 Authorization 头，携带 Range 向签名直链拉取剩余字节
                val step2Req = Request.Builder()
                    .url(redirectUrl)
                    .get()
                    .header("User-Agent", "Yorozuya-Android")
                    .apply {
                        if (existingBytes > 0L) {
                            header("Range", "bytes=$existingBytes-")
                        }
                    }
                    .build()

                httpClient.newCall(step2Req).execute().use { step2Resp ->
                    return handleBinaryResponse(step2Resp, expectedSizeBytes, partFile, existingBytes, onProgress)
                }
            }
            return handleBinaryResponse(step1Resp, expectedSizeBytes, partFile, existingBytes, onProgress)
        }
    }

    private suspend fun handleBinaryResponse(
        response: okhttp3.Response,
        expectedBytes: Long,
        partFile: File,
        existingBytes: Long,
        onProgress: (DownloadProgressSnapshot) -> Unit,
    ): AttemptOutcome {
        val code = response.code
        when {
            code == 416 -> {
                if (expectedBytes > 0L && existingBytes >= expectedBytes) {
                    return AttemptOutcome.Completed
                }
                return AttemptOutcome.ResetAndRetryImmediately
            }
            code == 401 || code == 403 || code == 404 -> {
                val hint = if (code == 401 || code == 403) "（请检查只读 GitHub Token）" else ""
                return AttemptOutcome.FatalFailure("获取安装包失败 HTTP $code$hint")
            }
            code != 200 && code != 206 -> {
                throw IOException("下载服务返回 HTTP $code")
            }
        }

        val isPartial = code == 206 && existingBytes > 0L
        val totalBytes = parseTotalBytesFromContentRange(response.header("Content-Range"))
            ?: if (isPartial) {
                val bodyLen = response.body?.contentLength() ?: -1L
                if (bodyLen > 0L) existingBytes + bodyLen else expectedBytes
            } else {
                response.body?.contentLength()?.takeIf { it > 0L } ?: expectedBytes
            }

        val respBody = response.body ?: throw IOException("空下载响应")
        val startOffset = if (isPartial) existingBytes else 0L
        var downloaded = startOffset
        var lastEmitMs = System.currentTimeMillis()
        var lastEmitBytes = downloaded
        var smoothedSpeed = 0L

        respBody.byteStream().use { input ->
            FileOutputStream(partFile, isPartial).use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    downloaded += read
                    val now = System.currentTimeMillis()
                    val elapsedMs = now - lastEmitMs
                    if (elapsedMs >= 200L) {
                        val deltaBytes = downloaded - lastEmitBytes
                        val instantSpeed = (deltaBytes * 1000L) / elapsedMs.coerceAtLeast(1L)
                        smoothedSpeed = if (smoothedSpeed == 0L) {
                            instantSpeed
                        } else {
                            (smoothedSpeed * 6 + instantSpeed * 4) / 10
                        }
                        onProgress(
                            DownloadProgressSnapshot(
                                downloadedBytes = downloaded,
                                totalBytes = totalBytes,
                                speedBytesPerSec = smoothedSpeed,
                            ),
                        )
                        lastEmitMs = now
                        lastEmitBytes = downloaded
                    }
                }
                output.flush()
            }
        }

        onProgress(
            DownloadProgressSnapshot(
                downloadedBytes = downloaded,
                totalBytes = totalBytes,
                speedBytesPerSec = smoothedSpeed,
            ),
        )
        return AttemptOutcome.Completed
    }

    private fun finalizeFile(
        partFile: File,
        finalFile: File,
        updatesDir: File,
        cleanupOtherFiles: Boolean,
    ) {
        if (finalFile.exists()) finalFile.delete()
        val renamed = partFile.renameTo(finalFile)
        if (!renamed) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }
        if (cleanupOtherFiles) {
            cleanupOldUpdateFiles(updatesDir, finalFile)
        }
    }

    private fun cleanupOldUpdateFiles(updatesDir: File, keepFile: File) {
        updatesDir.listFiles()?.forEach { f ->
            if (f.name != keepFile.name) {
                f.delete()
            }
        }
    }

    private fun resolveFinalApkFile(updatesDir: File, info: ReleaseUpdateInfo): File {
        val safeTag = info.tagName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "latest" }
        val safeName = info.assetName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "update.apk" }
        val fileName = if (safeName.contains(safeTag, ignoreCase = true)) safeName else "${safeTag}_$safeName"
        return File(updatesDir, fileName)
    }

    private fun resolvePartFile(updatesDir: File, info: ReleaseUpdateInfo): File {
        val finalFile = resolveFinalApkFile(updatesDir, info)
        return File(updatesDir, "${finalFile.name}.part")
    }

    private fun resolveDeltaFile(updatesDir: File, info: ReleaseUpdateInfo): File? {
        val raw = info.deltaAssetName?.takeIf { it.isNotBlank() } ?: return null
        val safeTag = info.tagName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "latest" }
        val safeName = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val fileName = if (safeName.contains(safeTag, ignoreCase = true)) safeName else "${safeTag}_$safeName"
        return File(updatesDir, fileName)
    }

    private fun resolveDeltaPartFile(updatesDir: File, info: ReleaseUpdateInfo): File? {
        val deltaFile = resolveDeltaFile(updatesDir, info) ?: return null
        return File(updatesDir, "${deltaFile.name}.part")
    }

    companion object {
        const val GITHUB_TOKEN_SECRET_REF = "ks:github_release_update_token"

        internal fun parseTotalBytesFromContentRange(header: String?): Long? {
            if (header.isNullOrBlank()) return null
            val slashIdx = header.lastIndexOf('/')
            if (slashIdx < 0 || slashIdx >= header.lastIndex) return null
            return header.substring(slashIdx + 1).trim().toLongOrNull()?.takeIf { it > 0L }
        }

        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val kb = bytes / 1024.0
            val mb = kb / 1024.0
            return when {
                mb >= 1.0 -> String.format("%.1f MB", mb)
                kb >= 1.0 -> String.format("%.0f KB", kb)
                else -> "$bytes B"
            }
        }

        fun formatSpeed(bytesPerSec: Long): String {
            if (bytesPerSec <= 0L) return ""
            return "${formatBytes(bytesPerSec)}/s"
        }

        fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
            val remoteParts = parseSemver(remoteTag)
            val currentParts = parseSemver(currentVersion)
            for (i in 0 until maxOf(remoteParts.size, currentParts.size)) {
                val r = remoteParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            return false
        }

        private fun parseSemver(raw: String): List<Int> {
            val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')
            return cleaned.split('.').mapNotNull { it.toIntOrNull() }
        }

        internal fun selectBestApkAsset(
            assets: List<JsonElement>,
            supportedAbis: List<String> = runCatching { Build.SUPPORTED_ABIS?.toList() }.getOrNull().orEmpty(),
        ): JsonObject? {
            val apkAssets = assets.mapNotNull { elem ->
                val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
                val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                if (name.endsWith(".apk", ignoreCase = true)) obj to name.lowercase() else null
            }
            if (apkAssets.isEmpty()) return null

            val knownAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            for (abi in supportedAbis) {
                val needle = abi.lowercase()
                apkAssets.firstOrNull { (_, name) -> name.contains(needle) }?.let { return it.first }
            }
            return apkAssets.firstOrNull { (_, name) -> knownAbis.none { name.contains(it) } }?.first
                ?: apkAssets.first().first
        }

        internal fun selectBestDeltaAsset(
            assets: List<JsonElement>,
            currentVersionName: String,
            baseApkSha8: String?,
            supportedAbis: List<String> = runCatching { Build.SUPPORTED_ABIS?.toList() }.getOrNull().orEmpty(),
        ): JsonObject? {
            val deltaAssets = assets.mapNotNull { elem ->
                val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
                val name = obj["name"]?.jsonPrimitive?.content
                    ?: obj["fileName"]?.jsonPrimitive?.content
                    ?: return@mapNotNull null
                if (name.endsWith(".ydp", ignoreCase = true)) obj to name.lowercase() else null
            }
            if (deltaAssets.isEmpty()) return null

            val cleanSha8 = baseApkSha8?.trim()?.lowercase()?.takeIf { it.length >= 8 }
            if (cleanSha8 != null) {
                deltaAssets.firstOrNull { (_, name) -> name.contains("base-$cleanSha8") }?.let { return it.first }
            }

            val cleanVer = currentVersionName.trim().removePrefix("v").removePrefix("V").lowercase()
            if (cleanVer.isEmpty()) return null
            val versionMatched = deltaAssets.filter { (_, name) ->
                name.contains("from-v$cleanVer-") ||
                    name.contains("from-$cleanVer-") ||
                    name.endsWith("from-v$cleanVer.ydp") ||
                    name.endsWith("from-$cleanVer.ydp")
            }
            if (versionMatched.isEmpty()) return null

            val knownAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            for (abi in supportedAbis) {
                val needle = abi.lowercase()
                versionMatched.firstOrNull { (_, name) -> name.contains(needle) }?.let { return it.first }
            }
            return versionMatched.firstOrNull { (_, name) -> knownAbis.none { name.contains(it) } }?.first
        }

        /**
         * 拉起系统安装器覆盖安装；Android 8+ 未授予「安装未知应用」权限时先跳转授权页。
         * 返回 true 表示已拉起安装器，false 表示已跳转授权页（授权后再点一次安装即可）。
         */
        fun triggerApkInstall(context: Context, apkFile: File): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(permIntent)
                return false
            }
            val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            return true
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
