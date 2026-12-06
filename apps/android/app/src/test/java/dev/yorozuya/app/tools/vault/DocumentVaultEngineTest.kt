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
}
