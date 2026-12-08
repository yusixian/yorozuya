package dev.yorozuya.app.tools.f2f

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Translate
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.yorozuya.app.core.speech.F2fSpeakerSide
import dev.yorozuya.app.core.speech.F2fTurn
import dev.yorozuya.app.core.speech.F2fTurnStatus
import dev.yorozuya.app.core.speech.F2fUiState
import dev.yorozuya.app.core.speech.F2fViewMode
import dev.yorozuya.app.core.speech.FaceToFaceInterpreterController
import dev.yorozuya.app.core.speech.JapaneseTtsPlayer
import dev.yorozuya.app.core.speech.LiveSubtitleTranslator
import dev.yorozuya.app.core.speech.SpeechModelCatalog
import dev.yorozuya.app.core.speech.SpeechModelManager
import dev.yorozuya.app.core.speech.TranslationTone
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaGhostIconButton
import dev.yorozuya.app.ui.components.yorozuyaClickable

/**
 * 面对面双语同传有状态入口（绑定端侧 SenseVoice + 双向 ML Kit/AI + 双语 TTS 防自听回环）。
 */
@Composable
fun FaceToFaceInterpreterScreen(
    translator: LiveSubtitleTranslator,
    speechModelManager: SpeechModelManager?,
    activeAsrModelId: String = SpeechModelCatalog.SENSE_VOICE_ID,
    isTabletop: Boolean = false,
    onSaveTurnToOmnibook: (F2fTurn) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val controller = remember(translator, speechModelManager) {
        FaceToFaceInterpreterController(
            context = context,
            translator = translator,
            speechModelManager = speechModelManager,
            activeAsrModelIdProvider = { activeAsrModelId },
        )
    }
    DisposableEffect(controller) {
        JapaneseTtsPlayer.warmUp(context)
        onDispose { controller.dispose() }
    }

    val state by controller.state.collectAsState()
    val ttsState by JapaneseTtsPlayer.playbackState.collectAsState()
    var pendingMicSide by remember { mutableStateOf<F2fSpeakerSide?>(null) }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val side = pendingMicSide
        pendingMicSide = null
        if (granted && side != null) {
            controller.startListening(side)
        } else if (!granted) {
            Toast.makeText(context, "需要麦克风权限", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestOrToggleMic(side: F2fSpeakerSide) {
        if (state.isListening && state.activeSide == side) {
            controller.stopListening()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            controller.startListening(side)
        } else {
            pendingMicSide = side
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    FaceToFaceInterpreterContent(
        state = state,
        speakingText = if (ttsState.isSpeaking) ttsState.activeText else "",
        isTabletop = isTabletop,
        onToggleMic = ::requestOrToggleMic,
        onSubmitTyped = { text, side -> controller.submitUtterance(text, sideHint = side) },
        onSetViewMode = controller::setViewMode,
        onToggleTone = {
            controller.setTone(
                if (state.tone == TranslationTone.POLITE) TranslationTone.CASUAL else TranslationTone.POLITE,
            )
        },
        onToggleAi = controller::toggleAiRefinement,
        onToggleAutoSpeak = controller::toggleAutoSpeak,
        onReplayTurn = { turn -> controller.replayTurn(turn, slow = false) },
        onSaveTurnToOmnibook = { turn ->
            onSaveTurnToOmnibook(turn)
            Toast.makeText(context, "已存入万事记", Toast.LENGTH_SHORT).show()
        },
        onClearHistory = controller::clearHistory,
        modifier = modifier,
    )
}

/**
 * 纯无状态可预览/可测试面对面同传视图：
 * - 直板机：同屏多轮对话流 (`STREAM`) + 180° 翻转面对面分屏 (`SPLIT_180`)；
 * - 折叠屏半折 (`isTabletop`)：沿物理折痕上下分屏（上半 180° 对方，下半正向自己）；
 * - 折叠屏展开宽屏 (`maxWidth >= 680.dp`)：左多轮对话历史 + 右同传主舞台。
 */
@Composable
fun FaceToFaceInterpreterContent(
    state: F2fUiState,
    speakingText: String = "",
    isTabletop: Boolean = false,
    onToggleMic: (F2fSpeakerSide) -> Unit,
    onSubmitTyped: (String, F2fSpeakerSide) -> Unit,
    onSetViewMode: (F2fViewMode) -> Unit,
    onToggleTone: () -> Unit,
    onToggleAi: () -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onReplayTurn: (F2fTurn) -> Unit,
    onSaveTurnToOmnibook: (F2fTurn) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    var showTextInput by remember { mutableStateOf(false) }
    var typedText by remember { mutableStateOf("") }
    var showHistoryDialog by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(extColors.detailCanvas),
    ) {
        val isExpandedDual = maxWidth >= 680.dp && !isTabletop
        val effectiveSplit = isTabletop || state.viewMode == F2fViewMode.SPLIT_180

        if (isExpandedDual) {
            Row(modifier = Modifier.fillMaxSize()) {
                // 左侧：多轮对话历史流
                Column(
                    modifier = Modifier
                        .weight(0.45f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "对话 · ${state.turns.size}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (state.turns.isNotEmpty()) {
                            YorozuyaGhostIconButton(
                                icon = Icons.Outlined.DeleteOutline,
                                contentDescription = "清空",
                                onClick = onClearHistory,
                                size = 30.dp,
                            )
                        }
                    }
                    HorizontalDivider(color = extColors.hairline)
                    F2fHistoryList(
                        turns = state.turns,
                        speakingText = speakingText,
                        onReplayTurn = onReplayTurn,
                        onSaveTurn = onSaveTurnToOmnibook,
                        modifier = Modifier.weight(1f),
                    )
                }

                VerticalDivider(color = extColors.hairline)

                // 右侧：同传主舞台
                Column(
                    modifier = Modifier
                        .weight(0.55f)
                        .fillMaxHeight(),
                ) {
                    F2fCompactTopBar(
                        state = state,
                        showClear = false,
                        onSetViewMode = onSetViewMode,
                        onToggleTone = onToggleTone,
                        onToggleAi = onToggleAi,
                        onToggleAutoSpeak = onToggleAutoSpeak,
                        onClearHistory = onClearHistory,
                    )
                    HorizontalDivider(color = extColors.hairline)

                    if (state.viewMode == F2fViewMode.SPLIT_180) {
                        F2fSplit180Stage(
                            state = state,
                            speakingText = speakingText,
                            showHistoryTrigger = false,
                            onOpenHistory = {},
                            onToggleMic = onToggleMic,
                            onReplayTurn = onReplayTurn,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        F2fLiveFocusStage(
                            state = state,
                            speakingText = speakingText,
                            onReplayTurn = onReplayTurn,
                            modifier = Modifier.weight(1f),
                        )
                        F2fMicDeck(
                            state = state,
                            showTextInput = showTextInput,
                            typedText = typedText,
                            onTypedTextChange = { typedText = it },
                            onToggleTextInput = { showTextInput = !showTextInput },
                            onToggleMic = onToggleMic,
                            onSubmitTyped = {
                                val text = typedText.trim()
                                if (text.isNotEmpty()) {
                                    typedText = ""
                                    onSubmitTyped(text, F2fSpeakerSide.AUTO)
                                }
                            },
                        )
                    }
                }
            }
        } else if (effectiveSplit) {
            // 直板机 180° 面对面分屏 / 折叠屏 Tabletop 半折上下分屏
            Column(modifier = Modifier.fillMaxSize()) {
                if (!isTabletop) {
                    F2fCompactTopBar(
                        state = state,
                        showClear = state.turns.isNotEmpty(),
                        onSetViewMode = onSetViewMode,
                        onToggleTone = onToggleTone,
                        onToggleAi = onToggleAi,
                        onToggleAutoSpeak = onToggleAutoSpeak,
                        onClearHistory = onClearHistory,
                    )
                    HorizontalDivider(color = extColors.hairline)
                }
                F2fSplit180Stage(
                    state = state,
                    speakingText = speakingText,
                    showHistoryTrigger = state.turns.isNotEmpty(),
                    onOpenHistory = { showHistoryDialog = true },
                    onToggleMic = onToggleMic,
                    onReplayTurn = onReplayTurn,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            // 直板机同屏多轮对话流
            Column(modifier = Modifier.fillMaxSize()) {
                F2fCompactTopBar(
                    state = state,
                    showClear = state.turns.isNotEmpty(),
                    onSetViewMode = onSetViewMode,
                    onToggleTone = onToggleTone,
                    onToggleAi = onToggleAi,
                    onToggleAutoSpeak = onToggleAutoSpeak,
                    onClearHistory = onClearHistory,
                )
                HorizontalDivider(color = extColors.hairline)

                F2fHistoryList(
                    turns = state.turns,
                    speakingText = speakingText,
                    onReplayTurn = onReplayTurn,
                    onSaveTurn = onSaveTurnToOmnibook,
                    modifier = Modifier.weight(1f),
                )

                // 实时半句预览条
                AnimatedVisibility(
                    visible = state.partialSource.isNotBlank() || !state.errorMessage.isNullOrBlank(),
                    enter = expandVertically(tween(130)) + fadeIn(tween(110)),
                    exit = shrinkVertically(tween(110)) + fadeOut(tween(90)),
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = extColors.cardSurface,
                        border = BorderStroke(
                            1.dp,
                            if (!state.errorMessage.isNullOrBlank()) {
                                MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                            } else {
                                extColors.brandWarm.copy(alpha = 0.35f)
                            },
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (!state.errorMessage.isNullOrBlank()) {
                                Text(
                                    text = state.errorMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            } else {
                                Text(
                                    text = state.partialSource,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (state.partialTranslation.isNotBlank()) {
                                    Text(
                                        text = state.partialTranslation,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = extColors.brandWarm,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = extColors.hairline)
                F2fMicDeck(
                    state = state,
                    showTextInput = showTextInput,
                    typedText = typedText,
                    onTypedTextChange = { typedText = it },
                    onToggleTextInput = { showTextInput = !showTextInput },
                    onToggleMic = onToggleMic,
                    onSubmitTyped = {
                        val text = typedText.trim()
                        if (text.isNotEmpty()) {
                            typedText = ""
                            onSubmitTyped(text, F2fSpeakerSide.AUTO)
                        }
                    },
                )
            }
        }
    }

    if (showHistoryDialog) {
        YorozuyaDialog(
            title = "对话记录 (${state.turns.size})",
            onDismissRequest = { showHistoryDialog = false },
            actions = {
                YorozuyaGhostButton(text = "关闭", height = 34.dp, onClick = { showHistoryDialog = false })
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.turns.takeLast(12).forEach { turn ->
                    F2fTurnBubble(
                        turn = turn,
                        isSpeaking = speakingText.isNotBlank() && speakingText == turn.displayTranslation,
                        onReplay = { onReplayTurn(turn) },
                        onSave = { onSaveTurnToOmnibook(turn) },
                    )
                }
            }
        }
    }
}

@Composable
private fun F2fCompactTopBar(
    state: F2fUiState,
    showClear: Boolean,
    onSetViewMode: (F2fViewMode) -> Unit,
    onToggleTone: () -> Unit,
    onToggleAi: () -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onClearHistory: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 视图模式（同屏 / 180°分屏）
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(extColors.inputSurface)
                .border(1.dp, extColors.hairline, RoundedCornerShape(9.dp))
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            F2fViewMode.entries.forEach { mode ->
                val active = state.viewMode == mode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) extColors.cardSurface else Color.Transparent)
                        .yorozuyaClickable(pressedScale = 0.96f, haptic = true) { onSetViewMode(mode) }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (mode == F2fViewMode.SPLIT_180) {
                            Icon(
                                Icons.Outlined.Refresh,
                                contentDescription = null,
                                tint = if (active) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 精简控制胶囊：敬语/口语 · AI · 自动播报 · 清空
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            F2fMiniPill(
                label = state.tone.label,
                active = state.tone == TranslationTone.POLITE,
                onClick = onToggleTone,
            )
            F2fMiniPill(
                label = if (state.useAiRefinement) "AI" else "离线",
                active = state.useAiRefinement,
                onClick = onToggleAi,
            )
            YorozuyaGhostIconButton(
                icon = Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = if (state.autoSpeak) "自动播报开" else "静音",
                active = state.autoSpeak,
                onClick = onToggleAutoSpeak,
                size = 30.dp,
            )
            if (showClear) {
                YorozuyaGhostIconButton(
                    icon = Icons.Outlined.DeleteOutline,
                    contentDescription = "清空",
                    onClick = onClearHistory,
                    size = 30.dp,
                )
            }
        }
    }
}

@Composable
private fun F2fMiniPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) extColors.brandWarm.copy(alpha = 0.14f) else extColors.inputSurface)
            .border(
                1.dp,
                if (active) extColors.brandWarm.copy(alpha = 0.36f) else extColors.hairline,
                RoundedCornerShape(8.dp),
            )
            .yorozuyaClickable(pressedScale = 0.94f, haptic = true, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (active) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun F2fHistoryList(
    turns: List<F2fTurn>,
    speakingText: String,
    onReplayTurn: (F2fTurn) -> Unit,
    onSaveTurn: (F2fTurn) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val listState = rememberLazyListState()

    LaunchedEffect(turns.size, turns.lastOrNull()?.displayTranslation?.length) {
        if (turns.isNotEmpty()) {
            listState.animateScrollToItem(turns.lastIndex)
        }
    }

    if (turns.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(extColors.brandWarm.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.Translate,
                        contentDescription = null,
                        tint = extColors.brandWarm,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Text(
                    text = "中文 ⇄ 日本語",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    } else {
        LazyColumn(
            state = listState,
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(turns, key = { it.id }) { turn ->
                F2fTurnBubble(
                    turn = turn,
                    isSpeaking = speakingText.isNotBlank() && speakingText == turn.displayTranslation,
                    onReplay = { onReplayTurn(turn) },
                    onSave = { onSaveTurn(turn) },
                )
            }
        }
    }
}

@Composable
private fun F2fTurnBubble(
    turn: F2fTurn,
    isSpeaking: Boolean,
    onReplay: () -> Unit,
    onSave: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val isSelf = turn.speakerSide == F2fSpeakerSide.SELF

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isSelf) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 360.dp),
            shape = RoundedCornerShape(
                topStart = 14.dp,
                topEnd = 14.dp,
                bottomStart = if (isSelf) 14.dp else 4.dp,
                bottomEnd = if (isSelf) 4.dp else 14.dp,
            ),
            color = if (isSelf) extColors.highlightSurface else extColors.cardSurface,
            border = BorderStroke(
                1.dp,
                if (isSpeaking) extColors.brandWarm else if (isSelf) extColors.brandWarm.copy(alpha = 0.30f) else extColors.hairline,
            ),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = turn.sourceText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = turn.displayTranslation.ifBlank { "…" },
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 22.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        val stageLabel = when (turn.status) {
                            F2fTurnStatus.AI_DONE -> "AI"
                            F2fTurnStatus.AI_REFINING -> "AI…"
                            F2fTurnStatus.OFFLINE_DRAFT, F2fTurnStatus.OFFLINE_FALLBACK -> "离线"
                            F2fTurnStatus.ERROR -> "失败"
                            F2fTurnStatus.LISTENING -> "…"
                        }
                        if (turn.status == F2fTurnStatus.AI_DONE || turn.status == F2fTurnStatus.AI_REFINING) {
                            Icon(
                                Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = extColors.brandWarm,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                        Text(
                            text = stageLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = if (turn.status == F2fTurnStatus.AI_DONE) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        YorozuyaGhostIconButton(
                            icon = Icons.AutoMirrored.Outlined.VolumeUp,
                            contentDescription = "重播",
                            active = isSpeaking,
                            onClick = onReplay,
                            size = 26.dp,
                        )
                        YorozuyaGhostIconButton(
                            icon = Icons.Outlined.BookmarkAdd,
                            contentDescription = "存入万事记",
                            onClick = onSave,
                            size = 26.dp,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 180° 面对面分屏舞台（同时用于直板机分屏与折叠屏 Tabletop 半折上下物理分屏）。
 */
@Composable
private fun F2fSplit180Stage(
    state: F2fUiState,
    speakingText: String,
    showHistoryTrigger: Boolean,
    onOpenHistory: () -> Unit,
    onToggleMic: (F2fSpeakerSide) -> Unit,
    onReplayTurn: (F2fTurn) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val latestForPartner = state.turns.lastOrNull { it.speakerSide == F2fSpeakerSide.SELF }
    val latestForSelf = state.turns.lastOrNull { it.speakerSide == F2fSpeakerSide.PARTNER }

    Column(modifier = modifier.fillMaxSize()) {
        // 上半屏：180° 翻转面向日本对方（GPU graphicsLayer 零离屏重影）
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .graphicsLayer { rotationZ = 180f }
                .background(extColors.cardSurface)
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "日本語",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = extColors.brandWarm,
                    )
                    if (latestForPartner != null) {
                        YorozuyaGhostIconButton(
                            icon = Icons.AutoMirrored.Outlined.VolumeUp,
                            contentDescription = "再生",
                            active = speakingText == latestForPartner.displayTranslation && speakingText.isNotBlank(),
                            onClick = { onReplayTurn(latestForPartner) },
                            size = 32.dp,
                        )
                    }
                }

                Text(
                    text = when {
                        state.isListening && state.activeSide == F2fSpeakerSide.PARTNER && state.partialSource.isNotBlank() ->
                            state.partialSource
                        latestForPartner != null -> latestForPartner.displayTranslation.ifBlank { latestForPartner.sourceText }
                        else -> "話しかけてください"
                    },
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        lineHeight = 32.sp,
                    ),
                    color = if (latestForPartner != null || state.partialSource.isNotBlank()) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    },
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    val partnerActive = state.isListening && state.activeSide == F2fSpeakerSide.PARTNER
                    F2fMicPillButton(
                        label = if (partnerActive) "停止" else "日本語",
                        active = partnerActive,
                        muted = state.isMutedForTts && partnerActive,
                        onClick = { onToggleMic(F2fSpeakerSide.PARTNER) },
                    )
                }
            }
        }

        // 折痕中线栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HorizontalDivider(
                modifier = Modifier.weight(1f),
                color = extColors.hairline,
            )
            if (showHistoryTrigger) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 10.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(extColors.inputSurface)
                        .border(1.dp, extColors.hairline, RoundedCornerShape(999.dp))
                        .yorozuyaClickable(pressedScale = 0.95f, onClick = onOpenHistory)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Outlined.Bookmarks,
                        contentDescription = null,
                        tint = extColors.brandWarm,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = "${state.turns.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
            HorizontalDivider(
                modifier = Modifier.weight(1f),
                color = extColors.hairline,
            )
        }

        // 下半屏：正向面向自己
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(extColors.detailCanvas)
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "中文",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = extColors.brandWarm,
                    )
                    if (latestForSelf != null) {
                        YorozuyaGhostIconButton(
                            icon = Icons.AutoMirrored.Outlined.VolumeUp,
                            contentDescription = "重播",
                            active = speakingText == latestForSelf.displayTranslation && speakingText.isNotBlank(),
                            onClick = { onReplayTurn(latestForSelf) },
                            size = 32.dp,
                        )
                    }
                }

                Text(
                    text = when {
                        state.isListening && state.activeSide != F2fSpeakerSide.PARTNER && state.partialSource.isNotBlank() ->
                            state.partialSource
                        latestForSelf != null -> latestForSelf.displayTranslation.ifBlank { latestForSelf.sourceText }
                        else -> "点击说话"
                    },
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        lineHeight = 32.sp,
                    ),
                    color = if (latestForSelf != null || state.partialSource.isNotBlank()) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    },
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                ) {
                    val selfActive = state.isListening && state.activeSide == F2fSpeakerSide.SELF
                    val autoActive = state.isListening && state.activeSide == F2fSpeakerSide.AUTO
                    F2fMicPillButton(
                        label = if (selfActive) "停止" else "说中文",
                        active = selfActive,
                        muted = state.isMutedForTts && selfActive,
                        onClick = { onToggleMic(F2fSpeakerSide.SELF) },
                    )
                    F2fMicPillButton(
                        label = if (autoActive) "停止" else "自动",
                        active = autoActive,
                        muted = state.isMutedForTts && autoActive,
                        emphasize = true,
                        onClick = { onToggleMic(F2fSpeakerSide.AUTO) },
                    )
                }
            }
        }
    }
}

