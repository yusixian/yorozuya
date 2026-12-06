package dev.yorozuya.app.tools.pocket

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PocketToolAiAssistEngineTest {

    private val sampleFields = listOf(
        AssistFieldSchema("nameKanji", "姓名", currentValue = "林 悠真"),
        AssistFieldSchema("nameKatakana", "片假名", currentValue = ""),
        AssistFieldSchema("postalCode", "邮编", currentValue = "155-0031"),
        AssistFieldSchema("material", "材质", currentValue = "塑料", options = listOf("塑料", "陶瓷/玻璃", "金属/喷雾罐")),
    )

    @Test
    fun isLocalEndpoint_detectsLoopbackAndLan() {
        assertTrue(PocketToolAiAssistEngine.isLocalEndpoint("http://127.0.0.1:11434/v1"))
        assertTrue(PocketToolAiAssistEngine.isLocalEndpoint("http://localhost:8080/v1"))
        assertTrue(PocketToolAiAssistEngine.isLocalEndpoint("http://192.168.1.24:1234/v1"))
        assertTrue(PocketToolAiAssistEngine.isLocalEndpoint("http://10.0.0.8:11434/v1"))
        assertTrue(PocketToolAiAssistEngine.isLocalEndpoint("http://172.16.2.5:11434/v1"))
        assertTrue(PocketToolAiAssistEngine.isLocalEndpoint("http://macbook.local:11434/v1"))

        assertFalse(PocketToolAiAssistEngine.isLocalEndpoint("https://api.openai.com/v1"))
        assertFalse(PocketToolAiAssistEngine.isLocalEndpoint("https://generativelanguage.googleapis.com"))
        assertFalse(PocketToolAiAssistEngine.isLocalEndpoint(""))
    }

    @Test
    fun parseFillResponse_parsesPatchesFiltersUnchangedAndNormalizesOptions() {
        val raw = """
            ```json
            {
              "patches": [
                {"key": "nameKatakana", "value": "リン ユウマ", "tag": "自动注音", "reason": "补全全角片假名"},
                {"key": "postalCode", "value": "155-0031", "tag": "不变"},
                {"key": "material", "value": "陶瓷", "tag": "选胶囊"},
                {"key": "unknownKey", "value": "ignored"}
              ]
            }
            ```
        """.trimIndent()

        val result = PocketToolAiAssistEngine.parseFillResponse(raw, sampleFields).getOrThrow()
        assertEquals(2, result.size)
        assertEquals("nameKatakana", result[0].key)
        assertEquals("リン ユウマ", result[0].newValue)
        assertEquals("自动注音", result[0].tag)
        assertEquals("material", result[1].key)
        assertEquals("陶瓷/玻璃", result[1].newValue)
    }

    @Test
    fun parseFillResponse_supportsFlatJsonFromSmallLocalModels() {
        val raw = """{"nameKatakana": "リン ユウマ", "postalCode": "163-1001"}"""
        val result = PocketToolAiAssistEngine.parseFillResponse(raw, sampleFields).getOrThrow()
        assertEquals(2, result.size)
        assertEquals("163-1001", result.first { it.key == "postalCode" }.newValue)
    }

    @Test
    fun parseReviewResponse_extractsSeverityAndSuggestedFix() {
        val raw = """
            {
              "score": "建议修正",
              "summary": "发现 1 项片假名缺失与 1 项格式提示。",
              "findings": [
                {
                  "key": "nameKatakana",
                  "severity": "error",
                  "message": "尚未填写全角片假名姓名",
                  "suggestedValue": "リン ユウマ"
                },
                {
                  "key": "postalCode",
                  "severity": "ok",
                  "message": "邮编格式正确",
                  "suggestedValue": "155-0031"
                }
              ]
            }
        """.trimIndent()

        val report = PocketToolAiAssistEngine.parseReviewResponse(raw, sampleFields).getOrThrow()
        assertEquals("建议修正", report.scoreLabel)
        assertEquals(2, report.findings.size)
        assertEquals(ReviewSeverity.ERROR, report.findings[0].severity)
        assertEquals("リン ユウマ", report.findings[0].suggestedValue)
        // 与当前值相同时不返回多余的一键修正建议
        assertEquals(ReviewSeverity.OK, report.findings[1].severity)
        assertNull(report.findings[1].suggestedValue)
    }
}
