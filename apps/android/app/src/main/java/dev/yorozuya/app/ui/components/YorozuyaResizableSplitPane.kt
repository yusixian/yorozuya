package dev.yorozuya.app.ui.components

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import kotlin.math.roundToInt

/**
 * 轻量本地偏好存储：按 [paneKey] 持久化各 Tab 宽屏分栏的自定义宽度与收起态。
 */
object SplitPaneLayoutPrefs {
    private const val PREF_NAME = "yorozuya_split_panes_v1"

    fun readWidthDp(context: Context, key: String, defaultDp: Int): Int {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getInt("w_$key", defaultDp)
    }

    fun readCollapsed(context: Context, key: String, defaultCollapsed: Boolean = false): Boolean {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean("c_$key", defaultCollapsed)
    }

    fun save(context: Context, key: String, widthDp: Int, collapsed: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt("w_$key", widthDp)
            .putBoolean("c_$key", collapsed)
            .apply()
    }
}

/**
 * 全应用统一的宽屏可拖拽调宽 & 磁吸收起双栏容器：
 * - 支持两种收起形态：
 *   1. `collapsedWidthDp > 0.dp`（如 `56.dp` 图标 Rail）：左拖过阈值磁吸切为超窄图标栏，右拖或点展开钮恢复。
 *   2. `collapsedWidthDp == 0.dp`（完全收起全宽沉浸）：左拖过阈值磁吸收起，左缘保留 20dp 隐形滑出热区 + 暖色边缘指示条，随时右滑拉回。
 * - 采用根坐标偏移追踪（`localToRoot`），拖动 1:1 跟手零抖动；双击中缝一键复位默认宽度。
 */
