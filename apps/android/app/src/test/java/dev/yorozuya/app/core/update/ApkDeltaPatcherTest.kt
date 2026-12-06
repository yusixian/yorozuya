package dev.yorozuya.app.core.update

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Random

class ApkDeltaPatcherTest {

    private fun randomBytes(seed: Long, size: Int): ByteArray {
        val bytes = ByteArray(size)
        Random(seed).nextBytes(bytes)
        return bytes
    }

    @Test
    fun createAndApplyPatchReconstructsByteForByteAndShrinksDramatically() {
        val tempDir = Files.createTempDirectory("ydp_unit").toFile()
        try {
            // 模拟真实 APK：512KB 未变原生库/模型 + 32KB 变动 DEX
            val unchangedNative = randomBytes(42L, 512 * 1024)
            val oldDex = randomBytes(100L, 32 * 1024)
            val newDex = randomBytes(200L, 32 * 1024)

            val oldApk = File(tempDir, "old.apk").apply { writeBytes(unchangedNative + oldDex) }
            val newApk = File(tempDir, "new.apk").apply { writeBytes(unchangedNative + newDex) }
            val patchFile = File(tempDir, "delta.ydp")
            val mergedApk = File(tempDir, "merged.apk")

            ApkDeltaPatcher.createPatch(oldApk, newApk, patchFile)
            assertTrue(
                "增量补丁应远小于目标全量包（patch=${patchFile.length()} vs new=${newApk.length()}）",
                patchFile.length() < newApk.length() / 5,
            )

            ApkDeltaPatcher.applyPatch(oldApk, patchFile, mergedApk)
            assertArrayEquals(newApk.readBytes(), mergedApk.readBytes())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun selectBestApkAssetPrefersMatchingAbiAndFallsBackToUniversal() {
        val assets = Json.parseToJsonElement(
            """
            [
              {"name": "yorozuya-v0.1.25-x86_64-release.apk"},
              {"name": "yorozuya-v0.1.25-arm64-v8a-release.apk"}
            ]
            """.trimIndent(),
        ).jsonArray

        val pickedArm = AppUpdater.selectBestApkAsset(assets, supportedAbis = listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals("yorozuya-v0.1.25-arm64-v8a-release.apk", pickedArm?.get("name").toString().trim('"'))

        val pickedX86 = AppUpdater.selectBestApkAsset(assets, supportedAbis = listOf("x86_64"))
        assertEquals("yorozuya-v0.1.25-x86_64-release.apk", pickedX86?.get("name").toString().trim('"'))
    }

    @Test
    fun downloadApkResumablePrefersDeltaPatchAndFallsBackToFullOnMismatch() = runTest {
        val tempDir = Files.createTempDirectory("ydp_e2e").toFile()
        val server = MockWebServer()
        server.start()
        try {
            val unchanged = randomBytes(7L, 256 * 1024)
            val oldApk = File(tempDir, "installed-v0.1.24.apk").apply { writeBytes(unchanged + randomBytes(1L, 16 * 1024)) }
            val newApk = File(tempDir, "target-v0.1.25.apk").apply { writeBytes(unchanged + randomBytes(2L, 16 * 1024)) }
            val patchFile = File(tempDir, "delta.ydp")
            ApkDeltaPatcher.createPatch(oldApk, newApk, patchFile)
            val patchBytes = patchFile.readBytes()
            val fullBytes = newApk.readBytes()
            val baseSha8 = ApkDeltaPatcher.sha256Hex(oldApk).take(8)

            val deltaName = "yorozuya-v0.1.25-from-v0.1.24-base-$baseSha8-arm64-v8a.ydp"
            val releaseJson = """
                [
                  {
                    "tag_name": "v0.1.25",
                    "name": "v0.1.25",
                    "draft": false,
                    "body": "Delta update test",
                    "assets": [
                      {
                        "name": "yorozuya-v0.1.25-arm64-v8a-release.apk",
                        "url": "${server.url("/assets/full.apk")}",
                        "size": ${fullBytes.size}
                      },
                      {
                        "name": "$deltaName",
                        "url": "${server.url("/assets/delta.ydp")}",
                        "size": ${patchBytes.size}
                      }
                    ]
                  }
                ]
            """.trimIndent()

            // 1. 正常增量更新路径：只下载 delta.ydp，本地合成完整 APK
            server.enqueue(MockResponse().setResponseCode(200).setBody(releaseJson))
            server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(patchBytes)))

            val updater = AppUpdater(apiBaseUrl = server.url("/").toString(), maxAutoRetries = 1, retryDelaysMs = listOf(10L))
            val info = updater.checkLatestRelease("demo/repo", "0.1.24", null, installedApkFile = oldApk).getOrThrow()
            assertTrue("应检测到匹配的增量补丁", info.hasDeltaPatch)
            assertEquals(deltaName, info.deltaAssetName)

            val updatesDir1 = File(tempDir, "updates_delta")
            val merged = updater.downloadApkResumable(
                updatesDir = updatesDir1,
                info = info,
                githubToken = null,
                installedApkFile = oldApk,
                onProgress = {},
            ).getOrThrow()
            assertArrayEquals(fullBytes, merged.readBytes())
            assertEquals("/repos/demo/repo/releases?per_page=10", server.takeRequest().path)
            assertEquals("/assets/delta.ydp", server.takeRequest().path)

            // 2. 基线不匹配路径：补丁校验失败后自动无缝回退全量下载
            val wrongBaseApk = File(tempDir, "wrong-base.apk").apply { writeBytes(randomBytes(999L, 32 * 1024)) }
            server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(patchBytes)))
            server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(fullBytes)))

            val updatesDir2 = File(tempDir, "updates_fallback")
            val fallbackApk = updater.downloadApkResumable(
                updatesDir = updatesDir2,
                info = info,
                githubToken = null,
                installedApkFile = wrongBaseApk,
                onProgress = {},
            ).getOrThrow()
            assertNotNull(fallbackApk)
            assertArrayEquals(fullBytes, fallbackApk.readBytes())
            assertEquals("/assets/delta.ydp", server.takeRequest().path)
            assertEquals("/assets/full.apk", server.takeRequest().path)
        } finally {
            server.shutdown()
            tempDir.deleteRecursively()
        }
    }
}
