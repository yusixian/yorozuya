package dev.yorozuya.app.tools.lens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalOcrAndMarkdownTest {

    @Test
    fun `vertical box detection and right-to-left ordering works for Japanese tategaki`() {
        assertTrue(LocalOcrEngine.isVerticalBox(width = 36, height = 180, charCount = 6))
        assertFalse(LocalOcrEngine.isVerticalBox(width = 240, height = 42, charCount = 8))

        val rightCol = OcrBlockResult("右列先读", ScreenRect(300, 20, 340, 200), isVertical = true)
        val midCol = OcrBlockResult("中列次读", ScreenRect(180, 20, 220, 200), isVertical = true)
        val leftCol = OcrBlockResult("左列后读", ScreenRect(60, 20, 100, 200), isVertical = true)

        val ordered = LocalOcrEngine.orderBlocksForReading(
            blocks = listOf(leftCol, rightCol, midCol),
            isVerticalLayout = true,
        )
        assertEquals(listOf("右列先读", "中列次读", "左列后读"), ordered.map { it.text })
    }

    @Test
    fun `confidence assessment flags low confidence tokens and picks clearer second pass`() {
        val low = LocalOcrEngine.assessConfidence(
            fullText = "ハス停下車徒歩3分",
            tokenConfidences = listOf("ハス停" to 0.54f, "下車" to 0.88f, "徒歩3分" to 0.62f),
            blockConfidences = listOf(0.68f),
        )
        assertTrue(low.isLowConfidence)
        assertTrue("ハス停" in low.lowConfidenceTokens)

        val high = LocalOcrEngine.assessConfidence(
            fullText = "バス停下車徒歩3分",
            tokenConfidences = listOf("バス停" to 0.94f, "下車" to 0.95f, "徒歩3分" to 0.92f),
            blockConfidences = listOf(0.94f),
        )
        assertFalse(high.isLowConfidence)

        val primary = OcrRecognitionResult(
            fullText = "ハス停下車徒歩3分",
            blocks = emptyList(),
            latencyMs = 80,
            averageConfidence = 0.68f,
            hasLowConfidence = true,
        )
        val secondary = OcrRecognitionResult(
            fullText = "バス停下車徒歩3分",
            blocks = emptyList(),
            latencyMs = 95,
            averageConfidence = 0.92f,
            hasLowConfidence = false,
        )
        assertEquals(secondary, LocalOcrEngine.pickBetterOcrResult(primary, secondary))
    }

    @Test
    fun `inline markdown parser strips markers while preserving clean readable text`() {
        val annotated = parseLensInlineMarkdown("包含 **粗体重点**、`コード` 与 *斜体强调*")
        assertEquals("包含 粗体重点、 コード  与 斜体强调", annotated.text)
        assertTrue(annotated.spanStyles.size >= 3)
    }
}