@Composable
fun YorozuyaResizableSplitPane(
    paneKey: String,
    defaultWidthDp: Dp,
    minWidthDp: Dp = 188.dp,
    maxWidthDp: Dp = 340.dp,
    maxWidthFraction: Float = 0.50f,
    collapseThresholdDp: Dp = 140.dp,
    collapsedWidthDp: Dp = 0.dp,
    collapseLabel: String = if (collapsedWidthDp > 0.dp) "松手切为图标栏" else "松手收起侧栏",
    expandHintLabel: String = "继续右拖展开",
    externalCollapsed: Boolean? = null,
    onExternalCollapsedChange: ((Boolean) -> Unit)? = null,
    externalWidthDp: Int? = null,
    onExternalLayoutSaved: ((widthDp: Int, collapsed: Boolean) -> Unit)? = null,
    railContent: (@Composable (onExpand: () -> Unit) -> Unit)? = null,
    leftContent: @Composable (onCollapse: () -> Unit) -> Unit,
    rightContent: @Composable (isCollapsed: Boolean, onExpand: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val extColors = LocalYorozuyaColors.current

    val defaultInt = defaultWidthDp.value.roundToInt()
    var internalWidthDp by remember(paneKey) {
        mutableIntStateOf(SplitPaneLayoutPrefs.readWidthDp(context, paneKey, defaultInt))
    }
    var internalCollapsed by remember(paneKey) {
        mutableStateOf(SplitPaneLayoutPrefs.readCollapsed(context, paneKey, false))
    }

    val effectiveCollapsed = externalCollapsed ?: internalCollapsed
    val effectiveSavedWidthInt = externalWidthDp ?: internalWidthDp

    fun commitLayout(widthDp: Int, collapsed: Boolean) {
        val clamped = widthDp.coerceIn(minWidthDp.value.roundToInt(), maxWidthDp.value.roundToInt())
        internalWidthDp = clamped
        internalCollapsed = collapsed
        SplitPaneLayoutPrefs.save(context, paneKey, clamped, collapsed)
        onExternalCollapsedChange?.invoke(collapsed)
        onExternalLayoutSaved?.invoke(clamped, collapsed)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val railW = collapsedWidthDp.value.coerceAtLeast(0f)
        val minExpanded = minWidthDp.value
        val maxAllowed = (maxWidth.value * maxWidthFraction)
            .coerceIn(minExpanded, maxWidthDp.value.coerceAtLeast(minExpanded))
        val snapThreshold = collapseThresholdDp.value.coerceIn(railW + 24f, minExpanded)
        val railSwitchDp = (railW + 40f).coerceAtMost(snapThreshold - 8f)

        val persistedExpanded = effectiveSavedWidthInt.toFloat().coerceIn(minExpanded, maxAllowed)

        var isDragging by remember { mutableStateOf(false) }
        var dragWidthDp by remember { mutableFloatStateOf(persistedExpanded) }
        var lastBelowThreshold by remember { mutableStateOf(effectiveCollapsed) }
        var splitRootLeftPx by remember { mutableFloatStateOf(0f) }
        var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

        DisposableEffect(paneKey) {
            onDispose { isDragging = false }
        }

        val latestMaxAllowed by rememberUpdatedState(maxAllowed)
        val latestMinExpanded by rememberUpdatedState(minExpanded)
        val latestPersistedExpanded by rememberUpdatedState(persistedExpanded)
        val latestEffectiveCollapsed by rememberUpdatedState(effectiveCollapsed)
        val latestRailW by rememberUpdatedState(railW)
        val latestSnapThreshold by rememberUpdatedState(snapThreshold)
        val latestCommitLayout by rememberUpdatedState(::commitLayout)

        val targetWidth = when {
            isDragging -> dragWidthDp
            effectiveCollapsed -> railW
            else -> persistedExpanded
        }
        val animatedWidth by animateFloatAsState(
            targetValue = targetWidth,
            animationSpec = if (isDragging) {
                snap()
            } else {
                spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
            },
            label = "splitPaneWidth_$paneKey",
        )

        val hasRail = railW > 0f && railContent != null
        val showRail = hasRail && (
            (!isDragging && effectiveCollapsed) ||
                (isDragging && dragWidthDp <= railSwitchDp)
            )
        val showLeftBody = !showRail && (animatedWidth > 1f || isDragging)
        val leftFadeAlpha = if (isDragging && dragWidthDp < snapThreshold) {
            val base = if (hasRail) railSwitchDp else 16f
            ((dragWidthDp - base) / (snapThreshold - base).coerceAtLeast(1f)).coerceIn(0.22f, 1f)
        } else {
            1f
        }

        val expandAction: () -> Unit = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            commitLayout(persistedExpanded.roundToInt(), false)
        }
        val collapseAction: () -> Unit = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            commitLayout(persistedExpanded.roundToInt(), true)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    splitRootLeftPx = coords.positionInRoot().x
                },
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (animatedWidth > 0.5f || isDragging) {
                    Box(
                        modifier = Modifier
                            .width(animatedWidth.coerceAtLeast(0f).dp)
                            .fillMaxHeight()
                            .clipToBounds(),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        if (showRail) {
                            Box(
                                modifier = Modifier
                                    .width(railW.dp)
                                    .fillMaxHeight(),
                            ) {
                                railContent?.invoke(expandAction)
                            }
                        } else if (showLeftBody) {
                            Box(
                                modifier = Modifier
                                    .requiredWidth(maxOf(animatedWidth, minExpanded).dp)
                                    .fillMaxHeight()
                                    .graphicsLayer { alpha = leftFadeAlpha },
                            ) {
                                leftContent(collapseAction)
                            }
                        }
                    }

                    val seamLineColor by animateColorAsState(
                        targetValue = if (isDragging) extColors.brandWarm.copy(alpha = 0.45f) else extColors.hairline,
                        animationSpec = tween(140),
                        label = "splitSeamLine_$paneKey",
                    )
                    VerticalDivider(color = seamLineColor)
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    rightContent(effectiveCollapsed && !isDragging, expandAction)
                }
            }

            // 拖拽抓手（展开态 / Rail 态挂在中缝；完全收起态挂在屏幕左缘支持右滑拉出）
            val isFullyCollapsedIdle = !isDragging && effectiveCollapsed && railW <= 0f
            val handleOffsetX = if (isFullyCollapsedIdle) 0f else (animatedWidth - 12f).coerceAtLeast(0f)
            val handleWidthDp = if (isFullyCollapsedIdle) 20.dp else 24.dp

            val pillWidth by animateDpAsState(
                targetValue = when {
                    isDragging -> 4.dp
                    isFullyCollapsedIdle -> 3.5.dp
                    else -> 3.dp
                },
                animationSpec = tween(140),
                label = "splitPillW_$paneKey",
            )
            val pillHeight by animateDpAsState(
                targetValue = when {
                    isDragging -> 50.dp
                    isFullyCollapsedIdle -> 44.dp
                    else -> 36.dp
                },
                animationSpec = tween(140),
                label = "splitPillH_$paneKey",
            )
            val pillColor by animateColorAsState(
                targetValue = when {
                    isDragging -> extColors.brandWarm
                    isFullyCollapsedIdle -> extColors.brandWarm.copy(alpha = 0.56f)
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = if (extColors.isDark) 0.22f else 0.18f)
                },
                animationSpec = tween(140),
                label = "splitPillC_$paneKey",
            )

            Box(
                modifier = Modifier
                    .offset(x = handleOffsetX.dp)
                    .width(handleWidthDp)
                    .fillMaxHeight()
                    .onGloballyPositioned { handleCoords = it }
                    .pointerInput(paneKey, defaultInt) {
                        detectTapGestures(
                            onDoubleTap = {
                                isDragging = false
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                latestCommitLayout(defaultInt, false)
                            },
                        )
                    }
                    .pointerInput(paneKey) {
                        try {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    isDragging = true
                                    dragWidthDp = if (latestEffectiveCollapsed) latestRailW else latestPersistedExpanded
                                    lastBelowThreshold = dragWidthDp < latestSnapThreshold
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                },
                                onHorizontalDrag = { change, _ ->
                                    change.consume()
                                    val coords = handleCoords ?: return@detectHorizontalDragGestures
                                    val rootX = coords.localToRoot(change.position).x
                                    val rawDp = with(density) { (rootX - splitRootLeftPx).toDp().value }
                                    val clamped = rawDp.coerceIn(latestRailW, latestMaxAllowed)
                                    dragWidthDp = clamped
                                    val nowBelow = clamped < latestSnapThreshold
                                    if (nowBelow != lastBelowThreshold) {
                                        lastBelowThreshold = nowBelow
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                },
                                onDragEnd = {
                                    val shouldCollapse = dragWidthDp < latestSnapThreshold
                                    val nextWidth = if (shouldCollapse) {
                                        latestPersistedExpanded.roundToInt()
                                    } else {
                                        dragWidthDp.coerceIn(latestMinExpanded, latestMaxAllowed).roundToInt()
                                    }
                                    isDragging = false
                                    latestCommitLayout(nextWidth, shouldCollapse)
                                },
                                onDragCancel = {
                                    isDragging = false
                                },
                            )
                        } finally {
                            // 防止系统手势拦截、折叠屏切态或协程取消时跳过 onDragCancel 导致 "212 dp" 浮标永久卡死
                            isDragging = false
                        }
                    },
                contentAlignment = if (isFullyCollapsedIdle) Alignment.CenterStart else Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = if (isFullyCollapsedIdle) 3.dp else 0.dp)
                        .width(pillWidth)
                        .height(pillHeight)
                        .clip(RoundedCornerShape(999.dp))
                        .background(pillColor),
                )
            }

            // 拖拽中实时 dp 宽度 / 磁吸收起提示徽标
            AnimatedVisibility(
                visible = isDragging,
                enter = fadeIn(tween(110)),
                exit = fadeOut(tween(110)),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = (animatedWidth + 14f).coerceAtLeast(16f).dp),
            ) {
                val willCollapse = dragWidthDp < snapThreshold
                val badgeText = when {
                    willCollapse && effectiveCollapsed -> expandHintLabel
                    willCollapse -> collapseLabel
                    else -> "${dragWidthDp.roundToInt()} dp"
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (willCollapse) extColors.brandWarm else extColors.cardSurface,
                    border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.5f)),
                    shadowElevation = 6.dp,
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (willCollapse) {
                            if (extColors.isDark) Color(0xFF161412) else Color(0xFFFAF7F2)
                        } else {
                            extColors.brandWarm
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}

/**
 * 侧栏完全收起时右侧顶角可复用的极简「展开侧栏」小药丸按钮。
 */
@Composable
fun YorozuyaExpandPaneChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    Row(
        modifier = modifier
            .height(30.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(extColors.brandWarm.copy(alpha = 0.14f))
            .border(1.dp, extColors.brandWarm.copy(alpha = 0.36f), RoundedCornerShape(999.dp))
            .yorozuyaClickable(pressedScale = 0.95f, haptic = true, onClick = onClick)
            .padding(start = 7.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = "展开$label",
            tint = extColors.brandWarm,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = extColors.brandWarm,
            maxLines = 1,
        )
    }
}
