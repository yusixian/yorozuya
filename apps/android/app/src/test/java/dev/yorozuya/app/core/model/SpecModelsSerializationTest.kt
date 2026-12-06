package dev.yorozuya.app.core.model

import dev.yorozuya.app.core.spec.SpecAssetLoader
import dev.yorozuya.app.core.util.HashUtil
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SpecModelsSerializationTest {
    private val json = SpecAssetLoader.DefaultSpecJson

    private fun resolveSpecFile(relativePath: String): File {
        val candidates = listOf(
            File("../../packages/spec/$relativePath"),
            File("../../../packages/spec/$relativePath"),
            File("packages/spec/$relativePath"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("无法定位 SSOT 文件: $relativePath (cwd=${File(".").absolutePath})")
    }

    @Test
    fun `builtin prompts json deserializes cleanly and obeys output contract`() {
        val raw = resolveSpecFile("presets/prompts.json").readText()
        val catalog = json.decodeFromString<PromptPresetCatalog>(raw)

        assertEquals("1.0.0", catalog.schemaVersion)
        assertEquals(13, catalog.presets.size)
        assertEquals("freeform-ask", catalog.presets.first().id)
        val ids = catalog.presets.map { it.id }.toSet()
        assertEquals(catalog.presets.size, ids.size)
        listOf(
            "freeform-ask",
            "japanese-email-reply",
            "official-doc-bill",
            "medical-rx-guide",
            "housing-contract-check",
            "restaurant-menu-order",
            "product-label-guide",
            "appliance-panel-guide",
            "form-filling-guide",
            "delivery-notice-guide",
            "transit-ticket-guide",
            "app-screen-guide",
            "general-long-audio",
        ).forEach { expectedId ->
            assertTrue("Missing builtin preset: $expectedId", expectedId in ids)
        }
        catalog.presets.forEach { preset ->
            assertTrue(preset.isBuiltin)
            assertEquals("markdown", preset.outputContract.format)
            assertEquals("## 核心结论与行动项", preset.outputContract.firstHeading)
            assertTrue(preset.supportedTools.isNotEmpty())
            assertTrue("Builtin sortOrder should stay below custom range: ${preset.id}", preset.sortOrder < 100)
        }
    }

    @Test
    fun `sample records fixture deserializes with marks and chunk metadata`() {
        val raw = resolveSpecFile("fixtures/sample-records.json").readText()
        val records = json.decodeFromString<List<CaptureRecord>>(raw)

        assertEquals(2, records.size)
        val vision = records[0]
        assertEquals(RecordToolType.VISION, vision.toolType)
        assertEquals(RecordStatus.READY, vision.status)
        assertEquals(2, vision.followUps.size)

        val audio = records[1]
        assertEquals(RecordToolType.AUDIO, audio.toolType)
        assertEquals(RecordStatus.READY, audio.status)
        assertEquals(2, audio.mediaItems.size)
        assertEquals(ChunkStatus.DONE, audio.mediaItems[0].chunkStatus)
        assertNotNull(audio.mediaItems[0].chunkTranscript)
        assertEquals(1, audio.marks.size)
        assertEquals(128000L, audio.marks[0].offsetMs)
    }

    @Test
    fun `uuidv7 and sha256 and duration formatters conform to spec`() {
        val id = UuidV7.generate(1_760_000_000_000L)
        val uuidV7Regex = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
        assertTrue("Expected UUIDv7 format, got $id", uuidV7Regex.matches(id))

        val emptySha = HashUtil.sha256Hex(ByteArray(0))
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", emptySha)
        assertEquals("02:08", TimeUtil.formatDurationMs(128_000L))
        assertEquals("01:01:05", TimeUtil.formatDurationMs(3_665_000L))
        assertFalse(TimeUtil.nowIsoUtc().isBlank())
    }
}
