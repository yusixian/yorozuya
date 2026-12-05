package dev.yorozuya.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordSummaryExtractorTest {
    @Test
    fun splitCoreSummaryExtractsStickyNoteAndRest() {
        val md = """
            ## 核心结论与行动项
            - **抗生素**：早晚饭后各 1 粒，需吃满 5 天。
            - **复诊**：3 天后若仍高烧需复诊。

            ## 中文翻译
            医生表示目前判断为急性咽喉炎。
        """.trimIndent()

        val split = RecordSummaryExtractor.splitCoreSummary(md)
        assertEquals("核心结论与行动项", split.coreTitle)
        assertTrue(split.coreBody!!.contains("抗生素"))
        assertTrue(split.restMarkdown.contains("中文翻译"))
    }
}
