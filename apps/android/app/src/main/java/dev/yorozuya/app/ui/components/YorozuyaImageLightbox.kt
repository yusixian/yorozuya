package dev.yorozuya.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import kotlinx.coroutines.launch

/**
 * 灯箱单页媒体数据，支持 File / Uri / Bitmap（如 PDF 渲染页）。
 */
data class LightboxMediaItem(
    val model: Any,
    val label: String = "",
    val subtitle: String = "",
)

/**
 * 灯箱「详情」抽屉内展示的只读键值字段，支持一键复制。
 */
data class LightboxDetailField(
    val label: String,
    val value: String,
)

/**
 * 全应用统一原图灯箱（暗房悬浮式 + 顶部极简双键 + 详情弹窗 + 单击纯净看图）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YorozuyaImageLightbox(
    items: List<LightboxMediaItem>,
    initialIndex: Int = 0,
    title: String = "原图预览",
    detailFields: List<LightboxDetailField> = emptyList(),
    summaryText: String = "",
    onDownload: (() -> Unit)? = null,
    onDismissRequest: () -> Unit,
) {
    if (items.isEmpty()) return
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    val safeInitial = initialIndex.coerceIn(0, items.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { items.size })

    var cleanMode by remember { mutableStateOf(false) }
    var detailSheetOpen by remember { mutableStateOf(false) }

    // 当前页的缩放、平移与旋转状态；切页时自动重置
    var currentScale by remember(pagerState.currentPage) { mutableFloatStateOf(1f) }
    var currentOffset by remember(pagerState.currentPage) { mutableStateOf(Offset.Zero) }
    var currentRotationDeg by remember(pagerState.currentPage) { mutableIntStateOf(0) }
    var stageSize by remember { mutableStateOf(IntSize.Zero) }

    val animatedRotation by animateFloatAsState(
        targetValue = currentRotationDeg.toFloat(),
        animationSpec = tween(durationMillis = 200),
        label = "lightboxRotation",
    )

    val darkroomBg = Color(0xFF0B0A08)
    val floatingPillBg = Color(0xDB1F1C18)
    val floatingHairline = Color(0x22F4EFE6)
    val textPrimary = Color(0xFFF4EFE6)
    val textMuted = Color(0xFF9C9387)
    val ivoryBg = Color(0xFFEFE9DE)
    val ivoryText = Color(0xFF161412)

    fun resetTransform() {
        currentScale = 1f
        currentOffset = Offset.Zero
        currentRotationDeg = 0
    }

    fun clampOffset(offset: Offset, scale: Float): Offset {
        if (scale <= 1.02f || stageSize == IntSize.Zero) return Offset.Zero
        val maxX = (stageSize.width * (scale - 1f)) / 2f
        val maxY = (stageSize.height * (scale - 1f)) / 2f
        return Offset(
            x = offset.x.coerceIn(-maxX, maxX),
            y = offset.y.coerceIn(-maxY, maxY),
        )
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(darkroomBg),
        ) {
            // 中央可缩放 / 双击放大 / 平移 / 切页舞台
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = currentScale <= 1.05f && !detailSheetOpen,
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { stageSize = it },
            ) { pageIndex ->
                val item = items[pageIndex]
                val isCurrent = pageIndex == pagerState.currentPage
                val pageScale = if (isCurrent) currentScale else 1f
                val pageOffset = if (isCurrent) currentOffset else Offset.Zero
                val pageRot = if (isCurrent) animatedRotation else 0f

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(pageIndex) {
                            detectTapGestures(
                                onTap = {
                                    if (detailSheetOpen) {
                                        detailSheetOpen = false
                                    } else {
                                        cleanMode = !cleanMode
                                    }
                                },
                                onDoubleTap = {
                                    if (currentScale > 1.3f) {
                                        currentScale = 1f
                                        currentOffset = Offset.Zero
                                    } else {
                                        currentScale = 2.2f
                                    }
                                },
                            )
                        }
                        .pointerInput(pageIndex, stageSize) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (currentScale * zoom).coerceIn(1f, 4f)
                                currentScale = nextScale
                                currentOffset = if (nextScale <= 1.02f) {
                                    Offset.Zero
                                } else {
                                    clampOffset(currentOffset + pan, nextScale)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    LightboxMediaContent(
                        model = item.model,
                        contentDescription = item.label.ifBlank { title },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 20.dp)
                            .graphicsLayer {
                                scaleX = pageScale
                                scaleY = pageScale
                                translationX = pageOffset.x
                                translationY = pageOffset.y
                                rotationZ = pageRot
                            },
                    )
                }
            }

            // 顶部极简双键栏：左侧「✕ 关掉灯箱」，右侧「详情」
            AnimatedVisibility(
                visible = !cleanMode,
                enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { -it / 2 },
                exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it / 2 },
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                val activeItem = items[pagerState.currentPage]
                val displayTitle = activeItem.label.ifBlank { title }
                val subText = buildString {
                    if (items.size > 1) append("${pagerState.currentPage + 1} / ${items.size} · ")
                    append("${String.format("%.1f", currentScale)}×")
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xE00B0A08), Color(0x700B0A08), Color.Transparent),
                            ),
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = floatingPillBg,
                        border = BorderStroke(1.dp, floatingHairline),
                        modifier = Modifier
                            .size(38.dp)
                            .yorozuyaClickable(pressedScale = 0.92f, haptic = true) { onDismissRequest() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "关闭灯箱",
                                tint = textPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = subText,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = textMuted,
                            maxLines = 1,
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (detailSheetOpen) extColors.brandWarm.copy(alpha = 0.22f) else floatingPillBg,
                        border = BorderStroke(
                            1.dp,
                            if (detailSheetOpen) extColors.brandWarm.copy(alpha = 0.65f) else floatingHairline,
                        ),
                        modifier = Modifier
                            .height(38.dp)
                            .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                                detailSheetOpen = !detailSheetOpen
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = "详情",
                                tint = if (detailSheetOpen) extColors.brandWarm else textPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "详情",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (detailSheetOpen) extColors.brandWarm else textPrimary,
                            )
                        }
                    }
                }
            }

            // 外围左右快速切换箭头（多页时显示，纯净模式隐藏）
            if (items.size > 1) {
                AnimatedVisibility(
                    visible = !cleanMode && !detailSheetOpen,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(140)),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 10.dp),
                ) {
                    if (pagerState.currentPage > 0) {
                        Surface(
                            shape = CircleShape,
                            color = floatingPillBg,
                            border = BorderStroke(1.dp, floatingHairline),
                            modifier = Modifier
                                .size(36.dp)
                                .yorozuyaClickable(pressedScale = 0.90f, haptic = true) {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                    }
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                                    contentDescription = "上一页",
                                    tint = textPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = !cleanMode && !detailSheetOpen,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(140)),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 10.dp),
                ) {
                    if (pagerState.currentPage < items.lastIndex) {
                        Surface(
                            shape = CircleShape,
                            color = floatingPillBg,
                            border = BorderStroke(1.dp, floatingHairline),
                            modifier = Modifier
                                .size(36.dp)
                                .yorozuyaClickable(pressedScale = 0.90f, haptic = true) {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                    }
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                    contentDescription = "下一页",
                                    tint = textPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }

                // 底部外围缩略图条（方便快速跳图，单击画面一起隐藏）
                AnimatedVisibility(
                    visible = !cleanMode && !detailSheetOpen,
                    enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 2 },
                    exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { it / 2 },
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color(0x700B0A08), Color(0xE00B0A08)),
                                ),
                            )
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = floatingPillBg,
                            border = BorderStroke(1.dp, floatingHairline),
                        ) {
                            Row(
                                modifier = Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                items.forEachIndexed { idx, item ->
                                    val selected = idx == pagerState.currentPage
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .border(
                                                width = if (selected) 2.dp else 1.dp,
                                                color = if (selected) extColors.brandWarm else floatingHairline,
                                                shape = RoundedCornerShape(9.dp),
                                            )
                                            .yorozuyaClickable(pressedScale = 0.93f, haptic = true) {
                                                scope.launch { pagerState.animateScrollToPage(idx) }
                                            },
                                    ) {
                                        LightboxMediaContent(
                                            model = item.model,
                                            contentDescription = item.label.ifBlank { "第 ${idx + 1} 页" },
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 详情弹窗遮罩
            AnimatedVisibility(
                visible = detailSheetOpen,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x78000000))
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { detailSheetOpen = false })
                        },
                )
            }

            // 详情底部抽屉（点右上角「详情」打开：预处理操作 + 字段对照）
            AnimatedVisibility(
                visible = detailSheetOpen,
                enter = slideInVertically(tween(240)) { it },
                exit = slideOutVertically(tween(220)) { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                    color = Color(0xFF1C1915),
                    border = BorderStroke(1.dp, floatingHairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .size(width = 36.dp, height = 4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0x38F4EFE6)),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "原图详情与预处理",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = textPrimary,
                            )
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF25211C),
                                border = BorderStroke(1.dp, floatingHairline),
                                modifier = Modifier
                                    .size(30.dp)
                                    .yorozuyaClickable(pressedScale = 0.92f) { detailSheetOpen = false },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "收起详情",
                                        tint = textMuted,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }

                        Text(
                            text = "看图与预处理操作",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = textMuted,
                        )

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LightboxSheetActionChip(
                                label = "适应屏幕",
                                icon = Icons.Outlined.Crop,
                                active = currentScale <= 1.05f && currentRotationDeg == 0,
                                onClick = { resetTransform() },
                            )
                            LightboxSheetActionChip(
                                label = if (currentScale > 1.5f) "1.0× 还原" else "2.2× 放大",
                                icon = Icons.Outlined.CenterFocusWeak,
                                active = currentScale > 1.5f,
                                onClick = {
                                    if (currentScale > 1.5f) {
                                        currentScale = 1f
                                        currentOffset = Offset.Zero
                                    } else {
                                        currentScale = 2.2f
                                    }
                                },
                            )
                            LightboxSheetActionChip(
                                label = "旋转 90°",
                                icon = Icons.Outlined.Refresh,
                                active = currentRotationDeg != 0,
                                onClick = { currentRotationDeg = (currentRotationDeg + 90) % 360 },
                            )
                            if (onDownload != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = ivoryBg,
                                    modifier = Modifier
                                        .height(38.dp)
                                        .yorozuyaClickable(pressedScale = 0.95f, haptic = true) {
                                            onDownload()
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Download,
                                            contentDescription = null,
                                            tint = ivoryText,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Text(
                                            text = "下载原图",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = ivoryText,
                                        )
                                    }
                                }
                            }
                        }

                        if (summaryText.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF25211C),
                                border = BorderStroke(1.dp, floatingHairline),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = summaryText,
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                    color = textPrimary,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }

                        if (detailFields.isNotEmpty()) {
                            Text(
                                text = "信息与识别字段（点击复制）",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = textMuted,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                detailFields.forEach { field ->
                                    Surface(
                                        shape = RoundedCornerShape(11.dp),
                                        color = Color(0xFF25211C),
                                        border = BorderStroke(1.dp, floatingHairline),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .yorozuyaClickable(pressedScale = 0.98f, haptic = true) {
                                                copyLightboxText(context, field.value, "已复制：${field.label}")
                                            },
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = field.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = textMuted,
                                            )
                                            Spacer(Modifier.width(12.dp))
                                            Row(
                                                modifier = Modifier.weight(1f, fill = false),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = field.value,
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = textPrimary,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Icon(
                                                    imageVector = Icons.Outlined.ContentCopy,
                                                    contentDescription = "复制",
                                                    tint = extColors.brandWarm,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun LightboxMediaContent(
    model: Any,
    contentDescription: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    if (model is Bitmap) {
        val imageBitmap = remember(model) { model.asImageBitmap() }
        Image(
            bitmap = imageBitmap,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier,
        )
    } else {
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier,
        )
    }
}

@Composable
private fun LightboxSheetActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    onClick: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (active) extColors.brandWarm.copy(alpha = 0.16f) else Color(0xFF25211C),
        border = BorderStroke(
            1.dp,
            if (active) extColors.brandWarm.copy(alpha = 0.6f) else Color(0x22F4EFE6),
        ),
        modifier = Modifier
            .height(38.dp)
            .yorozuyaClickable(pressedScale = 0.95f, haptic = true, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) extColors.brandWarm else Color(0xFFF4EFE6),
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (active) extColors.brandWarm else Color(0xFFF4EFE6),
            )
        }
    }
}

private fun copyLightboxText(context: Context, text: String, toast: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("yorozuya_lightbox", text))
    Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
}
