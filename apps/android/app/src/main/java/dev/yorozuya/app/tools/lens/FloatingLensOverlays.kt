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
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Translate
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val LensDarkBg = Color(0xF5181512)
private val LensCardBg = Color(0xFF1F1C18)
private val LensAmber = Color(0xFFD9A773)
private val LensIvory = Color(0xFFEFE9DE)
private val LensInk = Color(0xFF161412)
private val LensTextPrimary = Color(0xFFF4EFE6)
private val LensTextSecondary = Color(0xFFA89E92)
private val LensSuccess = Color(0xFF88B397)
private val LensHairline = Color(0x22F4EFE6)

/**
 * 贴边半隐暖琥珀耳标（Window 1）。
 */
@Composable
internal fun EdgeDockHandleView(
    dockOnRight: Boolean,
    semiHidden: Boolean,
    projectionActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val width by animateDpAsState(
        targetValue = if (semiHidden) 8.dp else 38.dp,
        animationSpec = tween(220),
        label = "dockWidth",
    )
    val height by animateDpAsState(
        targetValue = if (semiHidden) 52.dp else 46.dp,
        animationSpec = tween(220),
        label = "dockHeight",
    )
    val shape = if (dockOnRight) {
        RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp)
    } else {
        RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp)
    }

    Box(
        modifier = modifier
            .width(width)
            .height(height)
            .clip(shape)
            .background(
                if (semiHidden) {
                    Brush.verticalGradient(listOf(Color(0xBBE2B47E), Color(0xBBB87A4B)))
                } else {
                    Brush.verticalGradient(listOf(Color(0xEE221E1A), Color(0xEE181512)))
                },
            )
            .border(
                width = if (semiHidden) 0.dp else 1.2.dp,
                color = if (semiHidden) Color.Transparent else LensAmber.copy(alpha = 0.55f),
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!semiHidden) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.CenterFocusWeak,
                    contentDescription = "屏幕翻译",
                    tint = LensAmber,
                    modifier = Modifier.size(18.dp),
                )
                if (projectionActive) {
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
    val fallbackBoxPx = with(density) { 120.dp.toPx() }

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val target = snappedNode?.rect
            if (target != null && !inStashZone) {
                drawRoundRect(
                    color = LensAmber.copy(alpha = 0.14f),
                    topLeft = Offset(target.left.toFloat(), target.top.toFloat()),
                    size = Size(target.width.toFloat(), target.height.toFloat()),
                    cornerRadius = CornerRadius(24f, 24f),
                )
                drawRoundRect(
                    color = LensAmber,
                    topLeft = Offset(target.left.toFloat(), target.top.toFloat()),
                    size = Size(target.width.toFloat(), target.height.toFloat()),
                    cornerRadius = CornerRadius(24f, 24f),
                    style = Stroke(width = 4f),
                )
            } else if (!inStashZone) {
                // 未命中无障碍文本时，展示轻量局部图像采样提示框
                val half = fallbackBoxPx / 2f
                drawRoundRect(
                    color = LensAmber.copy(alpha = 0.10f),
                    topLeft = Offset(pointerX - half, pointerY - half * 0.65f),
                    size = Size(fallbackBoxPx, fallbackBoxPx * 1.3f),
                    cornerRadius = CornerRadius(22f, 22f),
                )
                drawRoundRect(
                    color = LensAmber.copy(alpha = 0.85f),
                    topLeft = Offset(pointerX - half, pointerY - half * 0.65f),
                    size = Size(fallbackBoxPx, fallbackBoxPx * 1.3f),
                    cornerRadius = CornerRadius(22f, 22f),
                    style = Stroke(width = 3f),
                )
            }

            // 暖琥珀精准准星环
            val r = 46f
            drawCircle(
                color = Color(0xDD181512),
                radius = r,
                center = Offset(pointerX, pointerY),
            )
            drawCircle(
                color = if (inStashZone) Color(0xFFE05263) else LensAmber,
                radius = r,
                center = Offset(pointerX, pointerY),
                style = Stroke(width = 4.5f),
            )
            drawLine(
                color = LensAmber.copy(alpha = 0.75f),
                start = Offset(pointerX - r - 10f, pointerY),
                end = Offset(pointerX + r + 10f, pointerY),
                strokeWidth = 2f,
            )
            drawLine(
                color = LensAmber.copy(alpha = 0.75f),
                start = Offset(pointerX, pointerY - r - 10f),
                end = Offset(pointerX, pointerY + r + 10f),
                strokeWidth = 2f,
            )
        }

        // 命中方式极简小标签
        if (!inStashZone) {
            val tagText = if (snappedNode != null) "已选中段落" else "松手识别此处画面"
            val tagY = ((snappedNode?.rect?.top ?: (pointerY - 88f).toInt()) - 42).coerceAtLeast(56)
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

        // 底部暂隐槽
        val stashBg by animateColorAsState(
            targetValue = if (inStashZone) Color(0xE8D95338) else LensDarkBg,
            label = "stashBg",
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 42.dp)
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
 * 轻点耳标展开的 4 键扇形轮盘。
 */
@Composable
internal fun RadialArcMenuOverlay(
    dockOnRight: Boolean,
    anchorYFraction: Float,
    projectionActive: Boolean,
    onSelectCrop: () -> Unit,
    onSelectFullScreen: () -> Unit,
    onSelectWordPicker: () -> Unit,
    onToggleProjection: () -> Unit,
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
        val centerYPx = (maxHPx * anchorYFraction).coerceIn(
            with(density) { 170.dp.toPx() },
            maxHPx - with(density) { 170.dp.toPx() },
        )

        val items = listOf(
            Triple("圈选截译", Icons.Outlined.Crop, onSelectCrop),
            Triple("全屏双语", Icons.Outlined.Translate, onSelectFullScreen),
            Triple("屏幕取字", Icons.Outlined.TextFields, onSelectWordPicker),
            Triple(if (projectionActive) "停投影" else "投影模式", Icons.Outlined.Cast, onToggleProjection),
        )
        val yOffsetsDp = listOf((-92).dp, (-34).dp, 26.dp, 86.dp)
        val xOffsetsDp = listOf(56.dp, 96.dp, 96.dp, 56.dp)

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
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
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
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        // 中心关闭耳标
        val hubShape = if (dockOnRight) {
            RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
        } else {
            RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
        }
        Box(
            modifier = Modifier
                .align(if (dockOnRight) Alignment.TopEnd else Alignment.TopStart)
                .offset { IntOffset(0, (centerYPx - with(density) { 25.dp.toPx() }).roundToInt()) }
                .width(44.dp)
                .height(50.dp)
                .clip(hubShape)
                .background(LensCardBg)
                .border(1.4.dp, LensAmber.copy(alpha = 0.65f), hubShape)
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
)

/**
 * 深夜咖啡磨砂译文浮卡：
 * - 未钉住时点空白区域立即收起；
 * - 钉住后按住顶部标题栏可自由拖动，方便边看译文边填日文表单。
 */
@Composable
internal fun FloatingResultCardOverlay(
    state: FloatingResultUiState,
    onCopy: () -> Unit,
    onWordPick: () -> Unit,
    onTogglePin: () -> Unit,
    onDeepRead: () -> Unit,
    onSaveRecord: () -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    var dragOffsetX by remember(state.placement) { mutableFloatStateOf(state.placement.x.toFloat()) }
    var dragOffsetY by remember(state.placement) { mutableFloatStateOf(state.placement.y.toFloat()) }
    var showOriginal by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!state.pinned) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    )
                } else {
                    Modifier
                },
            ),
    ) {
        Surface(
            modifier = Modifier
                .offset { IntOffset(dragOffsetX.roundToInt(), dragOffsetY.roundToInt()) }
                .width(with(density) { state.placement.width.toDp() })
                .heightIn(max = with(density) { state.placement.maxHeight.toDp() })
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(16.dp),
            color = LensDarkBg,
            border = BorderStroke(1.dp, LensAmber.copy(alpha = 0.38f)),
            shadowElevation = 14.dp,
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 顶栏（支持拖动摆放）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                dragOffsetX += dragAmount.x
                                dragOffsetY += dragAmount.y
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
                            text = state.sourceLabel,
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

                // 译文内容区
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
                                fontSize = 14.sp,
                                lineHeight = 22.sp,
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

                // 底栏操作键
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
                        label = if (state.pinned) "已钉" else "钉住",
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

/**
 * 冻结屏自由框选层（单帧截屏后全屏冻结，可拖拉任意区域裁剪翻译 / 取字 / VLM 精读）。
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

        var left by remember { mutableFloatStateOf(wPx * 0.12f) }
        var top by remember { mutableFloatStateOf(hPx * 0.28f) }
        var right by remember { mutableFloatStateOf(wPx * 0.88f) }
        var bottom by remember { mutableFloatStateOf(hPx * 0.56f) }
        var dragAnchorX by remember { mutableFloatStateOf(0f) }
        var dragAnchorY by remember { mutableFloatStateOf(0f) }

        // 冻结的原画面
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )

        // 暗罩 + 高亮暖琥珀选区框（支持直接手绘重拉选区）
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(wPx, hPx) {
                    detectDragGestures(
                        onDragStart = { start ->
                            dragAnchorX = start.x.coerceIn(0f, wPx)
                            dragAnchorY = start.y.coerceIn(0f, hPx)
                            left = dragAnchorX
                            right = dragAnchorX
                            top = dragAnchorY
                            bottom = dragAnchorY
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val cx = change.position.x.coerceIn(0f, wPx)
                            val cy = change.position.y.coerceIn(0f, hPx)
                            left = min(dragAnchorX, cx)
                            right = max(dragAnchorX, cx)
                            top = min(dragAnchorY, cy)
                            bottom = max(dragAnchorY, cy)
                        },
                    )
                },
        ) {
            val l = min(left, right)
            val r = max(left, right)
            val t = min(top, bottom)
            val b = max(top, bottom)
            val dim = Color(0x88141210)
            // 四周压暗，中间选区保持明亮清晰
            drawRect(dim, topLeft = Offset.Zero, size = Size(size.width, t))
            drawRect(dim, topLeft = Offset(0f, b), size = Size(size.width, (size.height - b).coerceAtLeast(0f)))
            drawRect(dim, topLeft = Offset(0f, t), size = Size(l, (b - t).coerceAtLeast(0f)))
            drawRect(dim, topLeft = Offset(r, t), size = Size((size.width - r).coerceAtLeast(0f), (b - t).coerceAtLeast(0f)))

            if (r - l > 16f && b - t > 16f) {
                drawRoundRect(
                    color = LensAmber,
                    topLeft = Offset(l, t),
                    size = Size(r - l, b - t),
                    cornerRadius = CornerRadius(18f, 18f),
                    style = Stroke(width = 4.5f),
                )
            }
        }

        // 顶部独立操作条
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 42.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(LensDarkBg)
                .border(1.dp, LensAmber.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Crop,
                contentDescription = null,
                tint = LensAmber,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = "拖动框选要识别的区域",
                color = LensTextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "退出",
                color = LensTextSecondary,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0x18F4EFE6))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }

        // 选区下方快捷操作胶囊
        fun buildMappedRect(): ScreenRect {
            val scaleX = frozenBitmap.width.toFloat() / wPx.coerceAtLeast(1f)
            val scaleY = frozenBitmap.height.toFloat() / hPx.coerceAtLeast(1f)
            val rl = (min(left, right) * scaleX).roundToInt().coerceIn(0, frozenBitmap.width - 1)
            val rt = (min(top, bottom) * scaleY).roundToInt().coerceIn(0, frozenBitmap.height - 1)
            val rr = (max(left, right) * scaleX).roundToInt().coerceIn(rl + 1, frozenBitmap.width)
            val rb = (max(top, bottom) * scaleY).roundToInt().coerceIn(rt + 1, frozenBitmap.height)
            return ScreenRect(rl, rt, rr, rb)
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 44.dp, start = 20.dp, end = 20.dp)
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(LensDarkBg)
                .border(1.dp, LensAmber.copy(alpha = 0.36f), RoundedCornerShape(14.dp))
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CardActionPill(
                label = "翻译",
                icon = Icons.Outlined.Translate,
                primary = true,
                modifier = Modifier.weight(1f),
                onClick = { onTranslateRect(buildMappedRect()) },
            )
            CardActionPill(
                label = "取字",
                icon = Icons.Outlined.TextFields,
                modifier = Modifier.weight(1f),
                onClick = { onPickWordsRect(buildMappedRect()) },
            )
            CardActionPill(
                label = "精读",
                icon = Icons.Outlined.AutoAwesome,
                modifier = Modifier.weight(1f),
                onClick = { onDeepReadRect(buildMappedRect()) },
            )
        }
    }
}

data class FullScreenTranslatedBlock(
    val node: ScreenTextNode,
    val translated: String,
    val loading: Boolean,
)

/**
 * 全屏原位双语覆盖层（原位贴入半透明暖炭墨双语条，滚动或点收起即清空）。
 */
@Composable
internal fun FullScreenBilingualOverlay(
    blocks: List<FullScreenTranslatedBlock>,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    Box(modifier = Modifier.fillMaxSize()) {
        blocks.forEach { item ->
            val rect = item.node.rect
            val widthDp = with(density) { rect.width.coerceAtLeast(160).toDp() }
            Box(
                modifier = Modifier
                    .offset { IntOffset(rect.left, rect.top) }
                    .widthIn(min = 120.dp, max = widthDp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xEB181512))
                    .border(1.dp, LensAmber.copy(alpha = 0.42f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            ) {
                Text(
                    text = if (item.translated.isBlank() && item.loading) "翻译中..." else item.translated,
                    color = LensTextPrimary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        }

        // 底部极简控制胶囊
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 42.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(LensDarkBg)
                .border(1.dp, LensAmber.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "已对照翻译 ${blocks.size} 处",
                color = LensTextSecondary,
                fontSize = 11.5.sp,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(LensIvory)
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "收起译文",
                    color = LensInk,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/**
 * 屏幕取字分词弹层（点击分词胶囊可多选复制、朗读或定向翻译选中词）。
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
