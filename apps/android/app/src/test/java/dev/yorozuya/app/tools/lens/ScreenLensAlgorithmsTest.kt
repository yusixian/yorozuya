package dev.yorozuya.app.tools.lens

import androidx.compose.ui.unit.dp
import com.google.mlkit.nl.translate.TranslateLanguage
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
}
