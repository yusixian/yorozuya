package dev.yorozuya.app.tools.lens

import android.graphics.Bitmap
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.yorozuya.app.core.speech.JapaneseTtsPlayer
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.translate.OfflinePackStatus
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal val LensDarkBg = Color(0xF5181512)
internal val LensCardBg = Color(0xFF1F1C18)
internal val LensWarnAmber = Color(0xFFE59A52)
internal val LensVisualViolet = Color(0xFFC6A7FF)
internal val LensRecessed = Color(0xFF13110F)
internal val LensAmber = Color(0xFFD9A773)
internal val LensIvory = Color(0xFFEFE9DE)
internal val LensInk = Color(0xFF161412)
internal val LensTextPrimary = Color(0xFFF4EFE6)
internal val LensTextSecondary = Color(0xFFA89E92)
internal val LensSuccess = Color(0xFF88B397)
internal val LensHairline = Color(0x22F4EFE6)
internal val LensError = Color(0xFFE07A6B)

internal val LocalLensHapticEnabled = staticCompositionLocalOf { true }

internal fun performOverlayHaptic(view: View?, enabled: Boolean, confirm: Boolean = false) {
    if (!enabled || view == null) return
    if (confirm) LensHaptics.confirm(view) else LensHaptics.tickSnap(view)
}

internal data class FrozenCropFeedback(
    val message: String,
    val isError: Boolean = false,
    val id: Long = System.currentTimeMillis(),
)

@Composable
private fun LensOverlayFeedbackHud(
    message: String,
    isError: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val accent = if (isError) LensError else LensSuccess
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xF71C1916))
            .border(1.dp, accent.copy(alpha = 0.72f), RoundedCornerShape(999.dp))
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = if (isError) Icons.Outlined.Close else Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = message,
            color = LensIvory,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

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
 * 拖出准星 + 端侧 OCR 弹性自适应磁吸高亮层（非拦截触摸，纯视觉反馈 + 底部暂隐槽）：
 * - 手指划过任意无障碍节点或截图/图片中的 OCR 段落气泡时，琥珀框平滑弹簧变形贴合目标区域；
 * - 未命中文字时仅显示克制的准星与柔和横向探框，彻底告别写死竖方框。
 */
