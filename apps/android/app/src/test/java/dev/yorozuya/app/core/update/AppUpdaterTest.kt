package dev.yorozuya.app.core.update

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class AppUpdaterTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `isNewerVersion compares semantic versions accurately`() {
        assertTrue(AppUpdater.isNewerVersion("v0.1.4", "0.1.3"))
        assertTrue(AppUpdater.isNewerVersion("0.2.0", "0.1.9"))
        assertFalse(AppUpdater.isNewerVersion("v0.1.4", "0.1.4"))
        assertFalse(AppUpdater.isNewerVersion("v0.1.3", "0.1.4"))
    }

    @Test
    fun `checkLatestRelease parses prerelease apk asset and download strips auth header on redirect`() = runTest {
        val assetPath = "/repos/demo/app/releases/assets/42"
        val cdnPath = "/signed-cdn/demo-v0.1.4.apk"

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    [
                      {
                        "tag_name": "v0.1.4",
                        "name": "v0.1.4",
                        "draft": false,
                        "prerelease": true,
                        "body": "- 新增应用内更新",
                        "assets": [
                          {
                            "name": "demo-v0.1.4-debug.apk",
                            "size": 12,
                            "url": "${server.url(assetPath)}"
                          }
                        ]
                      }
                    ]
                    """.trimIndent(),
                ),
        )
        // Step 1 redirect response
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", server.url(cdnPath).toString()),
        )
        // Step 2 signed download response
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("FAKE_APK_BIN"),
        )

        val updater = AppUpdater(apiBaseUrl = server.url("/").toString().trimEnd('/'))
        val checkRes = updater.checkLatestRelease("demo/app", "0.1.3", "ghp_mock_readonly")
        assertTrue(checkRes.isSuccess)
        val info = checkRes.getOrThrow()
        assertEquals("v0.1.4", info.tagName)
        assertTrue(info.isNewer)

        val tempDir = File.createTempFile("yorozuya_upd", "").apply {
            delete()
            mkdirs()
        }
        try {
            val dlRes = updater.downloadApk(tempDir, info, "ghp_mock_readonly") {}
            assertTrue(dlRes.isSuccess)
            val file = dlRes.getOrThrow()
            assertEquals("FAKE_APK_BIN", file.readText())

            val req1 = server.takeRequest()
            val req2 = server.takeRequest()
            val req3 = server.takeRequest()
            assertEquals("Bearer ghp_mock_readonly", req1.getHeader("Authorization"))
            assertEquals("Bearer ghp_mock_readonly", req2.getHeader("Authorization"))
            assertEquals("application/octet-stream", req2.getHeader("Accept"))
            assertNull("Must strip Authorization on third-party CDN redirect", req3.getHeader("Authorization"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `downloadApkResumable resumes with Range header after truncation and re-signs redirect`() = runTest {
        val fullPayload = "0123456789ABCDEF_YOROZUY_APK"
        val firstHalf = fullPayload.substring(0, 12)
        val secondHalf = fullPayload.substring(12)
        val assetPath = "/repos/demo/app/releases/assets/99"

        // Attempt 1: 302 -> CDN 提前断流（仅送出前 12 字节）
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", server.url("/cdn-1/app.apk").toString()),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(firstHalf),
        )
        // Attempt 2: 重新换取新 302 签名直链 -> 带 Range 续传 206 剩余字节
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", server.url("/cdn-2/app.apk").toString()),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("Content-Range", "bytes 12-${fullPayload.length - 1}/${fullPayload.length}")
                .setBody(secondHalf),
        )

        val updater = AppUpdater(
            apiBaseUrl = server.url("/").toString().trimEnd('/'),
            retryDelaysMs = listOf(10L, 10L),
        )
        val info = ReleaseUpdateInfo(
            tagName = "v0.1.25",
            title = "v0.1.25",
            notes = "",
            assetName = "demo-v0.1.25-debug.apk",
            assetApiUrl = server.url(assetPath).toString(),
            assetSizeBytes = fullPayload.length.toLong(),
            isNewer = true,
        )

        val updatesDir = File.createTempFile("yorozuya_resume", "").apply {
            delete()
            mkdirs()
        }
        try {
            val sawReconnect = mutableListOf<Int>()
            val res = updater.downloadApkResumable(updatesDir, info, "ghp_mock_token") { snap ->
                if (snap.retryAttempt > 0) sawReconnect.add(snap.retryAttempt)
            }
            assertTrue("Expected resumable download to succeed: ${res.exceptionOrNull()}", res.isSuccess)
            val file = res.getOrThrow()
            assertEquals(fullPayload, file.readText())
            assertTrue("Should emit reconnect snapshot after truncation", sawReconnect.isNotEmpty())
            assertFalse("Part file must be cleaned after atomic rename", File(updatesDir, "${file.name}.part").exists())

            val r1 = server.takeRequest()
            val r2 = server.takeRequest()
            val r3 = server.takeRequest()
            val r4 = server.takeRequest()
            assertEquals("/cdn-1/app.apk", r2.path)
            assertNull(r2.getHeader("Range"))
            assertEquals("Bearer ghp_mock_token", r3.getHeader("Authorization"))
            assertEquals("/cdn-2/app.apk", r4.path)
            assertNull("Must strip Authorization on re-signed redirect", r4.getHeader("Authorization"))
            assertEquals("bytes=12-", r4.getHeader("Range"))

            // 再次调用应直接命中完整本地缓存（零额外网络请求）
            val cachedRes = updater.downloadApkResumable(updatesDir, info, "ghp_mock_token") {}
            assertTrue(cachedRes.isSuccess)
            assertEquals(file.absolutePath, cachedRes.getOrThrow().absolutePath)
            assertEquals(4, server.requestCount)
        } finally {
            updatesDir.deleteRecursively()
        }
    }

    @Test
    fun `downloadApkResumable safely overwrites if server ignores Range with 200`() = runTest {
        val fullPayload = "COMPLETE_PAYLOAD_200_FALLBACK"
        val assetPath = "/repos/demo/app/releases/assets/100"

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(fullPayload),
        )

        val updater = AppUpdater(
            apiBaseUrl = server.url("/").toString().trimEnd('/'),
            retryDelaysMs = listOf(10L),
        )
        val info = ReleaseUpdateInfo(
            tagName = "v0.1.25",
            title = "v0.1.25",
            notes = "",
            assetName = "demo-v0.1.25-debug.apk",
            assetApiUrl = server.url(assetPath).toString(),
            assetSizeBytes = fullPayload.length.toLong(),
            isNewer = true,
        )
        val updatesDir = File.createTempFile("yorozuya_200", "").apply {
            delete()
            mkdirs()
        }
        try {
            // 预先写入一段旧的 .part 断点文件
            File(updatesDir, "demo-v0.1.25-debug.apk.part").writeText("OLD_PART")
            val res = updater.downloadApkResumable(updatesDir, info, null) {}
            assertTrue(res.isSuccess)
            assertEquals(fullPayload, res.getOrThrow().readText())
        } finally {
            updatesDir.deleteRecursively()
        }
    }
}
