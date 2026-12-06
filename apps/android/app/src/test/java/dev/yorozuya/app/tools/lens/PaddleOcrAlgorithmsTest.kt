package dev.yorozuya.app.tools.lens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaddleOcrAlgorithmsTest {

    @Test
    fun `extractDetBoxes finds multiple text lines and applies DBNet unclip expansion`() {
        val mapW = 128
        val mapH = 64
        val prob = FloatArray(mapW * mapH)

        // 模拟两行清晰的文本概率区域（行 1: x=10..50, y=10..18；行 2: x=12..70, y=38..46）
        for (y in 10..18) {
            for (x in 10..50) prob[y * mapW + x] = 0.88f
        }
        for (y in 38..46) {
            for (x in 12..70) prob[y * mapW + x] = 0.91f
        }
        // 添加一个低分噪点，应被 boxThresh 过滤
        for (y in 54..58) {
            for (x in 90..96) prob[y * mapW + x] = 0.35f
        }

        val boxes = PaddleOcrEngine.extractDetBoxes(
            probMap = prob,
            mapW = mapW,
            mapH = mapH,
            srcW = 640,
            srcH = 320,
        )

        assertEquals(2, boxes.size)
        // 第一行在第二行之上，且经 unclip 后宽于原始 5x 缩放投影
        assertTrue(boxes[0].top < boxes[1].top)
        assertTrue(boxes[0].left < 50)
        assertTrue(boxes[0].right > 250)
    }

    @Test
    fun `decodeCtcLogits collapses duplicates skips blank and maps Japanese and Chinese tokens`() {
        val dict = PaddleOcrEngine.buildCtcCharacterList(listOf("東", "京", "駅", "あ", "い"))
        // index 0 = blank, 1 = 東, 2 = 京, 3 = 駅, 4 = あ, 5 = い, 6 = " "
        val numClasses = dict.size
        val seq = intArrayOf(0, 1, 1, 0, 2, 3, 3, 6, 4, 5)
        val logits = FloatArray(seq.size * numClasses) { 0.01f }
        seq.forEachIndexed { t, cls ->
            logits[t * numClasses + cls] = 0.96f
        }

        val (text, conf) = PaddleOcrEngine.decodeCtcLogits(
            logits = logits,
            timeSteps = seq.size,
            numClasses = numClasses,
            characterList = dict,
        )

        assertEquals("東京駅 あい", text)
        assertTrue(conf > 0.90f)
    }

    @Test
    fun `pickBetterOcrResult prefers complete second pass over short high-confidence partial primary`() {
        val partialPrimary = OcrRecognitionResult(
            fullText = "お知らせ",
            blocks = emptyList(),
            latencyMs = 70,
            averageConfidence = 0.94f,
            hasLowConfidence = false,
        )
        val fullSecondary = OcrRecognitionResult(
            fullText = "お知らせ\nお荷物は本日18:00〜20:00にお届け予定です。",
            blocks = emptyList(),
            latencyMs = 85,
            averageConfidence = 0.87f,
            hasLowConfidence = false,
        )

        assertTrue(LocalOcrEngine.shouldRunSecondPass(partialPrimary, regionWidthPx = 420, regionHeightPx = 280))
        assertEquals(fullSecondary, LocalOcrEngine.pickBetterOcrResult(partialPrimary, fullSecondary))
    }

    @Test
    fun `mergeTiledBlocks deduplicates overlapping vertical tiles keeping richer text`() {
        val tileTop = OcrBlockResult("完全予約制", ScreenRect(40, 900, 240, 950), confidence = 0.82f)
        val tileBottomRicher = OcrBlockResult("完全予約制（前日まで）", ScreenRect(38, 902, 360, 952), confidence = 0.91f)
        val tileBottomDistinct = OcrBlockResult("営業時間 11:00〜20:00", ScreenRect(40, 1100, 340, 1150), confidence = 0.93f)

        val merged = LocalOcrEngine.mergeTiledBlocks(listOf(tileTop, tileBottomRicher, tileBottomDistinct))
        assertEquals(2, merged.size)
        assertTrue(merged.any { it.text == "完全予約制（前日まで）" })
        assertTrue(merged.any { it.text == "営業時間 11:00〜20:00" })
        assertFalse(merged.any { it.text == "完全予約制" })
    }

    @Test
    fun `FullScreenBlockSelector spatially fuses accessibility nodes and uncovered OCR blocks`() {
        val screen = ScreenRect(0, 0, 1080, 2400)
        val a11yHeader = ScreenTextNode(
            rect = ScreenRect(40, 200, 900, 290),
            text = "注文履歴の確認",
            packageName = "com.example.shop",
        )
        val a11yBody = ScreenTextNode(
            rect = ScreenRect(40, 320, 900, 420),
            text = "お荷物は現在配送中です",
            packageName = "com.example.shop",
        )
        val a11yFooter = ScreenTextNode(
            rect = ScreenRect(40, 450, 900, 540),
            text = "配達日時を変更する",
            packageName = "com.example.shop",
        )
        val ocrDuplicateHeader = ScreenTextNode(
            rect = ScreenRect(45, 204, 895, 286),
            text = "注文履歴の確認",
            packageName = OcrParagraphClusterer.SOURCE_PACKAGE_OCR,
        )
        val ocrPosterBanner = ScreenTextNode(
            rect = ScreenRect(60, 900, 1020, 1120),
            text = "期間限定 500円OFFクーポン配布中",
            packageName = OcrParagraphClusterer.SOURCE_PACKAGE_OCR,
        )

        val fused = FullScreenBlockSelector.selectTranslatableBlocks(
            accessibilityBlocks = listOf(a11yHeader, a11yBody, a11yFooter),
            ocrBlocks = listOf(ocrDuplicateHeader, ocrPosterBanner),
            screenBounds = screen,
            safeTopPx = 80,
            safeBottomPx = 100,
            targetLanguage = "zh-Hans",
        )

        assertEquals(4, fused.size)
        assertTrue(fused.any { it.text == "期間限定 500円OFFクーポン配布中" })
        assertEquals(1, fused.count { it.text == "注文履歴の確認" })
    }
}
