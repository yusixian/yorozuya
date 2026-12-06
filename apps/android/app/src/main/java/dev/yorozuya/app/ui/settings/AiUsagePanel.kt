package dev.yorozuya.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.ai.AiPricing
import dev.yorozuya.app.core.data.db.RequestLogEntity
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.ui.components.YorozuyaChoiceChip
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import dev.yorozuya.app.ui.components.yorozuyaClickable
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

enum class UsageTimeRange(val label: String, val days: Int?) {
    TODAY("今日", 1),
    DAYS_7("7天", 7),
    DAYS_30("30天", 30),
    ALL("全部", null),
}

enum class UsageSourceFilter(val label: String) {
    ALL("全部"),
    CLOUD("云端"),
    LOCAL("自配"),
}

data class UsageBreakdownItem(
    val label: String,
    val tokens: Long,
    val costMicroUsd: Long,
    val count: Int,
    val sharePercent: Int,
)

data class DayUsageBucket(
    val date: LocalDate,
    val totalTokens: Long,
    val costMicroUsd: Long,
    val count: Int,
)

data class AiUsageSummary(
    val totalTokens: Long,
    val inputTokens: Long,
    val outputTokens: Long,
    val totalCostMicroUsd: Long,
    val requestCount: Int,
    val successCount: Int,
    val failedCount: Int,
    val avgLatencyMs: Long,
    val cloudSharePercent: Int,
    val localSharePercent: Int,
    val byModel: List<UsageBreakdownItem>,
    val byScene: List<UsageBreakdownItem>,
    val byDate: Map<LocalDate, DayUsageBucket>,
    val filteredLogs: List<RequestLogEntity>,
)

fun isUsageOperation(operation: String): Boolean =
    operation == "chat_stream" || operation == "follow_up" || operation == "audio_stt"

fun parseLogLocalDate(isoUtc: String, zoneId: ZoneId = ZoneId.systemDefault()): LocalDate? =
    runCatching { Instant.parse(isoUtc).atZone(zoneId).toLocalDate() }.getOrNull()

