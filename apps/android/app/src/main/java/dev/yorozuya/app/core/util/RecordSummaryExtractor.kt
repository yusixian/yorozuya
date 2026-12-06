package dev.yorozuya.app.core.util

import dev.yorozuya.app.core.model.AnalysisStatus
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.model.RecordToolType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class SplitMarkdownSections(
    val coreTitle: String?,
    val coreBody: String?,
    val restMarkdown: String,
)

/**
 * 原型视觉对齐辅助：
 * - 从解读 Markdown 拆出「核心结论与行动项」供详情页暖色便利贴卡高亮展示
 * - 为首页高密列表提炼 1 行核心结论摘要与紧凑时间标签
 */
object RecordSummaryExtractor {
    private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
    private val DATE_FMT = DateTimeFormatter.ofPattern("MM/dd")

    fun splitCoreSummary(markdown: String): SplitMarkdownSections {
        val trimmed = markdown.trim()
        if (trimmed.isEmpty()) return SplitMarkdownSections(null, null, "")

        val lines = trimmed.lines()
        val headingIdx = lines.indexOfFirst { line ->
            val t = line.trim()
            t.startsWith("## ") && (t.contains("核心结论") || t.contains("行动项") || t.contains("结论") || t.contains("要点"))
        }
        if (headingIdx < 0) {
            return SplitMarkdownSections(null, null, trimmed)
        }

        val nextHeadingRel = lines.drop(headingIdx + 1).indexOfFirst { it.trim().startsWith("## ") }
        val endIdx = if (nextHeadingRel < 0) lines.size else headingIdx + 1 + nextHeadingRel

        val coreTitle = lines[headingIdx].trim().removePrefix("##").trim()
        val coreBody = lines.subList(headingIdx + 1, endIdx).joinToString("\n").trim()
        if (coreBody.isEmpty()) {
            return SplitMarkdownSections(null, null, trimmed)
        }

        val before = lines.subList(0, headingIdx).joinToString("\n").trim()
        val after = if (endIdx < lines.size) lines.subList(endIdx, lines.size).joinToString("\n").trim() else ""
        val rest = listOf(before, after).filter { it.isNotBlank() }.joinToString("\n\n")
        return SplitMarkdownSections(coreTitle, coreBody, rest)
    }

    fun extractOneLineSummary(record: CaptureRecord): String {
        val latestDone = record.analyses
            .filter { it.status == AnalysisStatus.COMPLETED && it.markdown.isNotBlank() }
            .maxByOrNull { it.createdAt }

        if (latestDone != null) {
            val split = splitCoreSummary(latestDone.markdown)
            val candidate = (split.coreBody ?: latestDone.markdown)
                .lineSequence()
                .map { cleanMarkdownLine(it) }
                .firstOrNull { it.length >= 4 }
            if (!candidate.isNullOrBlank()) return candidate
        }

        val transcriptLine = record.mediaItems
            .mapNotNull { it.chunkTranscript }
            .flatMap { it.lineSequence().toList() }
            .map { it.trim().removePrefix("→").trim() }
            .firstOrNull { it.isNotBlank() && !it.startsWith("[") }
        if (!transcriptLine.isNullOrBlank()) return transcriptLine

        val audioChunks = record.mediaItems.filter { it.kind == MediaKind.AUDIO_CHUNK }
        if (audioChunks.isNotEmpty()) {
            val totalMs = audioChunks.sumOf { it.durationMs ?: 0L }
            return buildString {
                if (totalMs > 0L) append("${TimeUtil.formatDurationMs(totalMs)} · ")
                append("${audioChunks.size} 段录音")
                if (record.marks.isNotEmpty()) append(" · ${record.marks.size} 个重点标记")
            }
        }
        return buildString {
            append(if (record.toolType == RecordToolType.AUDIO) "录音" else "图文")
            append(" · ${record.mediaItems.size} 项")
            if (record.marks.isNotEmpty()) append(" · ${record.marks.size} 重点")
        }
    }

    fun formatCompactDateOrTime(isoUtc: String): String {
        return runCatching {
            val zone = ZoneId.systemDefault()
            val dt = Instant.parse(isoUtc).atZone(zone)
            val today = LocalDate.now(zone)
            when (dt.toLocalDate()) {
                today -> dt.format(TIME_FMT)
                today.minusDays(1) -> "昨天"
                else -> dt.format(DATE_FMT)
            }
        }.getOrElse { "" }
    }

    private fun cleanMarkdownLine(raw: String): String {
        return raw.trim()
            .removePrefix("- ")
            .removePrefix("* ")
            .removePrefix("• ")
            .replace(Regex("^\\d+\\.\\s*"), "")
            .replace(Regex("^#+\\s*"), "")
            .replace("**", "")
            .replace("__", "")
            .replace("`", "")
            .trim()
    }
}
