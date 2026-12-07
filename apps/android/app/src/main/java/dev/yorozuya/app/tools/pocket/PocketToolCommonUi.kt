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
import androidx.compose.runtime.remember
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
 * - 支持系统返回手势关闭。
 */
@Composable
fun FullScreenShowCardOverlay(
    payload: FullScreenCardPayload,
    onSpeak: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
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
                    // 顶栏
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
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

                    // 主内容区（可滚动防超长文案截断）
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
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
                        if (payload.secondaryZh.isNotBlank()) {
                            HorizontalDivider(color = Color(0x1F191512))
                            Text(
                                text = payload.secondaryZh,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = 16.sp,
                                    lineHeight = 25.sp,
                                ),
                                color = Color(0xFF4A4036),
                            )
                        }
                        if (payload.extraCheckedLines.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(washiSub)
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "补充说明 / お願い",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = inkWarm,
                                )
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
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Icon(
                                imageVector = if (isSpeakingCard) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                                contentDescription = if (isSpeakingCard) "停止朗读" else "慢速日语朗读",
                                tint = washiPaper,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (isSpeakingCard) "停止朗读" else "日语朗读（慢速）",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = washiPaper,
                            )
                        }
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
