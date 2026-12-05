package dev.yorozuya.app.tools.audio

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.yorozuya.app.core.data.prefs.UserPreferences
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ToolKind
import dev.yorozuya.app.core.speech.ModelInstallState
import dev.yorozuya.app.core.speech.SpeechModelCatalog
import dev.yorozuya.app.core.speech.SpeechModelManager
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.theme.LocalYorozuyaSpacing
import dev.yorozuya.app.core.util.TimeUtil

@Composable
fun AudioToolScreen(
    presets: List<PromptPreset> = emptyList(),
    providers: List<ProviderProfile> = emptyList(),
    isTabletop: Boolean = false,
    preferences: UserPreferences = UserPreferences(),
    speechModelManager: SpeechModelManager? = null,
    onSetLiveSubtitlesEnabled: (Boolean) -> Unit = {},
    onSetLiveTranslateEnabled: (Boolean) -> Unit = {},
    onOpenSpeechModelsSettings: () -> Unit = {},
    onFinishSaveOnly: (String) -> Unit = {},
    onFinishAnalyzeNow: (String, PromptPreset, ProviderProfile?) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current

    val recState by AudioRecordingService.state.collectAsState()
    val modelStates by (speechModelManager?.states?.collectAsState() ?: remember { mutableStateOf(emptyMap()) })

    val activeInstalledModel = remember(preferences.activeAsrModelId, modelStates) {
        val preferred = SpeechModelCatalog.findById(preferences.activeAsrModelId)
        if (preferred != null && modelStates[preferred.id] is ModelInstallState.Installed) {
            preferred
        } else {
            SpeechModelCatalog.selectableAsrModels.firstOrNull {
                modelStates[it.id] is ModelInstallState.Installed
            }
        }
    }

    // 把默认录音预设「通用长录音解读」置顶排第 1 位，避免滑出屏幕看不见选中态（走查 #2）
    val audioPresets = remember(presets) {
        val filtered = presets.filter { ToolKind.AUDIO in it.supportedTools }.ifEmpty { presets }
        val defaultIdx = filtered.indexOfFirst { it.id == "general-long-audio" }
        if (defaultIdx > 0) {
            listOf(filtered[defaultIdx]) + filtered.filterIndexed { i, _ -> i != defaultIdx }
        } else {
            filtered
        }
    }

    var titleInput by remember { mutableStateOf("") }
    var markNoteInput by remember { mutableStateOf("") }
    var selectedPresetId by remember(audioPresets) {
        mutableStateOf(audioPresets.firstOrNull()?.id ?: "general-long-audio")
    }
    var selectedProviderId by remember(providers) {
        mutableStateOf(providers.firstOrNull { it.isDefault }?.id ?: providers.firstOrNull()?.id)
    }
    var permissionNotice by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val micGranted = result[Manifest.permission.RECORD_AUDIO] == true
        if (micGranted) {
            permissionNotice = null
            AudioRecordingService.start(context, titleInput, selectedPresetId)
        } else {
            permissionNotice = "需要麦克风权限才能开始录音"
        }
    }

    fun requestStartRecording() {
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isEmpty()) {
            permissionNotice = null
            AudioRecordingService.start(context, titleInput, selectedPresetId)
        } else {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    val isActive = recState.phase == RecordingPhase.RECORDING || recState.phase == RecordingPhase.PAUSED

    // 半折 Tabletop Mode：上半屏显示实时字幕 + 计时波形，下半屏放大操作按钮
    if (isTabletop && isActive) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(spacing.screenPadding),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (recState.liveSubtitlesActive) "桌面同传中" else "桌面录音中",
                        style = MaterialTheme.typography.titleMedium,
                        color = extColors.recording,
                    )
                    Text(
                        text = TimeUtil.formatDurationMs(recState.elapsedMs),
                        fontSize = 26.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                AudioLevelMeter(level = recState.amplitudeLevel)
                if (recState.liveSubtitlesActive) {
                    LiveSubtitleFeed(
                        subtitles = recState.subtitles,
                        partialTranscript = recState.partialTranscript,
                        modelTitle = recState.activeAsrModelTitle,
                        translateEnabled = recState.liveTranslateEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (recState.savedChunkCount > 0) {
                            Text("已存 ${recState.savedChunkCount} 段", style = MaterialTheme.typography.bodySmall, color = extColors.success)
                        }
                        recState.marks.forEach { mk ->
                            Text(
                                text = "• [${TimeUtil.formatDurationMs(mk.offsetMs)}] ${mk.label ?: "重点"}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = extColors.hairline)

            Column(
                modifier = Modifier
                    .weight(0.75f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = {
                            AudioRecordingService.sendAction(
                                context,
                                AudioRecordingService.ACTION_MARK,
                                markNoteInput.ifBlank { null },
                            )
                            markNoteInput = ""
                        },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 60.dp),
                    ) {
                        Icon(Icons.Outlined.BookmarkAdd, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("标重点")
                    }
                    OutlinedButton(
                        onClick = {
                            val act = if (recState.phase == RecordingPhase.PAUSED) {
                                AudioRecordingService.ACTION_RESUME
                            } else {
                                AudioRecordingService.ACTION_PAUSE
                            }
                            AudioRecordingService.sendAction(context, act)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 60.dp),
                    ) {
                        Icon(
                            if (recState.phase == RecordingPhase.PAUSED) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (recState.phase == RecordingPhase.PAUSED) "继续" else "暂停")
                    }
                    Button(
                        onClick = { AudioRecordingService.sendAction(context, AudioRecordingService.ACTION_STOP) },
                        colors = ButtonDefaults.buttonColors(containerColor = extColors.recording, contentColor = Color.White),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 60.dp),
                    ) {
                        Icon(Icons.Outlined.Stop, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("停止")
                    }
                }
            }
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(spacing.screenPadding),
        verticalArrangement = Arrangement.spacedBy(spacing.itemGap),
    ) {
        Text(
            text = "长录音与实时字幕",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = "每 4 分钟自动分段保存，支持端侧离线听写与双语实时字幕",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                width = 1.dp,
                color = if (recState.phase == RecordingPhase.RECORDING) extColors.recording else extColors.hairline,
            ),
        ) {
            Column(
                modifier = Modifier.padding(spacing.cardPadding),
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
                        if (recState.phase == RecordingPhase.RECORDING) {
                            val pulseTransition = rememberInfiniteTransition(label = "recDot")
                            val dotAlpha by pulseTransition.animateFloat(
                                initialValue = 0.35f,
                                targetValue = 1f,
                                animationSpec = infiniteRepeatable(
                                    animation = tween(850),
                                    repeatMode = RepeatMode.Reverse,
                                ),
                                label = "recDotAlpha",
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(extColors.recording.copy(alpha = dotAlpha)),
                            )
                        }
                        Text(
                            text = when (recState.phase) {
                                RecordingPhase.IDLE -> "就绪"
                                RecordingPhase.RECORDING -> if (recState.liveSubtitlesActive) "实时同传中" else "录音中"
                                RecordingPhase.PAUSED -> "❚❚ 已暂停"
                                RecordingPhase.STOPPED_AWAITING_ACTION -> "✓ 已保存"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = when (recState.phase) {
                                RecordingPhase.RECORDING -> extColors.recording
                                RecordingPhase.STOPPED_AWAITING_ACTION -> extColors.success
                                else -> extColors.brandWarm
                            },
                        )
                    }
                    if (recState.savedChunkCount > 0) {
                        Text(
                            text = "已存 ${recState.savedChunkCount} 段",
                            style = MaterialTheme.typography.labelMedium,
                            color = extColors.success,
                        )
                    }
                }
                Text(
                    text = TimeUtil.formatDurationMs(recState.elapsedMs),
                    fontSize = 34.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (recState.phase == RecordingPhase.RECORDING) {
                    AudioLevelMeter(level = recState.amplitudeLevel)
                }
            }
        }

        permissionNotice?.let { msg ->
            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        recState.errorMessage?.let { msg ->
            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        recState.liveSubtitleNotice?.let { msg ->
            Text(msg, style = MaterialTheme.typography.bodySmall, color = extColors.brandWarm)
        }

        when (recState.phase) {
            RecordingPhase.IDLE -> {
                // 实时字幕配置摘要卡片
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, extColors.hairline),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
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
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    Icons.Outlined.Subtitles,
                                    contentDescription = null,
                                    tint = extColors.brandWarm,
                                )
                                Column {
                                    Text("实时字幕与翻译", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = if (activeInstalledModel != null) {
                                            "离线模型：${activeInstalledModel.title}"
                                        } else {
                                            "尚未下载离线语音模型，下载后即可边录边出字幕"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (activeInstalledModel != null) {
                                Switch(
                                    checked = preferences.liveSubtitlesEnabled,
                                    onCheckedChange = onSetLiveSubtitlesEnabled,
                                )
                            }
                        }

                        if (activeInstalledModel == null) {
                            OutlinedButton(
                                onClick = onOpenSpeechModelsSettings,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.Download, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("去设置页按需下载离线语音模型")
                            }
                        } else if (preferences.liveSubtitlesEnabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilterChip(
                                    selected = preferences.liveTranslateEnabled,
                                    onClick = { onSetLiveTranslateEnabled(!preferences.liveTranslateEnabled) },
                                    label = {
                                        Text(
                                            if (preferences.liveTranslateEnabled) "✓ 联网实时翻中文" else "仅显示原文字幕",
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    },
                                )
                                TextButton(onClick = onOpenSpeechModelsSettings) {
                                    Text("切换模型")
                                }
                            }
                        }
                    }
                }

                Text("场景预设", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    audioPresets.forEach { preset ->
                        FilterChip(
                            selected = selectedPresetId == preset.id,
                            onClick = { selectedPresetId = preset.id },
                            label = { Text(preset.title) },
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                        )
                    }
                }

                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = { Text("标题（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    onClick = { requestStartRecording() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = extColors.recording,
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp),
                ) {
                    Icon(Icons.Outlined.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (activeInstalledModel != null && preferences.liveSubtitlesEnabled) {
                            "开始实时同传录音"
                        } else {
                            "开始录音"
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }

            RecordingPhase.RECORDING, RecordingPhase.PAUSED -> {
                if (recState.liveSubtitlesActive) {
                    LiveSubtitleFeed(
                        subtitles = recState.subtitles,
                        partialTranscript = recState.partialTranscript,
                        modelTitle = recState.activeAsrModelTitle,
                        translateEnabled = recState.liveTranslateEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 200.dp, max = 340.dp),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = markNoteInput,
                        onValueChange = { markNoteInput = it },
                        placeholder = { Text("重点备注（留空自动引用最近字幕）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            AudioRecordingService.sendAction(
                                context,
                                AudioRecordingService.ACTION_MARK,
                                markNoteInput.ifBlank { null },
                            )
                            markNoteInput = ""
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 52.dp),
                    ) {
                        Icon(Icons.Outlined.BookmarkAdd, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("标重点")
                    }
                }

                if (recState.marks.isNotEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, extColors.hairline),
                    ) {
                        Column(
                            modifier = Modifier.padding(spacing.cardPadding),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("重点标记（${recState.marks.size}）", style = MaterialTheme.typography.titleSmall, color = extColors.brandWarm)
                            recState.marks.forEach { mk ->
                                Text(
                                    text = "• [${TimeUtil.formatDurationMs(mk.offsetMs)}] ${mk.label ?: "重点"}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val act = if (recState.phase == RecordingPhase.PAUSED) {
                                AudioRecordingService.ACTION_RESUME
                            } else {
                                AudioRecordingService.ACTION_PAUSE
                            }
                            AudioRecordingService.sendAction(context, act)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 52.dp),
                    ) {
                        Icon(
                            if (recState.phase == RecordingPhase.PAUSED) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (recState.phase == RecordingPhase.PAUSED) "继续" else "暂停")
                    }
                    Button(
                        onClick = { AudioRecordingService.sendAction(context, AudioRecordingService.ACTION_STOP) },
                        colors = ButtonDefaults.buttonColors(containerColor = extColors.recording, contentColor = Color.White),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 52.dp),
                    ) {
                        Icon(Icons.Outlined.Stop, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("停止")
                    }
                }
            }

            RecordingPhase.STOPPED_AWAITING_ACTION -> {
                val finishedId = recState.recordId
                val preset = audioPresets.firstOrNull { it.id == recState.promptPresetId }
                    ?: audioPresets.firstOrNull()
                val provider = providers.firstOrNull { it.id == selectedProviderId }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = extColors.highlightSurface,
                    border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.35f)),
                ) {
                    Column(
                        modifier = Modifier.padding(spacing.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val subSummary = if (recState.subtitles.isNotEmpty()) {
                            " · 已录得 ${recState.subtitles.size} 条实时字幕"
                        } else {
                            ""
                        }
                        Text(
                            text = "已保存 ${recState.savedChunkCount} 段录音$subSummary",
                            style = MaterialTheme.typography.titleSmall,
                            color = extColors.brandWarm,
                        )
                        if (providers.size >= 2) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                providers.forEach { p ->
                                    FilterChip(
                                        selected = selectedProviderId == p.id,
                                        onClick = { selectedProviderId = p.id },
                                        label = { Text(p.name, style = MaterialTheme.typography.labelSmall) },
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (finishedId != null) onFinishSaveOnly(finishedId)
                                    AudioRecordingService.resetToIdle()
                                    titleInput = ""
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(Icons.Outlined.Save, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("仅保存")
                            }
                            Button(
                                enabled = finishedId != null && preset != null,
                                onClick = {
                                    if (finishedId != null && preset != null) {
                                        onFinishAnalyzeNow(finishedId, preset, provider)
                                    }
                                    AudioRecordingService.resetToIdle()
                                    titleInput = ""
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("立即解读")
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun LiveSubtitleFeed(
    subtitles: List<LiveSubtitleLine>,
    partialTranscript: String,
    modelTitle: String?,
    translateEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val scrollState = rememberScrollState()

    LaunchedEffect(subtitles.size, subtitles.lastOrNull()?.translatedText, partialTranscript) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "实时双语字幕",
                    style = MaterialTheme.typography.titleSmall,
                    color = extColors.brandWarm,
                )
                Text(
                    text = buildString {
                        if (!modelTitle.isNullOrBlank()) append(modelTitle)
                        if (translateEnabled) append(" · 实时翻中文")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = extColors.hairline)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (subtitles.isEmpty() && partialTranscript.isBlank()) {
                    Text(
                        text = "正在聆听，说话后将实时显示原文与中文译文...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                subtitles.forEach { line ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "[${TimeUtil.formatDurationMs(line.offsetMs)}] ${line.sourceText}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        when {
                            line.translatedText.isNotBlank() -> {
                                Text(
                                    text = line.translatedText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            line.status == SubtitleTranslateStatus.TRANSLATING -> {
                                Text(
                                    text = "翻译中...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extColors.brandWarm,
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = partialTranscript.isNotBlank(),
                    enter = fadeIn(animationSpec = tween(150)),
                    exit = fadeOut(animationSpec = tween(120)),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = extColors.highlightSurface,
                    ) {
                        Text(
                            text = "… $partialTranscript",
                            style = MaterialTheme.typography.bodyMedium,
                            color = extColors.brandWarm,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioLevelMeter(level: Float) {
    val extColors = LocalYorozuyaColors.current
    val animatedLevel by animateFloatAsState(
        targetValue = level.coerceIn(0.05f, 1f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "audioLevelMeter",
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("收音", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedLevel)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (animatedLevel > 0.75f) extColors.recording else extColors.brandWarm),
            )
        }
    }
}
