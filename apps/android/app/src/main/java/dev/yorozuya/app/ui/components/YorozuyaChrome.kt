package dev.yorozuya.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yorozuya.app.core.theme.LocalYorozuyaColors

/**
 * 全应用统一动效规范（极速、零重影、可中断、120fps 跟手）。
 */
object YorozuyaMotion {
    /** 同级页面 / 分类切换：先快速清场再轻柔显影，彻底杜绝新旧两页文字糊成一团 */
    fun pageTransition(): ContentTransform =
        fadeIn(tween(durationMillis = 100, delayMillis = 30, easing = FastOutSlowInEasing)) togetherWith
            fadeOut(tween(durationMillis = 55, easing = FastOutSlowInEasing))

    /** 容器内部面板 / 状态 / 预览图切换：极简快速无重叠淡切 */
    fun panelCrossfade(): ContentTransform =
        fadeIn(tween(durationMillis = 95, delayMillis = 25, easing = FastOutSlowInEasing)) togetherWith
            fadeOut(tween(durationMillis = 50, easing = FastOutSlowInEasing))

    /** 层级钻取（列表 ↔ 详情）：轻快一致的短距横向淡切 */
    fun drillTransition(forward: Boolean): ContentTransform = if (forward) {
        (slideInHorizontally(tween(150, easing = FastOutSlowInEasing)) { it / 18 } +
            fadeIn(tween(120, easing = FastOutSlowInEasing))) togetherWith
            fadeOut(tween(75, easing = FastOutSlowInEasing))
    } else {
        (slideInHorizontally(tween(150, easing = FastOutSlowInEasing)) { -it / 18 } +
            fadeIn(tween(120, easing = FastOutSlowInEasing))) togetherWith
            fadeOut(tween(75, easing = FastOutSlowInEasing))
    }

    /** 抽屉 / 详情说明 / 提示卡纵向展开 */
    val drawerEnter: EnterTransition =
        expandVertically(tween(130, easing = FastOutSlowInEasing)) + fadeIn(tween(110))

    /** 抽屉 / 详情说明 / 提示卡纵向收起 */
    val drawerExit: ExitTransition =
        shrinkVertically(tween(105, easing = FastOutSlowInEasing)) + fadeOut(tween(80))
}

/**
 * 一级 Tab 懒挂载 + 零重组零离屏保活容器：
 * - 通过 [activeTabProvider] 将活跃 Tab 状态推迟到 Layout.measurePolicy 阶段读取，
 *   热切换时完全不触发外层与非活跃 Tab 的任何重组（0 Composition）；
 * - 首次访问某 Tab 时通过 snapshotFlow 懒挂载入树，不拖慢冷启动；
 * - 非活跃 Tab 不调用 measure/place（0 Layout、0 Draw、0 触摸），完整保留滚动位置与页面状态；
 * - 不对整屏大画布叠加 alpha 离屏 RenderTarget，消除 25MB FBO 全屏拷贝掉帧。
 */
