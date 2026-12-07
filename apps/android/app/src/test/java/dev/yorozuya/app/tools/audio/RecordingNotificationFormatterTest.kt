package dev.yorozuya.app.tools.audio

import dev.yorozuya.app.core.model.RecordMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingNotificationFormatterTest {

    @Test
    fun `format plain recording shows active segment progress instead of zero saved anxiety`() {
        val state = RecordingUiState(
            phase = RecordingPhase.RECORDING,
            title = "世田谷区役所窗口咨询",
            elapsedMs = 84_000L,
            currentChunkElapsedMs = 84_000L,
            savedChunkCount = 0,
            liveSubtitlesActive = false,
        )
        val formatted = RecordingNotificationFormatter.format(state, chunkIntervalMs = 240_000L)

        assertEquals("世田谷区役所窗口咨询", formatted.title)
        assertEquals("录 01:24", formatted.shortCriticalText)
        assertEquals(240, formatted.progressMax)
        assertEquals(84, formatted.progressCurrent)
        assertEquals(35, formatted.chunkPercent)
        assertEquals("第 1 段录制中 · 01:24 / 04:00", formatted.segmentSummary)
        assertEquals("第 1 段录制中 · 01:24 / 04:00", formatted.contentText)
        assertFalse(formatted.contentText.contains("已保存 0 段"))
    }

    @Test
    fun `format live subtitle recording prioritizes latest translated line and includes chunk stats`() {
        val state = RecordingUiState(
            phase = RecordingPhase.RECORDING,
            title = "",
            elapsedMs = 315_000L,
            currentChunkElapsedMs = 75_000L,
            savedChunkCount = 1,
            marks = listOf(
                RecordMark(id = "m1", offsetMs = 60_000L, label = "带在留卡", createdAt = "2026-12-07T00:00:00Z"),
            ),
            liveSubtitlesActive = true,
            subtitles = listOf(
                LiveSubtitleLine(
                    id = "s1",
                    offsetMs = 310_000L,
                    sourceText = "資格確認書は1週間ほどで郵送されます",
                    translatedText = "资格确认书大约一周后会寄到您家",
                    status = SubtitleTranslateStatus.DONE,
                ),
            ),
        )
        val formatted = RecordingNotificationFormatter.format(state, chunkIntervalMs = 240_000L)

        assertEquals("同传录音中", formatted.title)
        assertEquals("同传 05:15", formatted.shortCriticalText)
        assertEquals("「资格确认书大约一周后会寄到您家」", formatted.contentText)
        assertTrue(formatted.segmentSummary.contains("第 2 段录制中 · 01:15 / 04:00"))
        assertTrue(formatted.segmentSummary.contains("已落盘 1 段"))
        assertTrue(formatted.segmentSummary.contains("重点 1 处"))
        assertTrue(formatted.bigText.contains("资格确认书大约一周后会寄到您家"))
        assertTrue(formatted.bigText.contains("資格確認書は1週間ほどで郵送されます"))
    }

    @Test
    fun `format paused and power-saving asr states reflect accurate badges and copy`() {
        val paused = RecordingUiState(
            phase = RecordingPhase.PAUSED,
            title = "就医问诊",
            elapsedMs = 120_000L,
            currentChunkElapsedMs = 120_000L,
            savedChunkCount = 0,
            liveSubtitlesActive = true,
        )
        val pausedFormatted = RecordingNotificationFormatter.format(paused, chunkIntervalMs = 240_000L)
        assertEquals("已暂停 · 就医问诊", pausedFormatted.title)
        assertEquals("暂停 02:00", pausedFormatted.shortCriticalText)
        assertEquals(50, pausedFormatted.chunkPercent)
        assertTrue(pausedFormatted.segmentSummary.contains("第 1 段已暂停 · 02:00 / 04:00"))

        val asrPaused = paused.copy(phase = RecordingPhase.RECORDING, liveAsrPaused = true)
        val asrPausedFormatted = RecordingNotificationFormatter.format(asrPaused, chunkIntervalMs = 240_000L)
        assertEquals("录 02:00", asrPausedFormatted.shortCriticalText)
        assertTrue(asrPausedFormatted.bigText.contains("省电模式"))
    }
}
