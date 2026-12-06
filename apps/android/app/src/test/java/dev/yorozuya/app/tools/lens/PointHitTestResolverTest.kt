package dev.yorozuya.app.tools.lens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PointHitTestResolverTest {

    private val phoneScreen = ScreenRect(0, 0, 1080, 2400)

    @Test
    fun `pickBestPointHit selects deepest tight chat bubble over outer row and ignores giant root`() {
        val candidates = listOf(
            ScreenTextNode(
                rect = ScreenRect(0, 0, 1080, 2340),
                text = "整页列表容器",
                depth = 2,
                packageName = "jp.example.chat",
            ),
            ScreenTextNode(
                rect = ScreenRect(40, 820, 1040, 1180),
                text = "木戸さん 18:02 今日は渋谷駅で待ち合わせしましょうか？",
                depth = 16,
                packageName = "jp.example.chat",
            ),
            ScreenTextNode(
                rect = ScreenRect(180, 880, 860, 1040),
                text = "今日は渋谷駅で待ち合わせしましょうか？",
                depth = 28,
                packageName = "jp.example.chat",
            ),
        )

        val hit = NodeHitResolver.pickBestPointHit(
            candidates = candidates,
            x = 420,
            y = 950,
            screenBounds = phoneScreen,
            selfPackageName = "dev.yorozuya.app",
            tolerancePx = 18,
        )
        assertNotNull(hit)
        assertEquals("今日は渋谷駅で待ち合わせしましょうか？", hit?.text)
        assertEquals(28, hit?.depth)
    }

    @Test
    fun `pickBestPointHit keeps topmost reverse-traversal sibling when area and depth tie`() {
        val candidates = listOf(
            // 逆序遍历下先进入候选列表的是更上层绘制的弹窗文字
            ScreenTextNode(
                rect = ScreenRect(200, 900, 820, 1060),
                text = "最上层浮层提示文本",
                depth = 14,
                packageName = "jp.example.chat",
            ),
            ScreenTextNode(
                rect = ScreenRect(200, 900, 820, 1060),
                text = "底层被遮挡的气泡文本",
                depth = 14,
                packageName = "jp.example.chat",
            ),
        )

        val hit = NodeHitResolver.pickBestPointHit(
            candidates = candidates,
            x = 500,
            y = 980,
            screenBounds = phoneScreen,
            selfPackageName = "dev.yorozuya.app",
        )
        assertEquals("最上层浮层提示文本", hit?.text)
    }

    @Test
    fun `pickBestPointHit promotes ultra short punctuation node to reasonable enclosing text`() {
        val candidates = listOf(
            ScreenTextNode(
                rect = ScreenRect(120, 620, 880, 780),
                text = "営業時間は11:00〜21:00です。",
                depth = 20,
                packageName = "jp.example.chat",
            ),
            ScreenTextNode(
                rect = ScreenRect(820, 660, 870, 720),
                text = "。",
                depth = 24,
                packageName = "jp.example.chat",
            ),
        )

        val hit = NodeHitResolver.pickBestPointHit(
            candidates = candidates,
            x = 845,
            y = 690,
            screenBounds = phoneScreen,
        )
        assertEquals("営業時間は11:00〜21:00です。", hit?.text)
    }

    @Test
    fun `pickBestPointHit uses tolerance fallback when finger lands just beside bubble edge`() {
        val candidates = listOf(
            ScreenTextNode(
                rect = ScreenRect(160, 1200, 820, 1340),
                text = "改札を出て右側の階段をご利用ください。",
                depth = 26,
                packageName = "jp.example.chat",
            ),
        )

        val withoutTolerance = NodeHitResolver.pickBestPointHit(
            candidates = candidates,
            x = 148,
            y = 1260,
            screenBounds = phoneScreen,
            tolerancePx = 0,
        )
        assertNull(withoutTolerance)

        val withTolerance = NodeHitResolver.pickBestPointHit(
            candidates = candidates,
            x = 148,
            y = 1260,
            screenBounds = phoneScreen,
            tolerancePx = 18,
        )
        assertEquals("改札を出て右側の階段をご利用ください。", withTolerance?.text)
    }

    @Test
    fun `pickBestPointHit excludes password and self package nodes`() {
        val candidates = listOf(
            ScreenTextNode(
                rect = ScreenRect(200, 500, 800, 620),
                text = "123456",
                isPassword = true,
                depth = 30,
                packageName = "jp.example.chat",
            ),
            ScreenTextNode(
                rect = ScreenRect(200, 500, 800, 620),
                text = "万事屋悬浮球自身文案",
                depth = 30,
                packageName = "dev.yorozuya.app",
            ),
        )

        val hit = NodeHitResolver.pickBestPointHit(
            candidates = candidates,
            x = 400,
            y = 560,
            screenBounds = phoneScreen,
            selfPackageName = "dev.yorozuya.app",
            tolerancePx = 18,
        )
        assertNull(hit)
    }

    @Test
    fun `resolveDragEdgeDockTarget snaps left and right bezels while yielding to bottom stash zone`() {
        val leftHit = FloatingPositionCalculator.resolveDragEdgeDockTarget(
            pointerX = 48f,
            pointerY = 900f,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            edgeThresholdPx = 84,
            stashZoneHeightPx = 354,
        )
        assertEquals(DragDockTarget.LEFT, leftHit)

        val rightHit = FloatingPositionCalculator.resolveDragEdgeDockTarget(
            pointerX = 1020f,
            pointerY = 900f,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            edgeThresholdPx = 84,
            stashZoneHeightPx = 354,
        )
        assertEquals(DragDockTarget.RIGHT, rightHit)

        val middleHit = FloatingPositionCalculator.resolveDragEdgeDockTarget(
            pointerX = 540f,
            pointerY = 900f,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            edgeThresholdPx = 84,
            stashZoneHeightPx = 354,
        )
        assertEquals(DragDockTarget.NONE, middleHit)

        val stashOverlap = FloatingPositionCalculator.resolveDragEdgeDockTarget(
            pointerX = 30f,
            pointerY = 2200f,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            edgeThresholdPx = 84,
            stashZoneHeightPx = 354,
        )
        assertEquals(DragDockTarget.NONE, stashOverlap)
    }
}