@Composable
fun <T : Any> YorozuyaKeepAliveTabHost(
    activeTabProvider: () -> T,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    val visitedTabs = remember {
        androidx.compose.runtime.mutableStateListOf<T>().apply {
            add(activeTabProvider())
        }
    }

    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { activeTabProvider() }.collect { tab ->
            if (tab !in visitedTabs) {
                visitedTabs.add(tab)
            }
        }
    }

    Layout(
        modifier = modifier,
        content = {
            visitedTabs.forEach { tab ->
                androidx.compose.runtime.key(tab) {
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier.layoutId(tab),
                    ) {
                        content(tab)
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val currentTab = activeTabProvider()
        val activeMeasurable = measurables.firstOrNull { it.layoutId == currentTab }
        val placeable = activeMeasurable?.measure(constraints)
        val width = placeable?.width ?: constraints.minWidth
        val height = placeable?.height ?: constraints.minHeight
        layout(width, height) {
            placeable?.placeRelative(0, 0)
        }
    }
}

/**
 * 克制的按压微缩修饰符（Scale on Press，无弹跳阻尼弹簧，GPU 合成可中断）。
 */
@Composable
fun Modifier.yorozuyaPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.96f,
    enabled: Boolean = true,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "yorozuyaPressScale",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * 全应用统一静奢点击修饰符：
 * 按下时同步呈现阻尼微缩 + 柔和暖光按压覆层，支持可选轻触触感；建议放在 `.clip(...)` 之后调用。
 */
@Composable
fun Modifier.yorozuyaClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    haptic: Boolean = false,
    darkPressOverlay: Boolean = false,
    onClick: () -> Unit,
): Modifier {
    val extColors = LocalYorozuyaColors.current
    val hapticFeedback = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "clickScale",
    )
    val overlayAlpha by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.09f else 0f,
        animationSpec = tween(durationMillis = if (pressed) 70 else 140),
        label = "clickOverlay",
    )
    val overlayColor = when {
        darkPressOverlay -> Color(0xFF1A1612)
        extColors.isDark -> Color(0xFFF4EFE6)
        else -> Color(0xFF1F1C19)
    }

    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            if (overlayAlpha > 0.002f) {
                drawRect(color = overlayColor.copy(alpha = overlayAlpha))
            }
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClick = {
                if (haptic) hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        )
}

/**
 * 轻量圆角搜索框（对齐 fold-v2-workspace .search：36dp 高度，柔和暖炭底色 + 聚焦暖琥珀细边高亮）。
 */
@Composable
fun YorozuyaSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val textColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    var focused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (focused) extColors.brandWarm.copy(alpha = 0.52f) else extColors.hairline,
        animationSpec = tween(160),
        label = "searchBorder",
    )
    val iconTint by animateColorAsState(
        targetValue = if (focused) extColors.brandWarm else mutedColor.copy(alpha = 0.85f),
        animationSpec = tween(160),
        label = "searchIcon",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(extColors.inputSurface)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(15.dp),
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodySmall,
                    color = mutedColor.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = textColor,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                ),
                cursorBrush = SolidColor(extColors.brandWarm),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
            )
        }
        AnimatedVisibility(
            visible = value.isNotEmpty(),
            enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.8f, animationSpec = tween(120)),
            exit = fadeOut(tween(100)) + scaleOut(targetScale = 0.8f, animationSpec = tween(100)),
        ) {
            val clearInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .yorozuyaPressScale(clearInteraction, pressedScale = 0.92f)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(
                        interactionSource = clearInteraction,
                        indication = null,
                        onClick = { onValueChange("") },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "清空",
                    tint = mutedColor,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/**
 * 沉静内嵌输入框（替代厚重的默认 Material 3 OutlinedTextField，对齐 fold-v2-camera .note-box & .fu-input）。
 */
@Composable
fun YorozuyaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minHeight: Dp = 40.dp,
    cornerRadius: Dp = 12.dp,
) {
    val extColors = LocalYorozuyaColors.current
    val textColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    var focused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (focused) extColors.brandWarm.copy(alpha = 0.52f) else extColors.hairline,
        animationSpec = tween(160),
        label = "textFieldBorder",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = minHeight)
            .clip(RoundedCornerShape(cornerRadius))
            .background(extColors.inputSurface)
            .border(1.dp, borderColor, RoundedCornerShape(cornerRadius))
            .padding(horizontal = 13.dp, vertical = if (singleLine) 10.dp else 11.dp),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodySmall,
                color = mutedColor.copy(alpha = 0.78f),
                maxLines = if (singleLine) 1 else 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = TextStyle(
                color = textColor,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            ),
            cursorBrush = SolidColor(extColors.brandWarm),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused },
        )
    }
}

/**
 * 无边框胶囊标签栏（对齐 fold-v2-workspace .tabs：选中态 #26221E 胶囊平滑过渡，未选中纯文字无边框）。
 */
