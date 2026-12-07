package dev.yorozuya.app.tools.pocket

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.yorozuya.app.core.theme.YorozuyaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FullScreenShowCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `purpose catalog resolves zh description for preset`() {
        assertEquals("打车：请送我到这个地址", ShowCardPurposeCatalog.zhForJa("この住所までお願いします。"))
        assertEquals("", ShowCardPurposeCatalog.zhForJa("カスタム用途"))
    }

    @Test
    fun `fullscreen card toggles field labels, bilingual mode, and purpose preset`() {
        var latestShowLabels: Boolean? = null
        var latestPurposeJa: String? = null

        val payload = FullScreenCardPayload(
            eyebrow = "林 悠真 · ADDRESS & CONTACT",
            badge = "仅展示本次勾选的 2 项",
            primaryJa = "林 悠真\n〒155-0031",
            items = listOf(
                FullScreenCardItem(labelJa = "お名前", labelZh = "姓名", value = "林 悠真"),
                FullScreenCardItem(labelJa = "郵便番号", labelZh = "邮编", value = "〒155-0031"),
            ),
            purposeJa = "配送・受取人情報です。",
            purposeZh = "寄件 / 快递：这是收件人信息",
            showFieldLabels = true,
            allowToggleFieldLabels = true,
            allowEditPurpose = true,
        )

        composeRule.setContent {
            YorozuyaTheme(darkTheme = true) {
                FullScreenShowCardOverlay(
                    payload = payload,
                    onSpeak = { _, _ -> },
                    onDismiss = {},
                    onShowFieldLabelsChange = { latestShowLabels = it },
                    onPurposeChange = { ja, _ -> latestPurposeJa = ja },
                )
            }
        }

        // 初始：显示用途说明 + 日文标签
        composeRule.onNodeWithText("配送・受取人情報です。").assertIsDisplayed()
        composeRule.onNodeWithText("お名前").assertIsDisplayed()
        composeRule.onNodeWithText("林 悠真").assertIsDisplayed()
        composeRule.onNodeWithText("郵便番号").assertIsDisplayed()

        // 切换为日中双语标签
        composeRule.onNodeWithText("日文").performClick()
        composeRule.onNodeWithText("日中").assertIsDisplayed()
        composeRule.onNodeWithText("お名前 · 姓名").assertIsDisplayed()

        // 关闭字段名
        composeRule.onNodeWithText("項目名 ON").performClick()
        composeRule.onNodeWithText("項目名 OFF").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("お名前 · 姓名").fetchSemanticsNodes().isEmpty())
        assertEquals(false, latestShowLabels)

        // 点用途说明切换为打车预设
        composeRule.onNodeWithText("配送・受取人情報です。").performClick()
        composeRule.onNodeWithText("设置卡片用途说明").assertIsDisplayed()
        composeRule.onNodeWithText("この住所までお願いします。").performClick()
        composeRule.onNodeWithText("应用").performClick()
        composeRule.onNodeWithText("この住所までお願いします。").assertIsDisplayed()
        assertEquals("この住所までお願いします。", latestPurposeJa)
    }
}
