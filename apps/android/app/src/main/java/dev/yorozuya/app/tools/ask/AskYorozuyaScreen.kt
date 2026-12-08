package dev.yorozuya.app.tools.ask

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.model.FollowUpMessage
import dev.yorozuya.app.core.model.FollowUpRole
import dev.yorozuya.app.core.places.AskStreamEvent
import dev.yorozuya.app.core.places.AskYorozuyaEngine
import dev.yorozuya.app.core.places.LocalContextKind
import dev.yorozuya.app.core.places.PlaceRepository
import dev.yorozuya.app.core.places.PlaceSummary
import dev.yorozuya.app.core.search.WebSearchResult
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.ui.components.PlaceDetailDialog
import dev.yorozuya.app.ui.components.PlaceSummaryCard
import dev.yorozuya.app.ui.components.YorozuyaChoiceChip
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaMarkdown
import dev.yorozuya.app.ui.components.YorozuyaTextField
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID

data class AskChatTurn(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val badges: List<String> = emptyList(),
    val places: List<PlaceSummary> = emptyList(),
    val webResults: List<WebSearchResult> = emptyList(),
    val isStreaming: Boolean = false,
)

/**
 * 「问问万事屋（Ask Yorozuya）」流式 AI 对话工具页：
 * - 支持直接打字提问（不再限制必须拍照/录音后才能问）
 * - 支持显式 @ 挂载本地数据（地址卡 / 证件夹 / 历史识图录音 / 附近营业）与自动 Tool Call
 * - 全程 SSE 逐字流式输出 + 自动滚动 + 气泡内嵌 Google Places 实况卡片
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskYorozuyaScreen(
    engine: AskYorozuyaEngine,
    placeRepository: PlaceRepository,
    initialDraft: String? = null,
    initialContexts: Set<LocalContextKind> = emptySet(),
    modifier: Modifier = Modifier,
) {
    val palette = LocalYorozuyaColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val turns = remember { mutableStateListOf<AskChatTurn>() }
    var inputText by remember(initialDraft) { mutableStateOf(initialDraft.orEmpty()) }
    var selectedContexts by remember(initialContexts) { mutableStateOf(initialContexts) }
    var activeProgress by remember { mutableStateOf<String?>(null) }
    var streamingJob by remember { mutableStateOf<Job?>(null) }
    var inspectingPlace by remember { mutableStateOf<PlaceSummary?>(null) }

    fun submitQuestion(overrideText: String? = null) {
        val q = (overrideText ?: inputText).trim()
        if (q.isEmpty() || streamingJob?.isActive == true) return
        if (overrideText == null) inputText = ""

        val history = turns.map {
            FollowUpMessage(
                id = it.id,
                analysisId = "ask",
                role = if (it.isUser) FollowUpRole.USER else FollowUpRole.ASSISTANT,
                content = it.text,
                createdAt = "",
            )
        }
        turns += AskChatTurn(
            isUser = true,
            text = q,
            badges = selectedContexts.map { it.tagLabel },
        )
        val assistantId = UUID.randomUUID().toString()
        turns += AskChatTurn(
            id = assistantId,
            isUser = false,
            text = "",
            isStreaming = true,
        )

        val contextsSnapshot = selectedContexts
        streamingJob = scope.launch {
            activeProgress = "正在思考…"
            val sb = StringBuilder()
            var badges = emptyList<String>()
            var places = emptyList<PlaceSummary>()

            val fix = if (dev.yorozuya.app.core.places.DeviceLocationHelper.hasLocationPermission(context)) {
                dev.yorozuya.app.core.places.DeviceLocationHelper.getCurrentFix(context)
            } else {
                null
            }

            engine.askStream(q, contextsSnapshot, history, currentFix = fix).collect { ev ->
                val idx = turns.indexOfFirst { it.id == assistantId }
                when (ev) {
                    is AskStreamEvent.ToolProgress -> {
                        activeProgress = ev.label
                    }
                    is AskStreamEvent.ToolEvidence -> {
                        badges = ev.badges
                        places = ev.places
                        if (idx >= 0) {
                            turns[idx] = turns[idx].copy(
                                badges = badges,
                                places = places,
                                webResults = ev.webResults,
                            )
                        }
                    }
                    is AskStreamEvent.Delta -> {
                        activeProgress = null
                        sb.append(ev.text)
                        if (idx >= 0) {
                            turns[idx] = turns[idx].copy(text = sb.toString())
                        }
                    }
                    is AskStreamEvent.Completed -> {
                        activeProgress = null
                        if (idx >= 0) {
                            turns[idx] = turns[idx].copy(isStreaming = false)
                        }
                    }
                    is AskStreamEvent.Error -> {
                        activeProgress = null
                        if (idx >= 0) {
                            val errText = if (sb.isEmpty()) "请求失败：${ev.message}" else "${sb}\n\n> ⚠️ ${ev.message}"
                            turns[idx] = turns[idx].copy(text = errText, isStreaming = false)
                        }
                        Toast.makeText(context, ev.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    LaunchedEffect(turns.size, turns.lastOrNull()?.text?.length) {
        if (turns.isNotEmpty()) {
            listState.animateScrollToItem(turns.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.detailCanvas),
    ) {
        // 顶部状态栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = palette.brandWarm,
                    modifier = Modifier.size(18.dp),
                )
                Column {
                    Text(
                        text = "问问万事屋",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "SSE 实时流式 · 可直接查阅本地地址卡 / 证件夹 / Google Places",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (turns.isNotEmpty()) {
                YorozuyaGhostButton(
                    text = "清空",
                    onClick = {
                        streamingJob?.cancel()
                        turns.clear()
                        activeProgress = null
                    },
                    icon = Icons.Outlined.DeleteOutline,
                )
            }
        }

        // 对话列表
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (turns.isEmpty()) {
                item {
                    AskWelcomeEmptyState(
                        onPickPrompt = { prompt -> submitQuestion(prompt) },
                    )
                }
            }
            items(turns, key = { it.id }) { turn ->
                AskTurnBubble(
                    turn = turn,
                    progressLabel = if (turn.isStreaming) activeProgress else null,
                    onOpenPlaceDetails = { inspectingPlace = it },
                )
            }
            item { Spacer(Modifier.height(8.dp)) }
        }

        // 底部输入与 @ 本地数据挂载栏
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = palette.cardSurface,
            border = BorderStroke(1.dp, palette.hairline),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "挂载本地数据：",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LocalContextKind.entries.forEach { kind ->
                        YorozuyaChoiceChip(
                            label = kind.tagLabel,
                            selected = kind in selectedContexts,
                            onClick = {
                                selectedContexts = if (kind in selectedContexts) {
                                    selectedContexts - kind
                                } else {
                                    selectedContexts + kind
                                }
                            },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    YorozuyaTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = "直接提问，如：我家附近现在还开着的药局 / 查酒店营业时间…",
                        modifier = Modifier.weight(1f),
                        singleLine = false,
                        minHeight = 42.dp,
                    )
                    YorozuyaIvoryButton(
                        text = if (streamingJob?.isActive == true) "回答中" else "发送",
                        onClick = { submitQuestion() },
                        enabled = inputText.isNotBlank() && streamingJob?.isActive != true,
                        icon = Icons.AutoMirrored.Outlined.Send,
                        height = 42.dp,
                    )
                }
            }
        }
    }

    inspectingPlace?.let { p ->
        PlaceDetailDialog(
            initialPlace = p,
            placeRepository = placeRepository,
            onDismiss = { inspectingPlace = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskWelcomeEmptyState(onPickPrompt: (String) -> Unit) {
    val palette = LocalYorozuyaColors.current
    val presets = listOf(
        "离我家最近的现在还开着的药局是哪家？",
        "帮我查一下证件夹里酒店的地址和入住注意事项",
        "附近现在还营业的居酒屋或深夜食堂推荐",
        "上次拍的诊所或役所记录里，有什么需要注意的？",
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        shape = RoundedCornerShape(18.dp),
        color = palette.cardSurface,
        border = BorderStroke(1.dp, palette.hairline),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "随时提问 · 本地数据 + 真实 Google Places",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "你可以直接像聊天一样提问，AI 会自动翻阅你的「地址卡」「证件夹」「识图与录音记录」，并按需调用 Google Places 核实营业时间与位置。",
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                presets.forEach { preset ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.recessedSurface,
                        border = BorderStroke(1.dp, palette.hairline),
                        modifier = Modifier.clickable { onPickPrompt(preset) },
                    ) {
                        Text(
                            text = preset,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.brandWarm,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskTurnBubble(
    turn: AskChatTurn,
    progressLabel: String?,
    onOpenPlaceDetails: (PlaceSummary) -> Unit,
) {
    val palette = LocalYorozuyaColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (turn.isUser) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (turn.badges.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                turn.badges.forEach { badge ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = palette.success.copy(alpha = 0.14f),
                    ) {
                        Text(
                            text = "✓ $badge",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.success,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.widthIn(max = 560.dp),
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (turn.isUser) 16.dp else 4.dp,
                bottomEnd = if (turn.isUser) 4.dp else 16.dp,
            ),
            color = if (turn.isUser) palette.highlightSurface else palette.cardSurface,
            border = BorderStroke(1.dp, if (turn.isUser) palette.brandWarm.copy(alpha = 0.35f) else palette.hairline),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AnimatedVisibility(visible = !progressLabel.isNullOrBlank()) {
                    Text(
                        text = progressLabel.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.brandWarm,
                    )
                }
                if (turn.text.isNotBlank()) {
                    if (turn.isUser) {
                        Text(
                            text = turn.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    } else {
                        YorozuyaMarkdown(markdown = turn.text)
                    }
                } else if (turn.isStreaming && progressLabel == null) {
                    Text(
                        text = "正在生成回答…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (turn.places.isNotEmpty()) {
            Column(
                modifier = Modifier.widthIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                turn.places.forEach { place ->
                    PlaceSummaryCard(
                        place = place,
                        onOpenDetails = onOpenPlaceDetails,
                    )
                }
            }
        }

        if (turn.webResults.isNotEmpty()) {
            val uriHandler = LocalUriHandler.current
            Column(
                modifier = Modifier.widthIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                turn.webResults.take(5).forEach { result ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.recessedSurface,
                        border = BorderStroke(1.dp, palette.hairline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                runCatching { uriHandler.openUri(result.url) }
                            },
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Public,
                                    contentDescription = null,
                                    tint = palette.brandWarm,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = result.title,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (result.snippet.isNotBlank()) {
                                Text(
                                    text = result.snippet,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = result.url,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.brandWarm,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
