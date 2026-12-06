package dev.yorozuya.app.core.speech

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream

class SpeechModelManagerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun cleanTranscriptStripsSenseVoiceTags() {
        val raw = "<|ja|><|NEUTRAL|><|Speech|><|withitn|> 明日の10時に来てください。 "
        assertEquals("明日の10時に来てください。", LocalSpeechRecognizerFactory.cleanTranscript(raw))

        val (parsedJa, langJa) = LocalSpeechRecognizerFactory.parseTranscriptAndLang(raw)
        assertEquals("明日の10時に来てください。", parsedJa)
        assertEquals("ja", langJa)

        val (parsedZh, langZh) = LocalSpeechRecognizerFactory.parseTranscriptAndLang("<|zh|><|NEUTRAL|> 请问挂号处在哪里")
        assertEquals("请问挂号处在哪里", parsedZh)
        assertEquals("zh", langZh)

        val moonshineRaw = "う ち の 中 学 は 5 0 円 の パ ン を 買 う"
        assertEquals("うちの中学は50円のパンを買う", LocalSpeechRecognizerFactory.cleanTranscript(moonshineRaw))
    }

    @Test
    fun extractTarBz2SafelyExtractsFilesAndBlocksPathTraversal() {
        val archive = tempFolder.newFile("model.tar.bz2")
        createTarBz2(archive, mapOf("sub/tokens.txt" to "a 0\nb 1\n"))

        val dest = tempFolder.newFolder("extracted")
        SpeechModelManager.extractTarBz2Safely(archive, dest)
        val extracted = File(dest, "sub/tokens.txt")
        assertTrue(extracted.exists())
        assertEquals("a 0\nb 1\n", extracted.readText())

        val evilArchive = tempFolder.newFile("evil.tar.bz2")
        createTarBz2(evilArchive, mapOf("../escape.txt" to "nope"))
        val evilDest = tempFolder.newFolder("evil_dest")
        try {
            SpeechModelManager.extractTarBz2Safely(evilArchive, evilDest)
            fail("Expected SecurityException on path traversal")
        } catch (_: SecurityException) {
            // expected
        }
    }

    @Test
    fun formatSizeFormatsReadableUnits() {
        assertEquals("512 B", SpeechModelManager.formatSize(512L))
        assertEquals("208 KB", SpeechModelManager.formatSize(212_860L))
        assertEquals("45.7 MB", SpeechModelManager.formatSize(47_889_565L))
    }

    private fun createTarBz2(target: File, entries: Map<String, String>) {
        FileOutputStream(target).use { fos ->
            BZip2CompressorOutputStream(fos).use { bzos ->
                TarArchiveOutputStream(bzos).use { tos ->
                    entries.forEach { (name, content) ->
                        val bytes = content.toByteArray()
                        val entry = TarArchiveEntry(name)
                        entry.size = bytes.size.toLong()
                        tos.putArchiveEntry(entry)
                        tos.write(bytes)
                        tos.closeArchiveEntry()
                    }
                }
            }
        }
    }
}