@Composable
internal fun DragHighlightOverlay(
    pointerX: Float,
    pointerY: Float,
    snappedNode: ScreenTextNode?,
    ocrCandidates: List<ScreenTextNode> = emptyList(),
    ocrScanning: Boolean = false,
    inStashZone: Boolean,
    dockTarget: DragDockTarget = DragDockTarget.NONE,
) {
    val density = LocalDensity.current
    val probeHalfW = with(density) { 96.dp.toPx() }
    val probeHalfH = with(density) { 42.dp.toPx() }
    val targetRect = snappedNode?.rect
    val isEdgeDocking = !inStashZone && dockTarget != DragDockTarget.NONE
    val suppressScanBox = inStashZone || isEdgeDocking

    val rawLeft = targetRect?.left?.toFloat() ?: (pointerX - probeHalfW)
    val rawTop = targetRect?.top?.toFloat() ?: (pointerY - probeHalfH)
    val rawRight = targetRect?.right?.toFloat() ?: (pointerX + probeHalfW)
    val rawBottom = targetRect?.bottom?.toFloat() ?: (pointerY + probeHalfH)

    val boxSpring = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        )
    }
    val animLeft by animateFloatAsState(targetValue = rawLeft, animationSpec = boxSpring, label = "snapLeft")
    val animTop by animateFloatAsState(targetValue = rawTop, animationSpec = boxSpring, label = "snapTop")
    val animRight by animateFloatAsState(targetValue = rawRight, animationSpec = boxSpring, label = "snapRight")
    val animBottom by animateFloatAsState(targetValue = rawBottom, animationSpec = boxSpring, label = "snapBottom")

    val hintDash = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val maxWPx = with(density) { maxWidth.toPx() }

        Canvas(modifier = Modifier.fillMaxSize()) {
            // 极淡虚线提示画面中其余可磁吸的 OCR 段落块
            if (!suppressScanBox && ocrCandidates.isNotEmpty()) {
                ocrCandidates.forEach { candidate ->
                    if (candidate.rect != targetRect) {
                        drawRoundRect(
                            color = LensAmber.copy(alpha = 0.22f),
                            topLeft = Offset(candidate.rect.left.toFloat(), candidate.rect.top.toFloat()),
                            size = Size(candidate.rect.width.toFloat(), candidate.rect.height.toFloat()),
                            cornerRadius = CornerRadius(18f, 18f),
                            style = Stroke(width = 2f, pathEffect = hintDash),
                        )
                    }
                }
            }

            if (!suppressScanBox) {
                val l = animLeft
                val t = animTop
                val w = (animRight - animLeft).coerceAtLeast(24f)
                val h = (animBottom - animTop).coerceAtLeast(24f)
                val r = l + w
                val b = t + h

                if (targetRect != null) {
                    val isOcrSnap = snappedNode.packageName == OcrParagraphClusterer.SOURCE_PACKAGE_OCR
                    val snapAccent = if (isOcrSnap) LensAmber else LensSuccess
                    drawRoundRect(
                        color = snapAccent.copy(alpha = if (isOcrSnap) 0.12f else 0.11f),
                        topLeft = Offset(l, t),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(20f, 20f),
                    )
                    drawRoundRect(
                        color = snapAccent,
                        topLeft = Offset(l, t),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(20f, 20f),
                        style = if (isOcrSnap) {
                            Stroke(width = 3.6f, pathEffect = hintDash)
                        } else {
                            Stroke(width = 4f)
                        },
                    )
                    // 四角精致象牙白折角锚标
                    val arm = min(22f, min(w, h) * 0.28f)
                    val cornerW = 5.5f
                    drawLine(LensIvory, Offset(l, t + 6f), Offset(l, t + arm), cornerW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(l + 6f, t), Offset(l + arm, t), cornerW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(r, t + 6f), Offset(r, t + arm), cornerW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(r - 6f, t), Offset(r - arm, t), cornerW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(l, b - 6f), Offset(l, b - arm), cornerW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(l + 6f, b), Offset(l + arm, b), cornerW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(r, b - 6f), Offset(r, b - arm), cornerW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(r - 6f, b), Offset(r - arm, b), cornerW, StrokeCap.Round)
                } else {
                    drawRoundRect(
                        color = LensAmber.copy(alpha = 0.07f),
                        topLeft = Offset(l, t),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(18f, 18f),
                    )
                    drawRoundRect(
                        color = LensAmber.copy(alpha = 0.62f),
                        topLeft = Offset(l, t),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(18f, 18f),
                        style = Stroke(width = 2.6f, pathEffect = hintDash),
                    )
                }
            }

            val reticleR = 36f
            drawCircle(color = Color(0xDC181512), radius = reticleR, center = Offset(pointerX, pointerY))
            drawCircle(
                color = if (inStashZone) Color(0xFFE05263) else LensAmber,
                radius = reticleR,
                center = Offset(pointerX, pointerY),
                style = Stroke(width = 4f),
            )
            drawLine(
                color = LensAmber.copy(alpha = 0.78f),
                start = Offset(pointerX - reticleR - 9f, pointerY),
                end = Offset(pointerX + reticleR + 9f, pointerY),
                strokeWidth = 2f,
            )
            drawLine(
                color = LensAmber.copy(alpha = 0.78f),
                start = Offset(pointerX, pointerY - reticleR - 9f),
                end = Offset(pointerX, pointerY + reticleR + 9f),
                strokeWidth = 2f,
            )
            drawCircle(color = LensIvory, radius = 4.5f, center = Offset(pointerX, pointerY))
        }

        if (!suppressScanBox) {
            val isOcrSnap = snappedNode != null && snappedNode.packageName == OcrParagraphClusterer.SOURCE_PACKAGE_OCR
            val isExactSnap = snappedNode != null && !isOcrSnap
            val tagText = when {
                isOcrSnap -> {
                    val lines = snappedNode!!.text.count { it == '\n' } + 1
                    "识图 · ${lines}行"
                }
                isExactSnap -> "原字直读"
                ocrScanning -> "识别中..."
                else -> "松手译此处"
            }
            val badgeBorder = if (isExactSnap) LensSuccess.copy(alpha = 0.56f) else LensAmber.copy(alpha = 0.54f)
            val tagY = (animTop.toInt() - with(density) { 34.dp.roundToPx() }).coerceAtLeast(with(density) { 52.dp.roundToPx() })
            val tagX = animLeft.toInt().coerceIn(
                with(density) { 16.dp.roundToPx() },
                (maxWPx - with(density) { 160.dp.toPx() }).roundToInt().coerceAtLeast(16),
            )
            Row(
                modifier = Modifier
                    .offset { IntOffset(tagX, tagY) }
                    .clip(RoundedCornerShape(999.dp))
                    .background(LensDarkBg)
                    .border(1.dp, badgeBorder, RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .then(
                            if (isExactSnap) {
                                Modifier.background(LensSuccess)
                            } else {
                                Modifier.border(1.5.dp, LensAmber, CircleShape)
                            },
                        ),
                )
                Text(
                    text = tagText,
                    color = when {
                        isExactSnap -> LensSuccess
                        isOcrSnap -> LensAmber
                        else -> LensIvory
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (isEdgeDocking) {
            val maxHPx = with(density) { maxHeight.toPx() }
            val pillH = with(density) { 64.dp.roundToPx() }
            val dockY = (pointerY.roundToInt() - pillH / 2).coerceIn(
                with(density) { 72.dp.roundToPx() },
                (maxHPx.roundToInt() - with(density) { 132.dp.roundToPx() }).coerceAtLeast(72),
            )
            val dockLeft = dockTarget == DragDockTarget.LEFT
            val dockShape = if (dockLeft) {
                RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp)
            } else {
                RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
            }
            Row(
                modifier = Modifier
                    .align(if (dockLeft) Alignment.TopStart else Alignment.TopEnd)
                    .offset { IntOffset(0, dockY) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (dockLeft) {
                    Box(
                        modifier = Modifier
                            .width(10.dp)
                            .height(64.dp)
                            .clip(dockShape)
                            .background(LensAmber),
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(LensDarkBg)
                        .border(1.dp, LensAmber.copy(alpha = 0.72f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = if (dockLeft) "松手贴左侧" else "松手贴右侧",
                        color = LensAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (!dockLeft) {
                    Box(
                        modifier = Modifier
                            .width(10.dp)
                            .height(64.dp)
                            .clip(dockShape)
                            .background(LensAmber),
                    )
                }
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
 * 轻点耳标展开的改良 5 槽弧形轮盘（支持原地翻转二级「万事屋工具弧」+ 顶部剪贴板快译轻胶囊）：
 * - 主弧 5 槽：圈选截译 / 智能读屏 / 快译输入（中心黄金位）/ 万事屋工具 / 即时语种快切；
 * - 二级工具弧：问万事屋 / 汇率算税 / 出示短语卡 / 速记待办 / 返回翻译；
 * - 底部紧凑双微胶囊：学习模式开关 + 快捷设置（折叠屏额外提供直达「悬浮副屏」胶囊）。
 */
@Composable
internal fun RadialArcMenuOverlay(
    dockOnRight: Boolean,
    anchorCenterYPx: Float,
    projectionActive: Boolean,
    readingMode: LensReadingMode,
    modeShortLabel: String,
    targetLanguageCode: String = "zh-Hans",
    clipboardPreview: String? = null,
    isFoldExpanded: Boolean = false,
    onSelectCrop: () -> Unit,
    onSelectFullScreen: () -> Unit,
    onSelectQuickComposer: () -> Unit = {},
    onSelectWordPicker: () -> Unit = {},
    onCycleTargetLanguage: () -> Unit = {},
    onSelectClipboardTranslate: (String) -> Unit = {},
    onSelectWorkbenchTool: (FloatingWorkbenchTool) -> Unit = {},
    onOpenFoldableWorkbench: () -> Unit = {},
    onToggleReadingMode: () -> Unit,
    onOpenQuickSettings: () -> Unit,
    onOpenFullSettings: () -> Unit,
    onToggleProjection: () -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val hapticEnabled = LocalLensHapticEnabled.current
    var showingToolsRing by remember { mutableStateOf(false) }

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
        val safeMarginPx = with(density) { 196.dp.toPx() }
        val centerYPx = anchorCenterYPx.coerceIn(safeMarginPx, (maxHPx - safeMarginPx).coerceAtLeast(safeMarginPx))

        // 顶部剪贴板快译轻胶囊（仅在主弧且剪贴板有非空文本时轻盈浮现）
        val clipSnippet = clipboardPreview?.trim()?.takeIf { it.length >= 2 }
        if (!showingToolsRing && clipSnippet != null) {
            Row(
                modifier = Modifier
                    .align(if (dockOnRight) Alignment.TopEnd else Alignment.TopStart)
                    .offset {
                        val xPx = with(density) { 18.dp.roundToPx() }
                        val yPx = (centerYPx - with(density) { 182.dp.toPx() })
                            .coerceAtLeast(with(density) { 42.dp.toPx() })
                        IntOffset(if (dockOnRight) -xPx else xPx, yPx.roundToInt())
                    }
                    .widthIn(max = 248.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(LensDarkBg)
                    .border(1.dp, LensAmber.copy(alpha = 0.48f), RoundedCornerShape(999.dp))
                    .clickable {
                        performOverlayHaptic(view, hapticEnabled)
                        onSelectClipboardTranslate(clipSnippet)
                    }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    tint = LensAmber,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = "译剪贴板",
                    color = LensAmber,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Text(
                    text = clipSnippet.replace('\n', ' ').take(14),
                    color = LensTextPrimary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val targetLangShort = LensSupportedLanguages.shortLabel(targetLanguageCode)
        val items: List<Triple<String, ImageVector, () -> Unit>> = if (!showingToolsRing) {
            listOf(
                Triple("圈选截译", Icons.Outlined.Crop, onSelectCrop),
                Triple("智能读屏", Icons.Outlined.Subtitles, onSelectFullScreen),
                Triple("快译输入", Icons.Outlined.Edit, onSelectQuickComposer),
                Triple(
                    "万事屋工具",
                    Icons.Outlined.GridView,
                    {
                        performOverlayHaptic(view, hapticEnabled)
                        showingToolsRing = true
                    },
                ),
                Triple(
                    "目标 · $targetLangShort",
                    Icons.Outlined.SwapHoriz,
                    {
                        performOverlayHaptic(view, hapticEnabled)
                        onCycleTargetLanguage()
                    },
                ),
            )
        } else {
            listOf(
                Triple("问万事屋", Icons.Outlined.AutoAwesome, { onSelectWorkbenchTool(FloatingWorkbenchTool.ASK_YOROZUYA) }),
                Triple("汇率算税", Icons.Outlined.Calculate, { onSelectWorkbenchTool(FloatingWorkbenchTool.FX_TAX) }),
                Triple("出示短语卡", Icons.Outlined.Badge, { onSelectWorkbenchTool(FloatingWorkbenchTool.SHOW_CARD) }),
                Triple("速记待办", Icons.Outlined.Checklist, { onSelectWorkbenchTool(FloatingWorkbenchTool.QUICK_NOTE) }),
                Triple(
                    "返回翻译",
                    Icons.Outlined.ChevronLeft,
                    {
                        performOverlayHaptic(view, hapticEnabled)
                        showingToolsRing = false
                    },
                ),
            )
        }
        val yOffsetsDp = listOf((-124).dp, (-62).dp, 0.dp, 62.dp, 124.dp)
        val xOffsetsDp = listOf(56.dp, 100.dp, 116.dp, 100.dp, 56.dp)

        items.forEachIndexed { idx, (label, icon, action) ->
            val yPx = centerYPx + with(density) { yOffsetsDp[idx].toPx() }
            val xOff = xOffsetsDp[idx]
            val isHero = !showingToolsRing && idx == 2
            val isBackItem = showingToolsRing && idx == 4
            Row(
                modifier = Modifier
                    .align(if (dockOnRight) Alignment.TopEnd else Alignment.TopStart)
                    .offset {
                        val xPx = with(density) { xOff.roundToPx() }
                        IntOffset(if (dockOnRight) -xPx else xPx, (yPx - with(density) { 21.dp.toPx() }).roundToInt())
                    }
                    .height(42.dp)
                    .widthIn(min = 126.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isHero) Color(0xF52A2118) else LensDarkBg)
                    .border(
                        1.dp,
                        when {
                            isHero -> LensAmber.copy(alpha = 0.88f)
                            isBackItem -> LensHairline
                            else -> LensAmber.copy(alpha = 0.46f)
                        },
                        RoundedCornerShape(999.dp),
                    )
                    .clickable(onClick = action)
                    .padding(horizontal = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isBackItem) LensTextSecondary else LensAmber,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = label,
                    color = if (isBackItem) LensTextSecondary else LensTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        // 轮盘下方紧凑微胶囊：学习模式 + 快捷设置（折叠屏额外提供「悬浮副屏」一键展开）
        Row(
            modifier = Modifier
                .align(if (dockOnRight) Alignment.TopEnd else Alignment.TopStart)
                .offset {
                    val xPx = with(density) { 18.dp.roundToPx() }
                    val yPx = (centerYPx + with(density) { 164.dp.toPx() })
                        .coerceAtMost(maxHPx - with(density) { 64.dp.toPx() })
                    IntOffset(if (dockOnRight) -xPx else xPx, yPx.roundToInt())
                },
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (isFoldExpanded) {
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xF52A2118))
                        .border(1.dp, LensAmber.copy(alpha = 0.72f), RoundedCornerShape(999.dp))
                        .clickable {
                            performOverlayHaptic(view, hapticEnabled)
                            onOpenFoldableWorkbench()
                        }
                        .padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.GridView,
                        contentDescription = null,
                        tint = LensAmber,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = "悬浮副屏",
                        color = LensIvory,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            val learningOn = readingMode == LensReadingMode.LEARNING
            Row(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (learningOn) Color(0xF51E2822) else LensDarkBg)
                    .border(
                        1.dp,
                        if (learningOn) LensSuccess.copy(alpha = 0.65f) else LensHairline,
                        RoundedCornerShape(999.dp),
                    )
                    .clickable {
                        performOverlayHaptic(view, hapticEnabled)
                        onToggleReadingMode()
                    }
                    .padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.School,
                    contentDescription = null,
                    tint = if (learningOn) LensSuccess else LensTextSecondary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = if (learningOn) "学习 · 开" else "学习模式",
                    color = if (learningOn) LensSuccess else LensTextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            Row(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(LensDarkBg)
                    .border(1.dp, LensAmber.copy(alpha = 0.42f), RoundedCornerShape(999.dp))
                    .clickable {
                        performOverlayHaptic(view, hapticEnabled)
                        onOpenQuickSettings()
                    }
                    .padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null,
                    tint = LensAmber,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = if (projectionActive) "设置 · 投影中" else "设置 · $modeShortLabel",
                    color = LensIvory,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // 中心关闭/返回耳标（精确对准原耳标中心坐标）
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
                .clickable {
                    performOverlayHaptic(view, hapticEnabled)
                    if (showingToolsRing) showingToolsRing = false else onDismiss()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (showingToolsRing) Icons.Outlined.ChevronLeft else Icons.Outlined.Close,
                contentDescription = if (showingToolsRing) "返回主轮盘" else "关闭轮盘",
                tint = LensAmber,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

enum class LensTextTrustLevel {
    ACCESSIBILITY_EXACT,
    OCR_HIGH,
    OCR_LOW,
    VISUAL_DIRECT,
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
    val hasCropImage: Boolean = false,
    val savingCropImage: Boolean = false,
    val cropImageSaved: Boolean = false,
    val copiedRecently: Boolean = false,
    val inCardFeedback: String? = null,
    val inCardFeedbackIsError: Boolean = false,
    val canRecrop: Boolean = false,
    val targetRect: ScreenRect? = null,
    val readingMode: LensReadingMode = LensReadingMode.NORMAL,
    val resultStyle: LensResultStyle = LensResultStyle.IN_PLACE,
    val placement: FloatingCardPlacement,
    val fontSizeSp: Float = 14.5f,
    val cardBgAlpha: Float = 0.94f,
    val defaultExpandOriginal: Boolean = false,
    val trustLevel: LensTextTrustLevel = LensTextTrustLevel.ACCESSIBILITY_EXACT,
    val showTrustBadge: Boolean = true,
    val ocrConfidence: Float? = null,
    val lowConfidenceTokens: List<String> = emptyList(),
    val showPaddleOcrDownloadNudge: Boolean = false,
    val targetLanguageCode: String = "zh-Hans",
    val jpyToCnyRate: Double = 0.048,
)

/**
 * 深夜咖啡磨砂译文浮卡（支持「正常模式 / 学习模式」与「原位贴译 / 旁侧对照」无缝切换）：
 * - 正常模式：原位极简速读，支持轻量 Markdown 排版（粗体、引用、列表、小标题）；按住「透视」或长按正文瞬时透视原图。
 * - 学习模式：逐句双语对照（日文原句 + 紧贴中文译句）+ 可点击发声的暖琥珀假名词片 + 整段日语朗读。
 * - 来源可信度：区分「原字 / 识图 / 识图存疑 / 看图」；识图存疑时提供一键「改原文」与「看图直译」救场。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FloatingResultCardOverlay(
    state: FloatingResultUiState,
    onCopy: () -> Unit,
    onWordPick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleReadingMode: () -> Unit,
    onToggleResultStyle: () -> Unit,
    onAdjustTargetRect: (ScreenRect) -> Unit,
    onSpeakText: (String) -> Unit,
    onSaveCropImage: () -> Unit,
    onUnpinnedPositionChanged: (x: Int, y: Int) -> Unit,
    onPinnedWindowDrag: (dx: Float, dy: Float) -> Unit,
    onCardSizeChanged: (widthPx: Int, heightPx: Int?) -> Unit,
    onPinnedWindowResize: (widthPx: Int, heightPx: Int?) -> Unit,
    onResetCardSize: () -> Unit,
    onDeepRead: () -> Unit,
    onRetranslateSource: (String) -> Unit,
    onRequestUnpinForEdit: () -> Unit,
    onSaveRecord: () -> Unit,
    onRecrop: () -> Unit = {},
    onDownloadPaddleOcr: () -> Unit = {},
    onSwitchTargetLanguage: (String) -> Unit = {},
    onOpenFxWithAmount: (Double) -> Unit = {},
    onAskWithContext: (String) -> Unit = {},
    onReplyInComposer: (String) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val hapticEnabled = LocalLensHapticEnabled.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val haptic = LocalHapticFeedback.current
    var unpinnedX by remember(state.placement) { mutableFloatStateOf(state.placement.x.toFloat()) }
    var unpinnedY by remember(state.placement) { mutableFloatStateOf(state.placement.y.toFloat()) }
    var liveCardWidthPx by remember(state.placement) { mutableFloatStateOf(state.placement.width.toFloat()) }
    var liveCardHeightPx by remember(state.placement) { mutableStateOf(state.placement.customHeightPx?.toFloat()) }
    var measuredCardHeightPx by remember { mutableFloatStateOf(0f) }
    var resizingCard by remember { mutableStateOf(false) }
    var showOriginalInNormal by remember(state.sourceText, state.defaultExpandOriginal, state.trustLevel) {
        mutableStateOf(state.defaultExpandOriginal || state.trustLevel == LensTextTrustLevel.OCR_LOW)
    }
    var editingSource by remember(state.sourceText) { mutableStateOf(false) }
    var editedSourceDraft by remember(state.sourceText) { mutableStateOf(state.sourceText) }
    var showMoreMenu by remember(state.sourceText) { mutableStateOf(false) }
    var peekingOriginal by remember { mutableStateOf(false) }
    var resizingAnchor by remember { mutableStateOf(false) }
    var liveAnchorRect by remember(state.targetRect) { mutableStateOf(state.targetRect) }
    val ttsState by JapaneseTtsPlayer.playbackState.collectAsState()

    DisposableEffect(Unit) {
        onDispose {
            showMoreMenu = false
            peekingOriginal = false
            resizingAnchor = false
            resizingCard = false
        }
    }

    val hideCardForOriginalView = peekingOriginal || resizingAnchor

    // 透视原图或拖拽选区四角微调时，将译卡本体完全淡隐为 0f（保留活跃手势跟踪），彻底避免残影挡字
    val cardAlpha by animateFloatAsState(
        targetValue = if (hideCardForOriginalView) 0f else 1f,
        animationSpec = tween(durationMillis = 100),
        label = "peekAlpha",
    )
    val furiganaEntries = remember(state.furiganaLine) { FuriganaChipParser.parse(state.furiganaLine) }
    val bilingualPairs = remember(state.sourceText, state.translatedText, state.readingMode) {
        if (state.readingMode == LensReadingMode.LEARNING) {
            BilingualSentenceAligner.align(state.sourceText, state.translatedText)
        } else {
            emptyList()
        }
    }
    val anchorDash = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f) }

    val cardContent: @Composable (maxWidthPx: Float, maxHeightPx: Float) -> Unit = { maxWPx, maxHPx ->
        val screenWPx = with(density) { configuration.screenWidthDp.dp.toPx() }.coerceAtLeast(maxWPx)
        val screenHPx = with(density) { configuration.screenHeightDp.dp.toPx() }.coerceAtLeast(maxHPx)
        val minMarginPx = with(density) { 10.dp.toPx() }
        val minCardWidthPx = with(density) { 248.dp.toPx() }
        val maxCardWidthPx = ((if (state.pinned) screenWPx else maxWPx) - minMarginPx * 2f).coerceAtLeast(minCardWidthPx)
        val minCardHeightPx = with(density) { 168.dp.toPx() }
        val maxCardHeightPx = ((if (state.pinned) screenHPx else maxHPx) * 0.76f).coerceAtLeast(minCardHeightPx)
        val cardWidthPx = liveCardWidthPx.coerceIn(minCardWidthPx, maxCardWidthPx)
        val compactActions = with(density) { cardWidthPx.toDp() } < 220.dp

        var cardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        var cornerHandleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        var rightHandleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        var leftHandleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        var bottomHandleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

        val sizeModifier = if (liveCardHeightPx != null) {
            Modifier
                .width(with(density) { cardWidthPx.toDp() })
                .height(with(density) { liveCardHeightPx!!.coerceIn(minCardHeightPx, maxCardHeightPx).toDp() })
        } else {
            Modifier
                .width(with(density) { cardWidthPx.toDp() })
                .heightIn(max = with(density) { state.placement.maxHeight.toDp() })
        }

        val cardModifier = if (state.pinned) {
            sizeModifier
        } else {
            Modifier
                .offset { IntOffset(unpinnedX.roundToInt(), unpinnedY.roundToInt()) }
                .then(sizeModifier)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
        }

        Surface(
            modifier = cardModifier
                .onGloballyPositioned { cardCoords = it }
                .onSizeChanged { measuredCardHeightPx = it.height.toFloat() }
                .graphicsLayer { alpha = cardAlpha },
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF181512).copy(alpha = state.cardBgAlpha),
            border = BorderStroke(
                width = when {
                    resizingCard -> 1.6.dp
                    state.pinned -> 1.3.dp
                    else -> 1.1.dp
                },
                color = when {
                    resizingCard -> LensAmber
                    state.pinned -> LensAmber.copy(alpha = 0.68f)
                    state.readingMode == LensReadingMode.LEARNING -> LensAmber.copy(alpha = 0.54f)
                    else -> LensAmber.copy(alpha = 0.38f)
                },
            ),
            shadowElevation = 14.dp,
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (liveCardHeightPx != null) Modifier.fillMaxHeight() else Modifier)
                        .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 顶栏（按住拖动平移；右侧放精简模式/位置切换与关闭）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(state.pinned, maxWPx, maxHPx) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    if (state.pinned) {
                                        onPinnedWindowDrag(dragAmount.x, dragAmount.y)
                                    } else {
                                        unpinnedX = (unpinnedX + dragAmount.x)
                                            .coerceIn(minMarginPx, (maxWPx - cardWidthPx - minMarginPx).coerceAtLeast(minMarginPx))
                                        unpinnedY = (unpinnedY + dragAmount.y)
                                            .coerceIn(minMarginPx * 3f, (maxHPx - minMarginPx * 14f).coerceAtLeast(minMarginPx * 3f))
                                        onUnpinnedPositionChanged(unpinnedX.roundToInt(), unpinnedY.roundToInt())
                                    }
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            if (state.showTrustBadge) {
                                val (trustText, trustColor) = when (state.trustLevel) {
                                    LensTextTrustLevel.ACCESSIBILITY_EXACT -> "● 原字" to LensSuccess
                                    LensTextTrustLevel.OCR_HIGH -> "◌ 识图" to LensAmber
                                    LensTextTrustLevel.OCR_LOW -> "⚠ 识图存疑" to LensWarnAmber
                                    LensTextTrustLevel.VISUAL_DIRECT -> "✦ 看图" to LensVisualViolet
                                }
                                val isInteractiveOcr = (state.trustLevel == LensTextTrustLevel.OCR_HIGH ||
                                    state.trustLevel == LensTextTrustLevel.OCR_LOW) &&
                                    state.sourceText.isNotBlank()
                                Text(
                                    text = trustText,
                                    color = trustColor,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(trustColor.copy(alpha = 0.14f))
                                        .border(1.dp, trustColor.copy(alpha = 0.34f), RoundedCornerShape(999.dp))
                                        .then(
                                            if (isInteractiveOcr && state.readingMode == LensReadingMode.NORMAL) {
                                                Modifier.clickable { showOriginalInNormal = !showOriginalInNormal }
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                            Text(
                                text = buildString {
                                    if (state.pinned) append("钉住 · ")
                                    append(state.sourceLabel)
                                },
                                color = LensTextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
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
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            // B1 顶栏：朗读圆钮 + 正常/学习轻胶囊 + 更多「⋯」圆钮 + 关闭「×」圆钮（统一 30dp 等高）
                            if (state.sourceText.isNotBlank()) {
                                val isSpeakingSource = ttsState.isSpeaking && ttsState.activeText == state.sourceText.trim()
                                HeaderCircleIconButton(
                                    icon = if (isSpeakingSource) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                                    contentDescription = if (isSpeakingSource) "停止朗读" else "朗读原文",
                                    active = isSpeakingSource,
                                    onClick = {
                                        showMoreMenu = false
                                        if (ttsState.isSpeaking && isSpeakingSource) {
                                            JapaneseTtsPlayer.stop()
                                        } else {
                                            onSpeakText(state.sourceText)
                                        }
                                    },
                                )
                            }
                            HeaderMiniChip(
                                label = if (state.readingMode == LensReadingMode.LEARNING) "学习" else "正常",
                                active = state.readingMode == LensReadingMode.LEARNING,
                                onClick = {
                                    showMoreMenu = false
                                    onToggleReadingMode()
                                },
                            )
                            HeaderCircleIconButton(
                                icon = Icons.Outlined.MoreHoriz,
                                contentDescription = "更多操作",
                                active = showMoreMenu,
                                onClick = { showMoreMenu = !showMoreMenu },
                            )
                            HeaderCircleIconButton(
                                icon = Icons.Outlined.Close,
                                contentDescription = "关闭",
                                active = false,
                                onClick = {
                                    showMoreMenu = false
                                    onDismiss()
                                },
                            )
                        }
                    }

                    // 正文滚动区（拉高卡片时自动撑开，让底部按钮组稳稳贴底）
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = liveCardHeightPx != null)
                            .verticalScroll(rememberScrollState())
                            .pointerInput(Unit) {
                                val touchSlop = viewConfiguration.touchSlop
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    var movedOrUp = false
                                    withTimeoutOrNull(320L) {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                            if (change == null || !change.pressed) {
                                                movedOrUp = true
                                                break
                                            }
                                            if ((change.position - down.position).getDistance() > touchSlop) {
                                                movedOrUp = true
                                                break
                                            }
                                        }
                                    }
                                    if (!movedOrUp) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        try {
                                            peekingOriginal = true
                                            waitForUpOrCancellation()
                                        } finally {
                                            peekingOriginal = false
                                        }
                                    }
                                }
                            },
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
                            state.readingMode == LensReadingMode.LEARNING && bilingualPairs.isNotEmpty() -> {
                                // 学习模式：逐句双语交错对照（淡暖灰日文原句 + 紧贴高对比中文译句）
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    bilingualPairs.forEachIndexed { idx, pair ->
                                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(
                                                text = pair.source,
                                                color = Color(0xFFB8AEA1),
                                                fontSize = (state.fontSizeSp - 2f).coerceAtLeast(11.5f).sp,
                                                lineHeight = ((state.fontSizeSp - 2f).coerceAtLeast(11.5f) * 1.48f).sp,
                                            )
                                            Text(
                                                text = pair.translation,
                                                color = LensTextPrimary,
                                                fontSize = state.fontSizeSp.sp,
                                                lineHeight = (state.fontSizeSp * 1.50f).sp,
                                                fontWeight = FontWeight.Medium,
                                            )
                                        }
                                        if (idx < bilingualPairs.lastIndex) {
                                            HorizontalDivider(color = LensHairline)
                                        }
                                    }
                                }
                            }
                            else -> {
                                // 正常模式：支持轻量 Markdown（粗体 / 引用 / 列表 / 小标题）渲染，避免精读输出原始符号裸露
                                FloatingOverlayMarkdown(
                                    markdown = state.translatedText,
                                    fontSizeSp = state.fontSizeSp,
                                )
                            }
                        }

                        // 低信心识图精简救场条（可一键改原文或改用看图直译）
                        if (state.trustLevel == LensTextTrustLevel.OCR_LOW && !state.loading) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(LensWarnAmber.copy(alpha = 0.11f))
                                    .border(1.dp, LensWarnAmber.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "识图可能有误",
                                    color = LensWarnAmber,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (state.sourceText.isNotBlank()) {
                                        Text(
                                            text = "改原文",
                                            color = LensTextPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color(0x22F4EFE6))
                                                .clickable {
                                                    if (state.pinned) onRequestUnpinForEdit()
                                                    showOriginalInNormal = true
                                                    editedSourceDraft = state.sourceText
                                                    editingSource = true
                                                }
                                                .padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                    if (state.canDeepReadImage) {
                                        Text(
                                            text = "看图直译",
                                            color = Color(0xFF1A1612),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(LensIvory)
                                                .clickable(onClick = onDeepRead)
                                                .padding(horizontal = 9.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // 重点词暖琥珀可点读词片（学习模式突出展示，正常模式若开启注音也紧凑可点读）
                        if (furiganaEntries.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                furiganaEntries.forEach { entry ->
                                    val activeSpeak = ttsState.isSpeaking && ttsState.activeText == entry.surface.trim()
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(
                                                if (activeSpeak) LensAmber.copy(alpha = 0.26f)
                                                else LensAmber.copy(alpha = 0.11f),
                                            )
                                            .border(
                                                1.dp,
                                                if (activeSpeak) LensAmber else LensAmber.copy(alpha = 0.30f),
                                                RoundedCornerShape(9.dp),
                                            )
                                            .clickable { onSpeakText(entry.surface) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = entry.surface,
                                            color = LensIvory,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = entry.reading,
                                            color = LensAmber,
                                            fontSize = 10.5.sp,
                                        )
                                        Icon(
                                            imageVector = if (activeSpeak) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                                            contentDescription = if (activeSpeak) "停止朗读" else "朗读 ${entry.surface}",
                                            tint = LensAmber.copy(alpha = 0.9f),
                                            modifier = Modifier.size(11.dp),
                                        )
                                    }
                                }
                            }
                        } else if (!state.furiganaLine.isNullOrBlank()) {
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

                        if (state.showPaddleOcrDownloadNudge) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(LensAmber.copy(alpha = 0.14f))
                                    .border(1.dp, LensAmber.copy(alpha = 0.34f), RoundedCornerShape(9.dp))
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "暂用轻量识字 · 下载 PP-OCRv5（${OcrModelManager.APPROX_TOTAL_MB_TEXT}）更准",
                                    color = Color(0xFFECD0AC),
                                    fontSize = 10.5.sp,
                                    lineHeight = 14.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(LensIvory)
                                        .clickable(onClick = onDownloadPaddleOcr)
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = "一键下载",
                                        color = LensInk,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        // 正常模式下展开原文对照 / 原地纠错重译区
                        if (state.readingMode == LensReadingMode.NORMAL && (showOriginalInNormal || editingSource) && state.sourceText.isNotBlank()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0x0EF4EFE6))
                                    .border(1.dp, LensHairline, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (editingSource) {
                                    BasicTextField(
                                        value = editedSourceDraft,
                                        onValueChange = { editedSourceDraft = it },
                                        textStyle = TextStyle(
                                            color = LensTextPrimary,
                                            fontSize = 12.sp,
                                            lineHeight = 18.sp,
                                        ),
                                        cursorBrush = SolidColor(LensAmber),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(Color(0x6611100E))
                                            .border(1.dp, LensAmber.copy(alpha = 0.45f), RoundedCornerShape(7.dp))
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                                    ) {
                                        Text(
                                            text = "取消",
                                            color = LensTextSecondary,
                                            fontSize = 11.sp,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(7.dp))
                                                .clickable { editingSource = false }
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                        Text(
                                            text = "重译",
                                            color = Color(0xFF1A1612),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(LensIvory)
                                                .clickable {
                                                    val trimmed = editedSourceDraft.trim()
                                                    if (trimmed.isNotEmpty()) {
                                                        editingSource = false
                                                        onRetranslateSource(trimmed)
                                                    }
                                                }
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = state.sourceText,
                                            color = LensTextSecondary,
                                            fontSize = 11.5.sp,
                                            lineHeight = 17.sp,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (state.trustLevel == LensTextTrustLevel.OCR_HIGH ||
                                            state.trustLevel == LensTextTrustLevel.OCR_LOW
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Edit,
                                                contentDescription = "修改原文重译",
                                                tint = LensAmber.copy(alpha = 0.85f),
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clickable {
                                                        if (state.pinned) onRequestUnpinForEdit()
                                                        editedSourceDraft = state.sourceText
                                                        editingSource = true
                                                    },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (!state.loading && state.translatedText.isNotBlank() && !editingSource) {
                            Text(
                                text = "长按正文透视原图",
                                color = LensTextSecondary.copy(alpha = 0.52f),
                                fontSize = 10.5.sp,
                            )
                        }
                    }

                    // 译卡 2.0：目标语种即切 + 智能实体联动轻胶囊（识别日元算汇率 / 问万事屋 / 去回复）
                    val smartEntities = remember(state.sourceText, state.translatedText) {
                        ScreenEntityExtractor.extract("${state.sourceText}\n${state.translatedText}")
                    }
                    if (!state.loading && state.translatedText.isNotBlank() && !editingSource) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf("zh-Hans" to "中", "ja" to "日", "en" to "EN").forEach { (code, short) ->
                                val active = state.targetLanguageCode == code
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (active) LensAmber.copy(alpha = 0.22f) else Color(0x14F4EFE6))
                                        .border(
                                            1.dp,
                                            if (active) LensAmber.copy(alpha = 0.65f) else LensHairline,
                                            RoundedCornerShape(999.dp),
                                        )
                                        .clickable {
                                            if (!active) {
                                                performOverlayHaptic(view, hapticEnabled)
                                                onSwitchTargetLanguage(code)
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = short,
                                        color = if (active) LensAmber else LensTextSecondary,
                                        fontSize = 10.5.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    )
                                }
                            }

                            val jpyAmt = smartEntities.primaryAmount?.takeIf { it.currencyCode == "JPY" }
                            if (jpyAmt != null) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(LensSuccess.copy(alpha = 0.16f))
                                        .border(1.dp, LensSuccess.copy(alpha = 0.48f), RoundedCornerShape(999.dp))
                                        .clickable {
                                            performOverlayHaptic(view, hapticEnabled)
                                            onOpenFxWithAmount(jpyAmt.amount)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Calculate,
                                        contentDescription = null,
                                        tint = LensSuccess,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = ScreenEntityExtractor.formatJpyToCnyBadge(jpyAmt.amount, state.jpyToCnyRate),
                                        color = LensIvory,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0x14F4EFE6))
                                    .border(1.dp, LensHairline, RoundedCornerShape(999.dp))
                                    .clickable {
                                        performOverlayHaptic(view, hapticEnabled)
                                        onReplyInComposer(state.sourceText.ifBlank { state.translatedText })
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = null,
                                    tint = LensAmber,
                                    modifier = Modifier.size(11.dp),
                                )
                                Text(
                                    text = "去回复",
                                    color = LensIvory,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0x14F4EFE6))
                                    .border(1.dp, LensHairline, RoundedCornerShape(999.dp))
                                    .clickable {
                                        performOverlayHaptic(view, hapticEnabled)
                                        val ctxSnippet = buildString {
                                            if (state.sourceText.isNotBlank()) appendLine(state.sourceText.take(260))
                                            if (state.translatedText.isNotBlank()) append(state.translatedText.take(260))
                                        }.trim()
                                        onAskWithContext(ctxSnippet)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = LensVisualViolet,
                                    modifier = Modifier.size(11.dp),
                                )
                                Text(
                                    text = "问万事屋",
                                    color = LensIvory,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }

                    // B1 极简单底栏：纯 3 键等宽黄金比例（复制 / 钉住 / 精读或收藏），其余低频操作收进顶栏右上「⋯」
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CardActionPill(
                            label = if (state.copiedRecently) "已复制" else "复制",
                            icon = if (state.copiedRecently) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            successHighlight = state.copiedRecently,
                            iconOnly = compactActions,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                showMoreMenu = false
                                onCopy()
                            },
                        )
                        CardActionPill(
                            label = if (state.pinned) "取消钉" else "钉住",
                            icon = Icons.Outlined.PushPin,
                            highlighted = state.pinned,
                            iconOnly = compactActions,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                showMoreMenu = false
                                onTogglePin()
                            },
                        )
                        if (state.canDeepReadImage) {
                            CardActionPill(
                                label = "精读",
                                icon = Icons.Outlined.AutoAwesome,
                                primary = true,
                                confirmHaptic = true,
                                iconOnly = compactActions,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    showMoreMenu = false
                                    onDeepRead()
                                },
                            )
                        } else {
                            CardActionPill(
                                label = if (state.savedSuccess) "已存" else "收藏",
                                icon = if (state.savedSuccess) Icons.Outlined.Check else Icons.Outlined.BookmarkBorder,
                                primary = !state.savedSuccess,
                                successHighlight = state.savedSuccess,
                                iconOnly = compactActions,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    showMoreMenu = false
                                    onSaveRecord()
                                },
                            )
                        }
                    }
                }

                // 卡内轻量化 HUD 确认条（复制/存图/收藏等操作立即在卡内可见，不依赖系统 Toast）
                AnimatedVisibility(
                    visible = !state.inCardFeedback.isNullOrBlank(),
                    enter = fadeIn(tween(120)) + slideInVertically(tween(140)) { it / 3 },
                    exit = fadeOut(tween(180)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 66.dp, start = 14.dp, end = 14.dp),
                ) {
                    val fbText = state.inCardFeedback.orEmpty()
                    if (fbText.isNotBlank()) {
                        LensOverlayFeedbackHud(
                            message = fbText,
                            isError = state.inCardFeedbackIsError,
                        )
                    }
                }

                // B1 顶栏「⋯」卡片内下拉浮泡菜单（不依赖 PopupWindow，兼容无障碍/悬浮窗双宿主与钉住态）
                if (showMoreMenu) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { showMoreMenu = false },
                            ),
                    )
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 46.dp, end = 14.dp)
                            .widthIn(min = 152.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xF7211D19),
                        border = BorderStroke(1.dp, LensAmber.copy(alpha = 0.36f)),
                        shadowElevation = 10.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (state.sourceText.isNotBlank() && state.readingMode == LensReadingMode.NORMAL) {
                                CardMoreMenuItem(
                                    label = if (showOriginalInNormal) "收起原文" else "展开原文",
                                    icon = Icons.AutoMirrored.Outlined.Article,
                                    onClick = {
                                        showOriginalInNormal = !showOriginalInNormal
                                        showMoreMenu = false
                                    },
                                )
                            }
                            CardMoreMenuItem(
                                label = "带入快译编辑",
                                icon = Icons.Outlined.Edit,
                                onClick = {
                                    showMoreMenu = false
                                    onWordPick()
                                },
                            )
                            if (state.canRecrop) {
                                CardMoreMenuItem(
                                    label = "重新框选",
                                    icon = Icons.Outlined.Crop,
                                    onClick = {
                                        showMoreMenu = false
                                        onRecrop()
                                    },
                                )
                            }
                            if (state.hasCropImage) {
                                CardMoreMenuItem(
                                    label = when {
                                        state.savingCropImage -> "正在保存截图…"
                                        state.cropImageSaved -> "已保存选区截图"
                                        else -> "保存选区截图"
                                    },
                                    icon = if (state.cropImageSaved) Icons.Outlined.Check else Icons.Outlined.Download,
                                    enabled = !state.savingCropImage,
                                    highlighted = state.cropImageSaved,
                                    onClick = {
                                        showMoreMenu = false
                                        onSaveCropImage()
                                    },
                                )
                            }
                            if (state.targetRect != null && !state.pinned) {
                                CardMoreMenuItem(
                                    label = if (state.resultStyle == LensResultStyle.IN_PLACE) "切换旁侧对照" else "切换原位贴译",
                                    icon = Icons.Outlined.SwapHoriz,
                                    onClick = {
                                        showMoreMenu = false
                                        onToggleResultStyle()
                                    },
                                )
                            }
                            if (state.canDeepReadImage && !state.savedSuccess) {
                                CardMoreMenuItem(
                                    label = "存入记录本",
                                    icon = Icons.Outlined.BookmarkBorder,
                                    onClick = {
                                        showMoreMenu = false
                                        onSaveRecord()
                                    },
                                )
                            }
                        }
                    }
                }

                // 方案 A：隐形右边拉宽热区（12dp，避开底栏按钮区防止抢占点击）
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(top = 42.dp, bottom = 64.dp)
                        .width(12.dp)
                        .fillMaxHeight()
                        .onGloballyPositioned { rightHandleCoords = it }
                        .pointerInput(state.pinned, maxCardWidthPx) {
                            var grabOffsetX = 0f
                            try {
                                detectDragGestures(
                                    onDragStart = { startOffset ->
                                        val cCoords = cardCoords ?: return@detectDragGestures
                                        val hCoords = rightHandleCoords ?: return@detectDragGestures
                                        val relX = hCoords.localToWindow(startOffset).x - cCoords.localToWindow(Offset.Zero).x
                                        grabOffsetX = liveCardWidthPx - relX
                                        resizingCard = true
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    onDragEnd = {
                                        resizingCard = false
                                        onCardSizeChanged(liveCardWidthPx.roundToInt(), liveCardHeightPx?.roundToInt())
                                    },
                                    onDragCancel = { resizingCard = false },
                                ) { change, _ ->
                                    change.consume()
                                    val cCoords = cardCoords ?: return@detectDragGestures
                                    val hCoords = rightHandleCoords ?: return@detectDragGestures
                                    val relX = hCoords.localToWindow(change.position).x - cCoords.localToWindow(Offset.Zero).x
                                    val nextW = (relX + grabOffsetX).coerceIn(minCardWidthPx, maxCardWidthPx)
                                    liveCardWidthPx = nextW
                                    if (state.pinned) {
                                        onPinnedWindowResize(nextW.roundToInt(), liveCardHeightPx?.roundToInt())
                                    }
                                }
                            } finally {
                                resizingCard = false
                            }
                        },
                )

                // 方案 A：未钉住态支持左缘隐形拉宽热区（12dp，避开底栏按钮区）
                if (!state.pinned) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(top = 42.dp, bottom = 64.dp)
                            .width(12.dp)
                            .fillMaxHeight()
                            .onGloballyPositioned { leftHandleCoords = it }
                            .pointerInput(maxCardWidthPx) {
                                var fixedRightX = 0f
                                var grabOffsetLeft = 0f
                                try {
                                    detectDragGestures(
                                        onDragStart = { startOffset ->
                                            val hCoords = leftHandleCoords ?: return@detectDragGestures
                                            fixedRightX = unpinnedX + liveCardWidthPx
                                            grabOffsetLeft = hCoords.localToWindow(startOffset).x - unpinnedX
                                            resizingCard = true
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        },
                                        onDragEnd = {
                                            resizingCard = false
                                            onUnpinnedPositionChanged(unpinnedX.roundToInt(), unpinnedY.roundToInt())
                                            onCardSizeChanged(liveCardWidthPx.roundToInt(), liveCardHeightPx?.roundToInt())
                                        },
                                        onDragCancel = { resizingCard = false },
                                    ) { change, _ ->
                                        change.consume()
                                        val hCoords = leftHandleCoords ?: return@detectDragGestures
                                        val winX = hCoords.localToWindow(change.position).x
                                        val targetLeft = (winX - grabOffsetLeft).coerceIn(minMarginPx, fixedRightX - minCardWidthPx)
                                        val nextW = (fixedRightX - targetLeft).coerceIn(minCardWidthPx, maxCardWidthPx)
                                        unpinnedX = fixedRightX - nextW
                                        liveCardWidthPx = nextW
                                    }
                                } finally {
                                    resizingCard = false
                                }
                            },
                    )
                }

                // 方案 A：底边隐形拉高热区（16dp）+ 极细居中 34×3dp 胶囊（双击复位自动适配）
                val bottomPillW by animateDpAsState(
                    targetValue = if (resizingCard) 46.dp else 34.dp,
                    animationSpec = tween(140),
                    label = "lensBottomPillW",
                )
                val bottomPillColor by animateColorAsState(
                    targetValue = if (resizingCard) LensAmber else Color(0x3DF4EFE6),
                    animationSpec = tween(140),
                    label = "lensBottomPillC",
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 28.dp, end = 32.dp)
                        .fillMaxWidth()
                        .height(16.dp)
                        .onGloballyPositioned { bottomHandleCoords = it }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onResetCardSize()
                                },
                            )
                        }
                        .pointerInput(state.pinned, maxCardHeightPx) {
                            var grabOffsetY = 0f
                            try {
                                detectDragGestures(
                                    onDragStart = { startOffset ->
                                        val cCoords = cardCoords ?: return@detectDragGestures
                                        val hCoords = bottomHandleCoords ?: return@detectDragGestures
                                        val relY = hCoords.localToWindow(startOffset).y - cCoords.localToWindow(Offset.Zero).y
                                        val startH = liveCardHeightPx ?: measuredCardHeightPx.coerceAtLeast(minCardHeightPx)
                                        grabOffsetY = startH - relY
                                        resizingCard = true
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    onDragEnd = {
                                        resizingCard = false
                                        onCardSizeChanged(liveCardWidthPx.roundToInt(), liveCardHeightPx?.roundToInt())
                                    },
                                    onDragCancel = { resizingCard = false },
                                ) { change, _ ->
                                    change.consume()
                                    val cCoords = cardCoords ?: return@detectDragGestures
                                    val hCoords = bottomHandleCoords ?: return@detectDragGestures
                                    val relY = hCoords.localToWindow(change.position).y - cCoords.localToWindow(Offset.Zero).y
                                    val nextH = (relY + grabOffsetY).coerceIn(minCardHeightPx, maxCardHeightPx)
                                    liveCardHeightPx = nextH
                                    if (state.pinned) {
                                        onPinnedWindowResize(liveCardWidthPx.roundToInt(), nextH.roundToInt())
                                    }
                                }
                            } finally {
                                resizingCard = false
                            }
                        },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(bottom = 3.dp)
                            .width(bottomPillW)
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(bottomPillColor),
                    )
                }

                // 方案 A：右下角 30dp 斜角自由缩放把手（双斜线精致角标，双击复位自动适配）
                val cornerTickColor by animateColorAsState(
                    targetValue = if (resizingCard) LensAmber else Color(0x6BF4EFE6),
                    animationSpec = tween(140),
                    label = "lensCornerTickC",
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(24.dp)
                        .onGloballyPositioned { cornerHandleCoords = it }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onResetCardSize()
                                },
                            )
                        }
                        .pointerInput(state.pinned, maxCardWidthPx, maxCardHeightPx) {
                            var grabOffsetX = 0f
                            var grabOffsetY = 0f
                            try {
                                detectDragGestures(
                                    onDragStart = { startOffset ->
                                        val cCoords = cardCoords ?: return@detectDragGestures
                                        val hCoords = cornerHandleCoords ?: return@detectDragGestures
                                        val cardOrigin = cCoords.localToWindow(Offset.Zero)
                                        val rel = hCoords.localToWindow(startOffset) - cardOrigin
                                        val startH = liveCardHeightPx ?: measuredCardHeightPx.coerceAtLeast(minCardHeightPx)
                                        grabOffsetX = liveCardWidthPx - rel.x
                                        grabOffsetY = startH - rel.y
                                        resizingCard = true
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    onDragEnd = {
                                        resizingCard = false
                                        onCardSizeChanged(liveCardWidthPx.roundToInt(), liveCardHeightPx?.roundToInt())
                                    },
                                    onDragCancel = { resizingCard = false },
                                ) { change, _ ->
                                    change.consume()
                                    val cCoords = cardCoords ?: return@detectDragGestures
                                    val hCoords = cornerHandleCoords ?: return@detectDragGestures
                                    val cardOrigin = cCoords.localToWindow(Offset.Zero)
                                    val rel = hCoords.localToWindow(change.position) - cardOrigin
                                    val nextW = (rel.x + grabOffsetX).coerceIn(minCardWidthPx, maxCardWidthPx)
                                    val nextH = (rel.y + grabOffsetY).coerceIn(minCardHeightPx, maxCardHeightPx)
                                    liveCardWidthPx = nextW
                                    liveCardHeightPx = nextH
                                    if (state.pinned) {
                                        onPinnedWindowResize(nextW.roundToInt(), nextH.roundToInt())
                                    }
                                }
                            } finally {
                                resizingCard = false
                            }
                        },
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Canvas(
                        modifier = Modifier
                            .padding(end = 6.dp, bottom = 6.dp)
                            .size(12.dp),
                    ) {
                        val stroke = 1.8.dp.toPx()
                        drawLine(
                            color = cornerTickColor,
                            start = Offset(size.width, size.height * 0.36f),
                            end = Offset(size.width * 0.36f, size.height),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = cornerTickColor,
                            start = Offset(size.width, size.height * 0.74f),
                            end = Offset(size.width * 0.74f, size.height),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                // 拖拽缩放时顶部居中浮出实时 W × H dp 尺寸读数胶囊（钉住/未钉住均不裁切）
                AnimatedVisibility(
                    visible = resizingCard,
                    enter = fadeIn(tween(100)),
                    exit = fadeOut(tween(120)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 6.dp),
                ) {
                    val wDp = with(density) { cardWidthPx.toDp().value.roundToInt() }
                    val hDp = with(density) {
                        (liveCardHeightPx ?: measuredCardHeightPx).toDp().value.roundToInt()
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xEB1C1916),
                        border = BorderStroke(1.dp, LensAmber.copy(alpha = 0.75f)),
                        shadowElevation = 6.dp,
                    ) {
                        Text(
                            text = "$wDp × $hDp dp",
                            color = LensAmber,
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }

    if (state.pinned) {
        cardContent(state.placement.width.toFloat(), state.placement.maxHeight.toFloat())
    } else {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { if (!hideCardForOriginalView) onDismiss() },
                ),
        ) {
            val maxWPx = with(density) { maxWidth.toPx() }
            val maxHPx = with(density) { maxHeight.toPx() }
            val minRectWPx = with(density) { 48.dp.toPx() }
            val minRectHPx = with(density) { 30.dp.toPx() }
            val cornerTouchPx = with(density) { 34.dp.toPx() }
            val cornerArmPx = with(density) { 14.dp.toPx() }
            val cornerStrokePx = with(density) { 3.dp.toPx() }
            val edgeMarginPx = with(density) { 4.dp.toPx() }

            // 选区暖琥珀虚线锚框 + 四角 L 形微调把手（外扩留白绝不压字）
            val anchor = liveAnchorRect
            val showAnchorOutline = anchor != null && (state.resultStyle == LensResultStyle.FLOATING_BESIDE || hideCardForOriginalView)
            if (anchor != null) {
                val expandPx = with(density) { if (hideCardForOriginalView) 5.dp.toPx() else 3.dp.toPx() }
                val strokePx = with(density) { if (resizingAnchor) 2.2.dp.toPx() else 1.8.dp.toPx() }
                val cornerPx = with(density) { 12.dp.toPx() }
                val drawLeft = (anchor.left.toFloat() - expandPx).coerceAtLeast(2f)
                val drawTop = (anchor.top.toFloat() - expandPx).coerceAtLeast(2f)
                val drawRight = (anchor.right.toFloat() + expandPx).coerceAtMost(maxWPx - 2f)
                val drawBottom = (anchor.bottom.toFloat() + expandPx).coerceAtMost(maxHPx - 2f)

                if (showAnchorOutline && drawRight > drawLeft && drawBottom > drawTop) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRoundRect(
                            color = LensAmber.copy(alpha = if (hideCardForOriginalView) 0.78f else 0.50f),
                            topLeft = Offset(drawLeft, drawTop),
                            size = Size(drawRight - drawLeft, drawBottom - drawTop),
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                            style = Stroke(width = strokePx, pathEffect = anchorDash),
                        )
                        // 四角 L 形可拖拽提示把手
                        val arm = min(cornerArmPx, min((drawRight - drawLeft) * 0.35f, (drawBottom - drawTop) * 0.35f))
                        val handleColor = if (resizingAnchor) LensIvory else LensAmber
                        // 左上
                        drawLine(handleColor, Offset(drawLeft, drawTop + arm), Offset(drawLeft, drawTop), cornerStrokePx, StrokeCap.Round)
                        drawLine(handleColor, Offset(drawLeft, drawTop), Offset(drawLeft + arm, drawTop), cornerStrokePx, StrokeCap.Round)
                        // 右上
                        drawLine(handleColor, Offset(drawRight - arm, drawTop), Offset(drawRight, drawTop), cornerStrokePx, StrokeCap.Round)
                        drawLine(handleColor, Offset(drawRight, drawTop), Offset(drawRight, drawTop + arm), cornerStrokePx, StrokeCap.Round)
                        // 左下
                        drawLine(handleColor, Offset(drawLeft, drawBottom - arm), Offset(drawLeft, drawBottom), cornerStrokePx, StrokeCap.Round)
                        drawLine(handleColor, Offset(drawLeft, drawBottom), Offset(drawLeft + arm, drawBottom), cornerStrokePx, StrokeCap.Round)
                        // 右下
                        drawLine(handleColor, Offset(drawRight - arm, drawBottom), Offset(drawRight, drawBottom), cornerStrokePx, StrokeCap.Round)
                        drawLine(handleColor, Offset(drawRight, drawBottom), Offset(drawRight, drawBottom - arm), cornerStrokePx, StrokeCap.Round)
                    }
                }
            }

            cardContent(maxWPx, maxHPx)

            // 四角独立外置拖拽热区：仅在旁侧对照或透视原图时激活，彻底避免在原位模式下抢占译卡自身缩放角标
            if (anchor != null && showAnchorOutline) {
                val expandPx = with(density) { if (hideCardForOriginalView) 5.dp.toPx() else 3.dp.toPx() }
                val handleLeft = (anchor.left.toFloat() - expandPx).coerceAtLeast(2f)
                val handleTop = (anchor.top.toFloat() - expandPx).coerceAtLeast(2f)
                val handleRight = (anchor.right.toFloat() + expandPx).coerceAtMost(maxWPx - 2f)
                val handleBottom = (anchor.bottom.toFloat() + expandPx).coerceAtMost(maxHPx - 2f)
                val halfTouch = cornerTouchPx / 2f

                val corners = listOf(
                    CropDragHandle.TOP_LEFT to Offset(handleLeft, handleTop),
                    CropDragHandle.TOP_RIGHT to Offset(handleRight, handleTop),
                    CropDragHandle.BOTTOM_LEFT to Offset(handleLeft, handleBottom),
                    CropDragHandle.BOTTOM_RIGHT to Offset(handleRight, handleBottom),
                )
                corners.forEach { (cornerHandle, center) ->
                    val boxX = (center.x - halfTouch).coerceIn(0f, (maxWPx - cornerTouchPx).coerceAtLeast(0f))
                    val boxY = (center.y - halfTouch).coerceIn(0f, (maxHPx - cornerTouchPx).coerceAtLeast(0f))
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(boxX.roundToInt(), boxY.roundToInt()) }
                            .size(with(density) { cornerTouchPx.toDp() })
                            .pointerInput(state.targetRect, cornerHandle, maxWPx, maxHPx) {
                                var startRect: ScreenRect? = null
                                var movedPx = 0f
                                detectDragGestures(
                                    onDragStart = {
                                        startRect = liveAnchorRect ?: state.targetRect
                                        movedPx = 0f
                                        resizingAnchor = true
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    onDragCancel = {
                                        resizingAnchor = false
                                        startRect?.let { liveAnchorRect = it }
                                    },
                                    onDragEnd = {
                                        val finalRect = liveAnchorRect
                                        val initial = startRect
                                        resizingAnchor = false
                                        if (finalRect != null && initial != null && movedPx > 8f && finalRect != initial) {
                                            onAdjustTargetRect(finalRect)
                                        }
                                    },
                                ) { change, dragAmount ->
                                    change.consume()
                                    val cur = liveAnchorRect ?: return@detectDragGestures
                                    movedPx += kotlin.math.hypot(dragAmount.x.toDouble(), dragAmount.y.toDouble()).toFloat()
                                    var l = cur.left.toFloat()
                                    var t = cur.top.toFloat()
                                    var r = cur.right.toFloat()
                                    var b = cur.bottom.toFloat()
                                    when (cornerHandle) {
                                        CropDragHandle.TOP_LEFT -> {
                                            l = (l + dragAmount.x).coerceIn(edgeMarginPx, r - minRectWPx)
                                            t = (t + dragAmount.y).coerceIn(edgeMarginPx, b - minRectHPx)
                                        }
                                        CropDragHandle.TOP_RIGHT -> {
                                            r = (r + dragAmount.x).coerceIn(l + minRectWPx, maxWPx - edgeMarginPx)
                                            t = (t + dragAmount.y).coerceIn(edgeMarginPx, b - minRectHPx)
                                        }
                                        CropDragHandle.BOTTOM_LEFT -> {
                                            l = (l + dragAmount.x).coerceIn(edgeMarginPx, r - minRectWPx)
                                            b = (b + dragAmount.y).coerceIn(t + minRectHPx, maxHPx - edgeMarginPx)
                                        }
                                        CropDragHandle.BOTTOM_RIGHT -> {
                                            r = (r + dragAmount.x).coerceIn(l + minRectWPx, maxWPx - edgeMarginPx)
                                            b = (b + dragAmount.y).coerceIn(t + minRectHPx, maxHPx - edgeMarginPx)
                                        }
                                        else -> Unit
                                    }
                                    liveAnchorRect = ScreenRect(l.roundToInt(), t.roundToInt(), r.roundToInt(), b.roundToInt())
                                }
                            },
                    ) {
                        // 原位模式下未透视时也显示极克制的四角 L 标提示可拖微调
                        if (!showAnchorOutline) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val arm = with(density) { 10.dp.toPx() }
                                val stroke = with(density) { 2.4.dp.toPx() }
                                val c = LensAmber.copy(alpha = 0.72f)
                                when (cornerHandle) {
                                    CropDragHandle.TOP_LEFT -> {
                                        drawLine(c, Offset(cx, cy + arm), Offset(cx, cy), stroke, StrokeCap.Round)
                                        drawLine(c, Offset(cx, cy), Offset(cx + arm, cy), stroke, StrokeCap.Round)
                                    }
                                    CropDragHandle.TOP_RIGHT -> {
                                        drawLine(c, Offset(cx - arm, cy), Offset(cx, cy), stroke, StrokeCap.Round)
                                        drawLine(c, Offset(cx, cy), Offset(cx, cy + arm), stroke, StrokeCap.Round)
                                    }
                                    CropDragHandle.BOTTOM_LEFT -> {
                                        drawLine(c, Offset(cx, cy - arm), Offset(cx, cy), stroke, StrokeCap.Round)
                                        drawLine(c, Offset(cx, cy), Offset(cx + arm, cy), stroke, StrokeCap.Round)
                                    }
                                    CropDragHandle.BOTTOM_RIGHT -> {
                                        drawLine(c, Offset(cx - arm, cy), Offset(cx, cy), stroke, StrokeCap.Round)
                                        drawLine(c, Offset(cx, cy), Offset(cx, cy - arm), stroke, StrokeCap.Round)
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    }
                }
            }

            // 透视或拖拽微调状态提示胶囊固定在屏幕安全区外沿（避开原选区，彻底不遮挡任何原文与选框）
            val hudAtTop = anchor != null && anchor.bottom.toFloat() > maxHPx * 0.76f
            AnimatedVisibility(
                visible = hideCardForOriginalView,
                enter = fadeIn(tween(90)),
                exit = fadeOut(tween(90)),
                modifier = Modifier
                    .align(if (hudAtTop) Alignment.TopCenter else Alignment.BottomCenter)
                    .padding(top = if (hudAtTop) 54.dp else 0.dp, bottom = if (hudAtTop) 0.dp else 44.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(LensDarkBg)
                        .border(1.dp, LensAmber.copy(alpha = 0.60f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (resizingAnchor) Icons.Outlined.Crop else Icons.Outlined.Visibility,
                        contentDescription = null,
                        tint = LensAmber,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = if (resizingAnchor) "调整选区 · 松手重译" else "透视原图 · 松手恢复",
                        color = LensIvory,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
internal fun HeaderMiniChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val hapticEnabled = LocalLensHapticEnabled.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "chipScale",
    )
    Box(
        modifier = Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .height(30.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(
                when {
                    active -> LensAmber.copy(alpha = if (pressed) 0.34f else 0.22f)
                    pressed -> Color(0x2CF4EFE6)
                    else -> Color(0x16F4EFE6)
                },
            )
            .border(
                1.dp,
                if (active) LensAmber.copy(alpha = 0.60f) else Color(0x1EF4EFE6),
                RoundedCornerShape(999.dp),
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    performOverlayHaptic(view, hapticEnabled)
                    onClick()
                },
            )
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) LensAmber else LensTextPrimary.copy(alpha = 0.85f),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun HeaderCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val hapticEnabled = LocalLensHapticEnabled.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "circleBtnScale",
    )
    Box(
        modifier = Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .size(30.dp)
            .clip(CircleShape)
            .background(
                when {
                    active -> LensAmber.copy(alpha = if (pressed) 0.34f else 0.22f)
                    pressed -> Color(0x2CF4EFE6)
                    else -> Color(0x16F4EFE6)
                },
            )
            .border(
                1.dp,
                if (active) LensAmber.copy(alpha = 0.65f) else Color(0x1AF4EFE6),
                CircleShape,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    performOverlayHaptic(view, hapticEnabled)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) LensAmber else LensTextSecondary,
            modifier = Modifier.size(15.dp),
        )
    }
}

@Composable
private fun CardMoreMenuItem(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val hapticEnabled = LocalLensHapticEnabled.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (pressed && enabled) Color(0x1FF4EFE6) else Color.Transparent)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = {
                    performOverlayHaptic(view, hapticEnabled)
                    onClick()
                },
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (highlighted) LensSuccess else LensAmber.copy(alpha = if (enabled) 0.90f else 0.45f),
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            color = if (highlighted) LensSuccess else LensTextPrimary.copy(alpha = if (enabled) 1f else 0.5f),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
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
 * - 默认干净空画布直接一划拉框（不再强塞默认大框），也支持轻点 OCR 文字块秒选或一键恢复「上次选区」；
 * - 自适应缩小小选区把手命中半径防止吞掉内部平移，支持拖四角/四边/平移；
 * - 选中后操作胶囊就近贴靠在选区下沿（下方空间不足则贴上沿），折叠屏单手零长途移动。
 */
@Composable
internal fun FrozenCropOverlay(
    frozenBitmap: Bitmap,
    initialBox: ScreenRect? = null,
    lastCropRect: ScreenRect? = null,
    ocrBlocks: List<ScreenTextNode> = emptyList(),
    savingImage: Boolean = false,
    savedImage: Boolean = false,
    pickingWords: Boolean = false,
    feedback: FrozenCropFeedback? = null,
    onBoxChanged: () -> Unit = {},
    onTranslateRect: (ScreenRect) -> Unit,
    onSaveImageRect: (ScreenRect) -> Unit,
    onPickWordsRect: (ScreenRect) -> Unit,
    onDeepReadRect: (ScreenRect) -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    val hapticEnabled = LocalLensHapticEnabled.current
    val imageBitmap = remember(frozenBitmap) { frozenBitmap.asImageBitmap() }
    val ocrDash = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val minSizePx = with(density) { 48.dp.toPx() }
        val baseCornerHitPx = with(density) { 34.dp.toPx() }
        val baseEdgeHitPx = with(density) { 24.dp.toPx() }

        fun bitmapRectToCanvas(rect: ScreenRect): CropBoxF {
            val sx = wPx / frozenBitmap.width.coerceAtLeast(1).toFloat()
            val sy = hPx / frozenBitmap.height.coerceAtLeast(1).toFloat()
            return CropBoxF(
                left = (rect.left * sx).coerceIn(0f, wPx),
                top = (rect.top * sy).coerceIn(0f, hPx),
                right = (rect.right * sx).coerceIn(0f, wPx),
                bottom = (rect.bottom * sy).coerceIn(0f, hPx),
            )
        }

        var box by remember(frozenBitmap, initialBox, wPx, hPx) {
            mutableStateOf(initialBox?.let { bitmapRectToCanvas(it) })
        }
        var activeHandle by remember { mutableStateOf(CropDragHandle.NONE) }
        var anchorX by remember { mutableFloatStateOf(0f) }
        var anchorY by remember { mutableFloatStateOf(0f) }

        fun detectHandle(x: Float, y: Float, cur: CropBoxF?): CropDragHandle {
            if (cur == null) return CropDragHandle.NEW_BOX
            val bw = (cur.right - cur.left).coerceAtLeast(1f)
            val bh = (cur.bottom - cur.top).coerceAtLeast(1f)
            val cornerHit = min(baseCornerHitPx, min(bw, bh) * 0.30f)
            val edgeHit = min(baseEdgeHitPx, min(bw, bh) * 0.22f)
            if (hypot(x - cur.left, y - cur.top) <= cornerHit) return CropDragHandle.TOP_LEFT
            if (hypot(x - cur.right, y - cur.top) <= cornerHit) return CropDragHandle.TOP_RIGHT
            if (hypot(x - cur.left, y - cur.bottom) <= cornerHit) return CropDragHandle.BOTTOM_LEFT
            if (hypot(x - cur.right, y - cur.bottom) <= cornerHit) return CropDragHandle.BOTTOM_RIGHT
            if (y in cur.top..cur.bottom && abs(x - cur.left) <= edgeHit) return CropDragHandle.LEFT_EDGE
            if (y in cur.top..cur.bottom && abs(x - cur.right) <= edgeHit) return CropDragHandle.RIGHT_EDGE
            if (x in cur.left..cur.right && abs(y - cur.top) <= edgeHit) return CropDragHandle.TOP_EDGE
            if (x in cur.left..cur.right && abs(y - cur.bottom) <= edgeHit) return CropDragHandle.BOTTOM_EDGE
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
                .pointerInput(wPx, hPx, ocrBlocks) {
                    detectTapGestures { tap ->
                        val cur = box
                        // 优先尝试点击命中 OCR 文字块实现一键框选该段落
                        val sx = frozenBitmap.width.toFloat() / wPx.coerceAtLeast(1f)
                        val sy = frozenBitmap.height.toFloat() / hPx.coerceAtLeast(1f)
                        val tapBmpX = (tap.x * sx).roundToInt()
                        val tapBmpY = (tap.y * sy).roundToInt()
                        val hitBlock = ocrBlocks.firstOrNull { it.rect.contains(tapBmpX, tapBmpY) }
                        if (hitBlock != null && (cur == null || tap.x !in cur.left..cur.right || tap.y !in cur.top..cur.bottom)) {
                            box = bitmapRectToCanvas(hitBlock.rect)
                            onBoxChanged()
                            performOverlayHaptic(view, hapticEnabled)
                        } else if (cur != null && (tap.x !in cur.left..cur.right || tap.y !in cur.top..cur.bottom)) {
                            box = null
                            onBoxChanged()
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
                            onBoxChanged()
                        },
                        onDragEnd = {
                            val cur = box
                            if (cur != null && (cur.right - cur.left < minSizePx * 0.5f || cur.bottom - cur.top < minSizePx * 0.5f)) {
                                box = null
                            } else if (cur != null) {
                                performOverlayHaptic(view, hapticEnabled)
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
            val dim = Color(0x78141210)
            val cur = box
            if (cur == null) {
                drawRect(dim, topLeft = Offset.Zero, size = size)
                // 空画布态以淡虚线标出已识别 OCR 段落，提示轻点即可选中
                ocrBlocks.forEach { node ->
                    val b = bitmapRectToCanvas(node.rect)
                    drawRoundRect(
                        color = LensAmber.copy(alpha = 0.34f),
                        topLeft = Offset(b.left, b.top),
                        size = Size((b.right - b.left).coerceAtLeast(8f), (b.bottom - b.top).coerceAtLeast(8f)),
                        cornerRadius = CornerRadius(14f, 14f),
                        style = Stroke(width = 2.2f, pathEffect = ocrDash),
                    )
                }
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
                    val arm = min(28f, min(r - l, b - t) * 0.28f)
                    val strokeW = 7f
                    drawLine(LensIvory, Offset(l, t), Offset(l + arm, t), strokeW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(l, t), Offset(l, t + arm), strokeW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(r, t), Offset(r - arm, t), strokeW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(r, t), Offset(r, t + arm), strokeW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(l, b), Offset(l + arm, b), strokeW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(l, b), Offset(l, b - arm), strokeW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(r, b), Offset(r - arm, b), strokeW, StrokeCap.Round)
                    drawLine(LensIvory, Offset(r, b), Offset(r, b - arm), strokeW, StrokeCap.Round)

                    val midX = (l + r) / 2f
                    val midY = (t + b) / 2f
                    val barHalf = min(18f, min(r - l, b - t) * 0.18f)
                    val edgeColor = LensIvory.copy(alpha = 0.82f)
                    drawLine(edgeColor, Offset(midX - barHalf, t), Offset(midX + barHalf, t), 6f, StrokeCap.Round)
                    drawLine(edgeColor, Offset(midX - barHalf, b), Offset(midX + barHalf, b), 6f, StrokeCap.Round)
                    drawLine(edgeColor, Offset(l, midY - barHalf), Offset(l, midY + barHalf), 6f, StrokeCap.Round)
                    drawLine(edgeColor, Offset(r, midY - barHalf), Offset(r, midY + barHalf), 6f, StrokeCap.Round)
                }
            }
        }

        val activeBox = box
        if (activeBox != null && activeBox.right - activeBox.left > 60f && activeHandle == CropDragHandle.NONE) {
            val btnSizePx = with(density) { 28.dp.toPx() }
            val gapPx = with(density) { 10.dp.toPx() }
            val topSafePx = with(density) { 94.dp.toPx() }
            val btnX = (activeBox.right - btnSizePx).coerceIn(16f, wPx - btnSizePx - 16f)
            val aboveY = activeBox.top - btnSizePx - gapPx
            val btnY = if (aboveY >= topSafePx) {
                aboveY.coerceAtMost(hPx - 140f)
            } else {
                (activeBox.top + gapPx).coerceIn(topSafePx, (hPx - 140f).coerceAtLeast(topSafePx))
            }
            Box(
                modifier = Modifier
                    .offset { IntOffset(btnX.roundToInt(), btnY.roundToInt()) }
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(LensDarkBg)
                    .border(1.2.dp, LensAmber, CircleShape)
                    .clickable {
                        performOverlayHaptic(view, hapticEnabled)
                        box = null
                        onBoxChanged()
                    },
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

        // 顶部提示与快捷操作条
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 46.dp, start = 12.dp, end = 12.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(LensDarkBg)
                .border(1.dp, LensAmber.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                .padding(horizontal = 13.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Crop,
                contentDescription = null,
                tint = LensAmber,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = when {
                    activeBox != null -> "拖边角微调 · 点空白重选"
                    ocrBlocks.isNotEmpty() -> "手划拉框 · 或轻点虚线段落"
                    else -> "在画面任意处一划拉框"
                },
                color = LensTextPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (activeBox == null && lastCropRect != null) {
                Text(
                    text = "上次选区",
                    color = LensAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(LensAmber.copy(alpha = 0.16f))
                        .clickable {
                            performOverlayHaptic(view, hapticEnabled)
                            box = bitmapRectToCanvas(lastCropRect)
                            onBoxChanged()
                        }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Text(
                text = "退出",
                color = LensTextSecondary,
                fontSize = 11.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0x18F4EFE6))
                    .clickable {
                        performOverlayHaptic(view, hapticEnabled)
                        onDismiss()
                    }
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }

        AnimatedVisibility(
            visible = feedback != null,
            enter = fadeIn(tween(140)) + slideInVertically(tween(160)) { -it / 2 },
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 92.dp, start = 16.dp, end = 16.dp),
        ) {
            if (feedback != null) {
                LensOverlayFeedbackHud(
                    message = feedback.message,
                    isError = feedback.isError,
                )
            }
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

        // 就近浮动操作胶囊（有选区且非拖拽中时紧贴选区下沿或上沿，空画布态沉底）
        if (activeBox != null && activeHandle == CropDragHandle.NONE) {
            val barWidthPx = with(density) { min(340f, maxWidth.value - 28f).dp.toPx() }
            val barHeightPx = with(density) { 48.dp.toPx() }
            val barGapPx = with(density) { 12.dp.toPx() }
            val safeMarginPx = with(density) { 14.dp.toPx() }
            val boxCenterX = (activeBox.left + activeBox.right) / 2f
            val barX = (boxCenterX - barWidthPx / 2f)
                .coerceIn(safeMarginPx, (wPx - barWidthPx - safeMarginPx).coerceAtLeast(safeMarginPx))
            val placeBelowY = activeBox.bottom + barGapPx
            val placeAboveY = activeBox.top - barHeightPx - barGapPx
            val barY = when {
                placeBelowY + barHeightPx <= hPx - with(density) { 36.dp.toPx() } -> placeBelowY
                placeAboveY >= with(density) { 96.dp.toPx() } -> placeAboveY
                else -> (hPx - barHeightPx - with(density) { 44.dp.toPx() }).coerceAtLeast(with(density) { 96.dp.toPx() })
            }
            Row(
                modifier = Modifier
                    .offset { IntOffset(barX.roundToInt(), barY.roundToInt()) }
                    .width(with(density) { barWidthPx.toDp() })
                    .clip(RoundedCornerShape(14.dp))
                    .background(LensDarkBg)
                    .border(1.2.dp, LensAmber.copy(alpha = 0.44f), RoundedCornerShape(14.dp))
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CardActionPill(
                    label = "翻译",
                    icon = Icons.Outlined.Translate,
                    primary = true,
                    confirmHaptic = true,
                    enabled = !pickingWords,
                    modifier = Modifier.weight(1.1f),
                    onClick = { onTranslateRect(mapBoxToBitmap(activeBox)) },
                )
                CardActionPill(
                    label = when {
                        savingImage -> "保存中"
                        savedImage -> "已存"
                        else -> "存图"
                    },
                    icon = if (savedImage) Icons.Outlined.Check else Icons.Outlined.Download,
                    successHighlight = savedImage,
                    loading = savingImage,
                    enabled = !savingImage,
                    modifier = Modifier.weight(1f),
                    onClick = { onSaveImageRect(mapBoxToBitmap(activeBox)) },
                )
                CardActionPill(
                    label = if (pickingWords) "识字中" else "取字",
                    icon = Icons.Outlined.TextFields,
                    loading = pickingWords,
                    enabled = !pickingWords,
                    modifier = Modifier.weight(1f),
                    onClick = { onPickWordsRect(mapBoxToBitmap(activeBox)) },
                )
                CardActionPill(
                    label = "精读",
                    icon = Icons.Outlined.AutoAwesome,
                    confirmHaptic = true,
                    enabled = !pickingWords,
                    modifier = Modifier.weight(1f),
                    onClick = { onDeepReadRect(mapBoxToBitmap(activeBox)) },
                )
            }
        } else if (activeBox == null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 44.dp, start = 18.dp, end = 18.dp)
                    .widthIn(max = 360.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(LensDarkBg)
                    .border(1.dp, LensAmber.copy(alpha = 0.36f), RoundedCornerShape(14.dp))
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CardActionPill(
                    label = "全屏识译",
                    icon = Icons.Outlined.Translate,
                    primary = true,
                    confirmHaptic = true,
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
 * 全屏双语对照层（彻底重构，原生 App / 聊天截图 / 漫画 / 游戏全场景真正可用）：
 * - 默认「原位覆盖态」：译文紧贴各自原文气泡 `rect.top` 覆盖显示，并做安全区钳位，不再向下溢出互相踩踏；
 * - 一键切换「逐段双语对照卡」：以干净的双语卡片清单列出全屏所有段落（日文原句 + 中文译文 + 点击朗读/复制），学日语极清晰；
 * - 底部可控浮条：按住「透视」瞬间全屏淡隐露出完整原图、一键「重扫」刷新当前屏、一键「✕ 关闭」。
 */
@Composable
internal fun FullScreenBilingualOverlay(
    blocks: List<FullScreenTranslatedBlock>,
    scanning: Boolean,
    readingMode: LensReadingMode,
    displayMode: FullScreenDisplayMode = FullScreenDisplayMode.READER_DRAWER,
    mainPaneOnly: Boolean = true,
    screenSummary: String = "",
    summaryLoading: Boolean = false,
    fontSizeSp: Float,
    onRescan: () -> Unit,
    onToggleDisplayMode: (FullScreenDisplayMode) -> Unit = {},
    onToggleMainPaneOnly: () -> Unit = {},
    onRequestSummary: () -> Unit = {},
    onEditBlockInComposer: (String) -> Unit = {},
    onCopySingle: (String) -> Unit = {},
    onAskScreen: (String) -> Unit = {},
    onCopyAll: () -> Unit,
    onSpeakText: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val hapticEnabled = LocalLensHapticEnabled.current
    var activeDisplayMode by remember(displayMode) { mutableStateOf(displayMode) }
    // 0: 双语对照, 1: 仅看译文, 2: AI 摘要
    var drawerTab by remember { mutableStateOf(0) }
    var activeBlockIndex by remember(blocks.size) { mutableStateOf(0) }
    var selectedOverlayIdx by remember(blocks.size) { mutableStateOf<Int?>(null) }
    val ttsState by JapaneseTtsPlayer.playbackState.collectAsState()
    var peekingOriginal by remember { mutableStateOf(false) }
    var copiedAll by remember { mutableStateOf(false) }
    LaunchedEffect(copiedAll) {
        if (copiedAll) {
            delay(1600L)
            copiedAll = false
        }
    }
    DisposableEffect(Unit) {
        onDispose { peekingOriginal = false }
    }
    val overlayAlpha by animateFloatAsState(
        targetValue = if (peekingOriginal) 0f else 1f,
        animationSpec = tween(100),
        label = "fullPeekAlpha",
    )
    val barAlpha by animateFloatAsState(
        targetValue = if (peekingOriginal) 0.78f else 1f,
        animationSpec = tween(100),
        label = "fullPeekBarAlpha",
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (!peekingOriginal) onDismiss() },
            ),
    ) {
        val maxWPx = with(density) { maxWidth.toPx() }
        val maxHPx = with(density) { maxHeight.toPx() }
        val safeTopPx = with(density) { 46.dp.toPx() }
        val safeBottomReservePx = with(density) { 96.dp.toPx() }
        val marginPx = with(density) { 10.dp.toPx() }

        if (scanning && blocks.isEmpty()) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(14.dp))
                    .background(LensDarkBg)
                    .border(1.dp, LensAmber.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = LensAmber,
                )
                Text(
                    text = "正在扫描本屏外文段落…",
                    color = LensIvory,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        } else if (activeDisplayMode == FullScreenDisplayMode.READER_DRAWER) {
            // 方案 A（推荐）：原屏仅打极轻编号锚点（不糊屏），底部拉起精读抽屉（双语对照 / 仅译文 / AI 摘要）
            blocks.forEachIndexed { idx, item ->
                val rect = item.node.rect
                val badgeX = (rect.left - with(density) { 4.dp.toPx() })
                    .coerceIn(marginPx, (maxWPx - with(density) { 30.dp.toPx() }).coerceAtLeast(marginPx))
                val badgeY = (rect.top - with(density) { 2.dp.toPx() })
                    .coerceIn(safeTopPx, (maxHPx * 0.44f).coerceAtLeast(safeTopPx))
                val isSelected = idx == activeBlockIndex
                Box(
                    modifier = Modifier
                        .offset { IntOffset(badgeX.roundToInt(), badgeY.roundToInt()) }
                        .size(22.dp)
                        .graphicsLayer { alpha = overlayAlpha }
                        .clip(CircleShape)
                        .background(if (isSelected) LensIvory else LensAmber)
                        .border(1.dp, LensInk.copy(alpha = 0.4f), CircleShape)
                        .clickable {
                            performOverlayHaptic(view, hapticEnabled)
                            activeBlockIndex = idx
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${idx + 1}",
                        color = LensInk,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .widthIn(max = 580.dp)
                    .heightIn(min = 240.dp, max = maxHeight * 0.56f)
                    .padding(horizontal = 10.dp)
                    .padding(bottom = 14.dp)
                    .graphicsLayer { alpha = overlayAlpha }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                shape = RoundedCornerShape(22.dp),
                color = Color(0xF7181512),
                border = BorderStroke(1.1.dp, LensAmber.copy(alpha = 0.48f)),
                shadowElevation = 20.dp,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("双语对照", "仅看译文", "AI 摘要").forEachIndexed { tabIdx, label ->
                                val active = drawerTab == tabIdx
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (active) LensCardBg else Color.Transparent)
                                        .border(
                                            1.dp,
                                            if (active) LensAmber.copy(alpha = 0.52f) else Color.Transparent,
                                            RoundedCornerShape(9.dp),
                                        )
                                        .clickable {
                                            performOverlayHaptic(view, hapticEnabled)
                                            drawerTab = tabIdx
                                            if (tabIdx == 2 && screenSummary.isBlank() && !summaryLoading) {
                                                onRequestSummary()
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) LensAmber else LensTextSecondary,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    )
                                }
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "共 ${blocks.size} 段",
                                color = LensTextSecondary,
                                fontSize = 11.sp,
                            )
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x1AF4EFE6))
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

                    if (drawerTab == 2) {
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(LensAmber.copy(alpha = 0.10f))
                                .border(1.dp, LensAmber.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                                .padding(13.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "AI 本屏一句话摘要",
                                color = LensAmber,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            if (summaryLoading && screenSummary.isBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 1.8.dp,
                                        color = LensAmber,
                                    )
                                    Text("正在提炼本屏核心要点…", color = LensTextSecondary, fontSize = 12.5.sp)
                                }
                            } else {
                                Text(
                                    text = screenSummary.ifBlank { "点击「重扫」或配置 AI 接口即可生成本屏摘要。" },
                                    color = LensTextPrimary,
                                    fontSize = fontSizeSp.sp,
                                    lineHeight = (fontSizeSp * 1.56f).sp,
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            blocks.forEachIndexed { idx, item ->
                                val highlighted = idx == activeBlockIndex
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (highlighted) LensAmber.copy(alpha = 0.09f) else Color(0x0CF4EFE6))
                                        .border(
                                            1.dp,
                                            if (highlighted) LensAmber.copy(alpha = 0.52f) else LensHairline,
                                            RoundedCornerShape(12.dp),
                                        )
                                        .clickable { activeBlockIndex = idx }
                                        .padding(horizontal = 11.dp, vertical = 9.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "段落 ${idx + 1}",
                                            color = LensAmber,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            val isPlayingThis = ttsState.isSpeaking && ttsState.activeText == item.node.text.trim()
                                            HeaderMiniChip(
                                                label = if (isPlayingThis) "停读" else "朗读",
                                                active = isPlayingThis,
                                                onClick = {
                                                    if (isPlayingThis) JapaneseTtsPlayer.stop()
                                                    else onSpeakText(item.node.text)
                                                },
                                            )
                                            HeaderMiniChip(
                                                label = "改译",
                                                active = false,
                                                onClick = { onEditBlockInComposer(item.node.text) },
                                            )
                                            HeaderMiniChip(
                                                label = "复制",
                                                active = false,
                                                onClick = { onCopySingle(item.translated.ifBlank { item.node.text }) },
                                            )
                                        }
                                    }
                                    if (drawerTab == 0) {
                                        Text(
                                            text = item.node.text,
                                            color = Color(0xFFB8AEA1),
                                            fontSize = (fontSizeSp - 2f).coerceAtLeast(11.5f).sp,
                                            lineHeight = ((fontSizeSp - 2f).coerceAtLeast(11.5f) * 1.46f).sp,
                                        )
                                    }
                                    if (item.translated.isBlank() && item.loading) {
                                        Text("翻译中…", color = LensAmber, fontSize = 12.sp)
                                    } else {
                                        Text(
                                            text = item.translated,
                                            color = LensTextPrimary,
                                            fontSize = fontSizeSp.sp,
                                            lineHeight = (fontSizeSp * 1.50f).sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 底部精简操作行：追问本屏 / 切原位贴译 / 重扫 / 复制全部
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HeaderMiniChip(
                            label = "追问本屏",
                            active = false,
                            onClick = {
                                val ctxText = blocks.take(8).joinToString("\n") {
                                    if (it.translated.isNotBlank()) "${it.node.text} -> ${it.translated}" else it.node.text
                                }
                                onAskScreen(ctxText)
                            },
                        )
                        HeaderMiniChip(
                            label = "原位贴译",
                            active = false,
                            onClick = {
                                activeDisplayMode = FullScreenDisplayMode.CLEAN_OVERLAY
                                onToggleDisplayMode(FullScreenDisplayMode.CLEAN_OVERLAY)
                            },
                        )
                        HeaderMiniChip(
                            label = "重扫",
                            active = false,
                            onClick = onRescan,
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        HeaderMiniChip(
                            label = if (copiedAll) "已复制 ✓" else "复制全部",
                            active = copiedAll,
                            onClick = {
                                copiedAll = true
                                onCopyAll()
                            },
                        )
                    }
                }
            }
        } else {
            // 方案 B：净版原位贴译 2.0（严格跳过中文/代码，点击单块可精修/朗读/复制/问 AI）
            blocks.forEachIndexed { idx, item ->
                val rect = item.node.rect
                val minW = with(density) { 84.dp.toPx() }
                val targetW = (rect.width + with(density) { 12.dp.toPx() })
                    .coerceIn(minW, (maxWPx - marginPx * 2).coerceAtLeast(minW))
                val x = (rect.left - with(density) { 4.dp.toPx() })
                    .coerceIn(marginPx, (maxWPx - marginPx - targetW).coerceAtLeast(marginPx))
                val y = (rect.top - with(density) { 3.dp.toPx() })
                    .coerceIn(safeTopPx, (maxHPx - safeBottomReservePx - with(density) { 40.dp.toPx() }).coerceAtLeast(safeTopPx))
                val maxBoxH = (rect.height + with(density) { 28.dp.toPx() })
                    .coerceIn(with(density) { 34.dp.toPx() }, with(density) { 200.dp.toPx() })
                val isSelected = selectedOverlayIdx == idx

                Box(
                    modifier = Modifier
                        .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                        .width(with(density) { targetW.toDp() })
                        .heightIn(min = with(density) { rect.height.toDp() }.coerceAtMost(130.dp), max = with(density) { maxBoxH.toDp() })
                        .graphicsLayer { alpha = overlayAlpha }
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xF21A1612))
                        .border(
                            if (isSelected) 1.5.dp else 1.dp,
                            if (isSelected) LensAmber else LensAmber.copy(alpha = 0.42f),
                            RoundedCornerShape(12.dp),
                        )
                        .clickable {
                            performOverlayHaptic(view, hapticEnabled)
                            selectedOverlayIdx = if (isSelected) null else idx
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = if (item.translated.isBlank() && item.loading) "翻译中…" else item.translated,
                        color = LensTextPrimary,
                        fontSize = (fontSizeSp - 0.5f).coerceAtLeast(12.5f).sp,
                        lineHeight = ((fontSizeSp - 0.5f).coerceAtLeast(12.5f) * 1.45f).sp,
                        fontWeight = FontWeight.Medium,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 选中单个译块时浮出单块精修微条
            val selBlock = selectedOverlayIdx?.let { blocks.getOrNull(it) }
            if (selBlock != null && !peekingOriginal) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 92.dp, start = 14.dp, end = 14.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(LensDarkBg)
                        .border(1.dp, LensAmber.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HeaderMiniChip(label = "改原文", active = false, onClick = { onEditBlockInComposer(selBlock.node.text) })
                    HeaderMiniChip(label = "朗读", active = false, onClick = { onSpeakText(selBlock.node.text) })
                    HeaderMiniChip(label = "复制", active = false, onClick = { onCopySingle(selBlock.translated.ifBlank { selBlock.node.text }) })
                    HeaderMiniChip(label = "问万事屋", active = false, onClick = { onAskScreen("${selBlock.node.text}\n${selBlock.translated}") })
                }
            }

            // 净版原位贴译底部可控胶囊条
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 36.dp, start = 14.dp, end = 14.dp)
                    .graphicsLayer { alpha = barAlpha }
                    .clip(RoundedCornerShape(999.dp))
                    .background(LensDarkBg)
                    .border(1.2.dp, LensAmber.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (peekingOriginal) LensAmber.copy(alpha = 0.28f) else Color(0x16F4EFE6))
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                performOverlayHaptic(view, hapticEnabled)
                                try {
                                    peekingOriginal = true
                                    waitForUpOrCancellation()
                                } finally {
                                    peekingOriginal = false
                                }
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Visibility,
                        contentDescription = null,
                        tint = LensAmber,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = if (peekingOriginal) "松手恢复" else "按住透视",
                        color = LensIvory,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                HeaderMiniChip(
                    label = "阅读抽屉",
                    active = false,
                    onClick = {
                        activeDisplayMode = FullScreenDisplayMode.READER_DRAWER
                        onToggleDisplayMode(FullScreenDisplayMode.READER_DRAWER)
                    },
                )

                HeaderMiniChip(
                    label = if (mainPaneOnly) "仅主区" else "整屏",
                    active = mainPaneOnly,
                    onClick = onToggleMainPaneOnly,
                )

                HeaderMiniChip(
                    label = "重扫",
                    active = false,
                    onClick = onRescan,
                )

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(LensIvory)
                        .clickable {
                            performOverlayHaptic(view, hapticEnabled)
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭智能读屏",
                        tint = LensInk,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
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
    ocrModelState: OcrModelInstallState = OcrModelInstallState.NotInstalled,
    cacheCount: Int,
    projectionActive: Boolean = false,
    onToggleProjection: (() -> Unit)? = null,
    onUpdateConfig: ((ScreenLensConfig) -> ScreenLensConfig) -> Unit,
    onDownloadPaddleOcr: () -> Unit = {},
    onCancelPaddleOcrDownload: () -> Unit = {},
    onDeletePaddleOcr: () -> Unit = {},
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
                .padding(horizontal = 18.dp, vertical = 16.dp)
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(LensAmber.copy(alpha = 0.16f))
                                .border(1.dp, LensAmber.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                .clickable(onClick = onOpenFullHub)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "完整设置",
                                color = LensIvory,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = "打开完整设置",
                                tint = LensAmber,
                                modifier = Modifier.size(12.dp),
                            )
                        }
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

                // 第 1 项：阅读风格（正常模式 vs 学习模式）与 译卡位置（原位贴译 vs 旁侧对照）
                QuickSectionLabel("阅读模式 / 译卡位置")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(modifier = Modifier.weight(1.1f)) {
                        QuickSegmentRow(
                            options = LensReadingMode.entries.map { it.label },
                            selectedIndex = LensReadingMode.entries.indexOf(config.readingMode).coerceAtLeast(0),
                            onSelect = { idx ->
                                onUpdateConfig { it.copy(readingMode = LensReadingMode.entries[idx]) }
                            },
                        )
                    }
                    Box(modifier = Modifier.weight(0.95f)) {
                        QuickSegmentRow(
                            options = LensResultStyle.entries.map { it.label },
                            selectedIndex = LensResultStyle.entries.indexOf(config.resultStyle).coerceAtLeast(0),
                            onSelect = { idx ->
                                onUpdateConfig { it.copy(resultStyle = LensResultStyle.entries[idx]) }
                            },
                        )
                    }
                }
                Text(
                    text = config.readingMode.summary,
                    color = LensTextSecondary,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )

                // 翻译引擎策略
                QuickSectionLabel("翻译模式")
                QuickSegmentRow(
                    options = LensTranslationMode.entries.map { it.shortLabel },
                    selectedIndex = LensTranslationMode.entries.indexOf(config.translationMode).coerceAtLeast(0),
                    onSelect = { idx ->
                        onUpdateConfig { it.copy(translationMode = LensTranslationMode.entries[idx]) }
                    },
                )

                // 端侧识字引擎切换
                QuickSectionLabel("端侧识字引擎")
                QuickSegmentRow(
                    options = LensOcrEngineType.entries.map { it.label },
                    selectedIndex = LensOcrEngineType.entries.indexOf(config.ocrEngineType).coerceAtLeast(0),
                    onSelect = { idx ->
                        onUpdateConfig { it.copy(ocrEngineType = LensOcrEngineType.entries[idx]) }
                    },
                )

                // PP-OCRv5 高精度识字包状态条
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
                            text = when (ocrModelState) {
                                is OcrModelInstallState.Installed -> "PP-OCRv5 高精度识字包已就绪"
                                is OcrModelInstallState.Downloading -> "正在下载 PP-OCRv5 (${(ocrModelState.progress * 100).roundToInt()}%)"
                                is OcrModelInstallState.Error -> "PP-OCRv5 下载失败"
                                OcrModelInstallState.NotInstalled -> "PP-OCRv5 高精度识字包未下载"
                            },
                            color = if (ocrModelState is OcrModelInstallState.Installed) LensSuccess else LensTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = when (ocrModelState) {
                                is OcrModelInstallState.Installed -> "约 ${String.format(java.util.Locale.US, "%.1f", ocrModelState.sizeBytes / (1024f * 1024f))} MB · 支持日/中/英混排强召回"
                                is OcrModelInstallState.Downloading -> ocrModelState.stepLabel
                                is OcrModelInstallState.Error -> ocrModelState.message
                                OcrModelInstallState.NotInstalled -> "约 ${OcrModelManager.APPROX_TOTAL_MB_TEXT} · 下载前自动用轻量引擎兜底"
                            },
                            color = LensTextSecondary,
                            fontSize = 10.5.sp,
                        )
                    }
                    when (ocrModelState) {
                        is OcrModelInstallState.Installed -> {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(LensCardBg)
                                    .border(1.dp, LensHairline, RoundedCornerShape(8.dp))
                                    .clickable(onClick = onDeletePaddleOcr)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text("移除", color = LensTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        is OcrModelInstallState.Downloading -> {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(LensCardBg)
                                    .border(1.dp, LensHairline, RoundedCornerShape(8.dp))
                                    .clickable(onClick = onCancelPaddleOcrDownload)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text("取消", color = LensTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        else -> {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(LensIvory)
                                    .clickable(onClick = onDownloadPaddleOcr)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text("下载", color = LensInk, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // 识图速度与精度三档自选
                QuickSectionLabel("识图精度")
                QuickSegmentRow(
                    options = LensOcrQualityMode.entries.map { it.label },
                    selectedIndex = LensOcrQualityMode.entries.indexOf(config.ocrQualityMode).coerceAtLeast(0),
                    onSelect = { idx ->
                        onUpdateConfig { it.copy(ocrQualityMode = LensOcrQualityMode.entries[idx]) }
                    },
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

                if (onToggleProjection != null) {
                    QuickSectionLabel("智能读屏形态 / 投影通道")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = Modifier.weight(1.25f)) {
                            QuickSegmentRow(
                                options = FullScreenDisplayMode.entries.map { it.label },
                                selectedIndex = FullScreenDisplayMode.entries.indexOf(config.fullScreenDisplayMode).coerceAtLeast(0),
                                onSelect = { idx ->
                                    onUpdateConfig { it.copy(fullScreenDisplayMode = FullScreenDisplayMode.entries[idx]) }
                                },
                            )
                        }
                        QuickToggleChip(
                            label = if (projectionActive) "投影 · 开" else "开启投影",
                            active = projectionActive,
                            modifier = Modifier.weight(0.85f),
                            onClick = onToggleProjection,
                        )
                    }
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
internal fun QuickSegmentRow(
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
                .padding(horizontal = 18.dp, vertical = 16.dp)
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
                        .weight(1f, fill = false)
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
                    val pickerTtsState by JapaneseTtsPlayer.playbackState.collectAsState()
                    val pickerSpeaking = pickerTtsState.isSpeaking
                    CardActionPill(
                        label = if (pickerSpeaking) "停止" else "朗读",
                        icon = if (pickerSpeaking) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                        highlighted = pickerSpeaking,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (pickerSpeaking) JapaneseTtsPlayer.stop()
                            else onSpeakSelected(selectedText)
                        },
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
internal fun CardActionPill(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    highlighted: Boolean = false,
    successHighlight: Boolean = false,
    loading: Boolean = false,
    enabled: Boolean = true,
    confirmHaptic: Boolean = false,
    iconOnly: Boolean = false,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val hapticEnabled = LocalLensHapticEnabled.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val interactive = enabled && !loading
    val scale by animateFloatAsState(
        targetValue = if (pressed && interactive) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pillScale",
    )
    val bg = when {
        primary -> if (pressed && interactive) Color(0xFFDCD3C4) else LensIvory
        successHighlight -> LensSuccess.copy(alpha = if (pressed && interactive) 0.30f else 0.22f)
        highlighted -> LensAmber.copy(alpha = if (pressed && interactive) 0.32f else 0.22f)
        pressed && interactive -> Color(0x2AF4EFE6)
        else -> Color(0x14F4EFE6)
    }
    val fg = when {
        primary -> LensInk
        successHighlight -> LensSuccess
        highlighted -> LensAmber
        !interactive -> LensTextPrimary.copy(alpha = 0.55f)
        else -> LensTextPrimary.copy(alpha = 0.90f)
    }
    Row(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .then(
                if (successHighlight) {
                    Modifier.border(1.dp, LensSuccess.copy(alpha = 0.50f), RoundedCornerShape(10.dp))
                } else {
                    Modifier
                },
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = interactive,
                onClick = {
                    performOverlayHaptic(view, hapticEnabled, confirm = confirmHaptic)
                    onClick()
                },
            )
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 1.8.dp,
                color = fg,
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(15.dp),
            )
        }
        if (!iconOnly) {
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                color = fg,
                fontSize = 12.sp,
                fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val LENS_ORDERED_LIST_REGEX = Regex("""^(\d+)[.、]\s+(.+)$""")
private val LENS_HEADING_REGEX = Regex("""^(#{1,4})\s+(.+)$""")
private val LENS_INLINE_MD_REGEX = Regex("""(\*\*[^*]+\*\*|`[^`]+`|\*[^*\n]+\*)""")

/**
 * 悬浮译卡专用深色轻量 Markdown 渲染器：
 * - 支持标题、连续引用块、无序/有序列表、分隔线以及行内粗体/斜体/代码；
 * - 不包裹 SelectionContainer，完整保留「长按正文透视原图」手势体验。
 */
@Composable
internal fun FloatingOverlayMarkdown(
    markdown: String,
    fontSizeSp: Float,
    modifier: Modifier = Modifier,
) {
    val lines = remember(markdown) { markdown.replace("\r\n", "\n").lines() }
    val lineHeightSp = fontSizeSp * 1.52f

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        var idx = 0
        while (idx < lines.size) {
            val raw = lines[idx]
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                idx++
                continue
            }

            // 连续引用块合并渲染为单个暖琥珀竖条卡片
            if (trimmed.startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (idx < lines.size && lines[idx].trim().startsWith(">")) {
                    val q = lines[idx].trim().removePrefix(">").trim()
                    if (q.isNotEmpty()) quoteLines += q
                    idx++
                }
                if (quoteLines.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .clip(RoundedCornerShape(topEnd = 9.dp, bottomEnd = 9.dp, topStart = 3.dp, bottomStart = 3.dp))
                            .background(Color(0x14F4EFE6)),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.5.dp)
                                .fillMaxHeight()
                                .background(LensAmber),
                        )
                        Text(
                            text = parseLensInlineMarkdown(quoteLines.joinToString("\n")),
                            color = LensTextPrimary,
                            fontSize = fontSizeSp.sp,
                            lineHeight = lineHeightSp.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }
                continue
            }

            // 代码块
            if (trimmed.startsWith("```")) {
                val codeLines = mutableListOf<String>()
                idx++
                while (idx < lines.size && !lines[idx].trim().startsWith("```")) {
                    codeLines += lines[idx]
                    idx++
                }
                if (idx < lines.size) idx++
                Text(
                    text = codeLines.joinToString("\n"),
                    color = LensIvory,
                    fontSize = (fontSizeSp - 1.5f).coerceAtLeast(11.5f).sp,
                    lineHeight = ((fontSizeSp - 1.5f).coerceAtLeast(11.5f) * 1.45f).sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x22000000))
                        .border(1.dp, LensHairline, RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                )
                continue
            }

            idx++

            val headingMatch = LENS_HEADING_REGEX.matchEntire(trimmed)
            val orderedMatch = LENS_ORDERED_LIST_REGEX.matchEntire(trimmed)
            when {
                trimmed == "---" || trimmed == "***" || trimmed == "___" -> {
                    HorizontalDivider(
                        color = LensHairline,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }

                headingMatch != null -> {
                    val headingBody = headingMatch.groupValues[2].trim()
                    Text(
                        text = parseLensInlineMarkdown(headingBody, boldColor = LensAmber),
                        color = LensAmber,
                        fontSize = (fontSizeSp - 1f).coerceAtLeast(12.5f).sp,
                        lineHeight = (lineHeightSp - 1f).sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }

                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                    val itemText = trimmed.drop(2).trim()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            text = "•",
                            color = LensAmber,
                            fontSize = fontSizeSp.sp,
                            lineHeight = lineHeightSp.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = parseLensInlineMarkdown(itemText),
                            color = LensTextPrimary,
                            fontSize = fontSizeSp.sp,
                            lineHeight = lineHeightSp.sp,
                            fontWeight = FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                orderedMatch != null -> {
                    val num = orderedMatch.groupValues[1]
                    val itemText = orderedMatch.groupValues[2].trim()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "$num.",
                            color = LensAmber,
                            fontSize = fontSizeSp.sp,
                            lineHeight = lineHeightSp.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = parseLensInlineMarkdown(itemText),
                            color = LensTextPrimary,
                            fontSize = fontSizeSp.sp,
                            lineHeight = lineHeightSp.sp,
                            fontWeight = FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                else -> {
                    // 整行纯 **小标题** 自动赋予暖琥珀微重点色
                    val isStandaloneBoldHeading = trimmed.startsWith("**") &&
                        trimmed.endsWith("**") &&
                        trimmed.length > 4 &&
                        !trimmed.substring(2, trimmed.length - 2).contains("**")
                    if (isStandaloneBoldHeading) {
                        Text(
                            text = trimmed.substring(2, trimmed.length - 2),
                            color = LensAmber,
                            fontSize = (fontSizeSp - 0.5f).coerceAtLeast(13f).sp,
                            lineHeight = lineHeightSp.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    } else {
                        Text(
                            text = parseLensInlineMarkdown(trimmed),
                            color = LensTextPrimary,
                            fontSize = fontSizeSp.sp,
                            lineHeight = lineHeightSp.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

internal fun parseLensInlineMarkdown(
    text: String,
    boldColor: Color = LensIvory,
    codeColor: Color = LensAmber,
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    LENS_INLINE_MD_REGEX.findAll(text).forEach { match ->
        if (match.range.first > cursor) {
            append(text.substring(cursor, match.range.first))
        }
        val token = match.value
        when {
            token.startsWith("**") && token.endsWith("**") && token.length > 4 -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = boldColor)) {
                    append(token.substring(2, token.length - 2))
                }
            }
            token.startsWith("`") && token.endsWith("`") && token.length > 2 -> {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        color = codeColor,
                        background = codeColor.copy(alpha = 0.14f),
                    ),
                ) {
                    append(" ${token.substring(1, token.length - 1)} ")
                }
            }
            token.startsWith("*") && token.endsWith("*") && token.length > 2 -> {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = LensTextPrimary.copy(alpha = 0.92f))) {
                    append(token.substring(1, token.length - 1))
                }
            }
            else -> append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}