fun computeAiUsageSummary(
    logs: List<RequestLogEntity>,
    timeRange: UsageTimeRange,
    sourceFilter: UsageSourceFilter,
    today: LocalDate = LocalDate.now(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): AiUsageSummary {
    val usageOps = logs.filter { isUsageOperation(it.operation) }
    val cutoffDate = timeRange.days?.let { today.minusDays((it - 1).toLong()) }

    val rangeLogs = if (cutoffDate == null) {
        usageOps
    } else {
        usageOps.filter { log ->
            val d = parseLogLocalDate(log.createdAt, zoneId) ?: return@filter false
            !d.isBefore(cutoffDate)
        }
    }

    var cloudTokens = 0L
    var localTokens = 0L
    rangeLogs.forEach { log ->
        val tok = ((log.inputTokens ?: 0) + (log.outputTokens ?: 0)).coerceAtLeast(0).toLong()
        if (log.source == "cloud") cloudTokens += tok else localTokens += tok
    }
    val rangeTotalTok = cloudTokens + localTokens
    val cloudPct = if (rangeTotalTok > 0L) ((cloudTokens * 100.0) / rangeTotalTok).roundToInt() else 0
    val localPct = if (rangeTotalTok > 0L) (100 - cloudPct).coerceAtLeast(0) else 0

    val filtered = when (sourceFilter) {
        UsageSourceFilter.ALL -> rangeLogs
        UsageSourceFilter.CLOUD -> rangeLogs.filter { it.source == "cloud" }
        UsageSourceFilter.LOCAL -> rangeLogs.filter { it.source != "cloud" }
    }

    var totalIn = 0L
    var totalOut = 0L
    var totalCost = 0L
    var successCount = 0
    var latencySum = 0L

    val modelMap = LinkedHashMap<String, Triple<Long, Long, Int>>()
    val sceneMap = LinkedHashMap<String, Triple<Long, Long, Int>>()

    filtered.forEach { log ->
        val inTok = (log.inputTokens ?: 0).coerceAtLeast(0).toLong()
        val outTok = (log.outputTokens ?: 0).coerceAtLeast(0).toLong()
        val tok = inTok + outTok
        val cost = if (log.estimatedCostMicroUsd > 0L) {
            log.estimatedCostMicroUsd
        } else if (log.success) {
            AiPricing.estimateCostMicroUsd(log.model, log.inputTokens, log.outputTokens)
        } else {
            0L
        }

        totalIn += inTok
        totalOut += outTok
        totalCost += cost
        if (log.success) successCount += 1
        latencySum += log.latencyMs.coerceAtLeast(0L)

        val modelKey = log.model?.takeIf { it.isNotBlank() } ?: log.providerName.ifBlank { "unknown" }
        val prevM = modelMap[modelKey] ?: Triple(0L, 0L, 0)
        modelMap[modelKey] = Triple(prevM.first + tok, prevM.second + cost, prevM.third + 1)

        val sceneKey = AiPricing.formatSceneLabel(log.scene, log.operation)
        val prevS = sceneMap[sceneKey] ?: Triple(0L, 0L, 0)
        sceneMap[sceneKey] = Triple(prevS.first + tok, prevS.second + cost, prevS.third + 1)
    }

    // 日历按来源过滤后的全部历史日志按天聚合，支持切换月份查看
    val sourceOnlyLogs = when (sourceFilter) {
        UsageSourceFilter.ALL -> usageOps
        UsageSourceFilter.CLOUD -> usageOps.filter { it.source == "cloud" }
        UsageSourceFilter.LOCAL -> usageOps.filter { it.source != "cloud" }
    }
    val dateMap = LinkedHashMap<LocalDate, DayUsageBucket>()
    sourceOnlyLogs.forEach { log ->
        val d = parseLogLocalDate(log.createdAt, zoneId) ?: return@forEach
        val tok = ((log.inputTokens ?: 0) + (log.outputTokens ?: 0)).coerceAtLeast(0).toLong()
        val cost = if (log.estimatedCostMicroUsd > 0L) {
            log.estimatedCostMicroUsd
        } else if (log.success) {
            AiPricing.estimateCostMicroUsd(log.model, log.inputTokens, log.outputTokens)
        } else {
            0L
        }
        val prev = dateMap[d]
        dateMap[d] = if (prev == null) {
            DayUsageBucket(d, tok, cost, 1)
        } else {
            prev.copy(
                totalTokens = prev.totalTokens + tok,
                costMicroUsd = prev.costMicroUsd + cost,
                count = prev.count + 1,
            )
        }
    }

    val totalTok = totalIn + totalOut
    val reqCount = filtered.size
    val byModel = modelMap.entries
        .sortedWith(compareByDescending<Map.Entry<String, Triple<Long, Long, Int>>> { it.value.first }.thenByDescending { it.value.third })
        .take(4)
        .map { (name, v) ->
            val pct = when {
                totalTok > 0L -> ((v.first * 100.0) / totalTok).roundToInt()
                reqCount > 0 -> ((v.third * 100.0) / reqCount).roundToInt()
                else -> 0
            }
            UsageBreakdownItem(name, v.first, v.second, v.third, pct)
        }

    val byScene = sceneMap.entries
        .sortedWith(compareByDescending<Map.Entry<String, Triple<Long, Long, Int>>> { it.value.third }.thenByDescending { it.value.first })
        .take(4)
        .map { (name, v) ->
            val pct = if (reqCount > 0) ((v.third * 100.0) / reqCount).roundToInt() else 0
            UsageBreakdownItem(name, v.first, v.second, v.third, pct)
        }

    return AiUsageSummary(
        totalTokens = totalTok,
        inputTokens = totalIn,
        outputTokens = totalOut,
        totalCostMicroUsd = totalCost,
        requestCount = reqCount,
        successCount = successCount,
        failedCount = (reqCount - successCount).coerceAtLeast(0),
        avgLatencyMs = if (reqCount > 0) latencySum / reqCount else 0L,
        cloudSharePercent = cloudPct,
        localSharePercent = localPct,
        byModel = byModel,
        byScene = byScene,
        byDate = dateMap,
        filteredLogs = filtered,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiUsagePanel(
    requestLogs: List<RequestLogEntity>,
    onInspectLog: (RequestLogEntity) -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
    initialMonth: YearMonth = YearMonth.from(today),
) {
    val extColors = LocalYorozuyaColors.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var timeRange by remember { mutableStateOf(UsageTimeRange.DAYS_30) }
    var sourceFilter by remember { mutableStateOf(UsageSourceFilter.ALL) }
    var displayMonth by remember(initialMonth) { mutableStateOf(initialMonth) }
    var selectedDate by remember { mutableStateOf<LocalDate?>(null) }
    var onlyFailedLogs by remember { mutableStateOf(false) }

    val summary = remember(requestLogs, timeRange, sourceFilter, today) {
        computeAiUsageSummary(
            logs = requestLogs,
            timeRange = timeRange,
            sourceFilter = sourceFilter,
            today = today,
        )
    }

    val baseVisibleLogs = remember(summary.filteredLogs, requestLogs, selectedDate, sourceFilter) {
        if (selectedDate != null) {
            requestLogs.filter { log ->
                if (!isUsageOperation(log.operation)) return@filter false
                val matchSource = when (sourceFilter) {
                    UsageSourceFilter.ALL -> true
                    UsageSourceFilter.CLOUD -> log.source == "cloud"
                    UsageSourceFilter.LOCAL -> log.source != "cloud"
                }
                matchSource && parseLogLocalDate(log.createdAt) == selectedDate
            }
        } else {
            summary.filteredLogs
        }
    }
    val visibleFailedCount = remember(baseVisibleLogs) { baseVisibleLogs.count { !it.success } }
    val visibleLogs = remember(baseVisibleLogs, onlyFailedLogs) {
        if (onlyFailedLogs) baseVisibleLogs.filter { !it.success } else baseVisibleLogs
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. 时间范围分段 + 来源过滤胶囊
        YorozuyaSegmentedBar(
            options = UsageTimeRange.entries.map { it.label },
            selectedIndex = UsageTimeRange.entries.indexOf(timeRange),
            onSelect = { idx ->
                timeRange = UsageTimeRange.entries[idx]
                selectedDate = null
            },
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            YorozuyaChoiceChip(
                label = "全部",
                selected = sourceFilter == UsageSourceFilter.ALL,
                onClick = { sourceFilter = UsageSourceFilter.ALL },
            )
            YorozuyaChoiceChip(
                label = if (summary.cloudSharePercent > 0) "云端 ${summary.cloudSharePercent}%" else "云端",
                selected = sourceFilter == UsageSourceFilter.CLOUD,
                onClick = { sourceFilter = UsageSourceFilter.CLOUD },
            )
            YorozuyaChoiceChip(
                label = if (summary.localSharePercent > 0) "自配 ${summary.localSharePercent}%" else "自配",
                selected = sourceFilter == UsageSourceFilter.LOCAL,
                onClick = { sourceFilter = UsageSourceFilter.LOCAL },
            )
        }

        // 2. 3 格核心 KPI
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UsageKpiTile(
                label = "估算花费",
                value = AiPricing.formatEstimatedJpy(summary.totalCostMicroUsd),
                sub = "~${AiPricing.formatEstimatedUsd(summary.totalCostMicroUsd)}",
                accent = true,
                modifier = Modifier.weight(1f),
            )
            UsageKpiTile(
                label = "Token",
                value = AiPricing.formatTokens(summary.totalTokens),
                sub = "${AiPricing.formatTokens(summary.inputTokens)} / ${AiPricing.formatTokens(summary.outputTokens)}",
                accent = false,
                modifier = Modifier.weight(1f),
            )
            val ratePct = if (summary.requestCount > 0) {
                String.format(Locale.US, "%.1f%%", summary.successCount * 100.0 / summary.requestCount)
            } else {
                "-"
            }
            val avgSec = if (summary.avgLatencyMs > 0L) {
                String.format(Locale.US, "%.1fs", summary.avgLatencyMs / 1000.0)
            } else {
                "-"
            }
            UsageKpiTile(
                label = "请求",
                value = summary.requestCount.toString(),
                sub = "$ratePct · $avgSec",
                accent = false,
                modifier = Modifier.weight(1f),
            )
        }

        // 3. 月度热力日历（干净的抹茶绿单色阶）
        MonthlyUsageCalendarCard(
            month = displayMonth,
            byDate = summary.byDate,
            selectedDate = selectedDate,
            isDark = isDark,
            onPrevMonth = {
                val nextMonth = displayMonth.minusMonths(1)
                displayMonth = nextMonth
                if (selectedDate != null && YearMonth.from(selectedDate) != nextMonth) {
                    selectedDate = null
                }
            },
            onNextMonth = {
                val nextMonth = displayMonth.plusMonths(1)
                displayMonth = nextMonth
                if (selectedDate != null && YearMonth.from(selectedDate) != nextMonth) {
                    selectedDate = null
                }
            },
            onToggleDate = { date ->
                selectedDate = if (selectedDate == date) null else date
            },
        )

        // 4. 模型 & 场景双卡（宽屏并排、窄屏堆叠）
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            if (maxWidth >= 460.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    UsageBreakdownCard(
                        title = "模型",
                        items = summary.byModel,
                        valueFormatter = { item ->
                            "${item.sharePercent}% · ${AiPricing.formatEstimatedJpy(item.costMicroUsd)}"
                        },
                        monoLabel = true,
                        modifier = Modifier.weight(1.15f),
                    )
                    UsageBreakdownCard(
                        title = "场景",
                        items = summary.byScene,
                        valueFormatter = { item -> "${item.count} 次" },
                        monoLabel = false,
                        modifier = Modifier.weight(0.85f),
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    UsageBreakdownCard(
                        title = "模型",
                        items = summary.byModel,
                        valueFormatter = { item ->
                            "${item.sharePercent}% · ${AiPricing.formatEstimatedJpy(item.costMicroUsd)}"
                        },
                        monoLabel = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    UsageBreakdownCard(
                        title = "场景",
                        items = summary.byScene,
                        valueFormatter = { item -> "${item.count} 次" },
                        monoLabel = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // 5. 当日 / 区间调用日志
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = extColors.cardSurface,
            border = BorderStroke(1.dp, extColors.hairline),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val title = if (selectedDate != null) {
                        val d = selectedDate!!
                        "${d.monthValue}/${d.dayOfMonth} 日志 (${visibleLogs.size})"
                    } else {
                        "日志 (${visibleLogs.size})"
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        YorozuyaChoiceChip(
                            label = if (onlyFailedLogs) "全部" else "失败 ($visibleFailedCount)",
                            selected = onlyFailedLogs,
                            onClick = { onlyFailedLogs = !onlyFailedLogs },
                        )
                        if (requestLogs.isNotEmpty()) {
                            YorozuyaGhostButton(
                                text = "清空",
                                height = 28.dp,
                                textColor = MaterialTheme.colorScheme.error,
                                borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                                onClick = onClearLogs,
                            )
                        }
                    }
                }

                if (visibleLogs.isEmpty()) {
                    Text(
                        text = if (onlyFailedLogs) "暂无失败记录" else "暂无记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        visibleLogs.take(30).forEach { log ->
                            UsageLogRow(
                                log = log,
                                onClick = { onInspectLog(log) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageKpiTile(
    label: String,
    value: String,
    sub: String,
    accent: Boolean,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(13.dp),
        color = if (accent) extColors.brandWarm.copy(alpha = 0.10f) else extColors.cardSurface,
        border = BorderStroke(
            1.dp,
            if (accent) extColors.brandWarm.copy(alpha = 0.38f) else extColors.hairline,
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 18.sp,
                ),
                color = if (accent) extColors.brandWarm else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MonthlyUsageCalendarCard(
    month: YearMonth,
    byDate: Map<LocalDate, DayUsageBucket>,
    selectedDate: LocalDate?,
    isDark: Boolean,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onToggleDate: (LocalDate) -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val firstDay = month.atDay(1)
    val leadingBlanks = (firstDay.dayOfWeek.value - 1).coerceIn(0, 6)
    val daysInMonth = month.lengthOfMonth()
    val totalCells = ((leadingBlanks + daysInMonth + 6) / 7) * 7

    val maxMonthTokens = remember(month, byDate) {
        (1..daysInMonth).maxOfOrNull { day ->
            byDate[month.atDay(day)]?.totalTokens ?: 0L
        } ?: 0L
    }

    val selectedBucket = selectedDate?.let { byDate[it] }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = extColors.cardSurface,
        border = BorderStroke(1.dp, extColors.hairline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .yorozuyaClickable(onClick = onPrevMonth),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ChevronLeft,
                            contentDescription = "上个月",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = "${month.year} 年 ${month.monthValue} 月",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .yorozuyaClickable(onClick = onNextMonth),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = "下个月",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                if (selectedDate != null) {
                    val tokText = AiPricing.formatTokens(selectedBucket?.totalTokens ?: 0L)
                    val jpyText = AiPricing.formatEstimatedJpy(selectedBucket?.costMicroUsd ?: 0L)
                    Text(
                        text = "${selectedDate.monthValue}/${selectedDate.dayOfMonth} · $tokText · $jpyText",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = extColors.brandWarm,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 星期头
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf("一", "二", "三", "四", "五", "六", "日").forEach { dayName ->
                    Text(
                        text = dayName,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
            }

            // 完整月份周行
            val rows = totalCells / 7
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in 0 until rows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (col in 0 until 7) {
                            val cellIdx = row * 7 + col
                            val dayNum = cellIdx - leadingBlanks + 1
                            if (dayNum < 1 || dayNum > daysInMonth) {
                                Spacer(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(32.dp),
                                )
                            } else {
                                val date = month.atDay(dayNum)
                                val bucket = byDate[date]
                                val level = AiPricing.computeHeatmapLevel(
                                    bucket?.totalTokens ?: 0L,
                                    maxMonthTokens,
                                )
                                val isSelected = selectedDate == date
                                val cellBg = heatmapCellColor(level, isDark)
                                val dayTextColor = heatmapDayTextColor(level, isDark)
                                val valTextColor = heatmapValTextColor(level, isDark)

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(32.dp)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(cellBg)
                                        .then(
                                            if (isSelected) {
                                                Modifier.border(
                                                    width = 1.5.dp,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    shape = RoundedCornerShape(7.dp),
                                                )
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .yorozuyaClickable(pressedScale = 0.96f) {
                                            onToggleDate(date)
                                        }
                                        .padding(horizontal = 4.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = dayNum.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            lineHeight = 10.sp,
                                        ),
                                        color = dayTextColor,
                                        modifier = Modifier.align(Alignment.TopStart),
                                    )
                                    val tok = bucket?.totalTokens ?: 0L
                                    Text(
                                        text = if (tok > 0L) AiPricing.formatTokens(tok) else "-",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 8.5.sp,
                                            lineHeight = 10.sp,
                                            fontWeight = if (level >= 3) FontWeight.Bold else FontWeight.Normal,
                                        ),
                                        color = valTextColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.align(Alignment.BottomEnd),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun heatmapCellColor(level: Int, isDark: Boolean): Color = if (isDark) {
    when (level) {
        1 -> Color(0xFF233329)
        2 -> Color(0xFF365945)
        3 -> Color(0xFF5A8C6F)
        4 -> Color(0xFF88B397)
        else -> Color(0xFF171512)
    }
} else {
    when (level) {
        1 -> Color(0xFFDCECE1)
        2 -> Color(0xFFB5D9C2)
        3 -> Color(0xFF7EB894)
        4 -> Color(0xFF4A7D5E)
        else -> Color(0xFFF0ECE4)
    }
}

private fun heatmapDayTextColor(level: Int, isDark: Boolean): Color = if (isDark) {
    when (level) {
        1 -> Color(0xFF8BA896)
        2 -> Color(0xFFC2DEC9)
        3 -> Color(0xFFF4FAF6)
        4 -> Color(0xFF141210)
        else -> Color(0xFF70685E)
    }
} else {
    when (level) {
        4 -> Color(0xFFFAF7F2)
        3 -> Color(0xFF182A1E)
        else -> Color(0xFF6B6257)
    }
}

private fun heatmapValTextColor(level: Int, isDark: Boolean): Color = if (isDark) {
    when (level) {
        1 -> Color(0xFFA9C4B3)
        2 -> Color(0xFFE4F2E8)
        3 -> Color(0xFFFFFFFF)
        4 -> Color(0xFF141210)
        else -> Color(0xFF524B43)
    }
} else {
    when (level) {
        4 -> Color(0xFFFFFFFF)
        3 -> Color(0xFF182A1E)
        else -> Color(0xFF6B6257)
    }
}

@Composable
private fun UsageBreakdownCard(
    title: String,
    items: List<UsageBreakdownItem>,
    valueFormatter: (UsageBreakdownItem) -> String,
    monoLabel: Boolean,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = extColors.cardSurface,
        border = BorderStroke(1.dp, extColors.hairline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (items.isEmpty()) {
                Text(
                    text = "暂无",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                items.forEachIndexed { idx, item ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = if (monoLabel) FontFamily.Monospace else FontFamily.Default,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = valueFormatter(item),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(extColors.recessedSurface),
                        ) {
                            val barColor = when (idx) {
                                0 -> extColors.brandWarm
                                1 -> extColors.success
                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth((item.sharePercent / 100f).coerceIn(0.04f, 1f))
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(barColor),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageLogRow(
    log: RequestLogEntity,
    onClick: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val totalTokens = ((log.inputTokens ?: 0) + (log.outputTokens ?: 0)).coerceAtLeast(0).toLong()
    val cost = if (log.estimatedCostMicroUsd > 0L) {
        log.estimatedCostMicroUsd
    } else if (log.success) {
        AiPricing.estimateCostMicroUsd(log.model, log.inputTokens, log.outputTokens)
    } else {
        0L
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .yorozuyaClickable(pressedScale = 0.985f, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = extColors.recessedSurface,
        border = BorderStroke(
            1.dp,
            if (log.success) extColors.hairline else MaterialTheme.colorScheme.error.copy(alpha = 0.38f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (log.success) extColors.success else MaterialTheme.colorScheme.error),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = AiPricing.formatSceneLabel(log.scene, log.operation),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val isCloud = log.source == "cloud"
                    Text(
                        text = if (isCloud) "云端" else "自配",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = if (isCloud) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (isCloud) extColors.brandWarm.copy(alpha = 0.14f) else extColors.cardSurface,
                            )
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                val secStr = String.format(Locale.US, "%.1fs", log.latencyMs / 1000.0)
                val statusSuffix = if (!log.success && log.httpStatus != null) " · HTTP ${log.httpStatus}" else ""
                Text(
                    text = "${TimeUtil.formatLocalShortTime(log.createdAt)} · ${log.model ?: log.providerName} · $secStr$statusSuffix",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = if (log.success) AiPricing.formatTokens(totalTokens) else (log.httpStatus?.toString() ?: "失败"),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = if (log.success) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    maxLines = 1,
                )
                Text(
                    text = if (log.success) AiPricing.formatEstimatedJpy(cost) else "0",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}
