package dev.yorozuya.app.tools.lens

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val LensDarkBg = Color(0xF5181512)
private val LensCardBg = Color(0xFF1F1C18)
private val LensRecessed = Color(0xFF13110F)
private val LensAmber = Color(0xFFD9A773)
private val LensIvory = Color(0xFFEFE9DE)
private val LensInk = Color(0xFF161412)
private val LensTextPrimary = Color(0xFFF4EFE6)
private val LensTextSecondary = Color(0xFFA89E92)
private val LensSuccess = Color(0xFF88B397)
private val LensHairline = Color(0x22F4EFE6)

/**
 * 贴边半隐暖琥珀耳标（Window 1）。
 * 全屏双语译激活时高亮为收起按钮（点击即可一键收起译层）。
 */
@Composable
internal fun EdgeDockHandleView(
    dockOnRight: Boolean,
    semiHidden: Boolean,
    projectionActive: Boolean,
    fullOverlayActive: Boolean,
    opacityAlpha: Float,
    modifier: Modifier = Modifier,
) {
    val effectiveSemiHidden = semiHidden && !fullOverlayActive
    val visualWidth by animateDpAsState(
        targetValue = if (effectiveSemiHidden) 9.dp else 38.dp,
        animationSpec = tween(200),
        label = "dockWidth",
    )
    val hitWidth by animateDpAsState(
        targetValue = if (effectiveSemiHidden) 24.dp else 40.dp,
        animationSpec = tween(200),
        label = "dockHitWidth",
    )
    val height by animateDpAsState(
        targetValue = if (effectiveSemiHidden) 56.dp else 48.dp,
        animationSpec = tween(200),
        label = "dockHeight",
    )
    val shape = if (dockOnRight) {
        RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp)
    } else {
        RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp)
    }

    // 外层保留 24dp 透明热区，半隐视觉仍保持 9dp 极简暖琥珀条，曲面屏和单手操作都能轻松点中
    Box(
        modifier = modifier
            .width(hitWidth)
            .height(height),
        contentAlignment = if (dockOnRight) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .alpha(if (effectiveSemiHidden) opacityAlpha.coerceIn(0.45f, 0.95f) else 1f)
                .width(visualWidth)
                .height(height)
                .clip(shape)
                .background(
                    when {
                        fullOverlayActive -> Brush.verticalGradient(listOf(LensIvory, Color(0xFFE2D8C8)))
                        effectiveSemiHidden -> Brush.verticalGradient(listOf(Color(0xD8E2B47E), Color(0xD8B87A4B)))
                        else -> Brush.verticalGradient(listOf(Color(0xF0221E1A), Color(0xF0181512)))
                    },
                )
                .border(
                    width = if (effectiveSemiHidden) 0.dp else 1.2.dp,
                    color = if (effectiveSemiHidden) Color.Transparent else LensAmber.copy(alpha = 0.6f),
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (!effectiveSemiHidden) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (fullOverlayActive) Icons.Outlined.Close else Icons.Outlined.CenterFocusWeak,
                        contentDescription = if (fullOverlayActive) "收起全屏译文" else "屏幕翻译",
                        tint = if (fullOverlayActive) LensInk else LensAmber,
                        modifier = Modifier.size(18.dp),
                    )
                    if (projectionActive && !fullOverlayActive) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 3.dp, y = (-3).dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(LensSuccess),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 拖出准星 + 实时磁吸高亮层（非拦截触摸，纯视觉反馈 + 底部暂隐槽）。
 */
@Composable
internal fun DragHighlightOverlay(
    pointerX: Float,
    pointerY: Float,
    snappedNode: ScreenTextNode?,
    inStashZone: Boolean,
) {
    val density = LocalDensity.current
    val fallbackBoxPx = with(density) { 126.dp.toPx() }

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val target = snappedNode?.rect
            if (target != null && !inStashZone) {
                drawRoundRect(
                    color = LensAmber.copy(alpha = 0.14f),
                    topLeft = Offset(target.left.toFloat(), target.top.toFloat()),
                    size = Size(target.width.toFloat(), target.height.toFloat()),
                    cornerRadius = CornerRadius(22f, 22f),
                )
                drawRoundRect(
                    color = LensAmber,
                    topLeft = Offset(target.left.toFloat(), target.top.toFloat()),
                    size = Size(target.width.toFloat(), target.height.toFloat()),
                    cornerRadius = CornerRadius(22f, 22f),
                    style = Stroke(width = 4f),
                )
            } else if (!inStashZone) {
                val half = fallbackBoxPx / 2f
                drawRoundRect(
                    color = LensAmber.copy(alpha = 0.10f),
                    topLeft = Offset(pointerX - half, pointerY - half * 0.65f),
                    size = Size(fallbackBoxPx, fallbackBoxPx * 1.3f),
                    cornerRadius = CornerRadius(20f, 20f),
                )
                drawRoundRect(
                    color = LensAmber.copy(alpha = 0.85f),
                    topLeft = Offset(pointerX - half, pointerY - half * 0.65f),
                    size = Size(fallbackBoxPx, fallbackBoxPx * 1.3f),
                    cornerRadius = CornerRadius(20f, 20f),
                    style = Stroke(width = 3f),
                )
            }

            val r = 44f
            drawCircle(color = Color(0xDD181512), radius = r, center = Offset(pointerX, pointerY))
            drawCircle(
                color = if (inStashZone) Color(0xFFE05263) else LensAmber,
                radius = r,
                center = Offset(pointerX, pointerY),
                style = Stroke(width = 4.5f),
            )
            drawLine(
                color = LensAmber.copy(alpha = 0.78f),
                start = Offset(pointerX - r - 10f, pointerY),
                end = Offset(pointerX + r + 10f, pointerY),
                strokeWidth = 2f,
            )
            drawLine(
                color = LensAmber.copy(alpha = 0.78f),
                start = Offset(pointerX, pointerY - r - 10f),
                end = Offset(pointerX, pointerY + r + 10f),
                strokeWidth = 2f,
            )
        }

        if (!inStashZone) {
            val tagText = if (snappedNode != null) "已选中段落" else "松手识别此处画面"
            val tagY = ((snappedNode?.rect?.top ?: (pointerY - 88f).toInt()) - 44).coerceAtLeast(64)
            val tagX = ((snappedNode?.rect?.left ?: (pointerX - 70f).toInt())).coerceAtLeast(24)
            Box(
                modifier = Modifier
                    .offset { IntOffset(tagX, tagY) }
                    .clip(RoundedCornerShape(999.dp))
                    .background(LensDarkBg)
                    .border(1.dp, LensAmber.copy(alpha = 0.48f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = tagText,
                    color = LensAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        val stashBg by animateColorAsState(
            targetValue = if (inStashZone) Color(0xE8D95338) else LensDarkBg,
            label = "stashBg",
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 44.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(stashBg)
                .border(1.dp, LensHairline, RoundedCornerShape(999.dp))
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.VisibilityOff,
                contentDescription = null,
                tint = LensTextPrimary,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = if (inStashZone) "松手暂隐至通知栏" else "拖到此处暂隐至通知栏",
                color = LensTextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/**
 * 轻点耳标展开的 5 键扇形轮盘（与原耳标像素级重合、彻底消除双耳标重叠）。
 */
@Composable
internal fun RadialArcMenuOverlay(
    dockOnRight: Boolean,
    anchorCenterYPx: Float,
    projectionActive: Boolean,
    modeShortLabel: String,
    onSelectCrop: () -> Unit,
    onSelectFullScreen: () -> Unit,
    onSelectWordPicker: () -> Unit,
    onToggleProjection: () -> Unit,
    onOpenQuickSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x66141210))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
    ) {
        val density = LocalDensity.current
        val maxHPx = with(density) { maxHeight.toPx() }
        val safeMarginPx = with(density) { 170.dp.toPx() }
        val centerYPx = anchorCenterYPx.coerceIn(safeMarginPx, (maxHPx - safeMarginPx).coerceAtLeast(safeMarginPx))

        val items = listOf(
            Triple("圈选截译", Icons.Outlined.Crop, onSelectCrop),
            Triple("全屏双语", Icons.Outlined.Translate, onSelectFullScreen),
            Triple("屏幕取字", Icons.Outlined.TextFields, onSelectWordPicker),
            Triple(if (projectionActive) "停投影" else "投影模式", Icons.Outlined.Cast, onToggleProjection),
            Triple("设置·$modeShortLabel", Icons.Outlined.Tune, onOpenQuickSettings),
        )
        val yOffsetsDp = listOf((-112).dp, (-56).dp, 0.dp, 56.dp, 112.dp)
        val xOffsetsDp = listOf(54.dp, 98.dp, 114.dp, 98.dp, 54.dp)

        items.forEachIndexed { idx, (label, icon, action) ->
            val yPx = centerYPx + with(density) { yOffsetsDp[idx].toPx() }
            val xOff = xOffsetsDp[idx]
            Row(
                modifier = Modifier
                    .align(if (dockOnRight) Alignment.TopEnd else Alignment.TopStart)
                    .offset {
                        val xPx = with(density) { xOff.roundToPx() }
                        IntOffset(if (dockOnRight) -xPx else xPx, (yPx - with(density) { 19.dp.toPx() }).roundToInt())
                    }
                    .clip(RoundedCornerShape(999.dp))
                    .background(LensDarkBg)
                    .border(1.dp, LensAmber.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                    .clickable(onClick = action)
                    .padding(horizontal = 13.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (idx == 3 && projectionActive) LensSuccess else LensAmber,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = label,
                    color = LensTextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        // 中心关闭耳标（精确对准原耳标中心坐标）
        val hubShape = if (dockOnRight) {
            RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp)
        } else {
            RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp)
        }
        Box(
            modifier = Modifier
                .align(if (dockOnRight) Alignment.TopEnd else Alignment.TopStart)
                .offset { IntOffset(0, (centerYPx - with(density) { 23.dp.toPx() }).roundToInt()) }
                .width(38.dp)
                .height(46.dp)
                .clip(hubShape)
                .background(LensCardBg)
                .border(1.2.dp, LensAmber.copy(alpha = 0.65f), hubShape)
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "关闭轮盘",
                tint = LensAmber,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

data class FloatingResultUiState(
    val sourceLabel: String,
    val sourceText: String,
    val translatedText: String,
    val furiganaLine: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val pinned: Boolean = false,
    val savedSuccess: Boolean = false,
    val canDeepReadImage: Boolean = false,
    val placement: FloatingCardPlacement,
    val fontSizeSp: Float = 14.5f,
    val cardBgAlpha: Float = 0.94f,
    val defaultExpandOriginal: Boolean = false,
)

/**
 * 深夜咖啡磨砂译文浮卡：
 * - 未钉住（pinned = false）：全屏透明外框，点空白区立即收起；
 * - 已钉住（pinned = true）：宿主窗口自动收窄为仅包住卡片大小（FLAG_NOT_TOUCH_MODAL），
 *   底层 App 完全可自由滑动/点击/输入，按住顶栏拖动直接平移悬浮窗口！
 */
@Composable
internal fun FloatingResultCardOverlay(
    state: FloatingResultUiState,
    onCopy: () -> Unit,
    onWordPick: () -> Unit,
    onTogglePin: () -> Unit,
    onPinnedWindowDrag: (dx: Float, dy: Float) -> Unit,
    onDeepRead: () -> Unit,
    onSaveRecord: () -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    var unpinnedX by remember(state.placement) { mutableFloatStateOf(state.placement.x.toFloat()) }
    var unpinnedY by remember(state.placement) { mutableFloatStateOf(state.placement.y.toFloat()) }
    var showOriginal by remember(state.sourceText, state.defaultExpandOriginal) {
        mutableStateOf(state.defaultExpandOriginal)
    }

    val cardModifier = if (state.pinned) {
        Modifier
            .width(with(density) { state.placement.width.toDp() })
            .heightIn(max = with(density) { state.placement.maxHeight.toDp() })
    } else {
        Modifier
            .offset { IntOffset(unpinnedX.roundToInt(), unpinnedY.roundToInt()) }
            .width(with(density) { state.placement.width.toDp() })
            .heightIn(max = with(density) { state.placement.maxHeight.toDp() })
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
    }

    val cardContent: @Composable () -> Unit = {
        Surface(
            modifier = cardModifier,
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF181512).copy(alpha = state.cardBgAlpha),
            border = BorderStroke(
                width = if (state.pinned) 1.3.dp else 1.dp,
                color = if (state.pinned) LensAmber.copy(alpha = 0.62f) else LensAmber.copy(alpha = 0.36f),
            ),
            shadowElevation = 14.dp,
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(state.pinned) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                if (state.pinned) {
                                    onPinnedWindowDrag(dragAmount.x, dragAmount.y)
                                } else {
                                    unpinnedX += dragAmount.x
                                    unpinnedY += dragAmount.y
                                }
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (state.pinned) "${state.sourceLabel} · 已钉住" else state.sourceLabel,
                            color = LensAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (state.loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(11.dp),
                                strokeWidth = 1.6.dp,
                                color = LensAmber,
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (state.sourceText.isNotBlank()) {
                            Text(
                                text = if (showOriginal) "隐藏原文" else "看原文",
                                color = LensTextSecondary,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { showOriginal = !showOriginal }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(0x1AF4EFE6))
                                .clickable(onClick = onDismiss),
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

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        state.error != null && state.translatedText.isBlank() -> {
                            Text(
                                text = state.error,
                                color = Color(0xFFE07A6B),
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                            )
                        }
                        state.translatedText.isBlank() && state.loading -> {
                            Text(
                                text = "正在识别并翻译...",
                                color = LensTextSecondary,
                                fontSize = 13.sp,
                            )
                        }
                        else -> {
                            Text(
                                text = state.translatedText,
                                color = LensTextPrimary,
                                fontSize = state.fontSizeSp.sp,
                                lineHeight = (state.fontSizeSp * 1.52f).sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }

                    if (!state.furiganaLine.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(Color(0x0EF4EFE6))
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = state.furiganaLine,
                                color = LensAmber.copy(alpha = 0.92f),
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                            )
                        }
                    }

                    if (showOriginal && state.sourceText.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(Color(0x0CF4EFE6))
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = state.sourceText,
                                color = LensTextSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 17.sp,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CardActionPill(
                        label = "复制",
                        icon = Icons.Outlined.ContentCopy,
                        modifier = Modifier.weight(1f),
                        onClick = onCopy,
                    )
                    CardActionPill(
                        label = "取字",
                        icon = Icons.Outlined.TextFields,
                        modifier = Modifier.weight(1f),
                        onClick = onWordPick,
                    )
                    CardActionPill(
                        label = if (state.pinned) "取消钉" else "钉住",
                        icon = Icons.Outlined.PushPin,
                        highlighted = state.pinned,
                        modifier = Modifier.weight(1f),
                        onClick = onTogglePin,
                    )
                    if (state.canDeepReadImage) {
                        CardActionPill(
                            label = "精读",
                            icon = Icons.Outlined.AutoAwesome,
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = onDeepRead,
                        )
                    } else {
                        CardActionPill(
                            label = if (state.savedSuccess) "已存" else "收藏",
                            icon = Icons.Outlined.BookmarkBorder,
                            primary = !state.savedSuccess,
                            modifier = Modifier.weight(1f),
                            onClick = onSaveRecord,
                        )
                    }
                }
            }
        }
    }

    if (state.pinned) {
        cardContent()
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        ) {
            cardContent()
        }
    }
}

private enum class CropDragHandle {
    NONE,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    LEFT_EDGE,
    RIGHT_EDGE,
    TOP_EDGE,
    BOTTOM_EDGE,
    MOVE_INSIDE,
    NEW_BOX,
}

private data class CropBoxF(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/**
 * 冻结屏专业框选层：
 * - 支持拖四角把手自由缩放、拖四边中点单边微调、拖框内整体平移；
 * - 支持点选区右上角「×」或点空白处取消选中，再在任意位置重新拉框；
 * - 支持一键「翻译」「取字」「精读」「取消选中」「全屏识译」「退出」。
 */
@Composable
internal fun FrozenCropOverlay(
    frozenBitmap: Bitmap,
    onTranslateRect: (ScreenRect) -> Unit,
    onPickWordsRect: (ScreenRect) -> Unit,
    onDeepReadRect: (ScreenRect) -> Unit,
    onDismiss: () -> Unit,
) {
    val imageBitmap = remember(frozenBitmap) { frozenBitmap.asImageBitmap() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val minSizePx = with(density) { 64.dp.toPx() }
        val cornerHitPx = with(density) { 36.dp.toPx() }
        val edgeHitPx = with(density) { 26.dp.toPx() }

        var box by remember(wPx, hPx) {
            mutableStateOf<CropBoxF?>(
                CropBoxF(
                    left = wPx * 0.12f,
                    top = hPx * 0.28f,
                    right = wPx * 0.88f,
                    bottom = hPx * 0.56f,
                ),
            )
        }
        var activeHandle by remember { mutableStateOf(CropDragHandle.NONE) }
        var anchorX by remember { mutableFloatStateOf(0f) }
        var anchorY by remember { mutableFloatStateOf(0f) }

        fun detectHandle(x: Float, y: Float, cur: CropBoxF?): CropDragHandle {
            if (cur == null) return CropDragHandle.NEW_BOX
            if (hypot(x - cur.left, y - cur.top) <= cornerHitPx) return CropDragHandle.TOP_LEFT
            if (hypot(x - cur.right, y - cur.top) <= cornerHitPx) return CropDragHandle.TOP_RIGHT
            if (hypot(x - cur.left, y - cur.bottom) <= cornerHitPx) return CropDragHandle.BOTTOM_LEFT
            if (hypot(x - cur.right, y - cur.bottom) <= cornerHitPx) return CropDragHandle.BOTTOM_RIGHT
            if (y in cur.top..cur.bottom && abs(x - cur.left) <= edgeHitPx) return CropDragHandle.LEFT_EDGE
            if (y in cur.top..cur.bottom && abs(x - cur.right) <= edgeHitPx) return CropDragHandle.RIGHT_EDGE
            if (x in cur.left..cur.right && abs(y - cur.top) <= edgeHitPx) return CropDragHandle.TOP_EDGE
            if (x in cur.left..cur.right && abs(y - cur.bottom) <= edgeHitPx) return CropDragHandle.BOTTOM_EDGE
            if (x in cur.left..cur.right && y in cur.top..cur.bottom) return CropDragHandle.MOVE_INSIDE
            return CropDragHandle.NEW_BOX
        }

        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(wPx, hPx) {
                    detectTapGestures { tap ->
                        val cur = box
                        if (cur != null && (tap.x !in cur.left..cur.right || tap.y !in cur.top..cur.bottom)) {
                            // 点选区外空白立即取消选中
                            box = null
                        }
                    }
                }
                .pointerInput(wPx, hPx) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val sx = start.x.coerceIn(0f, wPx)
                            val sy = start.y.coerceIn(0f, hPx)
                            anchorX = sx
                            anchorY = sy
                            activeHandle = detectHandle(sx, sy, box)
                            if (activeHandle == CropDragHandle.NEW_BOX) {
                                box = CropBoxF(sx, sy, sx, sy)
                            }
                        },
                        onDragEnd = {
                            val cur = box
                            if (cur != null && (cur.right - cur.left < minSizePx * 0.5f || cur.bottom - cur.top < minSizePx * 0.5f)) {
                                box = null
                            }
                            activeHandle = CropDragHandle.NONE
                        },
                        onDragCancel = { activeHandle = CropDragHandle.NONE },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val cx = change.position.x.coerceIn(0f, wPx)
                            val cy = change.position.y.coerceIn(0f, hPx)
                            val cur = box ?: return@detectDragGestures
                            box = when (activeHandle) {
                                CropDragHandle.NEW_BOX -> CropBoxF(
                                    left = min(anchorX, cx),
                                    top = min(anchorY, cy),
                                    right = max(anchorX, cx),
                                    bottom = max(anchorY, cy),
                                )
                                CropDragHandle.MOVE_INSIDE -> {
                                    val bw = cur.right - cur.left
                                    val bh = cur.bottom - cur.top
                                    val nl = (cur.left + dragAmount.x).coerceIn(0f, (wPx - bw).coerceAtLeast(0f))
                                    val nt = (cur.top + dragAmount.y).coerceIn(0f, (hPx - bh).coerceAtLeast(0f))
                                    CropBoxF(nl, nt, nl + bw, nt + bh)
                                }
                                CropDragHandle.TOP_LEFT -> cur.copy(
                                    left = cx.coerceIn(0f, cur.right - minSizePx),
                                    top = cy.coerceIn(0f, cur.bottom - minSizePx),
                                )
                                CropDragHandle.TOP_RIGHT -> cur.copy(
                                    right = cx.coerceIn(cur.left + minSizePx, wPx),
                                    top = cy.coerceIn(0f, cur.bottom - minSizePx),
                                )
                                CropDragHandle.BOTTOM_LEFT -> cur.copy(
                                    left = cx.coerceIn(0f, cur.right - minSizePx),
                                    bottom = cy.coerceIn(cur.top + minSizePx, hPx),
                                )
                                CropDragHandle.BOTTOM_RIGHT -> cur.copy(
                                    right = cx.coerceIn(cur.left + minSizePx, wPx),
                                    bottom = cy.coerceIn(cur.top + minSizePx, hPx),
                                )
                                CropDragHandle.LEFT_EDGE -> cur.copy(left = cx.coerceIn(0f, cur.right - minSizePx))
                                CropDragHandle.RIGHT_EDGE -> cur.copy(right = cx.coerceIn(cur.left + minSizePx, wPx))
                                CropDragHandle.TOP_EDGE -> cur.copy(top = cy.coerceIn(0f, cur.bottom - minSizePx))
                                CropDragHandle.BOTTOM_EDGE -> cur.copy(bottom = cy.coerceIn(cur.top + minSizePx, hPx))
                                CropDragHandle.NONE -> cur
                            }
                        },
                    )
                },
        ) {
            val dim = Color(0x88141210)
            val cur = box
            if (cur == null) {
                drawRect(dim, topLeft = Offset.Zero, size = size)
            } else {
                val l = min(cur.left, cur.right)
                val r = max(cur.left, cur.right)
                val t = min(cur.top, cur.bottom)
                val b = max(cur.top, cur.bottom)

                drawRect(dim, topLeft = Offset.Zero, size = Size(size.width, t))
                drawRect(dim, topLeft = Offset(0f, b), size = Size(size.width, (size.height - b).coerceAtLeast(0f)))
                drawRect(dim, topLeft = Offset(0f, t), size = Size(l, (b - t).coerceAtLeast(0f)))
                drawRect(dim, topLeft = Offset(r, t), size = Size((size.width - r).coerceAtLeast(0f), (b - t).coerceAtLeast(0f)))

                if (r - l > 20f && b - t > 20f) {
                    drawRoundRect(
                        color = LensAmber,
                        topLeft = Offset(l, t),
                        size = Size(r - l, b - t),
                        cornerRadius = CornerRadius(14f, 14f),
                        style = Stroke(width = 3.5f),
                    )
                    // 四角 L 形可拖动缩放把手
                    val arm = 30f
                    val strokeW = 7f
                    // TL
                    drawLine(LensIvory, Offset(l, t), Offset(l + arm, t), strokeW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(l, t), Offset(l, t + arm), strokeW, StrokeCap.Round)
                    // TR
                    drawLine(LensIvory, Offset(r, t), Offset(r - arm, t), strokeW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(r, t), Offset(r, t + arm), strokeW, StrokeCap.Round)
                    // BL
                    drawLine(LensIvory, Offset(l, b), Offset(l + arm, b), strokeW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(l, b), Offset(l, b - arm), strokeW, StrokeCap.Round)
                    // BR
                    drawLine(LensIvory, Offset(r, b), Offset(r - arm, b), strokeW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(r, b), Offset(r, b - arm), strokeW, StrokeCap.Round)

                    // 四边中点微调短条
                    val midX = (l + r) / 2f
                    val midY = (t + b) / 2f
                    val barHalf = 20f
                    val edgeColor = LensIvory.copy(alpha = 0.82f)
                    drawLine(edgeColor, Offset(midX - barHalf, t), Offset(midX + barHalf, t), 6f, StrokeCap.Round)
                    drawLine(edgeColor, Offset(midX - barHalf, b), Offset(midX + barHalf, b), 6f, StrokeCap.Round)
                    drawLine(edgeColor, Offset(l, midY - barHalf), Offset(l, midY + barHalf), 6f, StrokeCap.Round)
                    drawLine(edgeColor, Offset(r, midY - barHalf), Offset(r, midY + barHalf), 6f, StrokeCap.Round)
                }
            }
        }

        // 选区右上方独立取消选中微钮（错开右上角缩放把手，保证四角全部顺手可拖）
        val activeBox = box
        if (activeBox != null && activeBox.right - activeBox.left > 60f) {
            val btnSizePx = with(density) { 28.dp.toPx() }
            val gapPx = with(density) { 10.dp.toPx() }
            val btnX = (activeBox.right - btnSizePx).coerceIn(16f, wPx - btnSizePx - 16f)
            val btnY = (activeBox.top - btnSizePx - gapPx).coerceIn(64f, hPx - 140f)
            Box(
                modifier = Modifier
                    .offset { IntOffset(btnX.roundToInt(), btnY.roundToInt()) }
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(LensDarkBg)
                    .border(1.2.dp, LensAmber, CircleShape)
                    .clickable { box = null },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "取消选中",
                    tint = LensIvory,
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        // 顶部提示与退出条（留出安全状态栏距）
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 46.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(LensDarkBg)
                .border(1.dp, LensAmber.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Crop,
                contentDescription = null,
                tint = LensAmber,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = if (activeBox != null) "拖四角调大小 · 点空白取消选中" else "在画面任意处拖动框选",
                color = LensTextPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "退出",
                color = LensTextSecondary,
                fontSize = 11.5.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0x18F4EFE6))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }

        fun mapBoxToBitmap(target: CropBoxF): ScreenRect {
            val scaleX = frozenBitmap.width.toFloat() / wPx.coerceAtLeast(1f)
            val scaleY = frozenBitmap.height.toFloat() / hPx.coerceAtLeast(1f)
            val rl = (min(target.left, target.right) * scaleX).roundToInt().coerceIn(0, frozenBitmap.width - 1)
            val rt = (min(target.top, target.bottom) * scaleY).roundToInt().coerceIn(0, frozenBitmap.height - 1)
            val rr = (max(target.left, target.right) * scaleX).roundToInt().coerceIn(rl + 1, frozenBitmap.width)
            val rb = (max(target.top, target.bottom) * scaleY).roundToInt().coerceIn(rt + 1, frozenBitmap.height)
            return ScreenRect(rl, rt, rr, rb)
        }

        // 底部操作胶囊
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 44.dp, start = 18.dp, end = 18.dp)
                .widthIn(max = 380.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(LensDarkBg)
                .border(1.dp, LensAmber.copy(alpha = 0.36f), RoundedCornerShape(14.dp))
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (activeBox != null) {
                CardActionPill(
                    label = "翻译",
                    icon = Icons.Outlined.Translate,
                    primary = true,
                    modifier = Modifier.weight(1f),
                    onClick = { onTranslateRect(mapBoxToBitmap(activeBox)) },
                )
                CardActionPill(
                    label = "取字",
                    icon = Icons.Outlined.TextFields,
                    modifier = Modifier.weight(1f),
                    onClick = { onPickWordsRect(mapBoxToBitmap(activeBox)) },
                )
                CardActionPill(
                    label = "精读",
                    icon = Icons.Outlined.AutoAwesome,
                    modifier = Modifier.weight(1f),
                    onClick = { onDeepReadRect(mapBoxToBitmap(activeBox)) },
                )
                CardActionPill(
                    label = "取消选",
                    icon = Icons.Outlined.Refresh,
                    modifier = Modifier.weight(1f),
                    onClick = { box = null },
                )
            } else {
                CardActionPill(
                    label = "全屏识译",
                    icon = Icons.Outlined.Translate,
                    primary = true,
                    modifier = Modifier.weight(1.2f),
                    onClick = { onTranslateRect(ScreenRect(0, 0, frozenBitmap.width, frozenBitmap.height)) },
                )
                CardActionPill(
                    label = "退出框选",
                    icon = Icons.Outlined.Close,
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss,
                )
            }
        }
    }
}

data class FullScreenTranslatedBlock(
    val node: ScreenTextNode,
    val translated: String,
    val loading: Boolean,
)

/**
 * 全屏原位双语覆盖层（窗口设为 FLAG_NOT_TOUCHABLE 触摸穿透！
 * 底层页面正常可滑，一滑动自动收起；也可点边缘高亮的「×」耳标立刻收起）。
 */
@Composable
internal fun FullScreenBilingualOverlay(
    blocks: List<FullScreenTranslatedBlock>,
    fontSizeSp: Float,
) {
    val density = LocalDensity.current
    Box(modifier = Modifier.fillMaxSize()) {
        blocks.forEach { item ->
            val rect = item.node.rect
            val widthDp = with(density) { rect.width.coerceAtLeast(160).toDp() }
            // 优先贴在原文下方 2px，不遮原文，底部空间不足时再覆盖在原位
            val targetTop = rect.bottom + 2
            Box(
                modifier = Modifier
                    .offset { IntOffset(rect.left.coerceAtLeast(12), targetTop.coerceAtLeast(48)) }
                    .widthIn(min = 120.dp, max = widthDp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xEB181512))
                    .border(1.dp, LensAmber.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = if (item.translated.isBlank() && item.loading) "翻译中..." else item.translated,
                    color = LensTextPrimary,
                    fontSize = (fontSizeSp - 2f).coerceAtLeast(11.5f).sp,
                    lineHeight = ((fontSizeSp - 2f).coerceAtLeast(11.5f) * 1.42f).sp,
                )
            }
        }

        // 底部纯提示胶囊（不阻挡触摸；滑动页面或点边缘「×」耳标即可收起）
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 42.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(LensDarkBg)
                .border(1.dp, LensAmber.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                .padding(horizontal = 14.dp, vertical = 7.dp),
        ) {
            Text(
                text = "已对照翻译 ${blocks.size} 处 · 滑动页面或点边缘 × 收起",
                color = LensTextSecondary,
                fontSize = 11.5.sp,
            )
        }
    }
}

