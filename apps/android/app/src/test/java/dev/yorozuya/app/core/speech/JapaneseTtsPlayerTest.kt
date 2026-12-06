package dev.yorozuya.app.core.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseTtsPlayerTest {

    @Test
    fun splitJapaneseForTts_keepsShortSentenceIntact() {
        val text = "すみません、エビ・カニのアレルギーがあります。抜いていただけますか？"
        assertEquals(listOf(text), JapaneseTtsPlayer.splitJapaneseForTts(text, maxChars = 150))
    }

    @Test
    fun splitJapaneseForTts_splitsLongTextAlongSentenceBoundaries() {
        val longText = "一文目のご案内です。二文目のご案内です！三文目のご案内ですか？四文目のご案内です。"
        val segments = JapaneseTtsPlayer.splitJapaneseForTts(longText, maxChars = 22)
        assertTrue(segments.size >= 2)
        assertTrue(segments.all { it.length <= 22 })
        assertEquals(
            longText.replace(" ", ""),
            segments.joinToString("").replace(" ", ""),
        )
    }

    @Test
    fun splitJapaneseForTts_returnsEmptyForBlankInput() {
        assertEquals(emptyList<String>(), JapaneseTtsPlayer.splitJapaneseForTts("   \n\t  "))
    }

    @Test
    fun sanitizeForShortDictVoice_stripsPunctuationAndRejectsOverlongText() {
        assertEquals("カフェラテ", JapaneseTtsPlayer.sanitizeForShortDictVoice("「カフェラテ」"))
        assertEquals("エビ カニ", JapaneseTtsPlayer.sanitizeForShortDictVoice("エビ・カニ。"))
        assertEquals(
            "",
            JapaneseTtsPlayer.sanitizeForShortDictVoice(
                "すみません、エビ・カニのアレルギーがあります。抜いていただけますか？",
            ),
        )
    }
}
