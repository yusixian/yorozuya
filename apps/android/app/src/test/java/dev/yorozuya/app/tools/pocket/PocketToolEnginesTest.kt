package dev.yorozuya.app.tools.pocket

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PocketToolEnginesTest {

    @Test
    fun `japanese era engine handles boundary years and age accurately`() {
        assertEquals(2026, JapaneseEraEngine.toGregorian(JapaneseEra.REIWA, 8))
        assertEquals(1998, JapaneseEraEngine.toGregorian(JapaneseEra.HEISEI, 10))
        assertEquals(1989, JapaneseEraEngine.toGregorian(JapaneseEra.SHOWA, 64))
        assertNull(JapaneseEraEngine.toGregorian(JapaneseEra.SHOWA, 65))

        val r1 = JapaneseEraEngine.fromGregorian(2019, currentYear = 2026)
        assertEquals("令和元年 / 平成31年", r1.displayLabel)
        assertEquals(7, r1.age)

        val h10 = JapaneseEraEngine.fromGregorian(1998, currentYear = 2026)
        assertEquals("平成10年", h10.displayLabel)
        assertEquals(28, h10.age)
    }

    @Test
    fun `tax and fx calculator computes 8 percent 10 percent and tax free cleanly`() {
        val dineIn = TaxFxEngine.calculate(5800.0, TaxCalcMode.DINE_IN_10, 0.047)
        assertEquals(6380.0, dineIn.finalJpy, 0.01)
        assertEquals(580.0, dineIn.taxDeltaJpy, 0.01)
        assertEquals(6380.0 * 0.047, dineIn.finalCny, 0.01)

        val takeout = TaxFxEngine.calculate(1000.0, TaxCalcMode.TAKEOUT_8, 0.05)
        assertEquals(1080.0, takeout.finalJpy, 0.01)

        val taxFree = TaxFxEngine.calculate(11000.0, TaxCalcMode.TAX_FREE_FROM_10, 0.047)
        assertEquals(10000.0, taxFree.finalJpy, 0.01)
        assertEquals(1000.0, taxFree.taxDeltaJpy, 0.01)
    }

    @Test
    fun `unit size engine converts tsubo tatami and sqm consistently`() {
        val sqm = UnitSizeEngine.sqmFromTatami(10.0)
        assertEquals(16.2, sqm, 0.01)
        assertEquals(10.0, UnitSizeEngine.tatamiFromSqm(sqm), 0.01)
        assertEquals(33.06, UnitSizeEngine.sqmFromTsubo(10.0), 0.02)
        assertTrue(UnitSizeEngine.shoeSizes.isNotEmpty())
        assertTrue(UnitSizeEngine.clothingSizes.isNotEmpty())
    }

    @Test
    fun `gojuon catalog includes confusable kana tips`() {
        val tsu = GojuonCatalog.seion.filterNotNull().firstOrNull { it.hira == "つ" }
        assertNotNull(tsu)
        assertEquals("ツ", tsu?.kata)
        assertEquals("tsu", tsu?.roma)
        assertTrue(tsu?.tip?.contains("シ") == true)
    }

    @Test
    fun `home shelf enforces max 2x2 discipline with fourth slot overflow`() {
        val defaultCfg = PocketToolsConfig(
            customTools = BuiltinCustomToolTemplates.defaults(),
        )
        val (itemsMany, showMoreMany) = PocketToolRegistry.homeShelfItems(defaultCfg)
        assertEquals(3, itemsMany.size)
        assertTrue(showMoreMany)
        assertEquals(PocketToolIds.PHRASE_CARD, itemsMany[0].id)
        assertEquals(PocketToolIds.TAX_FX, itemsMany[1].id)
        assertEquals(PocketToolIds.QUICK_AUDIO, itemsMany[2].id)

        val smallCfg = defaultCfg.copy(
            enabledToolIds = listOf(PocketToolIds.PHRASE_CARD, PocketToolIds.GOJUON, PocketToolIds.TAX_FX, PocketToolIds.ERA_CONVERTER),
        )
        val (itemsFour, showMoreFour) = PocketToolRegistry.homeShelfItems(smallCfg)
        assertEquals(4, itemsFour.size)
        assertFalse(showMoreFour)
    }

    @Test
    fun `ai generator parses declarative form json and html micro app cleanly`() {
        val formRaw = """
            ```json
            {
              "title": "敬语邮件润色",
              "subtitle": "输入大白话生成礼貌日文邮件",
              "kind": "DECLARATIVE_FORM",
              "iconKey": "chat",
              "formSpec": {
                "systemPrompt": "润色日文商务敬语",
                "outputMode": "MARKDOWN",
                "allowImage": false,
                "submitLabel": "生成邮件",
                "fields": [
                  { "key": "target", "label": "对象", "type": "CHOICE", "defaultValue": "房东", "options": ["房东", "教授"] },
                  { "key": "body", "label": "想表达的内容", "type": "MULTILINE", "placeholder": "输入中文" }
                ]
              }
            }
            ```
        """.trimIndent()
        val formRes = PocketToolAiGenerator.parseGeneratedTool(formRaw, "t1", 100L)
        assertTrue(formRes.isSuccess)
        val formTool = formRes.getOrThrow()
        assertEquals(CustomToolKind.DECLARATIVE_FORM, formTool.kind)
        assertEquals("敬语邮件润色", formTool.title)
        assertEquals(2, formTool.formSpec?.fields?.size)

        val htmlRaw = """
            ```html
            <!doctype html><html><head></head><body><h1>Test Calc</h1></body></html>
            ```
        """.trimIndent()
        val htmlRes = PocketToolAiGenerator.parseGeneratedTool(htmlRaw, "t2", 200L)
        assertTrue(htmlRes.isSuccess)
        val htmlTool = htmlRes.getOrThrow()
        assertEquals(CustomToolKind.HTML_MICRO_APP, htmlTool.kind)
        assertTrue(htmlTool.htmlContent?.contains("<h1>Test Calc</h1>") == true)
        assertFalse(htmlTool.allowNetwork)
    }

    @Test
    fun `gojuon transliterator splits katakana loanwords and gemination accurately`() {
        val cafe = GojuonCatalog.transliterateKana("カフェラテ")
        assertEquals(listOf("カ" to "ka", "フェ" to "fe", "ラ" to "ra", "テ" to "te"), cafe)

        val med = GojuonCatalog.transliterateKana("コーヒー")
        assertEquals(listOf("コ" to "ko", "ー" to "o", "ヒ" to "hi", "ー" to "i"), med)

        val smallTsu = GojuonCatalog.transliterateKana("カップ")
        assertEquals(listOf("カ" to "ka", "ッ" to "p", "プ" to "pu"), smallTsu)
    }

    @Test
    fun `reverse cny to jpy and era max years behave consistently`() {
        assertEquals(4255.0, TaxFxEngine.cnyToJpy(200.0, 0.047), 1.0)
        assertEquals(64, JapaneseEraEngine.maxEraYear(JapaneseEra.SHOWA, 2026))
        assertEquals(31, JapaneseEraEngine.maxEraYear(JapaneseEra.HEISEI, 2026))
    }

    @Test
    fun `gojuon search finds kana across all groups including romaji aliases`() {
        val tsu = GojuonCatalog.search("tsu")
        assertTrue(tsu.isNotEmpty())
        assertEquals(KanaGroup.SEION, tsu.first().first)
        assertEquals("つ", tsu.first().second.hira)

        val aliasTu = GojuonCatalog.search("tu")
        assertEquals("つ", aliasTu.first().second.hira)

        val sho = GojuonCatalog.search("sho")
        assertEquals(KanaGroup.YOON, sho.first().first)
        assertEquals("しょ", sho.first().second.hira)

        val kata = GojuonCatalog.search("ツ")
        assertEquals("つ", kata.first().second.hira)
    }
}