@Composable
fun YorozuyaPillTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { idx, label ->
            val active = idx == selectedIndex
            val interaction = remember { MutableInteractionSource() }
            val bgColor by animateColorAsState(
                targetValue = if (active) {
                    if (extColors.isDark) Color(0xFF26221E) else Color(0xFFEAE1D4)
                } else {
                    Color.Transparent
                },
                animationSpec = tween(150),
                label = "pillTabBg",
            )
            val txtColor by animateColorAsState(
                targetValue = if (active) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = tween(150),
                label = "pillTabTxt",
            )
            Box(
                modifier = Modifier
                    .yorozuyaPressScale(interaction, pressedScale = 0.96f)
                    .clip(RoundedCornerShape(999.dp))
                    .background(bgColor)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = {
                            if (!active) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(idx)
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = txtColor,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 内嵌滑动分段选择器（1:1 对齐 fold-v2-settings .seg：深槽底 #13110F + 象牙白 #EFE9DE 阻尼弹簧滑动指示块）。
 */
@Composable
fun YorozuyaSegmentedBar(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (options.isEmpty()) return
    val extColors = LocalYorozuyaColors.current
    val haptic = LocalHapticFeedback.current
    val safeIndex = selectedIndex.coerceIn(0, options.lastIndex)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(extColors.recessedSurface)
            .border(1.dp, extColors.hairline, RoundedCornerShape(10.dp))
            .padding(3.dp),
    ) {
        val gap = 4.dp
        val count = options.size
        val slotWidth = ((maxWidth - gap * (count - 1)) / count).coerceAtLeast(1.dp)
        val indicatorOffset by animateDpAsState(
            targetValue = (slotWidth + gap) * safeIndex,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "segmentedIndicator",
        )

        // 严格同心圆角：外 10dp - 内边距 3dp = 7dp
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(slotWidth)
                .height(31.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(MaterialTheme.colorScheme.primary),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { index, label ->
                val active = index == safeIndex
                val interaction = remember { MutableInteractionSource() }
                val txtColor by animateColorAsState(
                    targetValue = if (active) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = tween(150),
                    label = "segmentedText",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(31.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = {
                                if (!active) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(index)
                            },
                        )
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        ),
                        color = txtColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 极简圆角幽灵图标按钮（对齐 .icon-ghost：30dp 方圆角 + 4% 柔光底 + 按压微缩）。
 */
@Composable
fun YorozuyaGhostIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    tint: Color? = null,
    size: Dp = 32.dp,
) {
    val extColors = LocalYorozuyaColors.current
    val bgColor by animateColorAsState(
        targetValue = when {
            active -> extColors.brandWarm.copy(alpha = 0.18f)
            extColors.isDark -> Color(0x0AF4EFE6)
            else -> Color(0x0D1F1C19)
        },
        animationSpec = tween(150),
        label = "ghostIconBg",
    )
    val resolvedTint by animateColorAsState(
        targetValue = tint ?: if (active) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(150),
        label = "ghostIconTint",
    )
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(9.dp))
            .background(bgColor)
            .yorozuyaClickable(
                pressedScale = 0.94f,
                haptic = true,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = resolvedTint,
            modifier = Modifier.size(15.dp),
        )
    }
}

/**
 * 精致弹簧拨动开关（替代笨重刺眼的默认 Material 3 白色大开关）：
 * 42dp × 24dp，开启态焦糖琥珀柔光轨道 + 象牙圆珠，按压微拉伸 + 轻触触感。
 */
@Composable
fun YorozuyaSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val extColors = LocalYorozuyaColors.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    val trackColor by animateColorAsState(
        targetValue = when {
            checked -> extColors.brandWarm
            extColors.isDark -> Color(0xFF2B2621)
            else -> Color(0xFFDCD3C5)
        },
        animationSpec = tween(180),
        label = "switchTrack",
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            checked -> Color(0xFFFFFBF4)
            extColors.isDark -> Color(0xFF9C9387)
            else -> Color(0xFFFFFFFF)
        },
        animationSpec = tween(180),
        label = "switchThumb",
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (pressed && enabled) 21.dp else 18.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "switchThumbWidth",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) (36.dp - thumbWidth) else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "switchOffset",
    )

    Box(
        modifier = modifier
            .width(42.dp)
            .height(24.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (enabled) trackColor else trackColor.copy(alpha = 0.4f))
            .border(
                width = 1.dp,
                color = if (checked) Color.Transparent else extColors.hairline.copy(alpha = if (extColors.isDark) 0.16f else 1f),
                shape = RoundedCornerShape(999.dp),
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCheckedChange(!checked)
                },
            )
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(thumbWidth)
                .height(18.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (enabled) thumbColor else thumbColor.copy(alpha = 0.65f)),
        )
    }
}

