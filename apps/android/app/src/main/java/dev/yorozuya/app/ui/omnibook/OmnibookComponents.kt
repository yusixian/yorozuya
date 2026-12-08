package dev.yorozuya.app.ui.omnibook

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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.quickentry.MonthlyLedgerSummary
import dev.yorozuya.app.core.quickentry.QuickEntry
import dev.yorozuya.app.core.quickentry.QuickEntryDraftCard
import dev.yorozuya.app.core.quickentry.QuickEntryKind
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.ui.components.YorozuyaCheckbox
import dev.yorozuya.app.ui.components.YorozuyaChoiceChip
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaGhostIconButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import dev.yorozuya.app.ui.components.yorozuyaPressScale

internal fun quickEntryDomainIcon(kind: QuickEntryKind, domain: String): ImageVector = when {
    domain.contains("宠") || domain.contains("猫") || domain.contains("狗") -> Icons.Outlined.Star
    domain.contains("垃圾") || domain.contains("回收") -> Icons.Outlined.DeleteOutline
    domain.contains("探店") || domain.contains("咖啡") || domain.contains("餐饮") -> Icons.Outlined.ShoppingBag
    kind == QuickEntryKind.EXPENSE -> Icons.Outlined.Calculate
    kind == QuickEntryKind.TODO -> Icons.Outlined.CalendarMonth
    else -> Icons.Outlined.Description
}

/**
 * 列表内万事记单行条目（统一 28dp 左侧锚槽，确保待办复选框与下方图标、文字左轴严格对齐；
 * 记账采用三列结构避免标题与金额断层）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OmnibookQuickEntryRow(
    entry: QuickEntry,
    selected: Boolean,
    showTopDivider: Boolean,
    jpyToCnyRate: Double,
    onToggleTodo: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val rowBg by animateColorAsState(
        targetValue = if (selected) extColors.brandWarm.copy(alpha = 0.10f) else Color.Transparent,
        animationSpec = tween(140),
        label = "qeRowBg",
    )
    val rowBorder by animateColorAsState(
        targetValue = if (selected) extColors.brandWarm.copy(alpha = 0.28f) else Color.Transparent,
        animationSpec = tween(140),
        label = "qeRowBorder",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .yorozuyaPressScale(interaction, pressedScale = 0.985f)
            .clip(RoundedCornerShape(10.dp))
            .background(rowBg)
            .then(
                if (selected) Modifier.border(1.dp, rowBorder, RoundedCornerShape(10.dp)) else Modifier,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            ),
    ) {
        if (showTopDivider && !selected) {
            HorizontalDivider(color = extColors.hairline)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            // 统一 28×28dp 左侧锚槽：待办放 20dp 复选框光学居中，其余放同宽圆角图标
            Box(
                modifier = Modifier.size(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (entry.kind == QuickEntryKind.TODO) {
                    YorozuyaCheckbox(
                        checked = entry.isCompleted,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleTodo()
                        },
                    )
                } else {
                    val iconBg = when {
                        selected -> extColors.brandWarm.copy(alpha = 0.18f)
                        entry.kind == QuickEntryKind.EXPENSE -> extColors.brandWarm.copy(alpha = 0.11f)
                        extColors.isDark -> Color(0x0DF4EFE6)
                        else -> Color(0x0D1F1C19)
                    }
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(iconBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = quickEntryDomainIcon(entry.kind, entry.domain),
                            contentDescription = null,
                            tint = if (selected || entry.kind == QuickEntryKind.EXPENSE) {
                                extColors.brandWarm
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            // 中间主体列（标题 + 副文 / 动态属性芯片）
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                val isDoneTodo = entry.kind == QuickEntryKind.TODO && entry.isCompleted
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (isDoneTodo) TextDecoration.LineThrough else TextDecoration.None,
                    ),
                    color = if (isDoneTodo) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                val showRightDueBadge = entry.kind == QuickEntryKind.TODO && !entry.dueAt.isNullOrBlank() && !entry.isCompleted
                val subParts = buildList {
                    if (entry.kind == QuickEntryKind.EXPENSE) {
                        add(entry.amount?.category ?: entry.domain)
                    } else if (entry.domain.isNotBlank() && entry.domain != "待办" && entry.domain != "随手记") {
                        add(entry.domain)
                    }
                    if (!entry.dueAt.isNullOrBlank() && !showRightDueBadge) {
                        add(entry.dueAt)
                    }
                    if (!entry.placeRef?.name.isNullOrBlank()) {
                        add(entry.placeRef!!.name)
                    }
                    val t = OmnibookFeedBuilder.compactTime(entry.updatedAt)
                    if (t.isNotBlank()) add(t)
                }
                if (subParts.isNotEmpty()) {
                    Text(
                        text = subParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (entry.attributes.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        entry.attributes.entries.take(3).forEach { (k, v) ->
                            val chipLabel = if (k == "投放" || k == "定休" || k == "体重" || k == "周期") {
                                "$k $v"
                            } else {
                                v
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(extColors.inputSurface)
                                    .border(1.dp, extColors.hairline, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = chipLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // 右侧列：记账金额（JPY + 约 CNY）或待办/普通时间角标
            if (entry.kind == QuickEntryKind.EXPENSE && entry.amount != null) {
                val amt = entry.amount
                val jpy = amt.resolvedJpy(jpyToCnyRate)
                val cny = amt.resolvedCny(jpyToCnyRate)
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = if (amt.currency.equals("CNY", ignoreCase = true)) {
                            "¥${String.format(java.util.Locale.US, "%,.1f", amt.value)}"
                        } else {
                            OmnibookFeedBuilder.formatJpy(jpy)
                        },
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = if (amt.currency.equals("CNY", ignoreCase = true)) {
                            "≈${OmnibookFeedBuilder.formatJpy(jpy)}"
                        } else {
                            "≈${OmnibookFeedBuilder.formatCny(cny)}"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            } else if (entry.kind == QuickEntryKind.TODO && !entry.dueAt.isNullOrBlank() && !entry.isCompleted) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(extColors.brandWarm.copy(alpha = 0.13f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = entry.dueAt,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = extColors.brandWarm,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 轻量生活账本月度统计卡（克制四色分段条 + JPY/CNY 一键切换 + 分类筛选联动）。
 */
