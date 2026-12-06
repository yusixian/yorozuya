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
)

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
                    val apkAsset = assets.firstOrNull { a ->
                        a.jsonObject["name"]?.jsonPrimitive?.content?.endsWith(".apk", ignoreCase = true) == true
                    }?.jsonObject ?: continue

                    val assetName = apkAsset["name"]?.jsonPrimitive?.content ?: "update.apk"
                    val assetApiUrl = apkAsset["url"]?.jsonPrimitive?.content
                        ?: apkAsset["browser_download_url"]?.jsonPrimitive?.content
                        ?: continue
                    val size = apkAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L

                    return@withContext Result.success(
                        ReleaseUpdateInfo(
                            tagName = tag,
                            title = title,
                            notes = notes,
                            assetName = assetName,
                            assetApiUrl = assetApiUrl,
                            assetSizeBytes = size,
                            isNewer = isNewerVersion(tag, currentVersionName),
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
     * 查询目标版本未完成的 `.part` 断点文件已下载字节数。
     */
    fun getPartialBytes(updatesDir: File, info: ReleaseUpdateInfo): Long {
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
    }

    /**
     * 支持 HTTP Range 断点续传 + 断流自动重新换取签名直链 + 指数退避重试的大文件 APK 下载。
     * - 协程取消（用户暂停/取消）时会完整保留 `.part` 文件并重新抛出 `CancellationException`。
     */
    suspend fun downloadApkResumable(
        updatesDir: File,
        info: ReleaseUpdateInfo,
        githubToken: String?,
        onProgress: (DownloadProgressSnapshot) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        updatesDir.mkdirs()
        val finalFile = resolveFinalApkFile(updatesDir, info)
        val partFile = resolvePartFile(updatesDir, info)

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
        var consecutiveFailures = 0
        var finalResult: Result<File>? = null

        while (finalResult == null) {
            currentCoroutineContext().ensureActive()
            val existingBytes = getPartialBytes(updatesDir, info)

            // 如果 .part 已经刚好达到预期完整字节数，直接原子落盘
            if (info.assetSizeBytes > 0L && existingBytes == info.assetSizeBytes) {
                finalizeApk(partFile, finalFile, updatesDir)
                onProgress(DownloadProgressSnapshot(existingBytes, info.assetSizeBytes))
                finalResult = Result.success(finalFile)
                break
            }

            if (existingBytes > 0L) {
                onProgress(
                    DownloadProgressSnapshot(
                        downloadedBytes = existingBytes,
                        totalBytes = info.assetSizeBytes,
                    ),
                )
            }

            val bytesBeforeAttempt = existingBytes
            try {
                val attemptResult = downloadOnce(
                    info = info,
                    cleanToken = cleanToken,
                    partFile = partFile,
                    existingBytes = existingBytes,
                    onProgress = onProgress,
                )
                when (attemptResult) {
                    AttemptOutcome.Completed -> {
                        val finalLen = partFile.length()
                        if (info.assetSizeBytes > 0L && finalLen < info.assetSizeBytes) {
                            // 服务端提前 EOF（连接被代理静默截断），视作可续传断流
                            throw IOException("连接提前结束（已收 ${formatBytes(finalLen)} / ${formatBytes(info.assetSizeBytes)}）")
                        }
                        if (info.assetSizeBytes > 0L && finalLen > info.assetSizeBytes) {
                            partFile.delete()
                            throw IOException("安装包大小异常，准备重新下载")
                        }
                        finalizeApk(partFile, finalFile, updatesDir)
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
                // 只要本轮有实打实的进度前进，就重置连续失败计数，确保大文件在弱网下能持续拼完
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
                            totalBytes = info.assetSizeBytes,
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
        finalResult ?: Result.failure(IOException("下载未完成"))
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
        info: ReleaseUpdateInfo,
        cleanToken: String,
        partFile: File,
        existingBytes: Long,
        onProgress: (DownloadProgressSnapshot) -> Unit,
    ): AttemptOutcome {
        // 第一步：每次都向下载入口换取新鲜的 302 签名直链（避免旧签名 URL 过期）
        val step1Req = Request.Builder()
            .url(info.assetApiUrl)
            .get()
            .header("User-Agent", "Yorozuya-Android")
            .header("Accept", "application/octet-stream")
            .apply {
                if (info.requiresAuthHeader && cleanToken.isNotEmpty()) {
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
                    return handleBinaryResponse(step2Resp, info.assetSizeBytes, partFile, existingBytes, onProgress)
                }
            }
            return handleBinaryResponse(step1Resp, info.assetSizeBytes, partFile, existingBytes, onProgress)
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

    private fun finalizeApk(partFile: File, finalFile: File, updatesDir: File) {
        if (finalFile.exists()) finalFile.delete()
        val renamed = partFile.renameTo(finalFile)
        if (!renamed) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }
        // 清理其它旧版本的安装包与临时断点文件，避免占满存储
        updatesDir.listFiles()?.forEach { f ->
            if (f.name != finalFile.name) {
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
