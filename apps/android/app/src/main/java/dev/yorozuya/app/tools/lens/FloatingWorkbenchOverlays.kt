package dev.yorozuya.app.tools.lens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.speech.JapaneseTtsPlayer
import java.util.Locale

internal data class QuickComposerUiState(
    val sourceText: String = "",
    val detectedSourceCode: String = "auto",
    val targetLanguageCode: String = "ja",
    val tone: ComposerTone = ComposerTone.NATURAL,
    val translatedText: String = "",
    val furiganaLine: String? = null,
    val backTranslation: String? = null,
    val engineTag: String = "离线先出 + AI 润色",
    val loading: Boolean = false,
    val error: String? = null,
    val collisionHint: String? = null,
    val favoriteTargetCodes: List<String> = LensSupportedLanguages.DEFAULT_FAVORITE_CODES,
)

internal data class FloatingAskUiState(
    val screenContext: String = "",
    val question: String = "",
    val answer: String = "",
    val toolProgress: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

internal data class FloatingShowCardItem(
    val category: String,
    val zhTitle: String,
    val jaText: String,
)

internal data class FloatingFxAndCardUiState(
    val initialTab: Int = 0, // 0: 汇率算税, 1: 出示短语卡
    val jpyAmountText: String = "7600",
    val jpyToCnyRate: Double = 0.048,
    val rateSourceLabel: String = "参考汇率",
    val showCardItems: List<FloatingShowCardItem> = emptyList(),
)

internal data class FloatingQuickNoteUiState(
    val isTodo: Boolean = true,
    val title: String = "",
    val timeHint: String = "",
    val amountHint: String = "",
    val noteBody: String = "",
    val selectedTags: Set<String> = setOf("屏幕速记"),
    val saving: Boolean = false,
    val saved: Boolean = false,
)

/**
 * 悬浮快译输入窗（彻底取代旧「屏幕取字」64 词块弹窗）：
 * - 支持直接键盘输入、粘贴剪贴板、点屏取字进框改、框选识字填入；
 * - 支持中/日/英及全部语种互译 + 同语种自动防撞 + 语气改写（自然/敬语/口语/极简）；
 * - 译文区支持直接点击手改 + 日语假名点读 + 中文回译确认 + 复制并回填底层输入框。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickComposerOverlay(
    state: QuickComposerUiState,
    onSourceChanged: (String) -> Unit,
    onSelectTargetLanguage: (String) -> Unit,
    onToggleFavoriteLanguage: (String) -> Unit,
    onSwapLanguages: () -> Unit,
    onSelectTone: (ComposerTone) -> Unit,
    onOutputEdited: (String) -> Unit,
    onPasteClipboard: () -> Unit,
    onPickScreenParagraphs: () -> Unit,
    onCropIntoComposer: () -> Unit,
    onCopyOutput: (String) -> Unit,
    onFillBackOutput: (String) -> Unit,
    onSpeakText: (String) -> Unit,
    onAskWithComposer: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val hapticEnabled = LocalLensHapticEnabled.current
    var showAllLanguages by remember { mutableStateOf(false) }
    var langSearch by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x66141210))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .imePadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .padding(horizontal = 10.dp, vertical = 12.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(22.dp),
            color = LensDarkBg,
            border = BorderStroke(1.1.dp, LensAmber.copy(alpha = 0.46f)),
            shadowElevation = 22.dp,
        ) {
            if (showAllLanguages) {
                LanguagePickerPanel(
                    currentTargetCode = state.targetLanguageCode,
                    favoriteCodes = state.favoriteTargetCodes,
                    searchQuery = langSearch,
                    onSearchChange = { langSearch = it },
                    onSelect = { code ->
                        showAllLanguages = false
                        onSelectTargetLanguage(code)
                    },
                    onToggleFavorite = onToggleFavoriteLanguage,
                    onClose = { showAllLanguages = false },
                )
            } else {
                QuickComposerBody(
                    state = state,
                    onSourceChanged = onSourceChanged,
                    onSelectTargetLanguage = onSelectTargetLanguage,
                    onOpenAllLanguages = {
                        performOverlayHaptic(view, hapticEnabled)
                        showAllLanguages = true
                    },
                    onSwapLanguages = onSwapLanguages,
                    onSelectTone = onSelectTone,
                    onOutputEdited = onOutputEdited,
                    onPasteClipboard = onPasteClipboard,
                    onPickScreenParagraphs = onPickScreenParagraphs,
                    onCropIntoComposer = onCropIntoComposer,
                    onCopyOutput = onCopyOutput,
                    onFillBackOutput = onFillBackOutput,
                    onSpeakText = onSpeakText,
                    onAskWithComposer = onAskWithComposer,
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickComposerBody(
    state: QuickComposerUiState,
    onSourceChanged: (String) -> Unit,
    onSelectTargetLanguage: (String) -> Unit,
    onOpenAllLanguages: () -> Unit,
    onSwapLanguages: () -> Unit,
    onSelectTone: (ComposerTone) -> Unit,
    onOutputEdited: (String) -> Unit,
    onPasteClipboard: () -> Unit,
    onPickScreenParagraphs: () -> Unit,
    onCropIntoComposer: () -> Unit,
    onCopyOutput: (String) -> Unit,
    onFillBackOutput: (String) -> Unit,
    onSpeakText: (String) -> Unit,
    onAskWithComposer: (String) -> Unit,
    onDismiss: (() -> Unit)? = null,
) {
    val view = LocalView.current
    val hapticEnabled = LocalLensHapticEnabled.current
    val ttsState by JapaneseTtsPlayer.playbackState.collectAsState()
    val favorites = remember(state.favoriteTargetCodes) {
        LensSupportedLanguages.effectiveFavorites(state.favoriteTargetCodes).take(3)
    }
    val furiganaEntries = remember(state.furiganaLine) { FuriganaChipParser.parse(state.furiganaLine) }
    var copiedPulse by remember { mutableStateOf(false) }
    LaunchedEffect(copiedPulse) {
        if (copiedPulse) {
            kotlinx.coroutines.delay(1300L)
            copiedPulse = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶行：自动检测源语种 + 互换 + 常用目标语种 + 更多语种 + 关闭
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val detectedLabel = if (state.detectedSourceCode == "auto") {
                    "自动"
                } else {
                    "自动(${LensSupportedLanguages.shortLabel(state.detectedSourceCode)})"
                }
                Text(
                    text = detectedLabel,
                    color = LensTextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(LensCardBg)
                        .border(1.dp, LensHairline, CircleShape)
                        .clickable {
                            performOverlayHaptic(view, hapticEnabled)
                            onSwapLanguages()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SwapHoriz,
                        contentDescription = "交换方向",
                        tint = LensAmber,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                favorites.forEach { lang ->
                    val active = state.targetLanguageCode == lang.code
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) LensAmber.copy(alpha = 0.22f) else Color.Transparent)
                            .border(
                                1.dp,
                                if (active) LensAmber.copy(alpha = 0.65f) else Color.Transparent,
                                RoundedCornerShape(8.dp),
                            )
                            .clickable {
                                performOverlayHaptic(view, hapticEnabled)
                                onSelectTargetLanguage(lang.code)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = lang.shortLabel,
                            color = if (active) LensAmber else LensTextSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
                HeaderMiniChip(label = "更多", active = false, onClick = onOpenAllLanguages)
                if (onDismiss != null) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(0x16F4EFE6))
                            .clickable {
                                performOverlayHaptic(view, hapticEnabled)
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "关闭",
                            tint = LensTextSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        // 3 个清晰来源胶囊（粘贴 / 点屏取字 / 框选填入） + 清空
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ComposerSourceChip(label = "粘贴", icon = Icons.Outlined.ContentCopy, onClick = onPasteClipboard)
            ComposerSourceChip(label = "点屏取字", icon = Icons.Outlined.CenterFocusWeak, onClick = onPickScreenParagraphs)
            ComposerSourceChip(label = "框选填入", icon = Icons.Outlined.Crop, onClick = onCropIntoComposer)
            Spacer(modifier = Modifier.weight(1f))
            if (state.sourceText.isNotEmpty()) {
                Text(
                    text = "清空",
                    color = LensTextSecondary,
                    fontSize = 11.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSourceChanged("") }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }

        // 原文输入框
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp, max = 112.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(LensRecessed)
                .border(1.dp, LensAmber.copy(alpha = 0.30f), RoundedCornerShape(13.dp))
                .padding(horizontal = 11.dp, vertical = 9.dp),
        ) {
            if (state.sourceText.isEmpty()) {
                Text(
                    text = "直接打字、粘贴或点屏取字，支持中/日/英互译…",
                    color = LensTextSecondary.copy(alpha = 0.65f),
                    fontSize = 13.5.sp,
                )
            }
            BasicTextField(
                value = state.sourceText,
                onValueChange = onSourceChanged,
                textStyle = TextStyle(
                    color = LensTextPrimary,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                ),
                cursorBrush = SolidColor(LensAmber),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (!state.collisionHint.isNullOrBlank()) {
            Text(
                text = state.collisionHint,
                color = LensAmber,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        HorizontalDivider(color = LensHairline, thickness = 1.dp)

        // 语气风格 + 引擎标签
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (state.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.6.dp,
                        color = LensAmber,
                    )
                }
                Text(
                    text = state.engineTag,
                    color = LensAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                ComposerTone.entries.forEach { tone ->
                    val active = state.tone == tone
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (active) LensCardBg else Color.Transparent)
                            .border(
                                1.dp,
                                if (active) LensAmber.copy(alpha = 0.45f) else Color.Transparent,
                                RoundedCornerShape(7.dp),
                            )
                            .clickable {
                                performOverlayHaptic(view, hapticEnabled)
                                onSelectTone(tone)
                            }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = tone.label,
                            color = if (active) LensTextPrimary else LensTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // 可直接手改的译文区
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp, max = 140.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(LensCardBg)
                .border(1.dp, LensHairline, RoundedCornerShape(13.dp))
                .padding(horizontal = 11.dp, vertical = 9.dp),
        ) {
            if (!state.error.isNullOrBlank() && state.translatedText.isBlank()) {
                Text(text = state.error, color = LensError, fontSize = 12.5.sp)
            } else if (state.translatedText.isBlank()) {
                Text(
                    text = if (state.loading) "正在翻译…" else "译文将显示在这里（点击可直接手改）",
                    color = LensTextSecondary.copy(alpha = 0.65f),
                    fontSize = 13.5.sp,
                )
            } else {
                BasicTextField(
                    value = state.translatedText,
                    onValueChange = onOutputEdited,
                    textStyle = TextStyle(
                        color = LensTextPrimary,
                        fontSize = 15.sp,
                        lineHeight = 23.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    cursorBrush = SolidColor(LensAmber),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (furiganaEntries.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                furiganaEntries.forEach { entry ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(LensAmber.copy(alpha = 0.14f))
                            .border(1.dp, LensAmber.copy(alpha = 0.32f), RoundedCornerShape(999.dp))
                            .clickable { onSpeakText(entry.surface) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "${entry.surface} ${entry.reading}",
                            color = LensAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        if (!state.backTranslation.isNullOrBlank()) {
            Text(
                text = "回译确认：${state.backTranslation}",
                color = LensTextSecondary,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
            )
        }

        // 底部动作行：复制 / 朗读 / 问万事屋 / 复制并回填
        val effectiveOutput = state.translatedText.ifBlank { state.sourceText }.trim()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CardActionPill(
                label = if (copiedPulse) "已复制" else "复制",
                icon = if (copiedPulse) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                successHighlight = copiedPulse,
                modifier = Modifier.weight(0.95f),
                onClick = {
                    if (effectiveOutput.isNotEmpty()) {
                        copiedPulse = true
                        onCopyOutput(effectiveOutput)
                    }
                },
            )
            CardActionPill(
                label = if (ttsState.isSpeaking) "停读" else "朗读",
                icon = if (ttsState.isSpeaking) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                highlighted = ttsState.isSpeaking,
                modifier = Modifier.weight(0.95f),
                onClick = {
                    if (ttsState.isSpeaking) {
                        JapaneseTtsPlayer.stop()
                    } else if (effectiveOutput.isNotEmpty()) {
                        onSpeakText(effectiveOutput)
                    }
                },
            )
            CardActionPill(
                label = "回填",
                icon = Icons.Outlined.Edit,
                primary = true,
                confirmHaptic = true,
                modifier = Modifier.weight(1.25f),
                onClick = {
                    if (effectiveOutput.isNotEmpty()) {
                        onFillBackOutput(effectiveOutput)
                    }
                },
            )
        }

        if (effectiveOutput.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                HeaderMiniChip(
                    label = "带这段话问万事屋",
                    active = false,
                    onClick = {
                        onAskWithComposer("${state.sourceText}\n${state.translatedText}".trim())
                    },
                )
            }
        }
    }
}

@Composable
private fun ComposerSourceChip(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val hapticEnabled = LocalLensHapticEnabled.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(LensRecessed)
            .border(1.dp, LensHairline, RoundedCornerShape(999.dp))
            .clickable {
                performOverlayHaptic(view, hapticEnabled)
                onClick()
            }
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = LensAmber,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = label,
            color = LensTextPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguagePickerPanel(
    currentTargetCode: String,
    favoriteCodes: List<String>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onSelect: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onClose: () -> Unit,
) {
    val filtered = remember(searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        if (q.isEmpty()) LensSupportedLanguages.ALL
        else LensSupportedLanguages.ALL.filter {
            it.label.lowercase(Locale.US).contains(q) ||
                it.shortLabel.lowercase(Locale.US).contains(q) ||
                it.englishName.lowercase(Locale.US).contains(q)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 460.dp)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("选择目标语种", color = LensTextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "关闭",
                tint = LensTextSecondary,
                modifier = Modifier
                    .size(20.dp)
                    .clickable(onClick = onClose),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(LensRecessed)
                .border(1.dp, LensHairline, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            if (searchQuery.isEmpty()) {
                Text("搜索语种（中文 / 日本語 / English / 한국어…）", color = LensTextSecondary, fontSize = 12.5.sp)
            }
            BasicTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                singleLine = true,
                textStyle = TextStyle(color = LensTextPrimary, fontSize = 13.sp),
                cursorBrush = SolidColor(LensAmber),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            filtered.forEach { lang ->
                val isCurrent = lang.code == currentTargetCode
                val isFav = lang.code in favoriteCodes
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(lang.code) }
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = lang.label,
                            color = if (isCurrent) LensAmber else LensTextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        )
                        Text(
                            text = lang.shortLabel,
                            color = LensTextSecondary,
                            fontSize = 11.5.sp,
                        )
                    }
                    HeaderMiniChip(
                        label = if (isFav) "常用 ✓" else "设常用",
                        active = isFav,
                        onClick = { onToggleFavorite(lang.code) },
                    )
                }
                HorizontalDivider(color = LensHairline, thickness = 0.8.dp)
            }
        }
    }
}

/**
 * 点屏取字（段落多选直入快译窗，取代旧版 64 词块弹窗）：
 * 完整保留原屏幕段落，点选 1 个或多个段落后可直接编辑或带入快译输入窗。
 */
@Composable
internal fun ScreenParagraphPickerOverlay(
    blocks: List<ScreenTextNode>,
    onCopySelected: (String) -> Unit,
    onSendToComposer: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val hapticEnabled = LocalLensHapticEnabled.current
    var selectedIndices by remember(blocks) {
        mutableStateOf<Set<Int>>(if (blocks.isNotEmpty()) setOf(0) else emptySet())
    }
    var draft by remember(blocks, selectedIndices) {
        val joined = selectedIndices.sorted().mapNotNull { blocks.getOrNull(it)?.text }.joinToString("\n")
        mutableStateOf(joined)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x70141210))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(20.dp),
            color = LensDarkBg,
            border = BorderStroke(1.dp, LensAmber.copy(alpha = 0.45f)),
            shadowElevation = 18.dp,
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "点选原屏段落（共 ${blocks.size} 段）",
                        color = LensTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭",
                        tint = LensTextSecondary,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable(onClick = onDismiss),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    blocks.forEachIndexed { idx, node ->
                        val selected = idx in selectedIndices
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) LensAmber.copy(alpha = 0.14f) else LensCardBg)
                                .border(
                                    1.dp,
                                    if (selected) LensAmber else LensHairline,
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable {
                                    performOverlayHaptic(view, hapticEnabled)
                                    selectedIndices = if (selected) selectedIndices - idx else selectedIndices + idx
                                }
                                .padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) LensAmber else Color.Transparent)
                                    .border(1.dp, if (selected) LensAmber else LensTextSecondary, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = LensInk,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                            }
                            Text(
                                text = node.text,
                                color = LensTextPrimary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp, max = 96.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(LensRecessed)
                        .border(1.dp, LensHairline, RoundedCornerShape(11.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        textStyle = TextStyle(color = LensTextPrimary, fontSize = 13.sp, lineHeight = 19.sp),
                        cursorBrush = SolidColor(LensAmber),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CardActionPill(
                        label = "复制原文",
                        icon = Icons.Outlined.ContentCopy,
                        modifier = Modifier.weight(1f),
                        onClick = { if (draft.isNotBlank()) onCopySelected(draft.trim()) },
                    )
                    CardActionPill(
                        label = "填入快译窗",
                        icon = Icons.Outlined.Edit,
                        primary = true,
                        modifier = Modifier.weight(1.25f),
                        onClick = { if (draft.isNotBlank()) onSendToComposer(draft.trim()) },
                    )
                }
            }
        }
    }
}

