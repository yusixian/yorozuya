package dev.yorozuya.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownRendererTest {

    @Test
    fun computeListIndentLevel_handlesNestedSpacesAndTabs() {
        assertEquals(0, computeListIndentLevel("- 顶级条目"))
        assertEquals(1, computeListIndentLevel("  - 二级条目"))
        assertEquals(2, computeListIndentLevel("    - 三级条目"))
        assertEquals(3, computeListIndentLevel("        - 超深缩进封顶"))
        assertEquals(1, computeListIndentLevel("\t- Tab 缩进"))
    }

    @Test
    fun parseInlineMarkdown_stripsBackticksInsideBold() {
        val parsed = parseInlineMarkdown(
            text = "**零权限快捷入口 `ACTION_PROCESS_TEXT`**：任意应用长按选中日文。",
            boldColor = Color.White,
            codeColor = Color.Yellow,
            codeBackground = Color.DarkGray,
        )

        assertFalse("不应残留星号标记", parsed.text.contains("**"))
        assertFalse("不应残留反引号标记", parsed.text.contains("`"))
        assertTrue(parsed.text.contains("ACTION_PROCESS_TEXT"))

        val hasMonospace = parsed.spanStyles.any { it.item.fontFamily == FontFamily.Monospace }
        val hasBold = parsed.spanStyles.any { it.item.fontWeight == FontWeight.SemiBold }
        assertTrue("行内代码应使用等宽字体", hasMonospace)
        assertTrue("粗体区段应使用 SemiBold", hasBold)
    }

    @Test
    fun splitMarkdownSections_splitsByH2Headings() {
        val md = """
            ## 更新内容
            - **亮点 A**：详情 `demo()`
              - 子项 1
            ## 验证记录
            - 单测通过
        """.trimIndent()

        val sections = splitMarkdownSections(md)
        assertEquals(2, sections.size)
        assertEquals("更新内容", sections[0].heading)
        assertEquals(2, sections[0].lines.size)
        assertEquals("验证记录", sections[1].heading)
    }
}
