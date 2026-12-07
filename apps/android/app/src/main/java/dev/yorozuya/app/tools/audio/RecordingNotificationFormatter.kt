package dev.yorozuya.app.tools.audio

import dev.yorozuya.app.core.util.TimeUtil
import kotlin.math.roundToInt

/**
 * 系统实况通知（Android 16 Live Updates / 厂商超级岛）与常驻通知的结构化渲染模型。
 * 保持纯 Kotlin 无 Android 框架依赖，便于 JVM 单测直接覆盖。
 */
data class RecordingNotificationContent(
    val title: String,
    val contentText: String,
    val bigText: String,
    val shortCriticalText: String,
    val progressMax: Int,
    val progressCurrent: Int,
    val chunkPercent: Int,
    val segmentSummary: String,
)

object RecordingNotificationFormatter {
    fun format(
        state: RecordingUiState,
        chunkIntervalMs: Long = AudioRecordingService.CHUNK_ROTATE_INTERVAL_MS,
    ): RecordingNotificationContent {
        val isPaused = state.phase == RecordingPhase.PAUSED
        val liveActive = state.liveSubtitlesActive && !state.liveAsrPaused

        val progressMax = (chunkIntervalMs / 1000L).toInt().coerceAtLeast(1)
        val progressCurrent = (state.currentChunkElapsedMs / 1000L).toInt().coerceIn(0, progressMax)
        val chunkPercent = ((progressCurrent * 100f) / progressMax).roundToInt().coerceIn(0, 100)

        val totalClock = TimeUtil.formatDurationMs(state.elapsedMs)
        val chunkClock = TimeUtil.formatDurationMs(state.currentChunkElapsedMs)
        val chunkTotalClock = TimeUtil.formatDurationMs(chunkIntervalMs)

        val shortCriticalText = when {
            isPaused -> "暂停 $totalClock"
            liveActive -> "同传 $totalClock"
            else -> "录 $totalClock"
        }

        val cleanTitle = state.title.trim()
        val title = when {
            isPaused && cleanTitle.isNotEmpty() -> "已暂停 · $cleanTitle"
            isPaused -> "录音已暂停"
            cleanTitle.isNotEmpty() -> cleanTitle
            liveActive -> "同传录音中"
            else -> "万事屋稳录中"
        }

        val currentSegmentIndex = state.savedChunkCount + 1
        val segmentSummary = buildList {
            val segAction = if (isPaused) "已暂停" else "录制中"
            add("第 $currentSegmentIndex 段$segAction · $chunkClock / $chunkTotalClock")
            if (state.savedChunkCount > 0) add("已落盘 ${state.savedChunkCount} 段")
            if (state.marks.isNotEmpty()) add("重点 ${state.marks.size} 处")
        }.joinToString(" · ")

        val partialSrc = state.partialTranscript.trim()
        val partialZh = state.partialTranslatedText.trim()
        val lastLine = state.subtitles.lastOrNull()
        val latestSrc = partialSrc.ifBlank { lastLine?.sourceText.orEmpty().trim() }
        val latestZh = if (partialSrc.isNotBlank()) partialZh else lastLine?.translatedText.orEmpty().trim()
        val primarySubtitle = when {
            latestZh.isNotBlank() -> latestZh
            latestSrc.isNotBlank() -> latestSrc
            else -> ""
        }

        val contentText = if (liveActive && primarySubtitle.isNotBlank()) {
            "「${primarySubtitle.take(44)}」"
        } else {
            segmentSummary
        }

        val bigText = buildString {
            append(segmentSummary)
            if (liveActive && (latestSrc.isNotBlank() || latestZh.isNotBlank())) {
                append("\n")
                if (latestZh.isNotBlank()) {
                    append(latestZh)
                    if (latestSrc.isNotBlank() && latestSrc != latestZh) {
                        append("\n")
                        append(latestSrc)
                    }
                } else {
                    append(latestSrc)
                }
            } else if (state.liveSubtitlesActive && state.liveAsrPaused) {
                append("\n实时识别已暂停（省电模式，音频持续录制中）")
            }
        }

        return RecordingNotificationContent(
            title = title,
            contentText = contentText,
            bigText = bigText,
            shortCriticalText = shortCriticalText,
            progressMax = progressMax,
            progressCurrent = progressCurrent,
            chunkPercent = chunkPercent,
            segmentSummary = segmentSummary,
        )
    }
}
