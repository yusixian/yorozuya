package dev.yorozuya.app.core.cloud

import dev.yorozuya.app.core.update.AppUpdater
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CloudApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: CloudApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = CloudApiClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun pairExchange_returnsTokenAndUser() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "token": "session-token-123",
                      "expiresAt": "2027-01-01T00:00:00.000Z",
                      "user": { "id": "u1", "name": "妹妹", "email": "sister@example.com", "role": "user" }
                    }
                    """.trimIndent(),
                ),
        )

        val base = server.url("/").toString().trimEnd('/')
        val res = client.pairExchange(base, "654321", "Pixel Demo")
        assertTrue(res.isSuccess)
        val auth = res.getOrThrow()
        assertEquals("session-token-123", auth.token)
        assertEquals("妹妹", auth.user.name)
    }

    @Test
    fun fetchBootstrap_parsesCloudProfilesAndStorage() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "user": { "id": "u1", "name": "妹妹", "email": "sister@example.com", "role": "user" },
                      "aiProfiles": [
                        {
                          "cloudProfileId": "cp-1",
                          "name": "Gemini Flash 云端托管",
                          "protocol": "gemini_native",
                          "baseUrl": "https://generativelanguage.googleapis.com",
                          "defaultModel": "gemini-2.5-flash",
                          "audioMode": "native_inline",
                          "capabilities": { "vision": true, "audio": true, "streaming": true, "stt": false },
                          "apiKey": "demo-sub-key",
                          "isDefault": true,
                          "configVersion": 2
                        }
                      ],
                      "storage": { "usedBytes": 1048576, "quotaBytes": 209715200, "cloudBackupAvailable": true }
                    }
                    """.trimIndent(),
                ),
        )

        val base = server.url("/").toString().trimEnd('/')
        val res = client.fetchBootstrap(base, "session-token-123")
        assertTrue(res.isSuccess)
        val boot = res.getOrThrow()
        assertEquals(1, boot.aiProfiles.size)
        assertEquals("cp-1", boot.aiProfiles.first().cloudProfileId)
        assertEquals(1048576L, boot.storage.usedBytes)

        val recorded = server.takeRequest()
        assertEquals("Bearer session-token-123", recorded.getHeader("Authorization"))
    }

    @Test
    fun selfHostedUpdater_checksLatestReleaseWithoutAuth() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "id": "rel-1",
                      "versionName": "0.1.32",
                      "versionCode": 33,
                      "title": "v0.1.32",
                      "changelog": "支持云端配对与一键反馈",
                      "fileName": "yorozuya-v0.1.32.apk",
                      "sizeBytes": 42000000,
                      "sha256": "deadbeef",
                      "downloadUrl": "https://cdn.example.com/releases/yorozuya-v0.1.32.apk",
                      "deltas": [
                        {
                          "id": "delta-1",
                          "fileName": "yorozuya-v0.1.32-from-v0.1.31.ydp",
                          "sizeBytes": 1234567,
                          "sha256": "cafebabe",
                          "downloadUrl": "https://cdn.example.com/releases/rel-1/download?deltaId=delta-1"
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
        )

        val updater = AppUpdater()
        val base = server.url("/").toString().trimEnd('/')
        val res = updater.checkLatestSelfHostedRelease(base, currentVersionName = "0.1.31")
        assertTrue(res.isSuccess)
        val info = res.getOrThrow()
        assertEquals("v0.1.32", info.tagName)
        assertTrue(info.isNewer)
        assertFalse(info.requiresAuthHeader)
        assertEquals("deadbeef", info.sha256)
        assertTrue(info.hasDeltaPatch)
        assertEquals("yorozuya-v0.1.32-from-v0.1.31.ydp", info.deltaAssetName)
        assertEquals(1234567L, info.deltaAssetSizeBytes)
        assertEquals("https://cdn.example.com/releases/rel-1/download?deltaId=delta-1", info.deltaAssetApiUrl)
    }

    @Test
    fun sanitizeLocalDiagnostic_redactsKeysAndBearerTokens() {
        val raw = "Authorization: Bearer super_secret_token_987654 key=AIzaSyDemoSecret123456789012345 sk-test1234567890abcdef"
        val cleaned = CloudSessionManager.sanitizeLocalDiagnostic(raw)
        assertFalse(cleaned.contains("super_secret_token_987654"))
        assertFalse(cleaned.contains("AIzaSyDemoSecret"))
        assertFalse(cleaned.contains("sk-test1234567890"))
    }
}
