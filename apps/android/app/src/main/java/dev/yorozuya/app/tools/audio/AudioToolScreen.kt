package dev.yorozuya.app.tools.audio

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.mlkit.nl.translate.TranslateLanguage
import dev.yorozuya.app.R
import dev.yorozuya.app.core.data.prefs.LiveTranslateMode
import dev.yorozuya.app.core.data.prefs.UserPreferences
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ToolKind
import dev.yorozuya.app.core.speech.ModelInstallState
import dev.yorozuya.app.core.speech.SpeechModelCatalog
import dev.yorozuya.app.core.speech.SpeechModelManager
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.theme.LocalYorozuyaSpacing
import dev.yorozuya.app.core.translate.LocalTranslateEngine
import dev.yorozuya.app.core.translate.OfflinePackStatus
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.ui.components.YorozuyaCard
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaSectionLabel
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import dev.yorozuya.app.ui.components.YorozuyaStatusPill
import dev.yorozuya.app.ui.components.YorozuyaMotion
import dev.yorozuya.app.ui.components.YorozuyaSwitch
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import dev.yorozuya.app.ui.components.yorozuyaPressScale
import kotlinx.coroutines.launch

@Composable
fun AudioToolScreen(
    presets: List<PromptPreset> = emptyList(),
    providers: List<ProviderProfile> = emptyList(),
    isTabletop: Boolean = false,
    preferences: UserPreferences = UserPreferences(),
    speechModelManager: SpeechModelManager? = null,
    localTranslateEngine: LocalTranslateEngine? = null,
    onSetLiveSubtitlesEnabled: (Boolean) -> Unit = {},
    onSetLiveTranslateEnabled: (Boolean) -> Unit = {},
    onSetLiveTranslateMode: (LiveTranslateMode) -> Unit = {},
    onOpenSpeechModelsSettings: () -> Unit = {},
    onFinishSaveOnly: (String) -> Unit = {},
    onFinishAnalyzeNow: (String, PromptPreset, ProviderProfile?) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    val recState by AudioRecordingService.state.collectAsState()
    val modelStates by (speechModelManager?.states?.collectAsState() ?: remember { mutableStateOf(emptyMap()) })
    val packStatus by (localTranslateEngine?.packStatus?.collectAsState()
        ?: remember { mutableStateOf(OfflinePackStatus()) })
    LaunchedEffect(localTranslateEngine) {
        localTranslateEngine?.refreshDownloadedModels()
    }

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
    var showKeepAliveDialog by remember { mutableStateOf(false) }
    var pendingStartAfterKeepAlive by remember { mutableStateOf(false) }
    var promptedKeepAliveThisSession by remember { mutableStateOf(false) }

    val keepAliveDismissed by RecordingKeepAliveHelper.promptDismissed.collectAsState()
    val displayMode by RecordingKeepAliveHelper.displayMode.collectAsState()
    val autoStartDone by RecordingKeepAliveHelper.autoStartConfirmed.collectAsState()
    var keepAliveStatus by remember(displayMode, autoStartDone) {
        mutableStateOf(RecordingKeepAliveHelper.inspectStatus(context))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                keepAliveStatus = RecordingKeepAliveHelper.inspectStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val activePresetTitle = remember(selectedPresetId, audioPresets) {
        audioPresets.firstOrNull { it.id == selectedPresetId }?.title ?: "通用长录音解读"
    }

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

    fun launchRecordingNow() {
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

    fun requestStartRecording() {
        val latest = RecordingKeepAliveHelper.inspectStatus(context)
        keepAliveStatus = latest
        // 首次录音若未放行电池优化且用户未点「不再提醒」，温和提示一次防中断设置（可一键跳过或不再提醒）
        if (!keepAliveDismissed && !latest.batteryIgnored && !promptedKeepAliveThisSession) {
            promptedKeepAliveThisSession = true
            pendingStartAfterKeepAlive = true
            showKeepAliveDialog = true
            return
        }
        launchRecordingNow()
    }

    if (showKeepAliveDialog) {
        RecordingKeepAliveDialog(
            onDismiss = {
                val shouldStart = pendingStartAfterKeepAlive
                pendingStartAfterKeepAlive = false
                showKeepAliveDialog = false
                keepAliveStatus = RecordingKeepAliveHelper.inspectStatus(context)
                if (shouldStart) launchRecordingNow()
            },
            primaryButtonText = if (pendingStartAfterKeepAlive) "继续开始录音" else "完成",
            onPrimaryAction = {
                val shouldStart = pendingStartAfterKeepAlive
                pendingStartAfterKeepAlive = false
                showKeepAliveDialog = false
                keepAliveStatus = RecordingKeepAliveHelper.inspectStatus(context)
                if (shouldStart) launchRecordingNow()
            },
            showDismissForever = !keepAliveDismissed || pendingStartAfterKeepAlive,
        )
    }

    val isActive = recState.phase == RecordingPhase.RECORDING || recState.phase == RecordingPhase.PAUSED

    // 半折 Tabletop Mode：上半屏显示实时字幕 + 计时波形，下半屏放大操作按钮
    if (isTabletop && isActive) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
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
                        fontSize = 28.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                AudioLevelMeter(level = recState.amplitudeLevel)
                if (recState.liveSubtitlesActive) {
                    LiveSubtitleFeed(
                        subtitles = recState.subtitles,
                        partialTranscript = recState.partialTranscript,
                        partialTranslatedText = recState.partialTranslatedText,
                        modelTitle = recState.activeAsrModelTitle,
                        translateEnabled = recState.liveTranslateEnabled,
                        translateMode = recState.liveTranslateMode,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                }
            }
            HorizontalDivider(color = extColors.hairline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                YorozuyaIvoryButton(
                    text = "标重点",
                    icon = Icons.Outlined.BookmarkAdd,
                    pill = false,
                    height = 52.dp,
                    onClick = {
                        AudioRecordingService.sendAction(
                            context,
                            AudioRecordingService.ACTION_MARK,
                            markNoteInput.ifBlank { null },
                        )
                        markNoteInput = ""
                    },
                    modifier = Modifier.weight(1f),
                )
                YorozuyaGhostButton(
                    text = if (recState.phase == RecordingPhase.PAUSED) "继续" else "暂停",
                    icon = if (recState.phase == RecordingPhase.PAUSED) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                    height = 52.dp,
                    cornerRadius = 13.dp,
                    containerColor = extColors.cardSurface,
                    onClick = {
                        val act = if (recState.phase == RecordingPhase.PAUSED) {
                            AudioRecordingService.ACTION_RESUME
                        } else {
                            AudioRecordingService.ACTION_PAUSE
                        }
                        AudioRecordingService.sendAction(context, act)
                    },
                    modifier = Modifier.weight(1f),
                )
                YorozuyaIvoryButton(
                    text = "停止",
                    icon = Icons.Outlined.Stop,
                    pill = false,
                    height = 52.dp,
                    containerColor = extColors.recording,
                    contentColor = Color(0xFFFFF9F5),
                    onClick = { AudioRecordingService.sendAction(context, AudioRecordingService.ACTION_STOP) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        return
    }

    // 复用：左栏稳录中控模块（1:1 对齐 fold-v2-recording .left）
    val studioRecorderPane: @Composable (Modifier, Boolean, androidx.compose.ui.unit.Dp) -> Unit = { paneMod, scrollable, minFillHeight ->
        Column(
            modifier = paneMod
                .background(MaterialTheme.colorScheme.background)
                .then(
                    if (scrollable) {
                        Modifier
                            .verticalScroll(rememberScrollState())
                            .heightIn(min = minFillHeight)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 顶部场景名 + 保活状态药丸
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = activePresetTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                if (!keepAliveDismissed && !keepAliveStatus.allReady) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = extColors.warning.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, extColors.warning.copy(alpha = 0.34f)),
                        modifier = Modifier.yorozuyaClickable(pressedScale = 0.96f) {
                            pendingStartAfterKeepAlive = false
                            showKeepAliveDialog = true
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(extColors.warning),
                            )
                            Text(
                                text = "保活 ${keepAliveStatus.readyCount}/${keepAliveStatus.totalCount}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = extColors.warning,
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                }
                val pillBg by animateColorAsState(
                    targetValue = when (recState.phase) {
                        RecordingPhase.RECORDING -> extColors.recording.copy(alpha = 0.14f)
                        RecordingPhase.STOPPED_AWAITING_ACTION -> extColors.success.copy(alpha = 0.14f)
                        else -> extColors.cardSurface
                    },
                    animationSpec = tween(180),
                    label = "recPillBg",
                )
                val pillBorder by animateColorAsState(
                    targetValue = when (recState.phase) {
                        RecordingPhase.RECORDING -> extColors.recording.copy(alpha = 0.36f)
                        RecordingPhase.STOPPED_AWAITING_ACTION -> extColors.success.copy(alpha = 0.36f)
                        else -> extColors.hairline
                    },
                    animationSpec = tween(180),
                    label = "recPillBorder",
                )
                val pillTextColor by animateColorAsState(
                    targetValue = when (recState.phase) {
                        RecordingPhase.RECORDING -> extColors.recording
                        RecordingPhase.STOPPED_AWAITING_ACTION -> extColors.success
                        else -> extColors.brandWarm
                    },
                    animationSpec = tween(180),
                    label = "recPillText",
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = pillBg,
                    border = BorderStroke(1.dp, pillBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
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
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(extColors.recording.copy(alpha = dotAlpha)),
                            )
                        }
                        Text(
                            text = when (recState.phase) {
                                RecordingPhase.IDLE -> "就绪"
                                RecordingPhase.RECORDING -> if (recState.liveSubtitlesActive) "同传中" else "录音中"
                                RecordingPhase.PAUSED -> "已暂停"
                                RecordingPhase.STOPPED_AWAITING_ACTION -> "已保存"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = pillTextColor,
                        )
                    }
                }
            }

            // 中部海獭 + 46sp 等宽大计时 + 9 柱对称声波
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.otter_avatar),
                    contentDescription = "小海獭录音助手",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(66.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .border(1.dp, extColors.brandWarm.copy(alpha = 0.35f), RoundedCornerShape(20.dp)),
                )
                Text(
                    text = TimeUtil.formatDurationMs(recState.elapsedMs),
                    fontSize = 44.sp,
                    fontWeight = FontWeight.Light,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                SymmetricWaveform(
                    level = if (recState.phase == RecordingPhase.RECORDING) recState.amplitudeLevel else 0.14f,
                    active = recState.phase == RecordingPhase.RECORDING,
                )
            }

            // 中下部：标记重点 + 防丢切片卡 / 标题输入
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                permissionNotice?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                recState.errorMessage?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                recState.liveSubtitleNotice?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.labelSmall, color = extColors.brandWarm)
                }

                if (isActive) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(extColors.cardSurface)
                            .border(1.dp, extColors.brandWarm.copy(alpha = 0.32f), RoundedCornerShape(12.dp))
                            .yorozuyaClickable(pressedScale = 0.96f, haptic = true) {
                                AudioRecordingService.sendAction(
                                    context,
                                    AudioRecordingService.ACTION_MARK,
                                    markNoteInput.ifBlank { null },
                                )
                                markNoteInput = ""
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            Icons.Outlined.BookmarkAdd,
                            contentDescription = null,
                            tint = extColors.brandWarm,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "标重点 (+${TimeUtil.formatDurationMs(recState.elapsedMs)})",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = extColors.brandWarm,
                        )
                    }

                    // 2 列防丢切片网格（1:1 对齐 fold-v2-recording .chunks）
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = extColors.inputSurface,
                        border = BorderStroke(1.dp, extColors.hairline),
                    ) {
                        Column(
                            modifier = Modifier.padding(11.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "自动分段保存",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "已保存 ${recState.savedChunkCount} 段",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extColors.success,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (recState.savedChunkCount > 0) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(MaterialTheme.colorScheme.background)
                                            .border(1.dp, extColors.success.copy(alpha = 0.3f), RoundedCornerShape(9.dp))
                                            .padding(horizontal = 9.dp, vertical = 7.dp),
                                    ) {
                                        Text(
                                            text = "第 ${recState.savedChunkCount} 段",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        )
                                        Text(
                                            text = "已保存",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = extColors.success,
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(MaterialTheme.colorScheme.background)
                                        .border(1.dp, extColors.hairline, RoundedCornerShape(9.dp))
                                        .padding(horizontal = 9.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = "第 ${recState.savedChunkCount + 1} 段",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                    Text(
                                        text = if (recState.phase == RecordingPhase.PAUSED) "已暂停" else "录制中",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = extColors.brandWarm,
                                    )
                                }
                            }
                        }
                    }
                } else if (recState.phase == RecordingPhase.IDLE) {
                    YorozuyaTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        placeholder = "录音标题（可选）",
                        singleLine = true,
                        minHeight = 40.dp,
                    )
                }

                // 底部主操作按钮组
                when (recState.phase) {
                    RecordingPhase.IDLE -> {
                        YorozuyaIvoryButton(
                            text = if (activeInstalledModel != null && preferences.liveSubtitlesEnabled) {
                                "开始同传录音"
                            } else {
                                "开始录音"
                            },
                            icon = Icons.Outlined.Mic,
                            pill = false,
                            height = 46.dp,
                            containerColor = extColors.recording,
                            contentColor = Color(0xFFFFF9F5),
                            onClick = { requestStartRecording() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    RecordingPhase.RECORDING, RecordingPhase.PAUSED -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            YorozuyaGhostButton(
                                text = if (recState.phase == RecordingPhase.PAUSED) "继续" else "暂停",
                                icon = if (recState.phase == RecordingPhase.PAUSED) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                height = 40.dp,
                                cornerRadius = 11.dp,
                                containerColor = extColors.cardSurface,
                                onClick = {
                                    val act = if (recState.phase == RecordingPhase.PAUSED) {
                                        AudioRecordingService.ACTION_RESUME
                                    } else {
                                        AudioRecordingService.ACTION_PAUSE
                                    }
                                    AudioRecordingService.sendAction(context, act)
                                },
                                modifier = Modifier.weight(1f),
                            )
                            YorozuyaIvoryButton(
                                text = "结束录音",
                                icon = Icons.Outlined.Stop,
                                pill = false,
                                height = 40.dp,
                                containerColor = extColors.recording,
                                contentColor = Color(0xFFFFF9F5),
                                onClick = { AudioRecordingService.sendAction(context, AudioRecordingService.ACTION_STOP) },
                                modifier = Modifier.weight(1.25f),
                            )
                        }
                    }

                    RecordingPhase.STOPPED_AWAITING_ACTION -> {
                        val finishedId = recState.recordId
                        val preset = audioPresets.firstOrNull { it.id == recState.promptPresetId }
                            ?: audioPresets.firstOrNull()
                        val provider = providers.firstOrNull { it.id == selectedProviderId }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            YorozuyaIvoryButton(
                                text = "立即解读",
                                icon = Icons.Outlined.AutoAwesome,
                                enabled = finishedId != null && preset != null,
                                pill = false,
                                height = 46.dp,
                                onClick = {
                                    if (finishedId != null && preset != null) {
                                        onFinishAnalyzeNow(finishedId, preset, provider)
                                    }
                                    AudioRecordingService.resetToIdle()
                                    titleInput = ""
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            YorozuyaGhostButton(
                                text = "仅保存",
                                icon = Icons.Outlined.Save,
                                height = 38.dp,
                                cornerRadius = 11.dp,
                                onClick = {
                                    if (finishedId != null) onFinishSaveOnly(finishedId)
                                    AudioRecordingService.resetToIdle()
                                    titleInput = ""
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }

    // 复用：右栏准备配置面板（优雅替代默认 M3 FilterChip；单栏外层已滚动时禁用内层 verticalScroll 避免无限高度崩溃）
    val studioSetupPane: @Composable (Modifier, Boolean) -> Unit = { paneMod, scrollable ->
        Column(
            modifier = paneMod
                .background(extColors.detailCanvas)
                .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "同传与解读",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                )
                if (activeInstalledModel != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = extColors.brandWarm.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.25f)),
                    ) {
                        Text(
                            text = activeInstalledModel.title,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = extColors.brandWarm,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            YorozuyaSectionLabel(text = "实时字幕")
            YorozuyaCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.Subtitles, contentDescription = null, tint = extColors.brandWarm, modifier = Modifier.size(18.dp))
                        Column {
                            Text("录音实时字幕", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                            Text(
                                text = activeInstalledModel?.summary ?: "未安装离线模型",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (activeInstalledModel != null) {
                        Spacer(Modifier.width(10.dp))
                        YorozuyaSwitch(
                            checked = preferences.liveSubtitlesEnabled,
                            onCheckedChange = onSetLiveSubtitlesEnabled,
                        )
                    }
                }

                if (activeInstalledModel == null) {
                    YorozuyaGhostButton(
                        text = "下载离线语音模型",
                        icon = Icons.Outlined.Download,
                        height = 38.dp,
                        onClick = onOpenSpeechModelsSettings,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (preferences.liveSubtitlesEnabled) {
                    HorizontalDivider(color = extColors.hairline)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "同步翻成中文",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        YorozuyaSwitch(
                            checked = preferences.liveTranslateEnabled,
                            onCheckedChange = onSetLiveTranslateEnabled,
                        )
                    }
                    if (preferences.liveTranslateEnabled) {
                        val modes = LiveTranslateMode.entries
                        YorozuyaSegmentedBar(
                            options = modes.map { it.shortLabel },
                            selectedIndex = modes.indexOf(preferences.liveTranslateMode).coerceAtLeast(0),
                            onSelect = { idx -> onSetLiveTranslateMode(modes[idx]) },
                        )
                        Text(
                            text = preferences.liveTranslateMode.summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (preferences.liveTranslateMode != LiveTranslateMode.AI_ONLY && localTranslateEngine != null) {
                            val jaZhReady = packStatus.isJaZhReady()
                            val jaZhDownloading = packStatus.isAnyDownloading(
                                TranslateLanguage.JAPANESE,
                                TranslateLanguage.CHINESE,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (jaZhReady) {
                                        "离线语言包：日语 · 中文已就绪"
                                    } else {
                                        "未下载中日离线语言包（共约 60 MB）"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (jaZhReady) extColors.success else extColors.brandWarm,
                                    modifier = Modifier.weight(1f),
                                )
                                if (jaZhDownloading) {
                                    Spacer(Modifier.width(8.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(13.dp),
                                            strokeWidth = 1.8.dp,
                                            color = extColors.brandWarm,
                                        )
                                        Text(
                                            text = "下载中",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = extColors.brandWarm,
                                        )
                                    }
                                } else if (!jaZhReady) {
                                    Spacer(Modifier.width(8.dp))
                                    YorozuyaGhostButton(
                                        text = "一键下载",
                                        height = 28.dp,
                                        onClick = {
                                            scope.launch {
                                                val res = localTranslateEngine.ensureLanguagePacks(
                                                    TranslateLanguage.JAPANESE,
                                                    TranslateLanguage.CHINESE,
                                                )
                                                if (res.isFailure) {
                                                    Toast.makeText(
                                                        context,
                                                        "下载失败：${res.exceptionOrNull()?.message}",
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                } else {
                                                    Toast.makeText(context, "中日离线翻译包已就绪", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = extColors.hairline)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "模型：${activeInstalledModel.title}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        YorozuyaGhostButton(
                            text = "切换模型",
                            height = 30.dp,
                            onClick = onOpenSpeechModelsSettings,
                        )
                    }
                }
            }

            YorozuyaSectionLabel(text = "解读场景")
            val presetHaptic = LocalHapticFeedback.current
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                audioPresets.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { preset ->
                            val active = selectedPresetId == preset.id
                            val interaction = remember { MutableInteractionSource() }
                            val cardBg by animateColorAsState(
                                targetValue = if (active) MaterialTheme.colorScheme.primary else extColors.cardSurface,
                                animationSpec = tween(150),
                                label = "audioPresetBg",
                            )
                            val cardBorder by animateColorAsState(
                                targetValue = if (active) MaterialTheme.colorScheme.primary else extColors.hairline,
                                animationSpec = tween(150),
                                label = "audioPresetBorder",
                            )
                            val titleColor by animateColorAsState(
                                targetValue = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                animationSpec = tween(150),
                                label = "audioPresetTitle",
                            )
                            val subColor by animateColorAsState(
                                targetValue = if (active) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                animationSpec = tween(150),
                                label = "audioPresetSub",
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .yorozuyaPressScale(interaction, pressedScale = 0.96f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(cardBg)
                                    .border(1.dp, cardBorder, RoundedCornerShape(12.dp))
                                    .clickable(
                                        interactionSource = interaction,
                                        indication = null,
                                    ) {
                                        if (!active) presetHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedPresetId = preset.id
                                    }
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = preset.title,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = titleColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = preset.subtitle,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = subColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        if (maxWidth >= 540.dp) {
            // 宽屏可拖拽调宽 & 磁吸收起双栏：左稳录中控 + 右全高实时字幕/同传配置
            dev.yorozuya.app.ui.components.YorozuyaResizableSplitPane(
                paneKey = "audio",
                defaultWidthDp = 276.dp,
                minWidthDp = 220.dp,
                maxWidthDp = 360.dp,
                maxWidthFraction = 0.48f,
                collapseThresholdDp = 152.dp,
                collapsedWidthDp = 0.dp,
                collapseLabel = "松手收起录音栏",
                leftContent = { _ ->
                    studioRecorderPane(
                        Modifier.fillMaxSize(),
                        true,
                        viewportHeight,
                    )
                },
                rightContent = { isCollapsed, onExpand ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        AnimatedContent(
                            targetState = isActive || recState.subtitles.isNotEmpty(),
                            transitionSpec = { YorozuyaMotion.panelCrossfade() },
                            modifier = Modifier.fillMaxSize(),
                            label = "audioRightPaneTransition",
                        ) { showSubtitles ->
                            if (showSubtitles) {
                                LiveSubtitleFeed(
                                    subtitles = recState.subtitles,
                                    partialTranscript = recState.partialTranscript,
                                    partialTranslatedText = recState.partialTranslatedText,
                                    modelTitle = recState.activeAsrModelTitle ?: activeInstalledModel?.title,
                                    translateEnabled = recState.liveTranslateEnabled,
                                    translateMode = recState.liveTranslateMode,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                studioSetupPane(Modifier.fillMaxSize(), true)
                            }
                        }
                        if (isCollapsed) {
                            dev.yorozuya.app.ui.components.YorozuyaExpandPaneChip(
                                label = "录音控制",
                                onClick = onExpand,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(start = 12.dp, top = 10.dp),
                            )
                        }
                    }
                },
            )
        } else {
            // 手机 / 外屏单栏（外层统一承担垂直滚动，内部面板禁用独立 verticalScroll 避免嵌套滚动崩溃）
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .verticalScroll(rememberScrollState()),
            ) {
                studioRecorderPane(Modifier.fillMaxWidth(), false, 0.dp)
                HorizontalDivider(color = extColors.hairline)
                val narrowBottomMode = when {
                    (isActive && recState.liveSubtitlesActive) || recState.subtitles.isNotEmpty() -> "subtitles"
                    recState.phase == RecordingPhase.IDLE -> "setup"
                    else -> "none"
                }
                AnimatedContent(
                    targetState = narrowBottomMode,
                    transitionSpec = { YorozuyaMotion.panelCrossfade() },
                    label = "audioNarrowBottomTransition",
                ) { mode ->
                    when (mode) {
                        "subtitles" -> LiveSubtitleFeed(
                            subtitles = recState.subtitles,
                            partialTranscript = recState.partialTranscript,
                            partialTranslatedText = recState.partialTranslatedText,
                            modelTitle = recState.activeAsrModelTitle ?: activeInstalledModel?.title,
                            translateEnabled = recState.liveTranslateEnabled,
                            translateMode = recState.liveTranslateMode,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(320.dp),
                        )
                        "setup" -> studioSetupPane(Modifier.fillMaxWidth(), false)
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveSubtitleFeed(
    subtitles: List<LiveSubtitleLine>,
    partialTranscript: String,
    partialTranslatedText: String = "",
    modelTitle: String?,
    translateEnabled: Boolean,
    translateMode: LiveTranslateMode = LiveTranslateMode.OFFLINE_FIRST_THEN_AI,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val scrollState = rememberScrollState()

    LaunchedEffect(subtitles.size, subtitles.lastOrNull()?.translatedText, partialTranscript, partialTranslatedText) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Column(
        modifier = modifier
            .background(extColors.detailCanvas),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "实时双语字幕",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = extColors.brandWarm.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.25f)),
            ) {
                val badge = buildString {
                    append(modelTitle ?: "本地识别")
                    if (translateEnabled) {
                        append(" · ")
                        append(
                            when (translateMode) {
                                LiveTranslateMode.OFFLINE_FIRST_THEN_AI -> "离线+AI"
                                LiveTranslateMode.OFFLINE_ONLY -> "离线翻译"
                                LiveTranslateMode.AI_ONLY -> "AI 翻译"
                            },
                        )
                    }
                }
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = extColors.brandWarm,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        }
        HorizontalDivider(color = extColors.hairline)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (subtitles.isEmpty() && partialTranscript.isBlank()) {
                Text(
                    text = "聆听中，说话后字幕将实时显示...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            subtitles.forEach { line ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(2.dp)
                            .height(if (line.translatedText.isNotBlank()) 42.dp else 22.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(extColors.hairline.copy(alpha = if (extColors.isDark) 0.16f else 1f)),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "[${TimeUtil.formatDurationMs(line.offsetMs)}] ${line.sourceText}",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            val stageBadge = when (line.status) {
                                SubtitleTranslateStatus.OFFLINE_READY -> "离线"
                                SubtitleTranslateStatus.AI_REFINING -> "润色中"
                                else -> null
                            }
                            if (stageBadge != null && line.translatedText.isNotBlank()) {
                                Spacer(Modifier.width(6.dp))
                                YorozuyaStatusPill(
                                    text = stageBadge,
                                    color = if (line.status == SubtitleTranslateStatus.AI_REFINING) {
                                        extColors.brandWarm
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                        val translated = line.translatedText
                        if (translated.isNotBlank()) {
                            Text(
                                text = translated,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        } else if (
                            line.status == SubtitleTranslateStatus.TRANSLATING ||
                            line.status == SubtitleTranslateStatus.AI_REFINING
                        ) {
                            Text(
                                text = "翻译中...",
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.brandWarm,
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = partialTranscript.isNotBlank(),
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                shape = RoundedCornerShape(12.dp),
                color = extColors.brandWarm.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.28f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 5.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(extColors.brandWarm),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "… $partialTranscript",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                            color = extColors.brandWarm,
                        )
                        if (partialTranslatedText.isNotBlank()) {
                            Text(
                                text = partialTranslatedText,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SymmetricWaveform(
    level: Float,
    active: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val smoothLevel by animateFloatAsState(
        targetValue = level.coerceIn(0.08f, 1f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "symmetricWaveLevel",
    )
    val weights = listOf(0.28f, 0.50f, 0.72f, 0.96f, 0.66f, 0.90f, 0.60f, 0.38f, 0.25f)
    Row(
        modifier = modifier.height(36.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        weights.forEachIndexed { idx, w ->
            val barH = (7f + 28f * w * smoothLevel).dp
            val isPeak = active && (idx == 3 || idx == 5)
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(barH)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        when {
                            isPeak -> extColors.recording
                            active -> extColors.brandWarm
                            else -> extColors.brandWarm.copy(alpha = 0.35f)
                        },
                    ),
            )
        }
    }
}

@Composable
private fun AudioLevelMeter(level: Float) {
    val extColors = LocalYorozuyaColors.current
    val smoothLevel by animateFloatAsState(
        targetValue = level.coerceIn(0.05f, 1f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "audioLevel",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(extColors.hairline),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(smoothLevel)
                .fillMaxHeight()
                .clip(RoundedCornerShape(999.dp))
                .background(extColors.brandWarm),
        )
    }
}
