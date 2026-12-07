package dev.yorozuya.app.tools.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DocumentVaultEngineTest {

    @Test
    fun computeExpiryInfo_calculatesRemainingAndUrgency() {
        val today = LocalDate.of(2026, 12, 6)

        val urgent = DocumentVaultEngine.computeExpiryInfo("2027-02-01", today)
        assertNotNull(urgent)
        assertEquals(57L, urgent!!.daysRemaining)
        assertEquals("剩 57 天", urgent.badgeText)
        assertTrue(urgent.isUrgent)

        val safe = DocumentVaultEngine.computeExpiryInfo("2027-07-12", today)
        assertNotNull(safe)
        assertEquals(218L, safe!!.daysRemaining)
        assertFalse(safe.isUrgent)

        val expired = DocumentVaultEngine.computeExpiryInfo("2026-12-01", today)
        assertNotNull(expired)
        assertEquals("已过期 5 天", expired!!.badgeText)
        assertTrue(expired.isUrgent)

        assertNull(DocumentVaultEngine.computeExpiryInfo("invalid-date", today))
        assertNull(DocumentVaultEngine.computeExpiryInfo("", today))
    }

    @Test
    fun defaultSampleItems_providesSanitizedCardsAndFiles() {
        val samples = DocumentVaultEngine.defaultSampleItems("2026-12-06T00:00:00Z")
        assertTrue(samples.isNotEmpty())
        assertTrue(samples.all { it.isSample })
        assertTrue(samples.any { it.kind == VaultItemKind.CARD })
        assertTrue(samples.any { it.kind == VaultItemKind.FILE })
    }

    @Test
    fun parseExtractResponse_parsesFieldsExpiryAndAddressPatches() {
        val raw = """
            ```json
            {
              "expiryDate": "2027-07-12",
              "codeNumber": "AB00000000CD",
              "summary": "在留卡（技术·人文知识）",
              "fields": [
                {"key": "nameKanji", "label": "姓名", "value": "LIN YUMA"},
                {"key": "postalCode", "label": "邮编", "value": "〒155-0031"},
                {"key": "addressJa", "label": "日文住址", "value": "東京都世田谷区北沢2-14-8"},
                {"key": "status", "label": "在留资格", "value": "技術・人文知識・国際業務"}
              ]
            }
            ```
        """.trimIndent()

        val result = DocumentVaultEngine.parseExtractResponse(raw).getOrThrow()
        assertEquals("2027-07-12", result.expiryDate)
        assertEquals("AB00000000CD", result.codeNumber)
        assertEquals(4, result.fields.size)
        assertEquals("LIN YUMA", result.addressCardPatches["nameKanji"])
        assertEquals("155-0031", result.addressCardPatches["postalCode"])
        assertEquals("東京都世田谷区北沢2-14-8", result.addressCardPatches["addressJa"])
        assertFalse(result.addressCardPatches.containsKey("status"))
    }

    @Test
    fun suggestThemeAndEyebrow_matchesJapanLifeDocuments() {
        assertEquals(VaultCardTheme.PASSPORT, DocumentVaultEngine.suggestThemeAndEyebrow("中国护照").first)
        assertEquals(VaultCardTheme.ZAIRYU, DocumentVaultEngine.suggestThemeAndEyebrow("在留卡").first)
        assertEquals(VaultCardTheme.HOKEN, DocumentVaultEngine.suggestThemeAndEyebrow("国民健康保险证").first)
        assertEquals(VaultCardTheme.MYNUMBER, DocumentVaultEngine.suggestThemeAndEyebrow("MyNumber卡").first)
        assertEquals(VaultCardTheme.PHOTO_COVER, DocumentVaultEngine.suggestThemeAndEyebrow("电子证件照").first)
        assertEquals(VaultCardTheme.DARK_FOLIO, DocumentVaultEngine.suggestThemeAndEyebrow("三井住友银行卡").first)
    }

    @Test
    fun parseCustomSkinResponse_parsesValidSvgAndGuardsContrastAndInvalidPaths() {
        val raw = """
            ```json
            {
              "skinName": "旅券 · 绛红鎏金",
              "eyebrow": "PASSPORT · 旅券",
              "bgStartHex": "#64242E",
              "bgEndHex": "#3A131A",
              "stripeHex": "#E2B47E",
              "fgHex": "#42151C",
              "badgeHex": "#F3D9AA",
              "svgViewBoxSize": 100,
              "svgLayers": [
                {"pathData": "M18 54 L90 54", "style": "stroke", "strokeWidth": 2.2, "alpha": 0.18, "colorHex": "#F3D9AA"},
                {"pathData": "<script>alert(1)</script>", "style": "fill", "alpha": 0.2}
              ]
            }
            ```
        """.trimIndent()

        val skin = DocumentVaultEngine.parseCustomSkinResponse(raw)
        assertTrue(skin != null)
        assertEquals("旅券 · 绛红鎏金", skin!!.skinName)
        // 低对比度 fgHex (#42151C on dark crimson) 自动兜底为高对比亮色 #F4EFE6
        assertEquals("#F4EFE6", skin.fgHex)
        // 非法 script 路径被拦截，仅保留安全矢量路径
        assertEquals(1, skin.svgLayers.size)
        assertEquals("M18 54 L90 54", skin.svgLayers.first().pathData)
    }
}