@Composable
fun MonthlyLedgerCard(
    summary: MonthlyLedgerSummary,
    primaryCurrency: String,
    selectedCategory: String?,
    onToggleCurrency: () -> Unit,
    onShiftMonth: (Int) -> Unit,
    onSelectCategory: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val segmentPalette = remember(extColors.isDark) {
        listOf(
            extColors.brandWarm,
            extColors.success,
            extColors.warning,
            if (extColors.isDark) Color(0xFF8CA4C8) else Color(0xFF4F6D9A),
        )
    }
    val showCnyPrimary = primaryCurrency == "CNY"

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = extColors.cardSurface,
        border = BorderStroke(1.dp, extColors.hairline),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    YorozuyaGhostIconButton(
                        icon = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = "上个月",
                        onClick = { onShiftMonth(-1) },
                        size = 26.dp,
                    )
                    Text(
                        text = "${summary.year}年${summary.month}月",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    YorozuyaGhostIconButton(
                        icon = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = "下个月",
                        onClick = { onShiftMonth(1) },
                        size = 26.dp,
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(extColors.inputSurface)
                        .border(1.dp, extColors.hairline, RoundedCornerShape(999.dp))
                        .yorozuyaClickable(pressedScale = 0.94f, haptic = true, onClick = onToggleCurrency)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = if (showCnyPrimary) "CNY ⇄ JPY" else "JPY ⇄ CNY",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = extColors.brandWarm,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = if (showCnyPrimary) {
                        OmnibookFeedBuilder.formatCny(summary.totalCny)
                    } else {
                        OmnibookFeedBuilder.formatJpy(summary.totalJpy)
                    },
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (showCnyPrimary) {
                        "≈ ${OmnibookFeedBuilder.formatJpy(summary.totalJpy)} · ${summary.entries.size} 笔"
                    } else {
                        "≈ ${OmnibookFeedBuilder.formatCny(summary.totalCny)} · ${summary.entries.size} 笔"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (summary.categories.isNotEmpty() && summary.totalJpy > 0.0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(extColors.inputSurface),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    summary.categories.take(4).forEachIndexed { idx, cat ->
                        val weight = cat.ratio.coerceAtLeast(0.05f)
                        Box(
                            modifier = Modifier
                                .weight(weight)
                                .fillMaxHeight()
                                .background(segmentPalette[idx % segmentPalette.size]),
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    summary.categories.forEachIndexed { idx, cat ->
                        val isActive = selectedCategory == cat.category
                        val dotColor = segmentPalette[idx % segmentPalette.size]
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (isActive) extColors.brandWarm.copy(alpha = 0.16f) else extColors.inputSurface,
                                )
                                .border(
                                    1.dp,
                                    if (isActive) extColors.brandWarm.copy(alpha = 0.45f) else extColors.hairline,
                                    RoundedCornerShape(999.dp),
                                )
                                .yorozuyaClickable(pressedScale = 0.95f, haptic = true) {
                                    onSelectCategory(if (isActive) null else cat.category)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(dotColor),
                            )
                            Text(
                                text = "${cat.category} ${if (showCnyPrimary) OmnibookFeedBuilder.formatCny(cat.totalCny) else OmnibookFeedBuilder.formatJpy(cat.totalJpy)}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (isActive) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 底部常驻「一句话 AI 速记」悬浮输入条（文字 + 语音 + 小票/图片附件）。
 */
@Composable
fun OmnibookQuickCaptureBar(
    value: String,
    onValueChange: (String) -> Unit,
    isListeningVoice: Boolean,
    attachedImageCount: Int,
    isParsing: Boolean,
    onToggleVoice: () -> Unit,
    onPickImage: () -> Unit,
    onClearAttachments: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val canSubmit = !isParsing && (value.isNotBlank() || attachedImageCount > 0)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = extColors.cardSurface,
        border = BorderStroke(
            1.dp,
            if (isListeningVoice) extColors.recording.copy(alpha = 0.55f) else extColors.brandWarm.copy(alpha = 0.30f),
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            AnimatedVisibility(
                visible = attachedImageCount > 0,
                enter = expandVertically(tween(140)) + fadeIn(tween(120)),
                exit = shrinkVertically(tween(120)) + fadeOut(tween(100)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Image,
                            contentDescription = null,
                            tint = extColors.brandWarm,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "已附 $attachedImageCount 张图片",
                            style = MaterialTheme.typography.labelSmall,
                            color = extColors.brandWarm,
                        )
                    }
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = "清除图片",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(15.dp)
                            .yorozuyaClickable(onClick = onClearAttachments),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                YorozuyaGhostIconButton(
                    icon = if (isListeningVoice) Icons.Outlined.Stop else Icons.Outlined.Mic,
                    contentDescription = if (isListeningVoice) "停止语音" else "语音速记",
                    active = isListeningVoice,
                    onClick = onToggleVoice,
                    size = 32.dp,
                )
                YorozuyaGhostIconButton(
                    icon = Icons.Outlined.Image,
                    contentDescription = "附带小票或图片",
                    active = attachedImageCount > 0,
                    onClick = onPickImage,
                    size = 32.dp,
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 32.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = if (isListeningVoice) "正在听写..." else "一句话记待办、花销、任意碎片…",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                            color = if (isListeningVoice) extColors.recording else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = false,
                        maxLines = 3,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(extColors.brandWarm),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { if (canSubmit) onSubmit() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (canSubmit) MaterialTheme.colorScheme.primary else extColors.inputSurface,
                        )
                        .yorozuyaClickable(enabled = canSubmit, pressedScale = 0.92f, haptic = true, onClick = onSubmit),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isParsing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = extColors.brandWarm,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Send,
                            contentDescription = "AI 拆解",
                            tint = if (canSubmit) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * AI 速记流式拆解预览确认弹窗：
 * - 复选框 + 标题 + 右侧金额/类型同一水平中线对齐；
 * - 分类胶囊与属性芯片统一左缩进 28dp 与标题左轴对齐；
 * - 用户可勾选、切类型、改标题后确认批量写入本地 Room。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickCapturePreviewDialog(
    rawInput: String,
    isParsing: Boolean,
    usedAi: Boolean,
    notice: String?,
    drafts: List<QuickEntryDraftCard>,
    onUpdateDraft: (QuickEntryDraftCard) -> Unit,
    onDismiss: () -> Unit,
    onConfirmSave: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val selectedCount = drafts.count { it.selected && it.title.isNotBlank() }
    var editingCardId by remember { mutableStateOf<String?>(null) }

    YorozuyaDialog(
        title = if (isParsing) "拆解中…" else "确认写入",
        subtitle = when {
            isParsing -> rawInput.take(36)
            !notice.isNullOrBlank() -> notice
            usedAi -> "AI 已拆解 ${drafts.size} 条"
            else -> "${drafts.size} 条结构化卡片"
        },
        onDismissRequest = { if (!isParsing) onDismiss() },
        actions = {
            YorozuyaGhostButton(
                text = "取消",
                height = 34.dp,
                onClick = onDismiss,
            )
            YorozuyaIvoryButton(
                text = if (selectedCount > 0) "写入 ($selectedCount)" else "写入",
                enabled = !isParsing && selectedCount > 0,
                height = 34.dp,
                onClick = onConfirmSave,
            )
        },
    ) {
        if (isParsing && drafts.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = extColors.brandWarm,
                )
                Spacer(Modifier.width(10.dp))
                Icon(
                    Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = extColors.brandWarm,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "识别待办、花销与属性…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                drafts.forEach { card ->
                    val isEditing = editingCardId == card.id
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = if (card.selected) extColors.inputSurface else extColors.cardSurface.copy(alpha = 0.55f),
                        border = BorderStroke(
                            1.dp,
                            if (card.selected) extColors.brandWarm.copy(alpha = 0.28f) else extColors.hairline,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            // 复选框 + 标题 + 右侧金额同一中线对齐
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier.size(20.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    YorozuyaCheckbox(
                                        checked = card.selected,
                                        onCheckedChange = { checked ->
                                            onUpdateDraft(card.copy(selected = checked))
                                        },
                                    )
                                }
                                Text(
                                    text = card.title,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .yorozuyaClickable(pressedScale = 0.99f) {
                                            editingCardId = if (isEditing) null else card.id
                                        },
                                )
                                card.amountValue?.let { amt ->
                                    Text(
                                        text = if (card.amountCurrency.equals("CNY", true)) {
                                            "¥${String.format(java.util.Locale.US, "%,.1f", amt)}"
                                        } else {
                                            OmnibookFeedBuilder.formatJpy(amt)
                                        },
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = extColors.brandWarm,
                                    )
                                }
                            }

                            // 左缩进 28dp（20dp 框 + 8dp 间距）与标题左轴严格对齐
                            Column(
                                modifier = Modifier.padding(start = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    QuickEntryKind.entries.forEach { k ->
                                        YorozuyaChoiceChip(
                                            label = k.label,
                                            selected = card.kind == k,
                                            onClick = { onUpdateDraft(card.copy(kind = k)) },
                                        )
                                    }
                                }

                                val chips = buildList {
                                    if (!card.dueAt.isNullOrBlank()) add(card.dueAt)
                                    if (card.kind == QuickEntryKind.EXPENSE && card.expenseCategory.isNotBlank()) {
                                        add(card.expenseCategory)
                                    }
                                    if (!card.placeQuery.isNullOrBlank()) add(card.placeQuery)
                                    card.attributes.entries.take(3).forEach { (k, v) -> add("$k $v") }
                                }
                                if (chips.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        chips.forEach { text ->
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(extColors.cardSurface)
                                                    .border(1.dp, extColors.hairline, RoundedCornerShape(6.dp))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            ) {
                                                Text(
                                                    text = text,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }

                                if (isEditing) {
                                    YorozuyaTextField(
                                        value = card.title,
                                        onValueChange = { onUpdateDraft(card.copy(title = it)) },
                                        placeholder = "标题",
                                        singleLine = true,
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
