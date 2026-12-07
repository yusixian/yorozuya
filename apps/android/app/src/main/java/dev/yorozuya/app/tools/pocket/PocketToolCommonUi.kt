package dev.yorozuya.app.tools.pocket

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yorozuya.app.core.speech.JapaneseTtsPlayer
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable

internal fun pocketToolIcon(iconKey: String): ImageVector = when (iconKey.lowercase()) {
    "phrase", "chat" -> Icons.AutoMirrored.Outlined.Chat
    "id_card", "badge" -> Icons.Outlined.Badge
    "calculator", "tax" -> Icons.Outlined.Calculate
    "calendar", "era" -> Icons.Outlined.CalendarMonth
    "translate", "kana" -> Icons.Outlined.Translate
    "ruler", "unit" -> Icons.Outlined.Straighten
    "emergency", "hospital" -> Icons.Outlined.LocalHospital
    "mic", "audio" -> Icons.Outlined.Mic
    "doc", "document", "vault" -> Icons.Outlined.Description
    "med", "medical" -> Icons.Outlined.MedicalServices
    "home", "rent" -> Icons.Outlined.HomeWork
    "delete", "trash" -> Icons.Outlined.DeleteOutline
    "shopping" -> Icons.Outlined.ShoppingBag
    "location", "places", "map" -> Icons.Outlined.LocationOn
    else -> Icons.Outlined.AutoAwesome
}

internal fun copyPocketText(context: Context, text: String, toastMessage: String = "已复制到剪贴板") {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("yorozuya_pocket", text))
    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
}

internal fun isPdfUri(context: Context, uri: android.net.Uri): Boolean {
    val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
    if (mime.contains("pdf", ignoreCase = true)) return true
    val path = uri.lastPathSegment.orEmpty()
    return path.endsWith(".pdf", ignoreCase = true)
}

internal fun renderPdfPagesToBitmaps(
    context: Context,
    uri: android.net.Uri,
    maxPages: Int = 3,
    maxEdge: Int = 1600,
): List<android.graphics.Bitmap> = runCatching {
    val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return@runCatching emptyList()
    pfd.use { descriptor ->
        android.graphics.pdf.PdfRenderer(descriptor).use { renderer ->
            val count = minOf(renderer.pageCount, maxPages).coerceAtLeast(0)
            val result = ArrayList<android.graphics.Bitmap>(count)
            for (i in 0 until count) {
                renderer.openPage(i).use { page ->
                    val longest = maxOf(page.width, page.height).coerceAtLeast(1)
                    val scale = if (longest > maxEdge) maxEdge.toFloat() / longest.toFloat() else 2f.coerceAtMost(maxEdge.toFloat() / longest.toFloat())
                    val width = (page.width * scale).toInt().coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bmp = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    result += bmp
                }
            }
            result
        }
    }
}.getOrElse { emptyList() }