/**
 * 轻量圆角状态徽章（对齐 .pill-ok / .pill-warm）。
 */
@Composable
fun YorozuyaStatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = color,
            maxLines = 1,
        )
    }
}

/**
 * 象牙白主操作胶囊按钮（对齐 .pill-btn / .add-pill / .cta-primary）。
 */
@Composable
fun YorozuyaIvoryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    pill: Boolean = true,
    height: Dp = 34.dp,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    val extColors = LocalYorozuyaColors.current
    val shape = RoundedCornerShape(if (pill) 999.dp else 13.dp)
    val effectiveContainer by animateColorAsState(
        targetValue = if (enabled) containerColor else extColors.cardSurface,
        animationSpec = tween(150),
        label = "ivoryBtnBg",
    )
    val effectiveContent by animateColorAsState(
        targetValue = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
        animationSpec = tween(150),
        label = "ivoryBtnFg",
    )
    Row(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(effectiveContainer)
            .then(
                if (!enabled) Modifier.border(1.dp, extColors.hairline, shape) else Modifier,
            )
            .yorozuyaClickable(
                enabled = enabled,
                pressedScale = 0.96f,
                haptic = true,
                darkPressOverlay = true,
                onClick = onClick,
            )
            .padding(horizontal = if (pill) 13.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = effectiveContent,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = effectiveContent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 轻量描边次操作按钮（对齐 .ghost-btn / .btn-sub / .cta-sub）。
 */
@Composable
fun YorozuyaGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 34.dp,
    cornerRadius: Dp = 10.dp,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color? = null,
    containerColor: Color = Color.Transparent,
) {
    val extColors = LocalYorozuyaColors.current
    val resolvedBorder = borderColor ?: extColors.hairline.copy(alpha = if (extColors.isDark) 0.14f else 1f)
    val effectiveText by animateColorAsState(
        targetValue = if (enabled) textColor else textColor.copy(alpha = 0.4f),
        animationSpec = tween(150),
        label = "ghostBtnFg",
    )
    Row(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(cornerRadius))
            .background(containerColor)
            .border(1.dp, resolvedBorder, RoundedCornerShape(cornerRadius))
            .yorozuyaClickable(
                enabled = enabled,
                pressedScale = 0.96f,
                haptic = false,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = effectiveText,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = effectiveText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 精致小节标题（对齐 .sec / .sec-title）。
 */
@Composable
fun YorozuyaSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
        modifier = modifier,
    )
}

/**
 * 16dp 圆角沉静容器卡片（对齐 .card：#1D1A17 + 1dp 极细发丝边）。
 */
@Composable
fun YorozuyaCard(
    modifier: Modifier = Modifier,
    padding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = extColors.cardSurface,
        border = BorderStroke(1.dp, extColors.hairline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/**
 * 统一静奢弹窗容器（彻底替代笨重圆鼓鼓的默认 Material 3 AlertDialog）：
 * 18dp 圆角 #1D1A17 + 1dp 细发丝边 + 紧凑头栏 + 底部对齐操作条，折叠屏下最大宽 440dp 居中克制呈现。
 */
@Composable
fun YorozuyaDialog(
    title: String,
    onDismissRequest: () -> Unit,
    subtitle: String? = null,
    headerAction: (@Composable () -> Unit)? = null,
    maxWidth: Dp = 440.dp,
    scrollableBody: Boolean = false,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val compactHeight = LocalConfiguration.current.screenHeightDp < 540
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val dialogAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(170, easing = FastOutSlowInEasing),
        label = "dialogAlpha",
    )
    val dialogScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.96f,
        animationSpec = tween(170, easing = FastOutSlowInEasing),
        label = "dialogScale",
    )
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = if (compactHeight) 12.dp else 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = dialogAlpha
                        scaleX = dialogScale
                        scaleY = dialogScale
                    },
                shape = RoundedCornerShape(18.dp),
                color = extColors.cardSurface,
                border = BorderStroke(1.dp, extColors.hairline.copy(alpha = if (extColors.isDark) 0.14f else 1f)),
                shadowElevation = 18.dp,
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 顶部标题栏
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 18.dp,
                                end = 16.dp,
                                top = if (compactHeight) 12.dp else 16.dp,
                                bottom = if (compactHeight) 10.dp else 12.dp,
                            ),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        headerAction?.invoke()
                    }
                    HorizontalDivider(color = extColors.hairline)

                    // 主体内容：使用 weight(1f, fill = false) 优先保障顶部标题栏与底部操作按钮始终可见，
                    // 横屏/分屏/软键盘弹出时由主体区域自适应剩余高度并滚动，不再将底部按钮挤出屏幕。
                    val bodyMod = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .then(if (scrollableBody) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                        .padding(horizontal = 18.dp, vertical = if (compactHeight) 10.dp else 14.dp)
                    Column(
                        modifier = bodyMod,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        content = content,
                    )

                    // 底部操作区
                    HorizontalDivider(color = extColors.hairline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(extColors.recessedSurface.copy(alpha = 0.55f))
                            .padding(horizontal = 16.dp, vertical = if (compactHeight) 10.dp else 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                        content = actions,
                    )
                }
            }
        }
    }
}