/**
 * 悬浮「问万事屋」浮卡：自动挂载当前屏幕上下文，支持流式联网/地点提问与一键转回复/存记录。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FloatingAskOverlay(
    state: FloatingAskUiState,
    onQuestionChanged: (String) -> Unit,
    onRemoveContext: () -> Unit,
    onSubmitQuestion: (String) -> Unit,
    onCopyAnswer: (String) -> Unit,
    onSaveAnswer: (String, String) -> Unit,
    onReplyInComposer: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x66141210))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .imePadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .padding(horizontal = 10.dp, vertical = 12.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(22.dp),
            color = LensDarkBg,
            border = BorderStroke(1.1.dp, LensAmber.copy(alpha = 0.46f)),
            shadowElevation = 22.dp,
        ) {
            FloatingAskBody(
                state = state,
                onQuestionChanged = onQuestionChanged,
                onRemoveContext = onRemoveContext,
                onSubmitQuestion = onSubmitQuestion,
                onCopyAnswer = onCopyAnswer,
                onSaveAnswer = onSaveAnswer,
                onReplyInComposer = onReplyInComposer,
                onDismiss = onDismiss,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FloatingAskBody(
    state: FloatingAskUiState,
    onQuestionChanged: (String) -> Unit,
    onRemoveContext: () -> Unit,
    onSubmitQuestion: (String) -> Unit,
    onCopyAnswer: (String) -> Unit,
    onSaveAnswer: (String, String) -> Unit,
    onReplyInComposer: (String) -> Unit,
    onDismiss: (() -> Unit)? = null,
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = LensAmber,
                    modifier = Modifier.size(16.dp),
                )
                Text("问万事屋", color = LensTextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
            }
            if (onDismiss != null) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "关闭",
                    tint = LensTextSecondary,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable(onClick = onDismiss),
                )
            }
        }

        if (state.screenContext.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(LensAmber.copy(alpha = 0.10f))
                    .border(1.dp, LensAmber.copy(alpha = 0.30f), RoundedCornerShape(11.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "当前屏：${state.screenContext.replace('\n', ' ').take(44)}",
                    color = LensIvory,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "移除上下文",
                    tint = LensTextSecondary,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .size(14.dp)
                        .clickable(onClick = onRemoveContext),
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("总结重点与注意事项", "帮写一句礼貌日文回复", "查附近路线或营业信息").forEach { preset ->
                HeaderMiniChip(
                    label = preset,
                    active = false,
                    onClick = { onSubmitQuestion(preset) },
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp, max = 230.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(LensCardBg)
                .border(1.dp, LensHairline, RoundedCornerShape(13.dp))
                .verticalScroll(rememberScrollState())
                .padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!state.toolProgress.isNullOrBlank() && state.loading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.6.dp,
                        color = LensAmber,
                    )
                    Text(state.toolProgress, color = LensAmber, fontSize = 11.5.sp)
                }
            }
            when {
                !state.error.isNullOrBlank() -> Text(state.error, color = LensError, fontSize = 12.5.sp)
                state.answer.isNotBlank() -> FloatingOverlayMarkdown(
                    markdown = state.answer,
                    fontSizeSp = 13.5f,
                )
                state.loading -> Text("正在思考…", color = LensTextSecondary, fontSize = 13.sp)
                else -> Text(
                    text = "输入任何关于当前画面的疑问，可直接结合本地地址卡、联网搜索与附近地点作答。",
                    color = LensTextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                )
            }
        }

        if (state.answer.isNotBlank() && !state.loading) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HeaderMiniChip(label = "复制回答", active = false, onClick = { onCopyAnswer(state.answer) })
                HeaderMiniChip(label = "存记录本", active = false, onClick = { onSaveAnswer(state.question, state.answer) })
                HeaderMiniChip(label = "转快译回复", active = false, onClick = { onReplyInComposer(state.answer) })
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(LensRecessed)
                .border(1.dp, LensHairline, RoundedCornerShape(13.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                if (state.question.isEmpty()) {
                    Text("继续追问任何问题…", color = LensTextSecondary.copy(alpha = 0.65f), fontSize = 13.sp)
                }
                BasicTextField(
                    value = state.question,
                    onValueChange = onQuestionChanged,
                    singleLine = true,
                    textStyle = TextStyle(color = LensTextPrimary, fontSize = 13.5.sp),
                    cursorBrush = SolidColor(LensAmber),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(LensIvory)
                    .clickable(enabled = !state.loading && state.question.isNotBlank()) {
                        onSubmitQuestion(state.question.trim())
                    }
                    .padding(horizontal = 13.dp, vertical = 6.dp),
            ) {
                Text("发送", color = LensInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * 悬浮「汇率算税 & 个人出示卡 / 常用短语」双 Tab 浮卡（支持全屏大字和纸出示）。
 */
