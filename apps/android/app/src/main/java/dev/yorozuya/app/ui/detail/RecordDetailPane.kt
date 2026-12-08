package dev.yorozuya.app.ui.detail

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.yorozuya.app.core.model.AnalysisStatus
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.FollowUpRole
import dev.yorozuya.app.core.model.MediaItem
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.theme.LocalYorozuyaSpacing
import dev.yorozuya.app.core.util.RecordSummaryExtractor
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.ui.components.LightboxDetailField
import dev.yorozuya.app.ui.components.LightboxMediaItem
import dev.yorozuya.app.ui.components.YorozuyaCard
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaDialogOptionRow
import dev.yorozuya.app.ui.components.YorozuyaDropdownMenu
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaGhostIconButton
import dev.yorozuya.app.ui.components.YorozuyaImageLightbox
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaLabeledField
import dev.yorozuya.app.ui.components.YorozuyaMarkdown
import dev.yorozuya.app.ui.components.YorozuyaMotion
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import dev.yorozuya.app.ui.components.yorozuyaPressScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun RecordDetailPane(
    record: CaptureRecord,
    mediaRootDir: File,
    presets: List<PromptPreset>,
    providers: List<ProviderProfile>,
    isExpanded: Boolean,
    onRerunAnalysis: suspend (CaptureRecord, PromptPreset, ProviderProfile?) -> Result<Unit>,
    onRerunWithSubtitlesOnly: (suspend (CaptureRecord, PromptPreset, ProviderProfile?) -> Result<Unit>)? = null,
    onSendFollowUp: suspend (CaptureRecord, String, String, ProviderProfile?) -> Result<Unit>,
    onAutoRename: suspend (String) -> Result<String> = { Result.failure(UnsupportedOperationException()) },
    onManualRename: (String, String) -> Unit = { _, _ -> },
    onArchiveToVault: (suspend (CaptureRecord) -> Result<Unit>)? = null,
    onConvertToOmnibook: ((CaptureRecord) -> Unit)? = null,
    onDeleteRecord: (String) -> Unit,
    leadingHeaderAction: (@Composable () -> Unit)? = null,
    audioPlaybackSlot: (@Composable (CaptureRecord) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    val images = remember(record.mediaItems) {
        record.mediaItems.filter { it.kind == MediaKind.IMAGE }
    }
    val audioChunks = remember(record.mediaItems) {
        record.mediaItems.filter { it.kind == MediaKind.AUDIO_CHUNK }
    }
    val transcripts = remember(audioChunks) {
        audioChunks.mapNotNull { it.chunkTranscript?.takeIf { t -> t.isNotBlank() } }
    }
    val latestAnalysis = record.analyses.firstOrNull()

    var selectedImageIndex by remember(record.id) { mutableIntStateOf(0) }
    var lightboxStartIndex by remember(record.id) { mutableStateOf<Int?>(null) }
    var moreMenuExpanded by remember { mutableStateOf(false) }
    var providerPickerOpen by remember { mutableStateOf(false) }
    var presetPickerOpen by remember { mutableStateOf(false) }
    var manualRenameOpen by remember { mutableStateOf(false) }
    var transcriptExpanded by remember(record.id) { mutableStateOf(false) }
    var copiedSticky by remember(record.id) { mutableStateOf(false) }
    var copiedTranscript by remember(record.id) { mutableStateOf(false) }
    var isRenaming by remember { mutableStateOf(false) }
    var followUpInput by remember { mutableStateOf("") }
    var actionFeedback by remember { mutableStateOf<String?>(null) }
    var isRunning by remember { mutableStateOf(false) }

    LaunchedEffect(copiedSticky) {
        if (copiedSticky) {
            delay(1800)
            copiedSticky = false
        }
    }
    LaunchedEffect(copiedTranscript) {
        if (copiedTranscript) {
            delay(1800)
            copiedTranscript = false
        }
    }

    val activePreset = presets.firstOrNull { it.id == (latestAnalysis?.promptPresetId ?: record.promptPresetId) }
        ?: presets.firstOrNull()

    fun shareRecordText() {
        val text = buildString {
            appendLine("# ${record.title}")
            appendLine()
            if (latestAnalysis != null && latestAnalysis.markdown.isNotBlank()) {
                appendLine(latestAnalysis.markdown)
            }
            if (record.followUps.isNotEmpty()) {
                appendLine("\n---\n")
                record.followUps.forEach { msg ->
                    val prefix = if (msg.role == FollowUpRole.USER) "Q" else "A"
                    appendLine("- **$prefix**: ${msg.content}")
                }
            }
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, record.title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "分享记录"))
    }

    val analysisAndFollowUpColumn: @Composable (Modifier) -> Unit = { colMod ->
        Column(modifier = colMod.background(extColors.detailCanvas)) {
            // 沉静单行顶栏：标题/元信息 + 象牙白胶囊重跑 + 32dp 幽灵菜单（对齐 fold-v2-workspace .d-head）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                leadingHeaderAction?.invoke()
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val metaLine = remember(audioChunks, images, record.marks, latestAnalysis?.model) {
                        buildList {
                            if (audioChunks.isNotEmpty()) {
                                val totalMs = audioChunks.sumOf { it.durationMs ?: 0L }
                                add(if (totalMs > 0L) "录音 ${TimeUtil.formatDurationMs(totalMs)}" else "录音")
                                add("${audioChunks.size} 段录音")
                            } else if (images.isNotEmpty()) {
                                add("图文 ${images.size} 张")
                            }
                            if (record.marks.isNotEmpty()) add("含 ${record.marks.size} 个重点")
                            latestAnalysis?.model?.takeIf { it.isNotBlank() && it != "-" }?.let { add(it) }
                        }.joinToString(" · ")
                    }
                    if (metaLine.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (activePreset != null) {
                    YorozuyaIvoryButton(
                        text = if (latestAnalysis == null) "解读" else "重跑",
                        icon = if (latestAnalysis == null) Icons.Outlined.AutoAwesome else Icons.Outlined.Refresh,
                        enabled = !isRunning,
                        height = 32.dp,
                        onClick = {
                            scope.launch {
                                isRunning = true
                                actionFeedback = null
                                val res = onRerunAnalysis(record, activePreset, null)
                                actionFeedback = res.exceptionOrNull()?.message
                                isRunning = false
                            }
                        },
                    )
                }
                Box {
                    YorozuyaGhostIconButton(
                        icon = Icons.Outlined.MoreVert,
                        contentDescription = "更多操作",
                        onClick = { moreMenuExpanded = true },
                        size = 32.dp,
                    )
                    YorozuyaDropdownMenu(
                        expanded = moreMenuExpanded,
                        onDismissRequest = { moreMenuExpanded = false },
                    ) {
                        if (onConvertToOmnibook != null) {
                            DropdownMenuItem(
                                text = { Text("提取到万事记") },
                                leadingIcon = { Icon(Icons.Outlined.BookmarkBorder, contentDescription = null) },
                                onClick = {
                                    moreMenuExpanded = false
                                    onConvertToOmnibook(record)
                                },
                            )
                        }
                        if (onArchiveToVault != null && images.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("存进证件夹") },
                                leadingIcon = { Icon(Icons.Outlined.Description, contentDescription = null) },
                                onClick = {
                                    moreMenuExpanded = false
                                    scope.launch {
                                        onArchiveToVault(record)
                                            .onSuccess {
                                                actionFeedback = "已归档到本机「证件夹」"
                                            }
                                            .onFailure { err ->
                                                actionFeedback = "归档失败：${err.message}"
                                            }
                                    }
                                },
                            )
                        }
                        DropdownMenuItem(
                            enabled = !isRenaming,
                            text = { Text(if (isRenaming) "正在生成标题..." else "AI 智能重命名") },
                            leadingIcon = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null) },
                            onClick = {
                                moreMenuExpanded = false
                                scope.launch {
                                    isRenaming = true
                                    actionFeedback = null
                                    val res = onAutoRename(record.id)
                                    res.onFailure { e ->
                                        actionFeedback = "重命名失败：${e.message}"
                                    }
                                    isRenaming = false
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("手动重命名") },
                            leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                            onClick = {
                                moreMenuExpanded = false
                                manualRenameOpen = true
                            },
                        )
                        if (providers.isNotEmpty() && activePreset != null) {
                            DropdownMenuItem(
                                text = { Text("切换接口重跑") },
                                onClick = {
                                    moreMenuExpanded = false
                                    providerPickerOpen = true
                                },
                            )
                        }
                        if (presets.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("换场景预设") },
                                onClick = {
                                    moreMenuExpanded = false
                                    presetPickerOpen = true
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("分享") },
                            leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                            onClick = {
                                moreMenuExpanded = false
                                shareRecordText()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = {
                                moreMenuExpanded = false
                                onDeleteRecord(record.id)
                            },
                        )
                    }
                }
            }
            HorizontalDivider(color = extColors.hairline)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                audioPlaybackSlot?.invoke(record)

                if (!isExpanded && images.isNotEmpty()) {
                    ImageStrip(
                        images = images,
                        mediaRootDir = mediaRootDir,
                        onClickImage = { idx -> lightboxStartIndex = idx },
                    )
                }

                if (record.marks.isNotEmpty()) {
                    YorozuyaCard(padding = 13.dp) {
                        Text(
                            text = "重点标记（${record.marks.size}）",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = extColors.brandWarm,
                        )
                        record.marks.forEach { m ->
                            Text(
                                text = "• [${TimeUtil.formatDurationMs(m.offsetMs)}] ${m.label ?: "重点"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                            )
                        }
                    }
                }

                actionFeedback?.let { msg ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                AnimatedContent(
                    targetState = latestAnalysis,
                    contentKey = { analysis ->
                        when {
                            analysis == null -> "empty"
                            analysis.status == AnalysisStatus.FAILED -> "failed-${analysis.id}"
                            else -> "content-${analysis.id}"
                        }
                    },
                    transitionSpec = { YorozuyaMotion.panelCrossfade() },
                    label = "analysisStageTransition",
                ) { analysis ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        when {
                            analysis == null -> {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, extColors.hairline),
                                ) {
                                    Text(
                                        text = "已存在本地，点右上角「解读」即可开始。",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(spacing.cardPadding),
                                    )
                                }
                            }
                            analysis.status == AnalysisStatus.FAILED -> {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(spacing.cardPadding),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text("解读失败", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                                        Text(analysis.errorMessage ?: "未知错误", style = MaterialTheme.typography.bodySmall)
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        ) {
                                            if (transcripts.isNotEmpty() && activePreset != null && onRerunWithSubtitlesOnly != null) {
                                                YorozuyaIvoryButton(
                                                    text = "仅用已有字幕总结",
                                                    enabled = !isRunning,
                                                    height = 32.dp,
                                                    onClick = {
                                                        scope.launch {
                                                            isRunning = true
                                                            actionFeedback = null
                                                            val res = onRerunWithSubtitlesOnly(record, activePreset, null)
                                                            actionFeedback = res.exceptionOrNull()?.message
                                                            isRunning = false
                                                        }
                                                    },
                                                )
                                            }
                                            if (activePreset != null) {
                                                if (transcripts.isNotEmpty() && onRerunWithSubtitlesOnly != null) {
                                                    YorozuyaGhostButton(
                                                        text = "重试",
                                                        enabled = !isRunning,
                                                        height = 32.dp,
                                                        onClick = {
                                                            scope.launch {
                                                                isRunning = true
                                                                actionFeedback = null
                                                                val res = onRerunAnalysis(record, activePreset, null)
                                                                actionFeedback = res.exceptionOrNull()?.message
                                                                isRunning = false
                                                            }
                                                        },
                                                    )
                                                } else {
                                                    YorozuyaIvoryButton(
                                                        text = "立即重试",
                                                        enabled = !isRunning,
                                                        height = 32.dp,
                                                        onClick = {
                                                            scope.launch {
                                                                isRunning = true
                                                                actionFeedback = null
                                                                val res = onRerunAnalysis(record, activePreset, null)
                                                                actionFeedback = res.exceptionOrNull()?.message
                                                                isRunning = false
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                            if (providers.isNotEmpty() && activePreset != null) {
                                                YorozuyaGhostButton(
                                                    text = "切换接口",
                                                    enabled = !isRunning,
                                                    height = 32.dp,
                                                    onClick = { providerPickerOpen = true },
                                                )
                                            }
                                        }
                                    }
                                }
                                if (analysis.markdown.isNotBlank()) {
                                    YorozuyaMarkdown(markdown = analysis.markdown)
                                }
                            }
                            else -> {
                                if (analysis.status == AnalysisStatus.STREAMING) {
                                    val pulse = rememberInfiniteTransition(label = "streamPulse")
                                    val dotAlpha by pulse.animateFloat(
                                        initialValue = 0.28f,
                                        targetValue = 1f,
                                        animationSpec = infiniteRepeatable(
                                            animation = tween(780),
                                            repeatMode = RepeatMode.Reverse,
                                        ),
                                        label = "streamDotAlpha",
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(extColors.brandWarm.copy(alpha = dotAlpha)),
                                        )
                                        Text(
                                            text = "小海獭正在深度解读...",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = extColors.brandWarm,
                                        )
                                    }
                                }
                                val split = remember(analysis.markdown) {
                                    RecordSummaryExtractor.splitCoreSummary(analysis.markdown)
                                }
                                if (split.coreTitle != null && !split.coreBody.isNullOrBlank()) {
                                    // 1:1 对齐 fold-v2-workspace .sticky：暖琥珀柔和渐变便利贴卡
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .animateContentSize(),
                                        shape = RoundedCornerShape(16.dp),
                                        color = Color.Transparent,
                                        border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.34f)),
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    Brush.verticalGradient(
                                                        colors = listOf(
                                                            extColors.brandWarm.copy(alpha = if (extColors.isDark) 0.13f else 0.16f),
                                                            extColors.brandWarm.copy(alpha = if (extColors.isDark) 0.05f else 0.07f),
                                                        ),
                                                    ),
                                                )
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.BookmarkBorder,
                                                        contentDescription = null,
                                                        tint = extColors.brandWarm,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Text(
                                                        text = split.coreTitle,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        color = extColors.brandWarm,
                                                    )
                                                }
                                                val copyInteraction = remember { MutableInteractionSource() }
                                                val copyTint by animateColorAsState(
                                                    targetValue = if (copiedSticky) extColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    animationSpec = tween(160),
                                                    label = "copyStickyTint",
                                                )
                                                Row(
                                                    modifier = Modifier
                                                        .yorozuyaPressScale(copyInteraction, pressedScale = 0.94f)
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .clickable(
                                                            interactionSource = copyInteraction,
                                                            indication = null,
                                                        ) {
                                                            clipboard.setText(AnnotatedString(split.coreBody))
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            copiedSticky = true
                                                        }
                                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    AnimatedContent(
                                                        targetState = copiedSticky,
                                                        transitionSpec = {
                                                            (fadeIn(tween(140)) + scaleIn(initialScale = 0.72f, animationSpec = tween(140))) togetherWith
                                                                (fadeOut(tween(100)) + scaleOut(targetScale = 0.72f, animationSpec = tween(100)))
                                                        },
                                                        label = "copyStickyIcon",
                                                    ) { copied ->
                                                        Icon(
                                                            imageVector = if (copied) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                                                            contentDescription = "复制核心结论",
                                                            tint = copyTint,
                                                            modifier = Modifier.size(13.dp),
                                                        )
                                                    }
                                                    Text(
                                                        text = if (copiedSticky) "已复制" else "复制",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                                        color = copyTint,
                                                    )
                                                }
                                            }
                                            YorozuyaMarkdown(markdown = split.coreBody)
                                        }
                                    }
                                    if (split.restMarkdown.isNotBlank()) {
                                        YorozuyaMarkdown(markdown = split.restMarkdown)
                                    }
                                } else {
                                    YorozuyaMarkdown(markdown = analysis.markdown.ifBlank { "等待输出..." })
                                }
                            }
                        }
                    }
                }

                // 对齐 Anjian flow-detail 原型：可折叠原文逐字稿抽屉（复用端侧实时双语字幕）
                if (transcripts.isNotEmpty()) {
                    val fullTranscript = remember(transcripts) { transcripts.joinToString("\n\n") }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, extColors.hairline),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .yorozuyaClickable(pressedScale = 0.985f, haptic = true) {
                                        transcriptExpanded = !transcriptExpanded
                                    }
                                    .padding(horizontal = spacing.cardPadding, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "原文逐字稿（${transcripts.size} 段实时字幕）",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val arrowRotation by animateFloatAsState(
                                    targetValue = if (transcriptExpanded) 180f else 0f,
                                    animationSpec = tween(180),
                                    label = "transcriptArrowRotation",
                                )
                                Icon(
                                    imageVector = Icons.Outlined.ExpandMore,
                                    contentDescription = if (transcriptExpanded) "收起逐字稿" else "展开逐字稿",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.graphicsLayer { rotationZ = arrowRotation },
                                )
                            }
                            AnimatedVisibility(
                                visible = transcriptExpanded,
                                enter = expandVertically(animationSpec = tween(180)) + fadeIn(animationSpec = tween(160)),
                                exit = shrinkVertically(animationSpec = tween(150)) + fadeOut(animationSpec = tween(120)),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = spacing.cardPadding, end = spacing.cardPadding, bottom = spacing.cardPadding),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    HorizontalDivider(color = extColors.hairline)
                                    Text(
                                        text = fullTranscript,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        val copyTrInteraction = remember { MutableInteractionSource() }
                                        val copyTrTint by animateColorAsState(
                                            targetValue = if (copiedTranscript) extColors.success else extColors.brandWarm,
                                            animationSpec = tween(150),
                                            label = "copyTranscriptTint",
                                        )
                                        Row(
                                            modifier = Modifier
                                                .yorozuyaPressScale(copyTrInteraction, pressedScale = 0.94f)
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable(
                                                    interactionSource = copyTrInteraction,
                                                    indication = null,
                                                ) {
                                                    clipboard.setText(AnnotatedString(fullTranscript))
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    copiedTranscript = true
                                                }
                                                .padding(horizontal = 6.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (copiedTranscript) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                                                contentDescription = null,
                                                tint = copyTrTint,
                                                modifier = Modifier.size(13.dp),
                                            )
                                            Text(
                                                text = if (copiedTranscript) "已复制" else "复制逐字稿",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = copyTrTint,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (latestAnalysis != null) {
                    val messages = record.followUps.filter { it.analysisId == latestAnalysis.id }
                    if (messages.isNotEmpty()) {
                        HorizontalDivider(color = extColors.hairline)
                        messages.forEach { msg ->
                            val isUser = msg.role == FollowUpRole.USER
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = if (isUser) extColors.highlightSurface else extColors.cardSurface,
                                border = BorderStroke(1.dp, extColors.hairline),
                            ) {
                                Column(modifier = Modifier.padding(13.dp)) {
                                    Text(
                                        text = if (isUser) "你" else "小海獭",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isUser) extColors.brandWarm else extColors.success,
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    if (isUser) {
                                        Text(msg.content, style = MaterialTheme.typography.bodyMedium)
                                    } else {
                                        YorozuyaMarkdown(markdown = msg.content)
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
            }

            // 固定底部胶囊追问栏（1:1 对齐 fold-v2-workspace .followup）
            if (latestAnalysis != null) {
                HorizontalDivider(color = extColors.hairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    YorozuyaTextField(
                        value = followUpInput,
                        onValueChange = { followUpInput = it },
                        placeholder = if (audioChunks.isNotEmpty()) {
                            "继续问小海獭关于这段录音的细节..."
                        } else {
                            "继续问小海獭关于这份内容的细节..."
                        },
                        singleLine = true,
                        minHeight = 40.dp,
                        cornerRadius = 999.dp,
                        modifier = Modifier.weight(1f),
                    )
                    val canSend = !isRunning && followUpInput.isNotBlank()
                    val sendInteraction = remember { MutableInteractionSource() }
                    val sendBg by animateColorAsState(
                        targetValue = if (canSend) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                        },
                        animationSpec = tween(150),
                        label = "sendBtnBg",
                    )
                    val sendTint by animateColorAsState(
                        targetValue = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(150),
                        label = "sendBtnTint",
                    )
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .yorozuyaPressScale(sendInteraction, pressedScale = 0.92f, enabled = canSend)
                            .clip(CircleShape)
                            .background(sendBg)
                            .clickable(
                                interactionSource = sendInteraction,
                                indication = null,
                                enabled = canSend,
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val q = followUpInput.trim()
                                followUpInput = ""
                                scope.launch {
                                    isRunning = true
                                    val res = onSendFollowUp(record, latestAnalysis.id, q, null)
                                    actionFeedback = res.exceptionOrNull()?.message
                                    isRunning = false
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ArrowUpward,
                            contentDescription = "发送追问",
                            tint = sendTint,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }

    if (isExpanded && images.isNotEmpty()) {
        Row(modifier = modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight()
                    .padding(spacing.screenPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("原图（${selectedImageIndex + 1}/${images.size}）", style = MaterialTheme.typography.titleSmall)
                val safeIndex = selectedImageIndex.coerceIn(0, images.lastIndex)
                val currentFile = File(mediaRootDir, images[safeIndex].relativePath)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .yorozuyaClickable(pressedScale = 0.985f) { lightboxStartIndex = safeIndex },
                ) {
                    AnimatedContent(
                        targetState = currentFile,
                        transitionSpec = { YorozuyaMotion.panelCrossfade() },
                        modifier = Modifier.fillMaxSize(),
                        label = "detailOriginalImage",
                    ) { file ->
                        AsyncImage(
                            model = file,
                            contentDescription = "原图",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                if (images.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        images.forEachIndexed { idx, item ->
                            val file = File(mediaRootDir, item.relativePath)
                            val thumbBorder by animateColorAsState(
                                targetValue = if (idx == safeIndex) extColors.brandWarm else extColors.hairline,
                                animationSpec = tween(150),
                                label = "detailThumbBorder",
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    width = if (idx == safeIndex) 2.dp else 1.dp,
                                    color = thumbBorder,
                                ),
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                                        selectedImageIndex = idx
                                    },
                            ) {
                                AsyncImage(
                                    model = file,
                                    contentDescription = "图 ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
            VerticalDivider(color = extColors.hairline)
            analysisAndFollowUpColumn(
                Modifier
                    .weight(0.55f)
                    .fillMaxHeight(),
            )
        }
    } else {
        analysisAndFollowUpColumn(modifier.fillMaxSize())
    }

    if (providerPickerOpen && activePreset != null) {
        YorozuyaDialog(
            title = "切换接口重跑",
            subtitle = "选择接口重新解读",
            onDismissRequest = { providerPickerOpen = false },
            scrollableBody = true,
            actions = {
                YorozuyaGhostButton(
                    text = "取消",
                    height = 34.dp,
                    onClick = { providerPickerOpen = false },
                )
            },
        ) {
            providers.forEach { p ->
                YorozuyaDialogOptionRow(
                    title = p.name,
                    subtitle = p.defaultModel,
                    selected = p.isDefault,
                    onClick = {
                        providerPickerOpen = false
                        scope.launch {
                            isRunning = true
                            val res = onRerunAnalysis(record, activePreset, p)
                            actionFeedback = res.exceptionOrNull()?.message
                            isRunning = false
                        }
                    },
                )
            }
        }
    }

    if (presetPickerOpen) {
        YorozuyaDialog(
            title = "换场景预设",
            subtitle = "切换模板并重新解读",
            onDismissRequest = { presetPickerOpen = false },
            scrollableBody = true,
            actions = {
                YorozuyaGhostButton(
                    text = "取消",
                    height = 34.dp,
                    onClick = { presetPickerOpen = false },
                )
            },
        ) {
            presets.forEach { preset ->
                YorozuyaDialogOptionRow(
                    title = preset.title,
                    subtitle = preset.subtitle,
                    selected = preset.id == activePreset?.id,
                    onClick = {
                        presetPickerOpen = false
                        scope.launch {
                            isRunning = true
                            val res = onRerunAnalysis(record, preset, null)
                            actionFeedback = res.exceptionOrNull()?.message
                            isRunning = false
                        }
                    },
                )
            }
        }
    }

    if (manualRenameOpen) {
        var draftTitle by remember(record.id, record.title) { mutableStateOf(record.title) }
        YorozuyaDialog(
            title = "重命名记录",
            onDismissRequest = { manualRenameOpen = false },
            actions = {
                YorozuyaGhostButton(
                    text = "取消",
                    height = 34.dp,
                    onClick = { manualRenameOpen = false },
                )
                YorozuyaIvoryButton(
                    text = "保存",
                    enabled = draftTitle.trim().isNotEmpty(),
                    height = 34.dp,
                    onClick = {
                        onManualRename(record.id, draftTitle.trim())
                        manualRenameOpen = false
                    },
                )
            },
        ) {
            YorozuyaLabeledField(
                label = "标题",
                value = draftTitle,
                onValueChange = { draftTitle = it },
                placeholder = "输入新标题...",
                singleLine = true,
            )
        }
    }

    lightboxStartIndex?.let { startIdx ->
        val lightboxItems = remember(images, mediaRootDir) {
            images.mapIndexed { idx, media ->
                LightboxMediaItem(
                    model = File(mediaRootDir, media.relativePath),
                    label = "${record.title.ifBlank { "记录原图" }} · 第 ${idx + 1} 页",
                )
            }
        }
        val detailFields = remember(record.id, images.size) {
            buildList {
                add(LightboxDetailField("记录标题", record.title.ifBlank { "未命名记录" }))
                add(LightboxDetailField("原图页数", "${images.size} 页"))
            }
        }
        YorozuyaImageLightbox(
            items = lightboxItems,
            initialIndex = startIdx,
            title = record.title.ifBlank { "原图预览" },
            detailFields = detailFields,
            summaryText = latestAnalysis?.markdown.orEmpty(),
            onDismissRequest = { lightboxStartIndex = null },
        )
    }
}

@Composable
private fun ImageStrip(
    images: List<MediaItem>,
    mediaRootDir: File,
    onClickImage: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        images.forEachIndexed { idx, item ->
            val file = File(mediaRootDir, item.relativePath)
            AsyncImage(
                model = file,
                contentDescription = "图 ${idx + 1}",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .yorozuyaClickable(pressedScale = 0.94f) { onClickImage(idx) },
            )
        }
    }
}