/**
 * 带上方精致小标签的凹槽输入框（彻底替代割裂边框的默认 M3 OutlinedTextField）。
 */
@Composable
fun YorozuyaLabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    minHeight: Dp = if (singleLine) 40.dp else 72.dp,
    isPassword: Boolean = false,
) {
    val extColors = LocalYorozuyaColors.current
    val textColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    var focused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (focused) {
            extColors.brandWarm.copy(alpha = 0.55f)
        } else {
            extColors.hairline.copy(alpha = if (extColors.isDark) 0.14f else 1f)
        },
        animationSpec = tween(160),
        label = "labeledFieldBorder",
    )
    val labelColor by animateColorAsState(
        targetValue = if (focused) extColors.brandWarm else mutedColor,
        animationSpec = tween(160),
        label = "labeledFieldLabel",
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = labelColor,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = minHeight)
                .clip(RoundedCornerShape(11.dp))
                .background(extColors.recessedSurface)
                .border(1.dp, borderColor, RoundedCornerShape(11.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
        ) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodySmall,
                    color = mutedColor.copy(alpha = 0.65f),
                    maxLines = if (singleLine) 1 else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                textStyle = TextStyle(
                    color = textColor,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                ),
                cursorBrush = SolidColor(extColors.brandWarm),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
            )
        }
    }
}

/**
 * 轻量圆角单选胶囊（替代笨重 M3 FilterChip，带颜色缓动与按压微缩）。
 */
@Composable
fun YorozuyaChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else extColors.recessedSurface,
        animationSpec = tween(150),
        label = "choiceChipBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else extColors.hairline.copy(alpha = if (extColors.isDark) 0.14f else 1f),
        animationSpec = tween(150),
        label = "choiceChipBorder",
    )
    val txtColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(150),
        label = "choiceChipTxt",
    )
    Box(
        modifier = modifier
            .yorozuyaPressScale(interaction, pressedScale = 0.96f)
            .clip(RoundedCornerShape(999.dp))
            .background(bgColor)
            .border(
                width = 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(999.dp),
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = {
                    if (!selected) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = txtColor,
            maxLines = 1,
        )
    }
}

