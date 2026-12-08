package dev.yorozuya.app.ui.omnibook

import androidx.compose.runtime.Immutable
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.RecordToolType
import dev.yorozuya.app.core.quickentry.QuickEntry
import dev.yorozuya.app.core.quickentry.QuickEntryKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 升级后的「记录」中枢 6 维筛选（替换原有仅过滤异常状态的 RecordFilter.PENDING）。
 */
enum class OmnibookFilter(val label: String) {
    ALL("全部"),
    TODO("待办"),
    EXPENSE("记账"),
    NOTE("笔记"),
    VISION("图文"),
    AUDIO("录音"),
}

/**
 * 万事记统一时间轴条目（合并 QuickEntry 与 CaptureRecord）。
 */
@Immutable
sealed interface OmnibookFeedItem {
    val itemKey: String
    val updatedAt: String
    val createdAt: String

    @Immutable
    data class Quick(val entry: QuickEntry) : OmnibookFeedItem {
        override val itemKey: String = "qe_${entry.id}"
        override val updatedAt: String = entry.updatedAt
        override val createdAt: String = entry.createdAt
    }

    @Immutable
    data class Capture(val record: CaptureRecord) : OmnibookFeedItem {
        override val itemKey: String = "rec_${record.id}"
        override val updatedAt: String = record.updatedAt
        override val createdAt: String = record.createdAt
    }
}

@Immutable
sealed interface OmnibookSelection {
    data class Quick(val entryId: String) : OmnibookSelection
    data class Capture(val recordId: String) : OmnibookSelection
}

object OmnibookFeedBuilder {
    private val DAY_FORMATTER = DateTimeFormatter.ofPattern("MM/dd", Locale.US)
    private val TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun buildFeed(
        quickEntries: List<QuickEntry>,
        records: List<CaptureRecord>,
        filter: OmnibookFilter,
        query: String,
        expenseCategoryFilter: String? = null,
    ): List<OmnibookFeedItem> {
        val q = query.trim()

        val matchedQuick = quickEntries.filter { entry ->
            val kindOk = when (filter) {
                OmnibookFilter.ALL -> true
                OmnibookFilter.TODO -> entry.kind == QuickEntryKind.TODO
                OmnibookFilter.EXPENSE -> entry.kind == QuickEntryKind.EXPENSE
                OmnibookFilter.NOTE -> entry.kind == QuickEntryKind.NOTE || entry.kind == QuickEntryKind.FRAGMENT
                OmnibookFilter.VISION, OmnibookFilter.AUDIO -> false
            }
            val catOk = expenseCategoryFilter.isNullOrBlank() ||
                filter != OmnibookFilter.EXPENSE ||
                entry.amount?.category == expenseCategoryFilter
            val queryOk = q.isEmpty() ||
                entry.title.contains(q, ignoreCase = true) ||
                entry.body.contains(q, ignoreCase = true) ||
                entry.domain.contains(q, ignoreCase = true) ||
                entry.attributes.entries.any { (k, v) ->
                    k.contains(q, ignoreCase = true) || v.contains(q, ignoreCase = true)
                } ||
                (entry.placeRef?.name?.contains(q, ignoreCase = true) == true)
            kindOk && catOk && queryOk
        }.map { OmnibookFeedItem.Quick(it) }

        val matchedCaptures = records.filter { rec ->
            val filterOk = when (filter) {
                OmnibookFilter.ALL -> true
                OmnibookFilter.VISION -> rec.toolType == RecordToolType.VISION || rec.toolType == RecordToolType.MIXED
                OmnibookFilter.AUDIO -> rec.toolType == RecordToolType.AUDIO || rec.toolType == RecordToolType.MIXED
                OmnibookFilter.TODO, OmnibookFilter.EXPENSE, OmnibookFilter.NOTE -> false
            }
            val queryOk = q.isEmpty() ||
                rec.title.contains(q, ignoreCase = true) ||
                rec.tags.any { it.contains(q, ignoreCase = true) } ||
                rec.analyses.any { it.markdown.contains(q, ignoreCase = true) }
            filterOk && queryOk
        }.map { OmnibookFeedItem.Capture(it) }

        return (matchedQuick + matchedCaptures).sortedWith(
            compareBy<OmnibookFeedItem> { item ->
                // 在「待办」专属筛选下，未完成待办优先置顶，已完成沉底
                if (filter == OmnibookFilter.TODO && item is OmnibookFeedItem.Quick && item.entry.isCompleted) 1 else 0
            }.thenByDescending { it.updatedAt },
        )
    }

    fun dayGroupLabel(
        isoTimestamp: String,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val instant = runCatching { Instant.parse(isoTimestamp) }.getOrNull() ?: return "今天"
        val date = ZonedDateTime.ofInstant(instant, zoneId).toLocalDate()
        return when {
            date == today -> "今天"
            date == today.minusDays(1) -> "昨天"
            else -> date.format(DAY_FORMATTER)
        }
    }

    fun compactTime(
        isoTimestamp: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val instant = runCatching { Instant.parse(isoTimestamp) }.getOrNull() ?: return ""
        return ZonedDateTime.ofInstant(instant, zoneId).format(TIME_FORMATTER)
    }

    fun formatJpy(amount: Double): String = "¥${String.format(Locale.US, "%,.0f", amount)}"

    fun formatCny(amount: Double): String = "¥${String.format(Locale.US, "%,.1f", amount)}"
}
