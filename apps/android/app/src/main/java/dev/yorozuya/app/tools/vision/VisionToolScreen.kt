package dev.yorozuya.app.tools.vision

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RestaurantMenu
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.RecordStatus
import dev.yorozuya.app.core.model.RecordToolType
import dev.yorozuya.app.core.model.ToolKind
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import dev.yorozuya.app.tools.pocket.isPdfUri
import dev.yorozuya.app.tools.pocket.renderPdfPagesToBitmaps
import dev.yorozuya.app.ui.components.LightboxDetailField
import dev.yorozuya.app.ui.components.LightboxMediaItem
import dev.yorozuya.app.ui.components.YorozuyaDropdownMenu
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaImageLightbox
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaMotion
import dev.yorozuya.app.ui.components.YorozuyaSectionLabel
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import dev.yorozuya.app.ui.components.yorozuyaPressScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

internal const val DEFAULT_VISION_PRESET_ID = "freeform-ask"

/**
 * 过滤拍照模式支持的预设，并始终将「自由提问」置顶作为默认首选，其余保持原有排序。
 */
internal fun prioritizeVisionPresets(presets: List<PromptPreset>): List<PromptPreset> {
    val filtered = presets.filter { ToolKind.VISION in it.supportedTools }.ifEmpty { presets }
    val defaultIdx = filtered.indexOfFirst { it.id == DEFAULT_VISION_PRESET_ID }
    return if (defaultIdx > 0) {
        listOf(filtered[defaultIdx]) + filtered.filterIndexed { index, _ -> index != defaultIdx }
    } else {
        filtered
    }
}

private fun presetIconFor(preset: PromptPreset): ImageVector = when (preset.iconKey) {
    "chat_bubble_outline" -> Icons.Outlined.AutoAwesome
    "mail" -> Icons.Outlined.Email
    "receipt_long" -> Icons.Outlined.Description
    "medication" -> Icons.Outlined.MedicalServices
    "home_work" -> Icons.Outlined.HomeWork
    "restaurant_menu" -> Icons.Outlined.RestaurantMenu
    "shopping_bag" -> Icons.Outlined.ShoppingBag
    "tune" -> Icons.Outlined.Tune
    "edit_note" -> Icons.Outlined.EditNote
    "local_shipping" -> Icons.Outlined.LocalShipping
    "train" -> Icons.Outlined.Train
    "smartphone" -> Icons.Outlined.Smartphone
    else -> when {
        preset.id.contains("email") || preset.title.contains("邮件") -> Icons.Outlined.Email
        preset.id.contains("medical") || preset.title.contains("医嘱") -> Icons.Outlined.MedicalServices
        preset.id.contains("housing") || preset.title.contains("租房") -> Icons.Outlined.HomeWork
        preset.id.contains("menu") || preset.title.contains("菜单") -> Icons.Outlined.RestaurantMenu
        preset.id.contains("official") || preset.title.contains("公文") -> Icons.Outlined.Description
        preset.id.contains("product") || preset.title.contains("商品") -> Icons.Outlined.ShoppingBag
        preset.id.contains("appliance") || preset.title.contains("家电") -> Icons.Outlined.Tune
        preset.id.contains("form") || preset.title.contains("表格") -> Icons.Outlined.EditNote
        preset.id.contains("delivery") || preset.title.contains("快递") -> Icons.Outlined.LocalShipping
        preset.id.contains("transit") || preset.title.contains("交通") -> Icons.Outlined.Train
        preset.id.contains("app-screen") || preset.title.contains("界面") -> Icons.Outlined.Smartphone
        else -> Icons.Outlined.AutoAwesome
    }
}