/**
 * 圆角焦糖复选框（替代默认 M3 方框 Checkbox）。
 */
@Composable
fun YorozuyaCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val bg by animateColorAsState(
        targetValue = if (checked) extColors.brandWarm else extColors.recessedSurface,
        animationSpec = tween(140),
        label = "chkBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) extColors.brandWarm else extColors.hairline.copy(alpha = if (extColors.isDark) 0.22f else 1f),
        animationSpec = tween(140),
        label = "chkBorder",
    )
    Box(
        modifier = modifier
            .size(20.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(6.dp),
            )
            .yorozuyaClickable(
                pressedScale = 0.92f,
                haptic = true,
                onClick = { onCheckedChange(!checked) },
            ),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(
            visible = checked,
            enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.65f, animationSpec = tween(120)),
            exit = fadeOut(tween(90)) + scaleOut(targetScale = 0.65f, animationSpec = tween(90)),
        ) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = Color(0xFF161412),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * 弹窗内精致列表选项行（替代弹窗内平铺的默认 TextButton，带统一按压微缩与柔光反馈）。
 */
@Composable
fun YorozuyaDialogOptionRow(
    title: String,
    subtitle: String? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val bg by animateColorAsState(
        targetValue = if (selected) extColors.brandWarm.copy(alpha = 0.14f) else extColors.recessedSurface,
        animationSpec = tween(150),
        label = "optRowBg",
    )
    val border by animateColorAsState(
        targetValue = if (selected) extColors.brandWarm.copy(alpha = 0.38f) else extColors.hairline,
        animationSpec = tween(150),
        label = "optRowBorder",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = border,
                shape = RoundedCornerShape(11.dp),
            )
            .yorozuyaClickable(
                pressedScale = 0.98f,
                haptic = true,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) extColors.brandWarm else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = extColors.brandWarm,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * 静奢风格下拉菜单容器（统一深咖圆角与细发丝边框）。
 */
@Composable
fun YorozuyaDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        containerColor = extColors.cardSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, extColors.hairline.copy(alpha = if (extColors.isDark) 0.14f else 1f)),
        tonalElevation = 0.dp,
        shadowElevation = 10.dp,
        content = content,
    )
}

/**
 * 极简静奢细轨进度条（彻底替代带末梢圆点的原生 M3 LinearProgressIndicator）：
 * - `progress != null` 时以暖琥珀平滑过渡进度；
 * - `progress == null` 时以柔和无限扫光表现不确定加载态。
 */
@Composable
fun YorozuyaProgressBar(
    modifier: Modifier = Modifier,
    progress: Float? = null,
    height: Dp = 4.dp,
    fillColor: Color = LocalYorozuyaColors.current.brandWarm,
) {
    val extColors = LocalYorozuyaColors.current
    val trackShape = RoundedCornerShape(999.dp)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(trackShape)
            .background(extColors.recessedSurface)
            .border(0.5.dp, extColors.hairline, trackShape),
    ) {
        if (progress != null) {
            val animated by animateFloatAsState(
                targetValue = progress.coerceIn(0f, 1f),
                animationSpec = tween(durationMillis = 160),
                label = "yorozuya_progress",
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(animated)
                    .fillMaxHeight()
                    .clip(trackShape)
                    .background(fillColor),
            )
        } else {
            val transition = rememberInfiniteTransition(label = "yorozuya_indeterminate")
            val fraction by transition.animateFloat(
                initialValue = -0.35f,
                targetValue = 1.0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1150, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "yorozuya_indeterminate_offset",
            )
            val barWidth = maxWidth * 0.35f
            Box(
                modifier = Modifier
                    .offset(x = maxWidth * fraction)
                    .width(barWidth)
                    .fillMaxHeight()
                    .clip(trackShape)
                    .background(fillColor),
            )
        }
    }
}