internal fun readCompressedJpegPages(
    context: Context,
    uri: android.net.Uri,
    maxEdge: Int = 1600,
    maxPdfPages: Int = 3,
): List<ByteArray> {
    if (isPdfUri(context, uri)) {
        val bitmaps = renderPdfPagesToBitmaps(context, uri, maxPages = maxPdfPages, maxEdge = maxEdge)
        return bitmaps.mapNotNull { bmp ->
            try {
                val out = java.io.ByteArrayOutputStream()
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
                out.toByteArray().takeIf { it.isNotEmpty() }
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }
    return readCompressedJpegBytes(context, uri, maxEdge)?.let { listOf(it) } ?: emptyList()
}

internal fun readCompressedJpegBytes(context: Context, uri: android.net.Uri, maxEdge: Int = 1600): ByteArray? = runCatching {
    val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
    val bmp = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return@runCatching raw
    val longest = maxOf(bmp.width, bmp.height)
    val scaled = if (longest > maxEdge) {
        val ratio = maxEdge.toFloat() / longest.toFloat()
        android.graphics.Bitmap.createScaledBitmap(
            bmp,
            (bmp.width * ratio).toInt().coerceAtLeast(1),
            (bmp.height * ratio).toInt().coerceAtLeast(1),
            true,
        ).also { if (it !== bmp) bmp.recycle() }
    } else {
        bmp
    }
    val out = java.io.ByteArrayOutputStream()
    scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
    scaled.recycle()
    out.toByteArray()
}.getOrNull()

@Composable
internal fun rememberJapaneseTts(): (String, Boolean) -> Unit {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    LaunchedEffect(appContext) {
        JapaneseTtsPlayer.warmUp(appContext)
    }
    DisposableEffect(appContext) {
        onDispose {
            JapaneseTtsPlayer.stop()
        }
    }
    return remember(appContext) {
        { text, slow ->
            JapaneseTtsPlayer.toggleSpeak(appContext, text, slow)
        }
    }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

/**
 * 全屏高对比「和纸大字出示卡」弹窗：
 * - 打开时自动把屏幕亮度提至 95%，关闭后精准恢复原亮度，方便在餐厅/诊所/出租车里直接亮给对方看。
 * - 支持显示「一句话用途说明（可预设快选或自定义）」与「項目名 ON/OFF」实时切换。
 * - 支持系统返回手势关闭。
 */
@Composable
fun FullScreenShowCardOverlay(
    payload: FullScreenCardPayload,
    onSpeak: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
    onShowFieldLabelsChange: ((Boolean) -> Unit)? = null,
    onPurposeChange: ((String, String) -> Unit)? = null,
    initialLabelLang: String = "ja",
    onLabelLangChange: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    DisposableEffect(context) {
        val activity = context.findHostActivity()
        val window = activity?.window
        val originalBrightness = window?.attributes?.screenBrightness
        if (window != null) {
            runCatching {
                val attrs = window.attributes
                attrs.screenBrightness = 0.95f
                window.attributes = attrs
            }
        }
        onDispose {
            JapaneseTtsPlayer.stop()
            if (window != null && originalBrightness != null) {
                runCatching {
                    val attrs = window.attributes
                    attrs.screenBrightness = originalBrightness
                    window.attributes = attrs
                }
            }
        }
    }

    var showLabels by remember(payload) { mutableStateOf(payload.showFieldLabels) }
    var labelLang by remember(payload, initialLabelLang) {
        mutableStateOf(if (initialLabelLang == "both") "both" else "ja")
    }
    var purposeJa by remember(payload) { mutableStateOf(payload.purposeJa) }
    var purposeZh by remember(payload) { mutableStateOf(payload.purposeZh) }
    var editingPurpose by remember { mutableStateOf(false) }

    val hasStructuredFields = payload.items.isNotEmpty() || payload.extraItems.isNotEmpty()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        BackHandler(enabled = true) { onDismiss() }

        val washiPaper = Color(0xFFF6F1E7)
        val washiSub = Color(0xFFEFE7D8)
        val inkDark = Color(0xFF191512)
        val inkMuted = Color(0xFF6B5E50)
        val inkWarm = Color(0xFF8C5B32)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xEE12100E))
                .padding(horizontal = 18.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(24.dp),
                color = washiPaper,
                border = BorderStroke(1.dp, Color(0x22191512)),
                shadowElevation = 18.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    // 顶栏 + 用途一句话说明条
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = payload.eyebrow.uppercase(),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.sp,
                                    ),
                                    color = inkMuted,
                                )
                                if (payload.badge.isNotBlank()) {
                                    Text(
                                        text = payload.badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = inkWarm,
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(washiSub)
                                    .yorozuyaClickable(pressedScale = 0.92f, haptic = true, onClick = onDismiss),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "关闭全屏出示",
                                    tint = inkDark,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        if (purposeJa.isNotBlank()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(washiSub)
                                    .border(1.dp, inkWarm.copy(alpha = 0.24f), RoundedCornerShape(12.dp))
                                    .then(
                                        if (payload.allowEditPurpose) {
                                            Modifier.yorozuyaClickable(pressedScale = 0.98f, haptic = true) {
                                                editingPurpose = true
                                            }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = purposeJa,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                        ),
                                        color = inkWarm,
                                    )
                                    if (purposeZh.isNotBlank()) {
                                        Text(
                                            text = purposeZh,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = inkMuted,
                                        )
                                    }
                                }
                                if (payload.allowEditPurpose) {
                                    Row(
                                        modifier = Modifier
                                            .padding(start = 8.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(Color(0x14191512))
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Edit,
                                            contentDescription = "更改用途说明",
                                            tint = inkDark,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text = "更改",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = inkDark,
                                        )
                                    }
                                }
                            }
                        } else if (payload.allowEditPurpose) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .border(1.dp, Color(0x33191512), RoundedCornerShape(999.dp))
                                    .yorozuyaClickable(pressedScale = 0.96f, haptic = true) {
                                        editingPurpose = true
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = "添加用途说明",
                                    tint = inkMuted,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = "添加用途说明",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = inkMuted,
                                )
                            }
                        }
                    }

                    // 主内容区（可滚动防超长文案截断）
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (payload.items.isNotEmpty()) {
                            payload.items.forEachIndexed { index, item ->
                                if (index > 0) {
                                    HorizontalDivider(color = Color(0x16191512))
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    if (showLabels && item.labelJa.isNotBlank()) {
                                        val labelText = if (labelLang == "both" && item.labelZh.isNotBlank()) {
                                            "${item.labelJa} · ${item.labelZh}"
                                        } else {
                                            item.labelJa
                                        }
                                        Text(
                                            text = labelText,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = inkWarm,
                                        )
                                    }
                                    Text(
                                        text = item.value,
                                        style = MaterialTheme.typography.headlineMedium.copy(
                                            fontSize = if (showLabels) 23.sp else 27.sp,
                                            lineHeight = if (showLabels) 31.sp else 36.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                        ),
                                        color = inkDark,
                                    )
                                }
                            }
                        } else {
                            if (payload.furigana.isNotBlank()) {
                                Text(
                                    text = payload.furigana,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = inkMuted,
                                )
                            }
                            Text(
                                text = payload.primaryJa,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontSize = 31.sp,
                                    lineHeight = 44.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                ),
                                color = inkDark,
                            )
                        }

                        if (payload.secondaryZh.isNotBlank()) {
                            HorizontalDivider(color = Color(0x1F191512))
                            Text(
                                text = payload.secondaryZh,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = 15.sp,
                                    lineHeight = 23.sp,
                                ),
                                color = Color(0xFF4A4036),
                            )
                        }

                        if (payload.extraItems.isNotEmpty() || payload.extraCheckedLines.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(washiSub)
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "補足説明 / お願い",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = inkWarm,
                                )
                                payload.extraItems.forEach { item ->
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (showLabels && item.labelJa.isNotBlank()) {
                                            val labelText = if (labelLang == "both" && item.labelZh.isNotBlank()) {
                                                "${item.labelJa} · ${item.labelZh}"
                                            } else {
                                                item.labelJa
                                            }
                                            Text(
                                                text = labelText,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = inkWarm,
                                            )
                                        }
                                        Text(
                                            text = if (showLabels) item.value else "✓ ${item.value}",
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = inkDark,
                                        )
                                    }
                                }
                                payload.extraCheckedLines.forEach { line ->
                                    Text(
                                        text = "✓ $line",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = inkDark,
                                    )
                                }
                            }
                        }
                    }

                    // 底部操作条
                    val ttsState by JapaneseTtsPlayer.playbackState.collectAsState()
                    val isSpeakingCard = ttsState.isSpeaking && ttsState.activeText == payload.speakText.trim()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (isSpeakingCard) Color(0xFFB84A39) else inkDark)
                                .yorozuyaClickable(pressedScale = 0.95f, haptic = true) {
                                    if (isSpeakingCard) {
                                        JapaneseTtsPlayer.stop()
                                    } else {
                                        onSpeak(payload.speakText, true)
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = if (isSpeakingCard) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                                contentDescription = if (isSpeakingCard) "停止朗读" else "慢速日语朗读",
                                tint = washiPaper,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (isSpeakingCard) "停止朗读" else "日语朗读",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = washiPaper,
                            )
                        }

                        if (payload.allowToggleFieldLabels && hasStructuredFields) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (showLabels) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(washiSub)
                                            .border(1.dp, Color(0x28191512), RoundedCornerShape(999.dp))
                                            .yorozuyaClickable(pressedScale = 0.95f, haptic = true) {
                                                val nextLang = if (labelLang == "ja") "both" else "ja"
                                                labelLang = nextLang
                                                onLabelLangChange?.invoke(nextLang)
                                            }
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                    ) {
                                        Text(
                                            text = if (labelLang == "both") "日中" else "日文",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = inkDark,
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (showLabels) washiSub else Color.Transparent)
                                        .border(
                                            1.dp,
                                            if (showLabels) Color(0x33191512) else Color(0x22191512),
                                            RoundedCornerShape(999.dp),
                                        )
                                        .yorozuyaClickable(pressedScale = 0.95f, haptic = true) {
                                            val next = !showLabels
                                            showLabels = next
                                            onShowFieldLabelsChange?.invoke(next)
                                        }
                                        .padding(horizontal = 11.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(if (showLabels) Color(0xFF2B8A57) else inkMuted),
                                    )
                                    Text(
                                        text = if (showLabels) "項目名 ON" else "項目名 OFF",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (showLabels) inkDark else inkMuted,
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "万事屋 · 随身出示卡",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = inkMuted,
                            )
                        }
                    }
                }
            }
        }
    }

    if (editingPurpose) {
        ShowCardPurposeEditorDialog(
            initialJa = purposeJa,
            initialZh = purposeZh,
            onDismiss = { editingPurpose = false },
            onSave = { nextJa, nextZh ->
                purposeJa = nextJa
                purposeZh = nextZh
                onPurposeChange?.invoke(nextJa, nextZh)
                editingPurpose = false
            },
        )
    }
}

