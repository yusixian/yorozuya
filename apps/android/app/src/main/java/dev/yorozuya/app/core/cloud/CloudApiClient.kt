package dev.yorozuya.app.core.cloud

import android.os.Build
import dev.yorozuya.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 自托管万事屋 Portal HTTP 客户端：
 * - 极简零三方 SDK，复用 OkHttp + kotlinx.serialization
 * - 所有需要鉴权的请求均通过 Authorization: Bearer <token> 发送
 */
class CloudApiClient(
    private val httpClient: OkHttpClient = defaultClient(),
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
) {
    suspend fun pairExchange(
        baseUrl: String,
        code: String,
        deviceName: String = "${Build.MANUFACTURER} ${Build.MODEL}",
    ): Result<CloudAuthResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val bodyJson = buildJsonObject {
                put("code", code.trim())
                put("deviceName", deviceName.trim())
            }.toString()

            val req = baseRequestBuilder("$cleanBase/api/v1/auth/pair-exchange")
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException(extractErrorMessage(raw, resp.code))
                }
                json.decodeFromString<CloudAuthResult>(raw)
            }
        }
    }

    suspend fun signInEmail(
        baseUrl: String,
        email: String,
        password: String,
    ): Result<CloudAuthResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val bodyJson = buildJsonObject {
                put("email", email.trim().lowercase())
                put("password", password)
            }.toString()

            val req = baseRequestBuilder("$cleanBase/api/auth/sign-in/email")
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException(extractErrorMessage(raw, resp.code))
                }
                val root = json.parseToJsonElement(raw).jsonObject
                val headerToken = resp.header("set-auth-token")?.trim().orEmpty()
                val bodyToken = root["token"]?.jsonPrimitive?.content?.trim().orEmpty()
                val token = headerToken.ifBlank { bodyToken }
                if (token.isBlank()) {
                    throw IOException("登录成功但服务端未返回会话 Token")
                }
                val userObj = root["user"]?.jsonObject
                    ?: throw IOException("响应缺少用户信息")
                val user = CloudUserInfo(
                    id = userObj["id"]?.jsonPrimitive?.content.orEmpty(),
                    name = userObj["name"]?.jsonPrimitive?.content.orEmpty(),
                    email = userObj["email"]?.jsonPrimitive?.content.orEmpty(),
                    role = userObj["role"]?.jsonPrimitive?.content ?: "user",
                )
                CloudAuthResult(token = token, user = user)
            }
        }
    }

    suspend fun registerWithInvite(
        baseUrl: String,
        name: String,
        email: String,
        password: String,
        inviteCode: String,
    ): Result<CloudAuthResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val bodyJson = buildJsonObject {
                put("name", name.trim())
                put("email", email.trim().lowercase())
                put("password", password)
                put("inviteCode", inviteCode.trim().uppercase())
            }.toString()

            val req = baseRequestBuilder("$cleanBase/api/v1/auth/register")
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException(extractErrorMessage(raw, resp.code))
                }
                val root = json.parseToJsonElement(raw).jsonObject
                val token = root["token"]?.jsonPrimitive?.content?.trim().orEmpty()
                val userObj = root["user"]?.jsonObject
                    ?: throw IOException("注册响应缺少用户信息")
                val user = CloudUserInfo(
                    id = userObj["id"]?.jsonPrimitive?.content.orEmpty(),
                    name = userObj["name"]?.jsonPrimitive?.content.orEmpty(),
                    email = userObj["email"]?.jsonPrimitive?.content.orEmpty(),
                    role = userObj["role"]?.jsonPrimitive?.content ?: "user",
                )
                if (token.isBlank()) {
                    // 某些配置下注册不直接签发 bearer 时顺手走一次登录
                    return@runCatching signInEmail(cleanBase, email, password).getOrThrow()
                }
                CloudAuthResult(token = token, user = user)
            }
        }
    }

    suspend fun signOut(baseUrl: String, token: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val req = baseRequestBuilder("$cleanBase/api/auth/sign-out", token)
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build()
            httpClient.newCall(req).execute().close()
        }
    }

    suspend fun fetchBootstrap(baseUrl: String, token: String): Result<CloudBootstrapResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanBase = normalizeBaseUrl(baseUrl)
                val req = baseRequestBuilder("$cleanBase/api/v1/me/bootstrap", token)
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (resp.code == 401) {
                        throw CloudUnauthorizedException("登录状态已过期，请重新登录或使用配对码")
                    }
                    if (!resp.isSuccessful) {
                        throw IOException(extractErrorMessage(raw, resp.code))
                    }
                    json.decodeFromString<CloudBootstrapResponse>(raw)
                }
            }
        }

    suspend fun fetchLatestRelease(baseUrl: String, channel: String = "stable"): Result<CloudReleaseDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanBase = normalizeBaseUrl(baseUrl)
                val req = baseRequestBuilder("$cleanBase/api/v1/releases/latest?channel=$channel")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IOException(extractErrorMessage(raw, resp.code))
                    }
                    json.decodeFromString<CloudReleaseDto>(raw)
                }
            }
        }

    suspend fun uploadBugScreenshot(
        baseUrl: String,
        token: String?,
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
    ): Result<CloudScreenshotUploadResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    fileName,
                    bytes.toRequestBody(mimeType.toMediaType()),
                )
                .build()

            val req = baseRequestBuilder("$cleanBase/api/v1/bug-reports/screenshots", token)
                .post(multipart)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException(extractErrorMessage(raw, resp.code))
                }
                json.decodeFromString<CloudScreenshotUploadResponse>(raw)
            }
        }
    }

    suspend fun submitBugReport(
        baseUrl: String,
        token: String?,
        payload: CloudBugReportPayload,
    ): Result<CloudBugReportResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val bodyJson = json.encodeToString(payload)
            val req = baseRequestBuilder("$cleanBase/api/v1/bug-reports", token)
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException(extractErrorMessage(raw, resp.code))
                }
                json.decodeFromString<CloudBugReportResponse>(raw)
            }
        }
    }

    suspend fun uploadRecordBackup(
        baseUrl: String,
        token: String,
        payload: CloudBackupUpsertPayload,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val bodyJson = json.encodeToString(payload)
            val req = baseRequestBuilder("$cleanBase/api/v1/backups", token)
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException(extractErrorMessage(raw, resp.code))
                }
                json.parseToJsonElement(raw).jsonObject["id"]?.jsonPrimitive?.content.orEmpty()
            }
        }
    }

    suspend fun reportAiUsageEvents(
        baseUrl: String,
        token: String,
        events: List<CloudAiUsageEventDto>,
    ): Result<CloudAiUsageBatchResponse> = withContext(Dispatchers.IO) {
        runCatching {
            if (events.isEmpty()) return@runCatching CloudAiUsageBatchResponse(accepted = 0)
            val cleanBase = normalizeBaseUrl(baseUrl)
            val bodyJson = json.encodeToString(CloudAiUsageBatchPayload(events = events))
            val req = baseRequestBuilder("$cleanBase/api/v1/me/ai-usage", token)
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) {
                    throw CloudUnauthorizedException("云端登录已失效，请重新登录或扫码配对")
                }
                if (resp.code in 400..499 && resp.code != 429) {
                    throw CloudBadRequestException(extractErrorMessage(raw, resp.code))
                }
                if (!resp.isSuccessful) {
                    throw IOException(extractErrorMessage(raw, resp.code))
                }
                json.decodeFromString<CloudAiUsageBatchResponse>(raw)
            }
        }
    }

    suspend fun pullEncryptedSync(
        baseUrl: String,
        token: String,
        cursor: String = "0",
        limit: Int = 200,
    ): Result<CloudSyncPullResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val req = baseRequestBuilder(
                "$cleanBase/api/v1/sync/pull?cursor=${cursor.trim()}&limit=$limit",
                token,
            ).get().build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) throw CloudUnauthorizedException("云端登录已失效，请重新登录或扫码配对")
                if (!resp.isSuccessful) throw IOException(extractErrorMessage(raw, resp.code))
                json.decodeFromString<CloudSyncPullResponse>(raw)
            }
        }
    }

    suspend fun pushEncryptedSync(
        baseUrl: String,
        token: String,
        items: List<CloudEncryptedSyncEnvelopeDto>,
    ): Result<CloudSyncPushResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val bodyJson = json.encodeToString(CloudSyncPushPayload(items = items))
            val req = baseRequestBuilder("$cleanBase/api/v1/sync/push", token)
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) throw CloudUnauthorizedException("云端登录已失效，请重新登录或扫码配对")
                if (!resp.isSuccessful) throw IOException(extractErrorMessage(raw, resp.code))
                json.decodeFromString<CloudSyncPushResponse>(raw)
            }
        }
    }

    suspend fun postSyncKeyHandoff(
        baseUrl: String,
        token: String,
        payload: CloudKeyHandoffUploadPayload,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val bodyJson = json.encodeToString(payload)
            val req = baseRequestBuilder("$cleanBase/api/v1/sync/key-handoff", token)
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) throw CloudUnauthorizedException("云端登录已失效，请重新登录或扫码配对")
                if (!resp.isSuccessful) throw IOException(extractErrorMessage(raw, resp.code))
            }
        }
    }

    suspend fun claimSyncKeyHandoff(
        baseUrl: String,
        token: String,
        code: String,
    ): Result<CloudKeyHandoffClaimResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val req = baseRequestBuilder("$cleanBase/api/v1/sync/key-handoff/${code.trim().uppercase()}", token)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 401) throw CloudUnauthorizedException("云端登录已失效，请重新登录或扫码配对")
                if (!resp.isSuccessful) throw IOException(extractErrorMessage(raw, resp.code))
                json.decodeFromString<CloudKeyHandoffClaimResponse>(raw)
            }
        }
    }

    private fun baseRequestBuilder(url: String, token: String? = null): Request.Builder {
        val origin = runCatching {
            val uri = java.net.URI(url)
            val portPart = if (uri.port != -1 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
            "${uri.scheme}://${uri.host}$portPart"
        }.getOrNull()
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", "Yorozuya-Android/${BuildConfig.VERSION_NAME}")
            .header("X-App-Version", BuildConfig.VERSION_NAME)
            .header("X-Device-Model", "${Build.MANUFACTURER} ${Build.MODEL}")
        if (!origin.isNullOrBlank()) {
            builder.header("Origin", origin)
        }
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer ${token.trim()}")
        }
        return builder
    }

    private fun extractErrorMessage(raw: String, code: Int): String {
        val parsed = runCatching {
            val obj = json.parseToJsonElement(raw).jsonObject
            obj["error"]?.jsonPrimitive?.content
                ?: obj["message"]?.jsonPrimitive?.content
        }.getOrNull()
        return parsed?.takeIf { it.isNotBlank() } ?: "请求失败 (HTTP $code)"
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            require(trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                "服务器地址需以 https:// 或 http:// 开头"
            }
            return trimmed
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

class CloudUnauthorizedException(message: String) : IOException(message)

class CloudBadRequestException(message: String) : IOException(message)
