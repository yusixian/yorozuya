package dev.yorozuya.app.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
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
)

/**
 * 基于 GitHub Releases API 的应用内更新引擎（支持私有仓库只读 PAT）：
 * - 下载私有 Release APK 时采用两步安全重定向：先用 Token 换取 302 签名直链，再剥离 Authorization 头下载文件，
 *   避免向第三方对象存储泄露 Token 或触发 S3 400 拒绝。
 */
class AppUpdater(
    private val apiBaseUrl: String = "https://api.github.com",
    private val httpClient: OkHttpClient = defaultClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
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
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadApk(
        cacheDir: File,
        info: ReleaseUpdateInfo,
        githubToken: String?,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = githubToken?.replace(Regex("\\s+"), "").orEmpty()
            // 第一步：带 Token 请求 GitHub Asset API 拿到 302 签名直链（或直接流式返回）
            val step1Req = Request.Builder()
                .url(info.assetApiUrl)
                .get()
                .header("User-Agent", "Yorozuya-Android")
                .header("Accept", "application/octet-stream")
                .apply {
                    if (cleanToken.isNotEmpty()) {
                        header("Authorization", "Bearer $cleanToken")
                    }
                }
                .build()

            val updatesDir = File(cacheDir, "updates").apply { mkdirs() }
            val safeName = info.assetName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val outFile = File(updatesDir, safeName)

            noRedirectClient.newCall(step1Req).execute().use { step1Resp ->
                if (step1Resp.code in listOf(301, 302, 303, 307, 308)) {
                    val redirectUrl = step1Resp.header("Location")
                        ?: return@withContext Result.failure(IOException("缺少重定向下载链接"))
                    // 第二步：剥离 Authorization 头，向签名直链下载 APK
                    val step2Req = Request.Builder().url(redirectUrl).get().build()
                    httpClient.newCall(step2Req).execute().use { step2Resp ->
                        if (!step2Resp.isSuccessful) {
                            return@withContext Result.failure(IOException("下载失败 HTTP ${step2Resp.code}"))
                        }
                        writeBodyToFile(step2Resp.body, info.assetSizeBytes, outFile, onProgress)
                    }
                } else if (step1Resp.isSuccessful) {
                    writeBodyToFile(step1Resp.body, info.assetSizeBytes, outFile, onProgress)
                } else {
                    return@withContext Result.failure(IOException("获取安装包失败 HTTP ${step1Resp.code}"))
                }
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun writeBodyToFile(
        body: okhttp3.ResponseBody?,
        expectedBytes: Long,
        outFile: File,
        onProgress: (Float) -> Unit,
    ) {
        val respBody = body ?: throw IOException("空下载响应")
        val total = respBody.contentLength().takeIf { it > 0L } ?: expectedBytes
        var downloaded = 0L
        respBody.byteStream().use { input ->
            FileOutputStream(outFile).use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    downloaded += read
                    if (total > 0L) {
                        onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
        }
        onProgress(1f)
    }

    companion object {
        const val GITHUB_TOKEN_SECRET_REF = "ks:github_release_update_token"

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
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}
