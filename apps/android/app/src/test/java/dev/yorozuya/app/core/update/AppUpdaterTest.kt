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
}