/**
 * 悬浮球原地「快捷设置」面板：
 * 无需离开当前 App，原地切换「本地优先 / 仅离线 / 仅 AI」、语种、字号、停靠侧、离线包下载与清空缓存。
 */
@Composable
internal fun QuickSettingsOverlay(
    config: ScreenLensConfig,
    packStatus: OfflinePackStatus,
    cacheCount: Int,
    onUpdateConfig: ((ScreenLensConfig) -> ScreenLensConfig) -> Unit,
    onDownloadOfflinePacks: () -> Unit,
    onClearCache: () -> Unit,
    onOpenFullHub: () -> Unit,
    onDismiss: () -> Unit,
) {
    val jaZhReady = packStatus.isPairReady("ja", "zh")
    val isDownloading = packStatus.downloadingLanguages.isNotEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x70141210))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 18.dp)
                .widthIn(max = 420.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(18.dp),
            color = LensDarkBg,
            border = BorderStroke(1.dp, LensAmber.copy(alpha = 0.40f)),
            shadowElevation = 18.dp,
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "悬浮译屏 · 快捷设置",
                        color = LensTextPrimary,
                        fontSize = 14.5.sp,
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

                // 翻译引擎策略（支持本地优先！）
                QuickSectionLabel("翻译模式（支持本地优先）")
                QuickSegmentRow(
                    options = LensTranslationMode.entries.map { it.shortLabel },
                    selectedIndex = LensTranslationMode.entries.indexOf(config.translationMode).coerceAtLeast(0),
                    onSelect = { idx ->
                        onUpdateConfig { it.copy(translationMode = LensTranslationMode.entries[idx]) }
                    },
                )
                Text(
                    text = config.translationMode.summary,
                    color = LensTextSecondary,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )

                // 离线语言包状态条
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(LensRecessed)
                        .border(1.dp, LensHairline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (jaZhReady) "日/中 离线翻译包已就绪" else "日/中 离线翻译包未下载",
                            color = if (jaZhReady) LensSuccess else LensTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (jaZhReady) "本地优先与仅离线模式可秒出大意" else "约 60MB，下载后断网也能翻",
                            color = LensTextSecondary,
                            fontSize = 10.5.sp,
                        )
                    }
                    if (!jaZhReady) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(LensIvory)
                                .clickable(enabled = !isDownloading, onClick = onDownloadOfflinePacks)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (isDownloading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.6.dp,
                                    color = LensInk,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.Download,
                                    contentDescription = null,
                                    tint = LensInk,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                            Text(
                                text = if (isDownloading) "下载中" else "下载包",
                                color = LensInk,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                // 目标语言与采集通道
                QuickSectionLabel("目标语言")
                val langs = listOf("zh-Hans" to "简体中文", "ja" to "日本語", "en" to "English")
                QuickSegmentRow(
                    options = langs.map { it.second },
                    selectedIndex = langs.indexOfFirst { it.first == config.targetLanguage }.coerceAtLeast(0),
                    onSelect = { idx -> onUpdateConfig { it.copy(targetLanguage = langs[idx].first) } },
                )

                QuickSectionLabel("译文字号 / 耳标贴边")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(modifier = Modifier.weight(1.3f)) {
                        QuickSegmentRow(
                            options = LensFontSize.entries.map { it.label },
                            selectedIndex = LensFontSize.entries.indexOf(config.resultFontSize).coerceAtLeast(0),
                            onSelect = { idx -> onUpdateConfig { it.copy(resultFontSize = LensFontSize.entries[idx]) } },
                        )
                    }
                    Box(modifier = Modifier.weight(0.9f)) {
                        QuickSegmentRow(
                            options = listOf("左贴边", "右贴边"),
                            selectedIndex = if (config.dockOnRight) 1 else 0,
                            onSelect = { idx -> onUpdateConfig { it.copy(dockOnRight = idx == 1) } },
                        )
                    }
                }

                // 快捷开关胶囊
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    QuickToggleChip(
                        label = "假名注音",
                        active = config.showFuriganaHint,
                        modifier = Modifier.weight(1f),
                        onClick = { onUpdateConfig { it.copy(showFuriganaHint = !it.showFuriganaHint) } },
                    )
                    QuickToggleChip(
                        label = "默认看原文",
                        active = config.expandOriginalByDefault,
                        modifier = Modifier.weight(1f),
                        onClick = { onUpdateConfig { it.copy(expandOriginalByDefault = !it.expandOriginalByDefault) } },
                    )
                    QuickToggleChip(
                        label = "贴边半隐",
                        active = config.edgeAutoHide,
                        modifier = Modifier.weight(1f),
                        onClick = { onUpdateConfig { it.copy(edgeAutoHide = !it.edgeAutoHide) } },
                    )
                }

                // 底部动作
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CardActionPill(
                        label = "清缓存($cacheCount)",
                        icon = Icons.Outlined.DeleteSweep,
                        modifier = Modifier.weight(1f),
                        onClick = onClearCache,
                    )
                    CardActionPill(
                        label = "全部模型与手势设置",
                        icon = Icons.Outlined.Tune,
                        primary = true,
                        modifier = Modifier.weight(1.4f),
                        onClick = onOpenFullHub,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickSectionLabel(text: String) {
    Text(
        text = text,
        color = LensTextSecondary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun QuickSegmentRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(LensRecessed)
            .border(1.dp, LensHairline, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val on = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (on) LensIvory else Color.Transparent)
                    .clickable { onSelect(idx) }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (on) LensInk else LensTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun QuickToggleChip(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (active) LensAmber.copy(alpha = 0.22f) else LensRecessed)
            .border(1.dp, if (active) LensAmber.copy(alpha = 0.65f) else LensHairline, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) Color(0xFFFFF5E6) else LensTextSecondary,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/**
 * 屏幕取字分词弹层。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WordPickerOverlay(
    rawText: String,
    onCopySelected: (String) -> Unit,
    onTranslateSelected: (String) -> Unit,
    onSpeakSelected: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = remember(rawText) { JapaneseTokenSplitter.tokenize(rawText) }
    var selectedIndices by remember(rawText) { mutableStateOf(setOf<Int>()) }
    val selectedText = remember(tokens, selectedIndices) {
        if (selectedIndices.isEmpty()) rawText.trim()
        else selectedIndices.sorted().mapNotNull { tokens.getOrNull(it) }.joinToString("")
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x70141210))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 18.dp)
                .widthIn(max = 420.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(18.dp),
            color = LensDarkBg,
            border = BorderStroke(1.dp, LensAmber.copy(alpha = 0.36f)),
            shadowElevation = 16.dp,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "屏幕取字（点选词块）",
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

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        tokens.forEachIndexed { idx, token ->
                            val selected = idx in selectedIndices
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) LensAmber.copy(alpha = 0.24f) else LensCardBg)
                                    .border(
                                        1.dp,
                                        if (selected) LensAmber else LensHairline,
                                        RoundedCornerShape(8.dp),
                                    )
                                    .clickable {
                                        selectedIndices = if (selected) selectedIndices - idx else selectedIndices + idx
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = token,
                                    color = if (selected) Color(0xFFFFF5E6) else LensTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CardActionPill(
                        label = "复制",
                        icon = Icons.Outlined.ContentCopy,
                        modifier = Modifier.weight(1f),
                        onClick = { onCopySelected(selectedText) },
                    )
                    CardActionPill(
                        label = "朗读",
                        icon = Icons.AutoMirrored.Outlined.VolumeUp,
                        modifier = Modifier.weight(1f),
                        onClick = { onSpeakSelected(selectedText) },
                    )
                    CardActionPill(
                        label = "查译",
                        icon = Icons.Outlined.Translate,
                        primary = true,
                        modifier = Modifier.weight(1.1f),
                        onClick = { onTranslateSelected(selectedText) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CardActionPill(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = when {
        primary -> LensIvory
        highlighted -> LensAmber.copy(alpha = 0.22f)
        else -> Color(0x14F4EFE6)
    }
    val fg = when {
        primary -> LensInk
        highlighted -> LensAmber
        else -> LensTextPrimary.copy(alpha = 0.90f)
    }
    Row(
        modifier = modifier
            .height(31.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