@Composable
internal fun FloatingFxAndCardOverlay(
    state: FloatingFxAndCardUiState,
    onCopyText: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x66141210))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .padding(horizontal = 14.dp, vertical = 18.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(22.dp),
            color = LensDarkBg,
            border = BorderStroke(1.1.dp, LensAmber.copy(alpha = 0.46f)),
            shadowElevation = 20.dp,
        ) {
            FloatingFxAndCardBody(
                state = state,
                onCopyText = onCopyText,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
internal fun FloatingFxAndCardBody(
    state: FloatingFxAndCardUiState,
    onCopyText: (String) -> Unit,
    onDismiss: (() -> Unit)? = null,
) {
    var activeTab by remember(state.initialTab) { mutableStateOf(state.initialTab) }
    var amountText by remember(state.jpyAmountText) { mutableStateOf(state.jpyAmountText) }
    var selectedCardIdx by remember(state.showCardItems) { mutableStateOf(0) }
    var fullShowCard by remember { mutableStateOf<FloatingShowCardItem?>(null) }

    val jpyVal = amountText.replace(",", "").toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val cnyTax = jpyVal * state.jpyToCnyRate
    val taxFreeJpy = jpyVal / 1.1
    val cnyTaxFree = taxFreeJpy * state.jpyToCnyRate
    val savedCny = (cnyTax - cnyTaxFree).coerceAtLeast(0.0)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                QuickSegmentRow(
                    options = listOf("汇率算税", "出示短语卡"),
                    selectedIndex = activeTab,
                    onSelect = {
                        activeTab = it
                        fullShowCard = null
                    },
                )
            }
            if (onDismiss != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "关闭",
                    tint = LensTextSecondary,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable(onClick = onDismiss),
                )
            }
        }

        if (activeTab == 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(13.dp))
                    .background(LensRecessed)
                    .border(1.dp, LensAmber.copy(alpha = 0.42f), RoundedCornerShape(13.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicTextField(
                    value = amountText,
                    onValueChange = { raw -> amountText = raw.filter { it.isDigit() || it == '.' }.take(10) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = TextStyle(
                        color = LensTextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    cursorBrush = SolidColor(LensAmber),
                    modifier = Modifier.weight(1f),
                )
                Text("JPY 含税", color = LensAmber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(13.dp))
                        .background(LensCardBg)
                        .border(1.dp, LensHairline, RoundedCornerShape(13.dp))
                        .padding(11.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("含税人民币", color = LensTextSecondary, fontSize = 11.sp)
                    Text(
                        text = "¥${String.format(Locale.US, "%.1f", cnyTax)}",
                        color = LensTextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "100 JPY ≈ ${String.format(Locale.US, "%.2f", state.jpyToCnyRate * 100)} CNY",
                        color = LensTextSecondary,
                        fontSize = 10.5.sp,
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(13.dp))
                        .background(LensCardBg)
                        .border(1.dp, LensAmber.copy(alpha = 0.36f), RoundedCornerShape(13.dp))
                        .padding(11.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("免税价 (-10%)", color = LensTextSecondary, fontSize = 11.sp)
                    Text(
                        text = "¥${String.format(Locale.US, "%.1f", cnyTaxFree)}",
                        color = LensAmber,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (jpyVal >= 5500.0) "省 ¥${String.format(Locale.US, "%.1f", savedCny)} · 达免税线" else "未满 ¥5,500 免税线",
                        color = if (jpyVal >= 5500.0) LensSuccess else LensTextSecondary,
                        fontSize = 10.5.sp,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("3800", "7600", "14800", "30000").forEach { preset ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(LensRecessed)
                            .border(1.dp, LensHairline, RoundedCornerShape(9.dp))
                            .clickable { amountText = preset }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("¥$preset", color = LensTextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            val activeShow = fullShowCard
            if (activeShow != null) {
                // 全屏大字和纸出示卡
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(LensIvory)
                        .padding(horizontal = 18.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = activeShow.jaText,
                        color = LensInk,
                        fontSize = 21.sp,
                        lineHeight = 31.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = activeShow.zhTitle,
                        color = Color(0xFF5D544A),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(LensInk)
                            .clickable { fullShowCard = null }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text("退出大字出示", color = LensIvory, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                val cards = state.showCardItems.ifEmpty {
                    listOf(
                        FloatingShowCardItem("过敏声明", "我对虾和螃蟹过敏，可以不放吗？", "えび・かにのアレルギーがあります。抜いていただけますか？"),
                        FloatingShowCardItem("免税办理", "请问可以办理免税吗？这是我的护照。", "免税手続きをお願いできますか？パスポートはこちらです。"),
                    )
                }
                Column(
                    modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    cards.forEachIndexed { idx, item ->
                        val selected = idx == selectedCardIdx
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(13.dp))
                                .background(if (selected) LensAmber.copy(alpha = 0.12f) else LensCardBg)
                                .border(1.dp, if (selected) LensAmber else LensHairline, RoundedCornerShape(13.dp))
                                .clickable { selectedCardIdx = idx }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(item.category, color = LensAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(item.jaText, color = LensTextPrimary, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                            Text(item.zhTitle, color = LensTextSecondary, fontSize = 11.5.sp)
                        }
                    }
                }
                val chosen = cards.getOrNull(selectedCardIdx) ?: cards.first()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CardActionPill(
                        label = "复制日文",
                        icon = Icons.Outlined.ContentCopy,
                        modifier = Modifier.weight(1f),
                        onClick = { onCopyText(chosen.jaText) },
                    )
                    CardActionPill(
                        label = "大字出示",
                        icon = Icons.Outlined.Fullscreen,
                        primary = true,
                        modifier = Modifier.weight(1.2f),
                        onClick = { fullShowCard = chosen },
                    )
                }
            }
        }
    }
}

/**
 * 悬浮「速记 & 待办」浮卡：从当前屏幕自动结构化提炼后一键写入万事屋记录本。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FloatingQuickNoteOverlay(
    state: FloatingQuickNoteUiState,
    onUpdate: ((FloatingQuickNoteUiState) -> FloatingQuickNoteUiState) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x66141210))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .padding(horizontal = 14.dp, vertical = 18.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(22.dp),
            color = LensDarkBg,
            border = BorderStroke(1.1.dp, LensAmber.copy(alpha = 0.46f)),
            shadowElevation = 20.dp,
        ) {
            FloatingQuickNoteBody(
                state = state,
                onUpdate = onUpdate,
                onSave = onSave,
                onDismiss = onDismiss,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FloatingQuickNoteBody(
    state: FloatingQuickNoteUiState,
    onUpdate: ((FloatingQuickNoteUiState) -> FloatingQuickNoteUiState) -> Unit,
    onSave: () -> Unit,
    onDismiss: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("速记入万事屋", color = LensTextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HeaderMiniChip(
                    label = if (state.isTodo) "待办提醒" else "普通笔记",
                    active = state.isTodo,
                    onClick = { onUpdate { it.copy(isTodo = !it.isTodo) } },
                )
                if (onDismiss != null) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭",
                        tint = LensTextSecondary,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable(onClick = onDismiss),
                    )
                }
            }
        }

        NoteFieldBox(
            label = "标题",
            value = state.title,
            placeholder = "输入待办或速记标题…",
            onValueChange = { v -> onUpdate { it.copy(title = v) } },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                NoteFieldBox(
                    label = "时间",
                    value = state.timeHint,
                    placeholder = "如 12/10 19:00",
                    onValueChange = { v -> onUpdate { it.copy(timeHint = v) } },
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                NoteFieldBox(
                    label = "金额",
                    value = state.amountHint,
                    placeholder = "如 ¥7,600",
                    onValueChange = { v -> onUpdate { it.copy(amountHint = v) } },
                )
            }
        }

        NoteFieldBox(
            label = "备注与原句",
            value = state.noteBody,
            placeholder = "补充说明或原句摘录…",
            minHeightDp = 64,
            onValueChange = { v -> onUpdate { it.copy(noteBody = v) } },
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("屏幕速记", "餐厅预约", "购物清单", "待回复").forEach { tag ->
                val active = tag in state.selectedTags
                HeaderMiniChip(
                    label = tag,
                    active = active,
                    onClick = {
                        onUpdate {
                            val next = if (active) it.selectedTags - tag else it.selectedTags + tag
                            it.copy(selectedTags = next)
                        }
                    },
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (onDismiss != null) {
                CardActionPill(
                    label = "取消",
                    icon = Icons.Outlined.Close,
                    modifier = Modifier.weight(0.9f),
                    onClick = onDismiss,
                )
            }
            CardActionPill(
                label = when {
                    state.saved -> "已写入"
                    state.saving -> "保存中…"
                    else -> "存入万事屋"
                },
                icon = if (state.saved) Icons.Outlined.Check else Icons.Outlined.Checklist,
                primary = !state.saved,
                successHighlight = state.saved,
                modifier = Modifier.weight(1.4f),
                onClick = { if (!state.saving) onSave() },
            )
        }
    }
}

@Composable
private fun NoteFieldBox(
    label: String,
    value: String,
    placeholder: String,
    minHeightDp: Int = 38,
    onValueChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = LensTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeightDp.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(LensRecessed)
                .border(1.dp, LensHairline, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            if (value.isEmpty()) {
                Text(placeholder, color = LensTextSecondary.copy(alpha = 0.6f), fontSize = 12.5.sp)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = TextStyle(color = LensTextPrimary, fontSize = 13.sp, lineHeight = 18.sp),
                cursorBrush = SolidColor(LensAmber),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 折叠屏展开态（≥560dp）右侧非模态「悬浮副屏」：
 * 四合一 Tab（快译输入 / 智能读屏 / 问万事屋 / 工具），避开中轴铰链且不锁左半屏操作。
 */
@Composable
internal fun FoldableSideWorkbenchOverlay(
    activeTab: FoldableWorkbenchTab,
    onSelectTab: (FoldableWorkbenchTab) -> Unit,
    composerState: QuickComposerUiState,
    fullScreenBlocks: List<FullScreenTranslatedBlock>,
    fullScreenScanning: Boolean,
    screenSummary: String,
    summaryLoading: Boolean,
    askState: FloatingAskUiState,
    fxCardState: FloatingFxAndCardUiState,
    quickNoteState: FloatingQuickNoteUiState,
    onComposerSourceChanged: (String) -> Unit,
    onComposerTargetLanguage: (String) -> Unit,
    onComposerToggleFav: (String) -> Unit,
    onComposerSwap: () -> Unit,
    onComposerTone: (ComposerTone) -> Unit,
    onComposerOutputEdited: (String) -> Unit,
    onPasteClipboard: () -> Unit,
    onPickScreenParagraphs: () -> Unit,
    onCropIntoComposer: () -> Unit,
    onCopyText: (String) -> Unit,
    onFillBackOutput: (String) -> Unit,
    onSpeakText: (String) -> Unit,
    onRescanReader: () -> Unit,
    onRequestSummary: () -> Unit,
    onAskQuestionChanged: (String) -> Unit,
    onAskWithContext: (String) -> Unit = {},
    onAskRemoveContext: () -> Unit,
    onAskSubmit: (String) -> Unit,
    onSaveAskAnswer: (String, String) -> Unit,
    onQuickNoteUpdate: ((FloatingQuickNoteUiState) -> FloatingQuickNoteUiState) -> Unit,
    onQuickNoteSave: () -> Unit,
    onBackToRadial: () -> Unit,
    onDismiss: () -> Unit,
) {
    var showAllLangs by remember { mutableStateOf(false) }
    var langSearch by remember { mutableStateOf("") }
    var toolSubTab by remember { mutableStateOf(0) } // 0: 汇率/出示卡, 1: 速记待办

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        shape = RoundedCornerShape(22.dp),
        color = LensDarkBg,
        border = BorderStroke(1.1.dp, LensAmber.copy(alpha = 0.48f)),
        shadowElevation = 20.dp,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 副屏顶栏：4 Tab + 切回轮盘 + 关闭
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    FoldableWorkbenchTab.entries.forEach { tab ->
                        val active = activeTab == tab
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) LensCardBg else Color.Transparent)
                                .border(
                                    1.dp,
                                    if (active) LensAmber.copy(alpha = 0.50f) else Color.Transparent,
                                    RoundedCornerShape(9.dp),
                                )
                                .clickable {
                                    showAllLangs = false
                                    onSelectTab(tab)
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = tab.label,
                                color = if (active) LensAmber else LensTextSecondary,
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    HeaderMiniChip(label = "轮盘", active = false, onClick = onBackToRadial)
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(0x16F4EFE6))
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "收起副屏",
                            tint = LensTextSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
            HorizontalDivider(color = LensHairline, thickness = 1.dp)

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeTab) {
                    FoldableWorkbenchTab.COMPOSER -> {
                        if (showAllLangs) {
                            LanguagePickerPanel(
                                currentTargetCode = composerState.targetLanguageCode,
                                favoriteCodes = composerState.favoriteTargetCodes,
                                searchQuery = langSearch,
                                onSearchChange = { langSearch = it },
                                onSelect = { code ->
                                    showAllLangs = false
                                    onComposerTargetLanguage(code)
                                },
                                onToggleFavorite = onComposerToggleFav,
                                onClose = { showAllLangs = false },
                            )
                        } else {
                            QuickComposerBody(
                                state = composerState,
                                onSourceChanged = onComposerSourceChanged,
                                onSelectTargetLanguage = onComposerTargetLanguage,
                                onOpenAllLanguages = { showAllLangs = true },
                                onSwapLanguages = onComposerSwap,
                                onSelectTone = onComposerTone,
                                onOutputEdited = onComposerOutputEdited,
                                onPasteClipboard = onPasteClipboard,
                                onPickScreenParagraphs = onPickScreenParagraphs,
                                onCropIntoComposer = onCropIntoComposer,
                                onCopyOutput = onCopyText,
                                onFillBackOutput = onFillBackOutput,
                                onSpeakText = onSpeakText,
                                onAskWithComposer = { ctx ->
                                    onAskWithContext(ctx)
                                    onSelectTab(FoldableWorkbenchTab.ASK)
                                    onAskQuestionChanged("请帮我分析或润色这段内容")
                                },
                                onDismiss = null,
                            )
                        }
                    }

                    FoldableWorkbenchTab.READER -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (fullScreenScanning) "正在扫描左屏外文…" else "已提取 ${fullScreenBlocks.size} 段外文",
                                    color = LensAmber,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    HeaderMiniChip(label = "AI 摘要", active = screenSummary.isNotBlank(), onClick = onRequestSummary)
                                    HeaderMiniChip(label = "重扫", active = false, onClick = onRescanReader)
                                }
                            }
                            if (screenSummary.isNotBlank() || summaryLoading) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(LensAmber.copy(alpha = 0.10f))
                                        .border(1.dp, LensAmber.copy(alpha = 0.36f), RoundedCornerShape(12.dp))
                                        .padding(10.dp),
                                ) {
                                    Text(
                                        text = if (summaryLoading && screenSummary.isBlank()) "正在总结本屏…" else screenSummary,
                                        color = LensIvory,
                                        fontSize = 12.5.sp,
                                        lineHeight = 19.sp,
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (fullScreenBlocks.isEmpty() && !fullScreenScanning) {
                                    Text(
                                        text = "点击右上「重扫」即可扫描左半屏外文，已自动过滤中文界面与代码标识。",
                                        color = LensTextSecondary,
                                        fontSize = 12.5.sp,
                                        lineHeight = 19.sp,
                                    )
                                }
                                fullScreenBlocks.forEachIndexed { idx, item ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(LensCardBg)
                                            .border(1.dp, LensHairline, RoundedCornerShape(12.dp))
                                            .clickable {
                                                onComposerSourceChanged(item.node.text)
                                                onSelectTab(FoldableWorkbenchTab.COMPOSER)
                                            }
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text("段落 ${idx + 1}", color = LensAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Text(item.node.text, color = LensTextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
                                        Text(
                                            text = if (item.translated.isBlank() && item.loading) "翻译中…" else item.translated,
                                            color = LensTextPrimary,
                                            fontSize = 13.5.sp,
                                            lineHeight = 20.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    FoldableWorkbenchTab.ASK -> {
                        FloatingAskBody(
                            state = askState,
                            onQuestionChanged = onAskQuestionChanged,
                            onRemoveContext = onAskRemoveContext,
                            onSubmitQuestion = onAskSubmit,
                            onCopyAnswer = onCopyText,
                            onSaveAnswer = onSaveAskAnswer,
                            onReplyInComposer = { reply ->
                                onComposerSourceChanged(reply)
                                onSelectTab(FoldableWorkbenchTab.COMPOSER)
                            },
                            onDismiss = null,
                        )
                    }

                    FoldableWorkbenchTab.TOOLS -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                                QuickSegmentRow(
                                    options = listOf("汇率 & 出示卡", "速记待办"),
                                    selectedIndex = toolSubTab,
                                    onSelect = { toolSubTab = it },
                                )
                            }
                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                if (toolSubTab == 0) {
                                    FloatingFxAndCardBody(
                                        state = fxCardState,
                                        onCopyText = onCopyText,
                                        onDismiss = null,
                                    )
                                } else {
                                    FloatingQuickNoteBody(
                                        state = quickNoteState,
                                        onUpdate = onQuickNoteUpdate,
                                        onSave = onQuickNoteSave,
                                        onDismiss = null,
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
