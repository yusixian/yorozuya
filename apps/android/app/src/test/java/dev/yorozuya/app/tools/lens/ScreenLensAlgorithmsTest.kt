package dev.yorozuya.app.tools.lens

import androidx.compose.ui.unit.dp
import com.google.mlkit.nl.translate.TranslateLanguage
import dev.yorozuya.app.core.translate.LocalTranslateEngine
import dev.yorozuya.app.core.translate.OfflinePackStatus
import dev.yorozuya.app.ui.adaptive.resolveEffectiveTopInsetDp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenLensAlgorithmsTest {

    private val phoneScreen = ScreenRect(0, 0, 1080, 2400)
    private val foldScreen = ScreenRect(0, 0, 2040, 2880)

    @Test
    fun `resolveHit prefers smallest valid text node and filters password or self package`() {
        val nodes = listOf(
            ScreenTextNode(
                rect = ScreenRect(0, 0, 1080, 2300),
                text = "整页容器噪声",
                depth = 1,
                packageName = "jp.example.cafe",
            ),
            ScreenTextNode(
                rect = ScreenRect(40, 400, 1040, 900),
                text = "12月28日より完全予約制となります。",
                depth = 4,
                packageName = "jp.example.cafe",
            ),
            ScreenTextNode(
                rect = ScreenRect(80, 500, 600, 620),
                text = "12月28日（月）完全予約制",
                depth = 6,
                packageName = "jp.example.cafe",
            ),
            ScreenTextNode(
                rect = ScreenRect(80, 500, 600, 620),
                text = "secret-pin",
                isPassword = true,
                depth = 7,
                packageName = "jp.example.cafe",
            ),
            ScreenTextNode(
                rect = ScreenRect(80, 500, 600, 620),
                text = "万事屋自身浮层",
                depth = 8,
                packageName = "dev.yorozuya.app",
            ),
        )

        val hit = NodeHitResolver.resolveHit(
            nodes = nodes,
            x = 200,
            y = 550,
            screenBounds = phoneScreen,
            selfPackageName = "dev.yorozuya.app",
        )
        assertNotNull(hit)
        assertEquals("12月28日（月）完全予約制", hit?.text)
    }

    @Test
    fun `resolveHit expands ultra short leaf token to meaningful parent block`() {
        val nodes = listOf(
            ScreenTextNode(
                rect = ScreenRect(100, 600, 920, 760),
                text = "当日キャンセルは1,500円を頂戴します",
                depth = 3,
                packageName = "jp.example.cafe",
            ),
            ScreenTextNode(
                rect = ScreenRect(120, 620, 180, 680),
                text = "※",
                depth = 5,
                packageName = "jp.example.cafe",
            ),
        )

        val hit = NodeHitResolver.resolveHit(nodes, 140, 640, phoneScreen)
        assertEquals("当日キャンセルは1,500円を頂戴します", hit?.text)
    }

    @Test
    fun `collectVisibleBlocks deduplicates overlapping child text in reading order`() {
        val nodes = listOf(
            ScreenTextNode(ScreenRect(40, 800, 900, 920), "初診の方は保険証をご提示ください。", depth = 3),
            ScreenTextNode(ScreenRect(40, 220, 900, 340), "渋谷区役所窓口は大変混雑しております。", depth = 3),
            ScreenTextNode(ScreenRect(45, 225, 890, 335), "渋谷区役所窓口は大変混雑", depth = 4),
        )
        val picked = NodeHitResolver.collectVisibleBlocks(nodes, phoneScreen)
        assertEquals(2, picked.size)
        assertTrue(picked[0].text.startsWith("渋谷区役所"))
        assertTrue(picked[1].text.startsWith("初診の方"))
    }

    @Test
    fun `placeResultCard docks on opposite pane for expanded foldable`() {
        val leftTarget = ScreenRect(60, 700, 880, 1100)
        val placement = FloatingPositionCalculator.placeResultCard(
            targetRect = leftTarget,
            screenWidthPx = foldScreen.width,
            screenHeightPx = foldScreen.height,
            density = 3f,
            safeTopPx = 100,
            safeBottomPx = 100,
            avoidFoldHinge = true,
            hingeCenterXPx = 1020,
        )
        assertTrue(placement.placedOnOppositeFoldPane)
        assertTrue("Expected card on right pane, got x=${placement.x}", placement.x >= 1020)
    }

    @Test
    fun `placeResultCard places below top target and above bottom target on phone`() {
        val topTarget = ScreenRect(60, 240, 1000, 420)
        val topPlacement = FloatingPositionCalculator.placeResultCard(
            targetRect = topTarget,
            screenWidthPx = phoneScreen.width,
            screenHeightPx = phoneScreen.height,
            density = 3f,
            safeTopPx = 100,
            safeBottomPx = 100,
            avoidFoldHinge = true,
        )
        assertFalse(topPlacement.placedOnOppositeFoldPane)
        assertTrue(topPlacement.y >= topTarget.bottom)

        val bottomTarget = ScreenRect(60, 1850, 1000, 2100)
        val bottomPlacement = FloatingPositionCalculator.placeResultCard(
            targetRect = bottomTarget,
            screenWidthPx = phoneScreen.width,
            screenHeightPx = phoneScreen.height,
            density = 3f,
            safeTopPx = 100,
            safeBottomPx = 100,
            avoidFoldHinge = true,
        )
        assertTrue(bottomPlacement.y < bottomTarget.top)
    }

    @Test
    fun `lru cache evicts oldest entry when exceeding capacity`() {
        val cache = TranslationLruCache(maxEntries = 2)
        cache.put("おはよう", "zh-Hans", true, "早安")
        cache.put("ありがとう", "zh-Hans", true, "谢谢")
        assertEquals("早安", cache.get("おはよう", "zh-Hans", true))
        cache.put("さようなら", "zh-Hans", true, "再见")

        assertEquals(2, cache.size())
        assertEquals("早安", cache.get("おはよう", "zh-Hans", true))
        assertNull(cache.get("ありがとう", "zh-Hans", true))
    }

    @Test
    fun `frame diff detector detects subtle subtitle transitions`() {
        val a = IntArray(64) { if (it < 32) 20 else 220 }
        val b = IntArray(64) { if (it < 32) 22 else 218 }
        val c = IntArray(64) { if (it % 2 == 0) 20 else 220 }

        val hashA = FrameDiffDetector.computeAverageHash64(a)
        val hashB = FrameDiffDetector.computeAverageHash64(b)
        val hashC = FrameDiffDetector.computeAverageHash64(c)

        assertFalse(FrameDiffDetector.hasMeaningfulChange(hashA, hashB))
        assertTrue(FrameDiffDetector.hasMeaningfulChange(hashA, hashC))
        assertTrue(FrameDiffDetector.meanAbsDiff(a, c) > 50.0)
    }

    @Test
    fun `japanese token splitter breaks mixed sentence into selectable chips`() {
        val tokens = JapaneseTokenSplitter.tokenize("初診の方は保険証と紹介状（¥1,500）を提示してください")
        assertTrue(tokens.contains("保険証と"))
        assertTrue(tokens.contains("紹介状"))
        assertTrue(tokens.contains("¥1,500"))
    }

    @Test
    fun `sensitive package detector catches banking and password managers`() {
        assertTrue(ScreenLensPreferencesRepository.isSensitivePackage("jp.mufg.bk.applisp"))
        assertTrue(ScreenLensPreferencesRepository.isSensitivePackage("com.onepassword.android.1password"))
        assertFalse(ScreenLensPreferencesRepository.isSensitivePackage("jp.example.shimokitazawa.cafe"))
    }

    @Test
    fun `parseTranslationOutput splits furigana line cleanly`() {
        val raw = "12月28日起改为完全预约制。\n\n读音：完全予約制(かんぜんよやくせい) · 頂戴(ちょうだい)"
        val (main, furi) = ScreenTranslationEngine.parseTranslationOutput(raw)
        assertEquals("12月28日起改为完全预约制。", main)
        assertEquals("读音：完全予約制(かんぜんよやくせい) · 頂戴(ちょうだい)", furi)
    }

    @Test
    fun `resolveEffectiveTopInsetDp enforces minimum clearance in freeform multi-window when OEM omits captionBar`() {
        // 小米自由小窗下 statusBars 和 captionBar 均报 0dp 时，必须保底留出 >= 34dp 避开顶部 ••• 手柄
        assertEquals(
            34.dp,
            resolveEffectiveTopInsetDp(
                reportedSystemTopDp = 0.dp,
                reportedCaptionTopDp = 0.dp,
                reportedCutoutTopDp = 0.dp,
                isInMultiWindowMode = true,
            ),
        )
        // 若系统正确上报了更大的 captionBar（如 40dp），保留系统值不裁切
        assertEquals(
            40.dp,
            resolveEffectiveTopInsetDp(
                reportedSystemTopDp = 0.dp,
                reportedCaptionTopDp = 40.dp,
                reportedCutoutTopDp = 0.dp,
                isInMultiWindowMode = true,
            ),
        )
        // 全屏模式不强加额外兜底，保持原状态栏高度
        assertEquals(
            28.dp,
            resolveEffectiveTopInsetDp(
                reportedSystemTopDp = 28.dp,
                reportedCaptionTopDp = 0.dp,
                reportedCutoutTopDp = 24.dp,
                isInMultiWindowMode = false,
            ),
        )
    }

    @Test
    fun `local translate engine detects Japanese English Korean source languages and maps target`() {
        assertEquals(
            TranslateLanguage.JAPANESE,
            LocalTranslateEngine.resolveMlKitSourceLanguage("本日は17時で受付終了となります", "auto"),
        )
        assertEquals(
            TranslateLanguage.ENGLISH,
            LocalTranslateEngine.resolveMlKitSourceLanguage("Welcome to Shimokitazawa Coffee Roasters", "auto"),
        )
        assertEquals(
            TranslateLanguage.KOREAN,
            LocalTranslateEngine.resolveMlKitSourceLanguage("영업시간 안내입니다", "auto"),
        )
        assertEquals(
            TranslateLanguage.JAPANESE,
            LocalTranslateEngine.resolveMlKitSourceLanguage("完全予約制", "auto"),
        )
        assertEquals(
            TranslateLanguage.ENGLISH,
            LocalTranslateEngine.resolveMlKitSourceLanguage("任意文本", "en"),
        )
        assertEquals(TranslateLanguage.CHINESE, LocalTranslateEngine.mapTargetLanguage("zh-Hans"))
        assertEquals(TranslateLanguage.JAPANESE, LocalTranslateEngine.mapTargetLanguage("ja"))
        assertEquals(TranslateLanguage.ENGLISH, LocalTranslateEngine.mapTargetLanguage("en"))
    }

    @Test
    fun `offline pack status validates bidirectional pair readiness`() {
        val status = OfflinePackStatus(
            downloadedLanguages = setOf(TranslateLanguage.JAPANESE, TranslateLanguage.CHINESE),
        )
        assertTrue(status.isPairReady(TranslateLanguage.JAPANESE, TranslateLanguage.CHINESE))
        assertFalse(status.isPairReady(TranslateLanguage.ENGLISH, TranslateLanguage.CHINESE))
    }

    @Test
    fun `ocr paragraph clusterer merges same bubble lines while separating distinct chat bubbles`() {
        val blocks = listOf(
            // Bubble 1 (two tight lines)
            OcrBlockResult("ご在宅の確認が取れず配達が完了できませんでした。", ScreenRect(420, 700, 1280, 760)),
            OcrBlockResult("置き配不可の場合は再配達をご依頼ください。", ScreenRect(420, 776, 1260, 836)),
            // Bubble 2 (clear vertical gap > 120px)
            OcrBlockResult("オートロック解除で玄関前配達可能ですか？", ScreenRect(420, 990, 1240, 1050)),
            // Bubble 3 (short pill)
            OcrBlockResult("未配達", ScreenRect(420, 1180, 620, 1240)),
        )
        val clusters = OcrParagraphClusterer.cluster(blocks, foldScreen, density = 3f)
        assertEquals(3, clusters.size)
        assertTrue(clusters[0].text.contains("ご在宅") && clusters[0].text.contains("再配達"))
        assertEquals("オートロック解除で玄関前配達可能ですか？", clusters[1].text)
        assertEquals("未配達", clusters[2].text)
        assertEquals(OcrParagraphClusterer.SOURCE_PACKAGE_OCR, clusters[0].packageName)
    }

    @Test
    fun `resolveAdaptiveHit falls back to ocr clusters and snaps magnetically near bubble edge`() {
        val ocrClusters = listOf(
            ScreenTextNode(
                rect = ScreenRect(420, 1180, 620, 1240),
                text = "未配達",
                packageName = OcrParagraphClusterer.SOURCE_PACKAGE_OCR,
            ),
        )
        // 手指落在气泡右侧 30px（10dp < 28dp 磁吸半径）处，依然自动磁吸命中
        val hit = NodeHitResolver.resolveAdaptiveHit(
            accessibilityNodes = emptyList(),
            ocrNodes = ocrClusters,
            x = 650,
            y = 1210,
            screenBounds = foldScreen,
            density = 3f,
            selfPackageName = "dev.yorozuya.app",
        )
        assertNotNull(hit)
        assertEquals("未配達", hit?.text)
    }

    @Test
    fun `placeResultCard never overlaps hinge-crossing centered bubble on expanded foldable`() {
        // 模拟折叠屏居中看竖屏短信截图：气泡横跨中线（left=420, right=1320, centerX=870 < 1020）
        val centeredBubble = ScreenRect(420, 700, 1320, 1060)
        val placement = FloatingPositionCalculator.placeResultCard(
            targetRect = centeredBubble,
            screenWidthPx = foldScreen.width,
            screenHeightPx = foldScreen.height,
            density = 3f,
            safeTopPx = 120,
            safeBottomPx = 120,
            avoidFoldHinge = true,
            hingeCenterXPx = 1020,
        )
        val cardRect = ScreenRect(
            left = placement.x,
            top = placement.y,
            right = placement.x + placement.width,
            bottom = placement.y + 400,
        )
        assertNull("Card must not overlap centered bubble: $cardRect vs $centeredBubble", cardRect.intersectWith(centeredBubble))
    }

    @Test
    fun `placeInPlaceCard aligns card snugly over snapped bubble inside safe bounds`() {
        val bubble = ScreenRect(420, 760, 1280, 1040)
        val placement = FloatingPositionCalculator.placeInPlaceCard(
            targetRect = bubble,
            screenWidthPx = foldScreen.width,
            screenHeightPx = foldScreen.height,
            density = 3f,
            safeTopPx = 120,
            safeBottomPx = 120,
        )
        assertTrue(placement.x in 380..440)
        assertTrue(placement.y in 720..780)
        assertTrue(placement.width >= bubble.width)
    }

    @Test
    fun `bilingual sentence aligner pairs sentences 1 to 1 and degrades gracefully when counts differ`() {
        val src = "在宅確認が取れず配達ができませんでした。置き配不可の場合は再配達をご依頼ください。"
        val dst = "因无法确认是否在家，未能完成配送。若不可放门口，请申请再配送。"
        val pairs = BilingualSentenceAligner.align(src, dst)
        assertEquals(2, pairs.size)
        assertTrue(pairs[0].source.startsWith("在宅確認"))
        assertTrue(pairs[0].translation.startsWith("因无法确认"))
        assertTrue(pairs[1].source.startsWith("置き配不可"))
        assertTrue(pairs[1].translation.startsWith("若不可放门口"))

        val mergedPairs = BilingualSentenceAligner.align(src, "未能完成配送且需重新预约。")
        assertEquals(1, mergedPairs.size)
        assertEquals(src, mergedPairs[0].source)
    }

    @Test
    fun `furigana chip parser extracts interactive surface and reading entries`() {
        val entries = FuriganaChipParser.parse("读音：置き配(おきばい) · 在宅（ざいたく） · 未配達(みはいたつ)")
        assertEquals(3, entries.size)
        assertEquals(FuriganaEntry("置き配", "おきばい"), entries[0])
        assertEquals(FuriganaEntry("在宅", "ざいたく"), entries[1])
        assertEquals(FuriganaEntry("未配達", "みはいたつ"), entries[2])
    }

    @Test
    fun `normalizeOcrLine collapses bogus CJK spaces while keeping English spaces`() {
        assertEquals(
            "ご在宅の確認が取れず配達完了",
            LocalOcrEngine.normalizeOcrLine("ご 在宅 の 確認 が 取れず 配達 完了"),
        )
        assertEquals(
            "Text Message SMS 14:07",
            LocalOcrEngine.normalizeOcrLine("Text   Message  SMS 14:07"),
        )
    }

    @Test
    fun `full screen block selector prefers rich ocr clusters on image screens and drops status noise`() {
        val a11yNoise = listOf(
            ScreenTextNode(ScreenRect(40, 10, 180, 50), "14:09"),
            ScreenTextNode(ScreenRect(40, 150, 220, 200), "100%"),
        )
        val ocrClusters = listOf(
            ScreenTextNode(ScreenRect(400, 500, 1260, 700), "配達スタッフよりお届けに関するご連絡です。", packageName = OcrParagraphClusterer.SOURCE_PACKAGE_OCR),
            ScreenTextNode(ScreenRect(400, 760, 1260, 960), "ご在宅の確認が取れず配達ができませんでした。", packageName = OcrParagraphClusterer.SOURCE_PACKAGE_OCR),
        )
        val selected = FullScreenBlockSelector.selectTranslatableBlocks(
            accessibilityBlocks = a11yNoise,
            ocrBlocks = ocrClusters,
            screenBounds = foldScreen,
            safeTopPx = 100,
            safeBottomPx = 120,
            targetLanguage = "zh-Hans",
        )
        assertEquals(2, selected.size)
        assertTrue(selected[0].text.contains("配達スタッフ"))
        assertTrue(selected[1].text.contains("ご在宅"))
    }

    @Test
    fun `parseBatchNumberedOutput parses numbered streaming translation items cleanly`() {
        val raw = "[1] 配送员发来的通知。\n[2] 因未能确认在家，无法完成配送。\n[3] 未送达"
        val parsed = ScreenTranslationEngine.parseBatchNumberedOutput(raw, expectedCount = 3)
        assertEquals(3, parsed.size)
        assertEquals("配送员发来的通知。", parsed[0])
        assertEquals("因未能确认在家，无法完成配送。", parsed[1])
        assertEquals("未送达", parsed[2])
    }

    @Test
    fun `strict language gate skips Chinese UI and tech identifiers while keeping foreign sentences`() {
        assertFalse(FullScreenBlockSelector.isLikelyTranslatable("今天想做点什么？", "zh-Hans"))
        assertFalse(FullScreenBlockSelector.isLikelyTranslatable("dev-host-64g.local", "zh-Hans"))
        assertFalse(FullScreenBlockSelector.isLikelyTranslatable("yorozuya", "zh-Hans"))
        assertFalse(FullScreenBlockSelector.isLikelyTranslatable("设计 anjian 待办 #48", "zh-Hans"))
        assertFalse(FullScreenBlockSelector.isLikelyTranslatable("148,798行", "zh-Hans"))
        assertFalse(FullScreenBlockSelector.isLikelyTranslatable("已使用 5%", "zh-Hans"))

        assertTrue(FullScreenBlockSelector.isLikelyTranslatable("当日は完全予約制のため、10分前までにお越しください。", "zh-Hans"))
        assertTrue(FullScreenBlockSelector.isLikelyTranslatable("完全予約制", "zh-Hans"))
        assertTrue(FullScreenBlockSelector.isLikelyTranslatable("Tickets purchased online will be refunded automatically.", "zh-Hans"))
    }

    @Test
    fun `full screen mainPaneOnly skips left sidebar on expanded foldable screen`() {
        val blocks = listOf(
            ScreenTextNode(ScreenRect(40, 320, 560, 420), "Sidebar English notification item here"),
            ScreenTextNode(ScreenRect(820, 320, 1900, 460), "当日は完全予約制のため、10分前までにお越しください。"),
        )
        val filtered = FullScreenBlockSelector.selectTranslatableBlocks(
            accessibilityBlocks = blocks,
            ocrBlocks = emptyList(),
            screenBounds = foldScreen,
            safeTopPx = 100,
            safeBottomPx = 120,
            targetLanguage = "zh-Hans",
            mainPaneOnly = true,
        )
        assertEquals(1, filtered.size)
        assertTrue(filtered[0].text.contains("完全予約制"))
    }

    @Test
    fun `screen language detector resolves collision guard automatically`() {
        assertEquals("ja", ScreenLanguageDetector.detectCode("予約を変更できますか"))
        assertEquals("zh-Hans", ScreenLanguageDetector.detectCode("我对虾和螃蟹过敏"))
        assertEquals("en", ScreenLanguageDetector.detectCode("Please reschedule redelivery"))

        val res = ScreenLanguageDetector.resolveTargetWithCollisionGuard(
            text = "我对虾和螃蟹过敏",
            currentTargetCode = "zh-Hans",
            favoriteTargetCodes = listOf("zh-Hans", "ja", "en"),
        )
        assertEquals("zh-Hans", res.detectedSourceCode)
        assertEquals("ja", res.resolvedTargetCode)
        assertTrue(res.autoSwitched)
    }

    @Test
    fun `screen entity extractor parses jpy amount and date hints cleanly`() {
        val entities = ScreenEntityExtractor.extract("季節の和菓子コース 合計 ¥7,600（税込） · 12月10日(木) 19:00〜")
        assertNotNull(entities.primaryAmount)
        assertEquals("JPY", entities.primaryAmount?.currencyCode)
        assertEquals(7600.0, entities.primaryAmount?.amount ?: 0.0, 0.01)
        assertNotNull(entities.dateOrTimeHint)
    }

    @Test
    fun `parseComposerOutput splits translation furigana and back translation lines`() {
        val raw = """
            明日の予約を19時に変更可能でしょうか。

            读音：予約(よやく) · 変更(へんこう)
            回译：请问可以把明天的预约改到 19 点吗？
        """.trimIndent()
        val parsed = ScreenTranslationEngine.parseComposerOutput(raw)
        assertEquals("明日の予約を19時に変更可能でしょうか。", parsed.translation)
        assertEquals("读音：予約(よやく) · 変更(へんこう)", parsed.furiganaLine)
        assertEquals("请问可以把明天的预约改到 19 点吗？", parsed.backTranslation)
    }
}