private fun notePlaceholderFor(presetId: String?): String = when (presetId) {
    "japanese-email-reply" -> "例如：帮我按礼貌婉拒/申请改期到下周三的语气写回复"
    "official-doc-bill" -> "例如：需要回执吗？能在便利店刷卡吗？"
    "medical-rx-guide" -> "例如：这两种药能一起吃吗？喝酒或开车要注意什么？"
    "housing-contract-check" -> "例如：重点看短期解约违约金和退租清扫费"
    "restaurant-menu-order" -> "例如：不吃生食和内脏，两人推荐怎么点？"
    "product-label-guide" -> "例如：微波炉怎么加热？含不含酒精或过敏原？"
    "appliance-panel-guide" -> "例如：只想快洗加烘干，应该按哪几个键？"
    "form-filling-guide" -> "例如：我是留学生/上班族，哪些栏位可以留空？"
    "delivery-notice-guide" -> "例如：怎么预约今晚 19 点后再配达？需要人在家吗？"
    "transit-ticket-guide" -> "例如：这两张票怎么过闸机？几号站台上车？"
    "app-screen-guide" -> "例如：这一步报错怎么改？哪个选项不要勾选？"
    else -> "例如：帮我翻译重点，或指定你想问的具体问题"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisionToolScreen(
    presets: List<PromptPreset> = emptyList(),
    providers: List<ProviderProfile> = emptyList(),
    highResSmallText: Boolean = false,
    initialPresetId: String? = null,
    onConsumeInitialPreset: () -> Unit = {},
    incomingSharedUris: List<Uri> = emptyList(),
    onConsumeSharedUris: () -> Unit = {},
    imagePreprocessor: ImagePreprocessor? = null,
    onSaveRecord: suspend (CaptureRecord, PromptPreset, String, ProviderProfile?, Boolean) -> Unit = { _, _, _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    val visionPresets = remember(presets) {
        prioritizeVisionPresets(presets)
    }

    val uriListSaver = remember {
        listSaver<List<Uri>, String>(
            save = { list -> list.map(Uri::toString) },
            restore = { strings -> strings.map(Uri::parse) },
        )
    }
    var selectedUris by rememberSaveable(stateSaver = uriListSaver) { mutableStateOf<List<Uri>>(emptyList()) }
    var activePreviewIdx by rememberSaveable { mutableStateOf(0) }
    var lightboxStartIndex by remember { mutableStateOf<Int?>(null) }
    var selectedPresetId by remember(visionPresets) {
        mutableStateOf(visionPresets.firstOrNull()?.id ?: DEFAULT_VISION_PRESET_ID)
    }

    LaunchedEffect(initialPresetId, visionPresets) {
        if (!initialPresetId.isNullOrBlank() && visionPresets.any { it.id == initialPresetId }) {
            selectedPresetId = initialPresetId
            onConsumeInitialPreset()
        }
    }
    var selectedProviderId by remember(providers) {
        mutableStateOf(providers.firstOrNull { it.isDefault }?.id ?: providers.firstOrNull()?.id)
    }
    var providerMenuExpanded by remember { mutableStateOf(false) }
    var titleInput by remember { mutableStateOf("") }
    var userNote by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    var pendingCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }

    LaunchedEffect(incomingSharedUris) {
        if (incomingSharedUris.isNotEmpty()) {
            selectedUris = (selectedUris + incomingSharedUris)
                .distinct()
                .take(ImagePreprocessor.MAX_IMAGES_PER_RECORD)
            onConsumeSharedUris()
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val captured = pendingCameraUri
        if (success && captured != null) {
            selectedUris = (selectedUris + captured).take(ImagePreprocessor.MAX_IMAGES_PER_RECORD)
            activePreviewIdx = selectedUris.lastIndex.coerceAtLeast(0)
        }
        pendingCameraUri = null
    }

    fun launchCameraCapture() {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        pendingCameraUri = uri
        takePictureLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            statusMessage = "未授予相机权限，可使用「相册」导入图片"
        }
    }

    fun requestCamera() {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) launchCameraCapture() else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(ImagePreprocessor.MAX_IMAGES_PER_RECORD),
    ) { uris ->
        if (uris.isNotEmpty()) {
            selectedUris = (selectedUris + uris).distinct().take(ImagePreprocessor.MAX_IMAGES_PER_RECORD)
            activePreviewIdx = selectedUris.lastIndex.coerceAtLeast(0)
        }
    }

    fun requestGallery() {
        galleryPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            statusMessage = "正在解析所选文件…"
            val remainingSlots = (ImagePreprocessor.MAX_IMAGES_PER_RECORD - selectedUris.size).coerceAtLeast(0)
            val expandedUris = withContext(Dispatchers.IO) {
                val out = mutableListOf<Uri>()
                val cacheDir = File(context.cacheDir, "pdf_preview").apply { mkdirs() }
                for (uri in uris) {
                    if (out.size >= remainingSlots) break
                    if (isPdfUri(context, uri)) {
                        val pages = renderPdfPagesToBitmaps(
                            context = context,
                            uri = uri,
                            maxPages = remainingSlots - out.size,
                            maxEdge = 2048,
                        )
                        try {
                            pages.forEachIndexed { idx, bmp ->
                                val f = File(cacheDir, "pdf_${System.currentTimeMillis()}_${idx}.jpg")
                                FileOutputStream(f).use { fos ->
                                    bmp.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                                }
                                out += Uri.fromFile(f)
                            }
                        } finally {
                            pages.forEach { if (!it.isRecycled) it.recycle() }
                        }
                    } else {
                        out += uri
                    }
                }
                out
            }
            if (expandedUris.isNotEmpty()) {
                selectedUris = (selectedUris + expandedUris).distinct().take(ImagePreprocessor.MAX_IMAGES_PER_RECORD)
                activePreviewIdx = selectedUris.lastIndex.coerceAtLeast(0)
                statusMessage = null
            } else {
                statusMessage = "未能读取所选文件，请确认文件未加密或换一个 PDF"
            }
            isBusy = false
        }
    }

    fun requestPdf() {
        pdfPickerLauncher.launch(arrayOf("application/pdf", "image/*"))
    }

    fun submit(analyzeNow: Boolean) {
        val preprocessor = imagePreprocessor ?: return
        val preset = visionPresets.firstOrNull { it.id == selectedPresetId } ?: visionPresets.firstOrNull() ?: return
        if (selectedUris.isEmpty()) {
            statusMessage = "请先拍照或从相册选择至少 1 张图片"
            return
        }
        scope.launch {
            isBusy = true
            statusMessage = "正在校正方向并压缩图片..."
            val recordId = UuidV7.generate()
            val mediaItems = preprocessor.importAndCompress(recordId, selectedUris, highResSmallText)
            if (mediaItems.isEmpty()) {
                statusMessage = "图片读取失败，请重新选择"
                isBusy = false
                return@launch
            }
            val now = TimeUtil.nowIsoUtc()
            val finalTitle = titleInput.trim().ifBlank {
                "${preset.title}（${mediaItems.size} 张）"
            }
            val record = CaptureRecord(
                id = recordId,
                toolType = RecordToolType.VISION,
                title = finalTitle,
                status = RecordStatus.PENDING,
                promptPresetId = preset.id,
                tags = listOf(preset.title),
                mediaItems = mediaItems,
                createdAt = now,
                updatedAt = now,
            )
            val provider = providers.firstOrNull { it.id == selectedProviderId }
            onSaveRecord(record, preset, userNote.trim(), provider, analyzeNow)
            selectedUris = emptyList()
            titleInput = ""
            userNote = ""
            statusMessage = null
            isBusy = false
        }
    }

    // 胶片缩略图条 + 末尾内嵌「加拍」「相册」方块（1:1 对齐 fold-v2-camera .strip）
    val filmstrip: @Composable () -> Unit = {
        val safeIdx = activePreviewIdx.coerceIn(0, (selectedUris.lastIndex).coerceAtLeast(0))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            selectedUris.forEachIndexed { idx, uri ->
                val isCurrent = idx == safeIdx
                val thumbBorder by animateColorAsState(
                    targetValue = if (isCurrent) extColors.brandWarm else extColors.hairline,
                    animationSpec = tween(150),
                    label = "visionThumbBorder",
                )
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .border(
                            width = if (isCurrent) 1.5.dp else 1.dp,
                            color = thumbBorder,
                            shape = RoundedCornerShape(11.dp),
                        )
                        .yorozuyaClickable(pressedScale = 0.94f, haptic = true) { activePreviewIdx = idx },
                ) {
                    AsyncImage(
                        model = uri,
                        contentDescription = "已选图片 ${idx + 1}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(2.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.68f))
                            .yorozuyaClickable(pressedScale = 0.90f, haptic = true) {
                                selectedUris = selectedUris.filterIndexed { i, _ -> i != idx }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "移除图片",
                            tint = Color.White,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }

            if (!isBusy && selectedUris.size < ImagePreprocessor.MAX_IMAGES_PER_RECORD) {
                Column(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .border(1.dp, extColors.hairline.copy(alpha = if (extColors.isDark) 0.16f else 1f), RoundedCornerShape(11.dp))
                        .yorozuyaClickable(pressedScale = 0.94f, haptic = true) { requestCamera() },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        Icons.Outlined.PhotoCamera,
                        contentDescription = "加拍",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (selectedUris.isEmpty()) "拍照" else "加拍",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .border(1.dp, extColors.hairline.copy(alpha = if (extColors.isDark) 0.16f else 1f), RoundedCornerShape(11.dp))
                        .yorozuyaClickable(pressedScale = 0.94f, haptic = true) { requestGallery() },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        Icons.Outlined.PhotoLibrary,
                        contentDescription = "相册",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "相册",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .border(1.dp, extColors.hairline.copy(alpha = if (extColors.isDark) 0.16f else 1f), RoundedCornerShape(11.dp))
                        .yorozuyaClickable(pressedScale = 0.94f, haptic = true) { requestPdf() },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        Icons.Outlined.Description,
                        contentDescription = "文件/PDF",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "文件/PDF",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    // 2 列场景预设卡片网格（象牙白选中态，1:1 对齐 fold-v2-camera .preset-grid）
    val presetGrid: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            YorozuyaSectionLabel(text = "解读场景预设")
            val presetHaptic = LocalHapticFeedback.current
            visionPresets.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pair.forEach { preset ->
                        val active = selectedPresetId == preset.id
                        val interaction = remember { MutableInteractionSource() }
                        val cardBg by animateColorAsState(
                            targetValue = if (active) MaterialTheme.colorScheme.primary else extColors.cardSurface,
                            animationSpec = tween(150),
                            label = "visionPresetBg",
                        )
                        val cardBorder by animateColorAsState(
                            targetValue = if (active) MaterialTheme.colorScheme.primary else extColors.hairline,
                            animationSpec = tween(150),
                            label = "visionPresetBorder",
                        )
                        val iconTint by animateColorAsState(
                            targetValue = if (active) MaterialTheme.colorScheme.onPrimary else extColors.brandWarm,
                            animationSpec = tween(150),
                            label = "visionPresetIcon",
                        )
                        val textColor by animateColorAsState(
                            targetValue = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            animationSpec = tween(150),
                            label = "visionPresetText",
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .yorozuyaPressScale(interaction, pressedScale = 0.96f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(cardBg)
                                .border(1.dp, cardBorder, RoundedCornerShape(12.dp))
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                ) {
                                    if (!active) presetHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedPresetId = preset.id
                                }
                                .padding(horizontal = 11.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Icon(
                                imageVector = presetIconFor(preset),
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = preset.title,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }

    val rightConfigBody: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            presetGrid()

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                YorozuyaSectionLabel(text = "补充提问（可选）")
                YorozuyaTextField(
                    value = userNote,
                    onValueChange = { userNote = it },
                    placeholder = notePlaceholderFor(selectedPresetId),
                    singleLine = false,
                    minHeight = 76.dp,
                    cornerRadius = 12.dp,
                )
            }

            if (providers.isNotEmpty()) {
                val activeProvider = providers.firstOrNull { it.id == selectedProviderId } ?: providers.first()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    YorozuyaSectionLabel(text = "接口与模型")
                    Box {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(extColors.inputSurface)
                                .border(1.dp, extColors.hairline, RoundedCornerShape(12.dp))
                                .yorozuyaClickable(pressedScale = 0.98f, haptic = true) { providerMenuExpanded = true }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = activeProvider.name,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = activeProvider.defaultModel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(
                                    Icons.Outlined.ChevronRight,
                                    contentDescription = "切换接口",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        YorozuyaDropdownMenu(
                            expanded = providerMenuExpanded,
                            onDismissRequest = { providerMenuExpanded = false },
                        ) {
                            providers.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("${p.name} · ${p.defaultModel}") },
                                    onClick = {
                                        selectedProviderId = p.id
                                        providerMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                }
            }

            statusMessage?.let { msg ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = extColors.highlightSurface,
                    border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.3f)),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = extColors.brandWarm,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }
    }

    val ctaStack: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            YorozuyaIvoryButton(
                text = "发送给小海獭深度解读",
                icon = Icons.Outlined.AutoAwesome,
                enabled = !isBusy && selectedUris.isNotEmpty(),
                pill = false,
                height = 48.dp,
                onClick = { submit(analyzeNow = true) },
                modifier = Modifier.fillMaxWidth(),
            )
            YorozuyaGhostButton(
                text = "仅保存本地，稍后解读",
                icon = Icons.Outlined.Save,
                enabled = !isBusy && selectedUris.isNotEmpty(),
                height = 40.dp,
                cornerRadius = 11.dp,
                textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = { submit(analyzeNow = false) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        if (maxWidth >= 540.dp) {
            // 宽屏可拖拽调宽 & 磁吸收起双栏：左沉浸文档舞台 + 右确认操作面板
            val defaultVisionLeft = (maxWidth * 0.54f).coerceIn(260.dp, 420.dp)
            dev.yorozuya.app.ui.components.YorozuyaResizableSplitPane(
                paneKey = "vision",
                defaultWidthDp = defaultVisionLeft,
                minWidthDp = 220.dp,
                maxWidthDp = 480.dp,
                maxWidthFraction = 0.64f,
                collapseThresholdDp = 152.dp,
                collapsedWidthDp = 0.dp,
                collapseLabel = "松手收起预览区",
                leftContent = { _ ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(if (extColors.isDark) Color(0xFF110F0D) else Color(0xFFF0EAE0))
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (selectedUris.isEmpty()) "拍照、选图或导入 PDF（最多 8 页）" else "已选 ${selectedUris.size} 页",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (highResSmallText) {
                            Text(
                                text = "高清小字",
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.brandWarm,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(extColors.cardSurface)
                            .border(1.dp, extColors.hairline, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val safeIdx = activePreviewIdx.coerceIn(0, (selectedUris.lastIndex).coerceAtLeast(0))
                        val currentPreviewUri = selectedUris.getOrNull(safeIdx)
                        AnimatedContent(
                            targetState = currentPreviewUri,
                            transitionSpec = { YorozuyaMotion.panelCrossfade() },
                            modifier = Modifier.fillMaxSize(),
                            label = "visionStageTransition",
                        ) { previewUri ->
                            if (previewUri == null) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.padding(24.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(54.dp)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(extColors.brandWarm.copy(alpha = 0.14f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                Icons.Outlined.PhotoCamera,
                                                contentDescription = null,
                                                tint = extColors.brandWarm,
                                                modifier = Modifier.size(26.dp),
                                            )
                                        }
                                        Text(
                                            text = "拍邮件、公文、菜单或传 PDF 文件",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = "支持多页合并解读与连续追问",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            YorozuyaIvoryButton(
                                                text = "拍照",
                                                icon = Icons.Outlined.PhotoCamera,
                                                height = 38.dp,
                                                onClick = { requestCamera() },
                                            )
                                            YorozuyaGhostButton(
                                                text = "相册",
                                                icon = Icons.Outlined.PhotoLibrary,
                                                height = 38.dp,
                                                cornerRadius = 999.dp,
                                                onClick = { requestGallery() },
                                            )
                                            YorozuyaGhostButton(
                                                text = "文件/PDF",
                                                icon = Icons.Outlined.Description,
                                                height = 38.dp,
                                                cornerRadius = 999.dp,
                                                onClick = { requestPdf() },
                                            )
                                        }
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .yorozuyaClickable(pressedScale = 0.99f) { lightboxStartIndex = safeIdx },
                                ) {
                                    AsyncImage(
                                        model = previewUri,
                                        contentDescription = "当前预览第 ${safeIdx + 1} 页",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = Color(0xD6141210),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.45f)),
                                        ) {
                                            Text(
                                                text = "放大检查",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = extColors.brandWarm,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = Color(0xD6141210),
                                        ) {
                                            Text(
                                                text = "第 ${safeIdx + 1} / ${selectedUris.size} 页",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFFEFE9DE),
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    filmstrip()
                    }
                },
                rightContent = { isCollapsed, onExpand ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(extColors.detailCanvas)
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            if (isCollapsed) {
                                dev.yorozuya.app.ui.components.YorozuyaExpandPaneChip(
                                    label = "图片预览",
                                    onClick = onExpand,
                                    modifier = Modifier.padding(bottom = 10.dp),
                                )
                            }
                            rightConfigBody()
                            Spacer(Modifier.height(14.dp))
                        }
                        ctaStack()
                    }
                },
            )
        } else {
            // 手机 / 外屏单栏
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(extColors.detailCanvas)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (selectedUris.isEmpty()) "图文解读" else "已选 ${selectedUris.size} 页",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    )
                    if (highResSmallText) {
                        Text("高清小字", style = MaterialTheme.typography.labelSmall, color = extColors.brandWarm)
                    }
                }

                AnimatedVisibility(
                    visible = selectedUris.isNotEmpty(),
                    enter = YorozuyaMotion.drawerEnter,
                    exit = YorozuyaMotion.drawerExit,
                ) {
                    if (selectedUris.isNotEmpty()) {
                        val safeIdx = activePreviewIdx.coerceIn(0, selectedUris.lastIndex)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(extColors.cardSurface)
                                .border(1.dp, extColors.hairline, RoundedCornerShape(14.dp))
                                .yorozuyaClickable(pressedScale = 0.99f) { lightboxStartIndex = safeIdx },
                        ) {
                            AnimatedContent(
                                targetState = selectedUris[safeIdx],
                                transitionSpec = { YorozuyaMotion.panelCrossfade() },
                                modifier = Modifier.fillMaxSize(),
                                label = "visionNarrowPreview",
                            ) { previewUri ->
                                AsyncImage(
                                    model = previewUri,
                                    contentDescription = "当前预览第 ${safeIdx + 1} 页",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = Color(0xD6141210),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.45f)),
                                ) {
                                    Text(
                                        text = "放大检查",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extColors.brandWarm,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = Color(0xD6141210),
                                ) {
                                    Text(
                                        text = "第 ${safeIdx + 1} / ${selectedUris.size} 页",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFEFE9DE),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                filmstrip()
                rightConfigBody()
                ctaStack()
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    lightboxStartIndex?.let { startIdx ->
        val lightboxItems = remember(selectedUris) {
            selectedUris.mapIndexed { idx, uri ->
                LightboxMediaItem(
                    model = uri,
                    label = "待解读原图 · 第 ${idx + 1} 页",
                )
            }
        }
        val activePresetName: String? = remember(visionPresets, selectedPresetId) {
            visionPresets.firstOrNull { it.id == selectedPresetId }?.title
        }
        val detailFields = remember(selectedUris.size, highResSmallText, activePresetName) {
            buildList {
                add(LightboxDetailField("已选页数", "${selectedUris.size} 页"))
                activePresetName?.let { add(LightboxDetailField("解读场景", it)) }
                add(LightboxDetailField("高清小字", if (highResSmallText) "已开启" else "标准"))
            }
        }
        YorozuyaImageLightbox(
            items = lightboxItems,
            initialIndex = startIdx,
            title = "待解读原图",
            detailFields = detailFields,
            onDismissRequest = { lightboxStartIndex = null },
        )
    }
}