@Composable
private fun F2fLiveFocusStage(
    state: F2fUiState,
    speakingText: String,
    onReplayTurn: (F2fTurn) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val latest = state.turns.lastOrNull()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (state.partialSource.isNotBlank()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = state.partialSource,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.partialTranslation.isNotBlank()) {
                    Text(
                        text = state.partialTranslation,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = extColors.brandWarm,
                    )
                }
            }
        } else if (latest != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = latest.sourceText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = latest.displayTranslation.ifBlank { "…" },
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        lineHeight = 36.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                YorozuyaGhostIconButton(
                    icon = Icons.AutoMirrored.Outlined.VolumeUp,
                    contentDescription = "重播",
                    active = speakingText == latest.displayTranslation && speakingText.isNotBlank(),
                    onClick = { onReplayTurn(latest) },
                    size = 38.dp,
                )
            }
        } else {
            Text(
                text = "中文 ⇄ 日本語",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun F2fMicDeck(
    state: F2fUiState,
    showTextInput: Boolean,
    typedText: String,
    onTypedTextChange: (String) -> Unit,
    onToggleTextInput: () -> Unit,
    onToggleMic: (F2fSpeakerSide) -> Unit,
    onSubmitTyped: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AnimatedVisibility(
            visible = showTextInput,
            enter = expandVertically(tween(140)) + fadeIn(tween(110)),
            exit = shrinkVertically(tween(110)) + fadeOut(tween(90)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(extColors.inputSurface)
                    .border(1.dp, extColors.hairline, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (typedText.isEmpty()) {
                        Text(
                            text = "输入中文或日语…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                    }
                    BasicTextField(
                        value = typedText,
                        onValueChange = onTypedTextChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.5.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(extColors.brandWarm),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSubmitTyped() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                YorozuyaGhostIconButton(
                    icon = Icons.AutoMirrored.Outlined.Send,
                    contentDescription = "翻译",
                    active = typedText.isNotBlank(),
                    onClick = onSubmitTyped,
                    size = 30.dp,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            F2fMicPillButton(
                label = "中文",
                active = state.isListening && state.activeSide == F2fSpeakerSide.SELF,
                muted = state.isMutedForTts,
                onClick = { onToggleMic(F2fSpeakerSide.SELF) },
                modifier = Modifier.weight(1f),
            )
            F2fMicPillButton(
                label = if (state.isListening && state.activeSide == F2fSpeakerSide.AUTO) "停止" else "自动",
                active = state.isListening && state.activeSide == F2fSpeakerSide.AUTO,
                muted = state.isMutedForTts,
                emphasize = true,
                onClick = { onToggleMic(F2fSpeakerSide.AUTO) },
                modifier = Modifier.weight(1.15f),
            )
            F2fMicPillButton(
                label = "日本語",
                active = state.isListening && state.activeSide == F2fSpeakerSide.PARTNER,
                muted = state.isMutedForTts,
                onClick = { onToggleMic(F2fSpeakerSide.PARTNER) },
                modifier = Modifier.weight(1f),
            )
            YorozuyaGhostIconButton(
                icon = Icons.Outlined.Edit,
                contentDescription = "键盘输入",
                active = showTextInput,
                onClick = onToggleTextInput,
                size = 40.dp,
            )
        }
    }
}

@Composable
private fun F2fMicPillButton(
    label: String,
    active: Boolean,
    muted: Boolean,
    emphasize: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val haptic = LocalHapticFeedback.current
    val targetBg = when {
        active -> extColors.recording
        emphasize -> MaterialTheme.colorScheme.primary
        else -> extColors.inputSurface
    }
    val targetFg = when {
        active -> Color.White
        emphasize -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val bg by animateColorAsState(targetBg, tween(130), label = "f2fMicBg")
    val fg by animateColorAsState(targetFg, tween(130), label = "f2fMicFg")

    Row(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .then(
                if (!active && !emphasize) Modifier.border(1.dp, extColors.hairline, RoundedCornerShape(12.dp)) else Modifier,
            )
            .yorozuyaClickable(pressedScale = 0.95f, haptic = true) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (active) Icons.Outlined.Stop else Icons.Outlined.Mic,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = if (active && muted) "…" else label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
        )
    }
}