/**
 * 卡片「一句话用途说明（ひとこと）」快捷预设与自定义编辑弹窗。
 */
@Composable
internal fun ShowCardPurposeEditorDialog(
    initialJa: String,
    initialZh: String,
    onDismiss: () -> Unit,
    onSave: (purposeJa: String, purposeZh: String) -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    var draftJa by remember(initialJa) { mutableStateOf(initialJa) }
    var draftZh by remember(initialZh) { mutableStateOf(initialZh) }

    YorozuyaDialog(
        title = "设置卡片用途说明",
        subtitle = "亮给对方看时放在卡片最顶部，可选常用预设或自定义",
        onDismissRequest = onDismiss,
        scrollableBody = true,
        actions = {
            YorozuyaGhostButton(
                text = "不显示",
                height = 36.dp,
                onClick = { onSave("", "") },
            )
            YorozuyaIvoryButton(
                text = "应用",
                height = 36.dp,
                onClick = {
                    val cleanJa = draftJa.trim()
                    val cleanZh = draftZh.trim().ifBlank { ShowCardPurposeCatalog.zhForJa(cleanJa) }
                    onSave(cleanJa, cleanZh)
                },
            )
        },
    ) {
        ShowCardPurposeCatalog.presets.forEach { preset ->
            val selected = draftJa.trim() == preset.ja
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) extColors.brandWarm.copy(alpha = 0.14f) else extColors.recessedSurface)
                    .border(
                        1.dp,
                        if (selected) extColors.brandWarm.copy(alpha = 0.45f) else extColors.hairline,
                        RoundedCornerShape(12.dp),
                    )
                    .yorozuyaClickable(pressedScale = 0.98f, haptic = true) {
                        draftJa = preset.ja
                        draftZh = preset.zh
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = preset.ja,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = preset.zh,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        YorozuyaTextField(
            value = draftJa,
            onValueChange = {
                draftJa = it
                draftZh = ShowCardPurposeCatalog.zhForJa(it)
            },
            placeholder = "自定义说明（例：ホテルの荷物預かり用です。）",
        )
    }
}
