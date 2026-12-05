package dev.yorozuya.app.ui.detail

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yorozuya.app.core.model.AnalysisStatus
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.FollowUpRole
import dev.yorozuya.app.core.model.MediaItem
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.RecordStatus
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.theme.LocalYorozuyaSpacing
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.ui.components.YorozuyaMarkdown
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordDetailPane(
    record: CaptureRecord,
    mediaRootDir: File,
    presets: List<PromptPreset>,
    providers: List<ProviderProfile>,
    isExpanded: Boolean,
    onRerunAnalysis: suspend (CaptureRecord, PromptPreset, ProviderProfile?) -> Result<Unit>,
    onSendFollowUp: suspend (CaptureRecord, String, String, ProviderProfile?) -> Result<Unit>,
    onDeleteRecord: (String) -> Unit,
    audioPlaybackSlot: (@Composable (CaptureRecord) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    val images = remember(record.mediaItems) {
        record.mediaItems.filter { it.kind == MediaKind.IMAGE }
    }
    val latestAnalysis = record.analyses.firstOrNull()

    var selectedImageIndex by remember(record.id) { mutableIntStateOf(0) }
    var zoomedImageFile by remember { mutableStateOf<File?>(null) }
    var providerMenuExpanded by remember { mutableStateOf(false) }
    var presetMenuExpanded by remember { mutableStateOf(false) }
    var followUpInput by remember { mutableStateOf("") }
    var actionFeedback by remember { mutableStateOf<String?>(null) }
    var isRunning by remember { mutableStateOf(false) }

    val activePreset = presets.firstOrNull { it.id == (latestAnalysis?.promptPresetId ?: record.promptPresetId) }
        ?: presets.firstOrNull()

    fun shareRecordText() {
        val text = buildString {
            appendLine("# ${record.title}")
            appendLine()
            if (latestAnalysis != null && latestAnalysis.markdown.isNotBlank()) {
                appendLine(latestAnalysis.markdown)
            } else {
                appendLine("（尚未生成 AI 解读，原始媒体文件共 ${record.mediaItems.size} 个）")
            }
            if (record.followUps.isNotEmpty()) {
                appendLine("\n---\n### 追问记录")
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
        context.startActivity(Intent.createChooser(intent, "分享万事屋记录"))
    }

    val analysisAndFollowUpColumn: @Composable (Modifier) -> Unit = { colMod ->
        Column(
            modifier = colMod
                .verticalScroll(rememberScrollState())
                .padding(spacing.screenPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.itemGap),
        ) {
            // 标题与操作栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(record.title, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = buildString {
                            append("媒体 ${record.mediaItems.size} 个")
                            if (record.marks.isNotEmpty()) append(" · 重点 ${record.marks.size} 处")
                            latestAnalysis?.let { append(" · 模型 ${it.model}") }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row {
                    IconButton(
                        onClick = { shareRecordText() },
                        modifier = Modifier.defaultMinSize(48.dp, 48.dp),
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = "分享导出")
                    }
                    IconButton(
                        onClick = { onDeleteRecord(record.id) },
                        modifier = Modifier.defaultMinSize(48.dp, 48.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = "删除记录",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            // 音频回放插槽（M3 注入 Media3 倍速播放器 + Mark 跳转）
            audioPlaybackSlot?.invoke(record)

            // 非 Expanded 模式下把原图缩略图放顶部方便点击放大
            if (!isExpanded && images.isNotEmpty()) {
                ImageStrip(
                    images = images,
                    mediaRootDir = mediaRootDir,
                    onClickImage = { zoomedImageFile = it },
                )
            }

            // 快捷重跑 / 换源 / 换预设工具条
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activePreset != null) {
                    Button(
                        enabled = !isRunning,
                        onClick = {
                            scope.launch {
                                isRunning = true
                                actionFeedback = "正在发起流式解读..."
                                val res = onRerunAnalysis(record, activePreset, null)
                                actionFeedback = res.exceptionOrNull()?.message
                                isRunning = false
                            }
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    ) {
                        Icon(
                            if (latestAnalysis == null) Icons.Outlined.AutoAwesome else Icons.Outlined.Refresh,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (latestAnalysis == null) "立即解读" else "重新解读")
                    }
                }

                if (providers.isNotEmpty() && activePreset != null) {
                    Box {
                        OutlinedButton(
                            enabled = !isRunning,
                            onClick = { providerMenuExpanded = true },
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                        ) {
                            Text("切源重跑")
                        }
                        DropdownMenu(
                            expanded = providerMenuExpanded,
                            onDismissRequest = { providerMenuExpanded = false },
                        ) {
                            providers.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("${p.name} (${p.defaultModel})") },
                                    onClick = {
                                        providerMenuExpanded = false
                                        scope.launch {
                                            isRunning = true
                                            actionFeedback = "切换至 ${p.name} 重跑中..."
                                            val res = onRerunAnalysis(record, activePreset, p)
                                            actionFeedback = res.exceptionOrNull()?.message
                                            isRunning = false
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                if (presets.isNotEmpty()) {
                    Box {
                        OutlinedButton(
                            enabled = !isRunning,
                            onClick = { presetMenuExpanded = true },
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                        ) {
                            Text("换场景预设")
                        }
                        DropdownMenu(
                            expanded = presetMenuExpanded,
                            onDismissRequest = { presetMenuExpanded = false },
                        ) {
                            presets.forEach { preset ->
                                DropdownMenuItem(
                                    text = { Text(preset.title) },
                                    onClick = {
                                        presetMenuExpanded = false
                                        scope.launch {
                                            isRunning = true
                                            actionFeedback = "使用「${preset.title}」解读中..."
                                            val res = onRerunAnalysis(record, preset, null)
                                            actionFeedback = res.exceptionOrNull()?.message
                                            isRunning = false
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Mark 标重点一览
            if (record.marks.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, extColors.hairline),
                ) {
                    Column(
                        modifier = Modifier.padding(spacing.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("录音重点标记（${record.marks.size}）", style = MaterialTheme.typography.titleSmall, color = extColors.brandWarm)
                        record.marks.forEach { m ->
                            Text(
                                text = "• [${TimeUtil.formatDurationMs(m.offsetMs)}] ${m.label ?: "重点标记"}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            actionFeedback?.let { msg ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = extColors.highlightSurface,
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (msg.contains("失败") || msg.contains("错误") || msg.contains("HTTP")) {
                            MaterialTheme.colorScheme.error
                        } else {
                            extColors.brandWarm
                        },
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            // 解读内容区
            when {
                latestAnalysis == null -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, extColors.hairline),
                    ) {
                        Text(
                            text = if (record.status == RecordStatus.PENDING) {
                                "原始资料已安全存在本地（断网无忧）。有网后点击上方「立即解读」即可开始分析。"
                            } else {
                                "暂无解读结果，可点击上方按钮发起解读。"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(spacing.cardPadding),
                        )
                    }
                }
                latestAnalysis.status == AnalysisStatus.FAILED -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                    ) {
                        Column(
                            modifier = Modifier.padding(spacing.cardPadding),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "解读失败（原始资料已安全保存在本地，可随时重试或切源重跑）",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = latestAnalysis.errorMessage ?: "未知错误",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (latestAnalysis.markdown.isNotBlank()) {
                        YorozuyaMarkdown(markdown = latestAnalysis.markdown)
                    }
                }
                else -> {
                    if (latestAnalysis.status == AnalysisStatus.STREAMING) {
                        Text(
                            text = "● 流式生成中...",
                            style = MaterialTheme.typography.labelMedium,
                            color = extColors.brandWarm,
                        )
                    }
                    YorozuyaMarkdown(
                        markdown = latestAnalysis.markdown.ifBlank { "正在等待模型首字输出..." },
                    )
                }
            }

            // 多轮追问区
            if (latestAnalysis != null) {
                HorizontalDivider(color = extColors.hairline)
                Text("继续追问", style = MaterialTheme.typography.titleSmall)
                val messages = record.followUps.filter { it.analysisId == latestAnalysis.id }
                messages.forEach { msg ->
                    val isUser = msg.role == FollowUpRole.USER
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = if (isUser) extColors.highlightSurface else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, extColors.hairline),
                    ) {
                        Column(modifier = Modifier.padding(spacing.cardPadding)) {
                            Text(
                                text = if (isUser) "你" else "万事屋助手",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isUser) extColors.brandWarm else extColors.success,
                            )
                            Spacer(Modifier.height(2.dp))
                            if (isUser) {
                                Text(msg.content, style = MaterialTheme.typography.bodyMedium)
                            } else {
                                YorozuyaMarkdown(markdown = msg.content)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = followUpInput,
                        onValueChange = { followUpInput = it },
                        placeholder = { Text("追问细节（如：能用信用卡交吗？）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = !isRunning && followUpInput.isNotBlank(),
                        onClick = {
                            val q = followUpInput.trim()
                            followUpInput = ""
                            scope.launch {
                                isRunning = true
                                val res = onSendFollowUp(record, latestAnalysis.id, q, null)
                                actionFeedback = res.exceptionOrNull()?.message
                                isRunning = false
                            }
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "发送追问")
                    }
                }
            }

            Spacer(Modifier.height(36.dp))
        }
    }

    // Expanded 三栏模式下，如果包含图片则右侧自动再拆「原图对照 + 解读追问」双列
    if (isExpanded && images.isNotEmpty()) {
        Row(modifier = modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight()
                    .padding(spacing.screenPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("原图对照（${selectedImageIndex + 1}/${images.size}）", style = MaterialTheme.typography.titleSmall)
                val safeIndex = selectedImageIndex.coerceIn(0, images.lastIndex)
                val currentFile = File(mediaRootDir, images[safeIndex].relativePath)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { zoomedImageFile = currentFile },
                ) {
                    AsyncImage(
                        model = currentFile,
                        contentDescription = "原图预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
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
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    width = if (idx == safeIndex) 2.dp else 1.dp,
                                    color = if (idx == safeIndex) extColors.brandWarm else extColors.hairline,
                                ),
                                modifier = Modifier
                                    .size(56.dp)
                                    .clickable { selectedImageIndex = idx },
                            ) {
                                AsyncImage(
                                    model = file,
                                    contentDescription = "第 ${idx + 1} 张",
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

    zoomedImageFile?.let { file ->
        AlertDialog(
            onDismissRequest = { zoomedImageFile = null },
            title = { Text("原图查看") },
            text = {
                AsyncImage(
                    model = file,
                    contentDescription = "原图大图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp),
                )
            },
            confirmButton = {
                TextButton(onClick = { zoomedImageFile = null }) { Text("关闭") }
            },
        )
    }
}

@Composable
private fun ImageStrip(
    images: List<MediaItem>,
    mediaRootDir: File,
    onClickImage: (File) -> Unit,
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
                contentDescription = "图片 ${idx + 1}",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onClickImage(file) },
            )
        }
    }
}
