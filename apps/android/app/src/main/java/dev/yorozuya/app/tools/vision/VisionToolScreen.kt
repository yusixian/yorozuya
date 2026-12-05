package dev.yorozuya.app.tools.vision

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
import dev.yorozuya.app.core.theme.LocalYorozuyaSpacing
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.launch
import java.io.File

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
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    val visionPresets = remember(presets) {
        presets.filter { ToolKind.VISION in it.supportedTools }.ifEmpty { presets }
    }

    var selectedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var activePreviewIdx by remember { mutableStateOf(0) }
    var selectedPresetId by remember(visionPresets) {
        mutableStateOf(visionPresets.firstOrNull()?.id)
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
    var titleInput by remember { mutableStateOf("") }
    var userNote by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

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
            statusMessage = "未授予相机权限，可使用「相册多选」导入图片"
        }
    }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(ImagePreprocessor.MAX_IMAGES_PER_RECORD),
    ) { uris ->
        if (uris.isNotEmpty()) {
            selectedUris = (selectedUris + uris).distinct().take(ImagePreprocessor.MAX_IMAGES_PER_RECORD)
        }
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

    val captureActionRow: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                enabled = !isBusy && selectedUris.size < ImagePreprocessor.MAX_IMAGES_PER_RECORD,
                onClick = {
                    val hasPerm = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasPerm) launchCameraCapture() else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                },
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (selectedUris.isEmpty()) "相机连拍" else "继续加拍")
            }
            OutlinedButton(
                enabled = !isBusy && selectedUris.size < ImagePreprocessor.MAX_IMAGES_PER_RECORD,
                onClick = {
                    galleryPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("相册多选")
            }
        }
    }

    val thumbnailStrip: @Composable () -> Unit = {
        val safeIdx = activePreviewIdx.coerceIn(0, (selectedUris.lastIndex).coerceAtLeast(0))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            selectedUris.forEachIndexed { idx, uri ->
                val isCurrent = idx == safeIdx
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(
                            width = if (isCurrent) 2.dp else 1.dp,
                            color = if (isCurrent) extColors.brandWarm else extColors.hairline,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { activePreviewIdx = idx },
                ) {
                    AsyncImage(
                        model = uri,
                        contentDescription = "已选图片 ${idx + 1}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(10.dp)),
                    )
                    IconButton(
                        onClick = { selectedUris = selectedUris.filterIndexed { i, _ -> i != idx } },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(28.dp)
                            .background(Color.Black.copy(alpha = 0.65f), CircleShape),
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "移除图片",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }

    val configSectionContent: @Composable () -> Unit = {
        // 场景 Prompt 预设选择
        Text("选择解读场景", style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            visionPresets.forEach { preset ->
                FilterChip(
                    selected = selectedPresetId == preset.id,
                    onClick = { selectedPresetId = preset.id },
                    label = { Text(preset.title) },
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                )
            }
        }

        // 可选选择 Provider（多源切换）
        if (providers.isNotEmpty()) {
            Text("模型提供商", style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                providers.forEach { p ->
                    FilterChip(
                        selected = selectedProviderId == p.id,
                        onClick = { selectedProviderId = p.id },
                        label = { Text("${p.name} · ${p.defaultModel}") },
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    )
                }
            }
        }

        OutlinedTextField(
            value = titleInput,
            onValueChange = { titleInput = it },
            label = { Text("记录标题（可选，留空自动命名）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = userNote,
            onValueChange = { userNote = it },
            label = { Text("补充提问或关注点（可选，例如：这张需要邮寄回执吗？）") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )

        statusMessage?.let { msg ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = extColors.highlightSurface,
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.brandWarm,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                enabled = !isBusy && selectedUris.isNotEmpty(),
                onClick = { submit(analyzeNow = false) },
                modifier = Modifier
                    .weight(0.85f)
                    .defaultMinSize(minHeight = 52.dp),
            ) {
                Icon(Icons.Outlined.Save, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("仅保存")
            }
            Button(
                enabled = !isBusy && selectedUris.isNotEmpty(),
                onClick = { submit(analyzeNow = true) },
                modifier = Modifier
                    .weight(1.35f)
                    .defaultMinSize(minHeight = 52.dp),
            ) {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("发送给小海獭深度解读")
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        if (selectedUris.isNotEmpty() && maxWidth >= 560.dp) {
            // 折叠屏宽屏多图确认双栏（对齐 fold-v2-camera：左沉浸大预览 + 胶片条，右场景与深度解读控制）
            val safeIdx = activePreviewIdx.coerceIn(0, selectedUris.lastIndex)
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .weight(1.08f)
                        .fillMaxHeight()
                        .padding(spacing.screenPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "已选 ${selectedUris.size} 页 · 合并深度解读",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (highResSmallText) {
                            Text("高清小字已开", style = MaterialTheme.typography.labelSmall, color = extColors.brandWarm)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, extColors.hairline, RoundedCornerShape(14.dp)),
                    ) {
                        AsyncImage(
                            model = selectedUris[safeIdx],
                            contentDescription = "当前预览第 ${safeIdx + 1} 页",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Black.copy(alpha = 0.68f),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp),
                        ) {
                            Text(
                                text = "第 ${safeIdx + 1} / ${selectedUris.size} 页",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    thumbnailStrip()
                    captureActionRow()
                }

                VerticalDivider(color = extColors.hairline)

                Column(
                    modifier = Modifier
                        .weight(0.92f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(spacing.screenPadding),
                    verticalArrangement = Arrangement.spacedBy(spacing.itemGap),
                ) {
                    Text(
                        text = "图文解读配置",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "最多 8 张，自动方向校正并智能压缩",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    configSectionContent()
                    Spacer(Modifier.height(16.dp))
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(spacing.screenPadding),
                verticalArrangement = Arrangement.spacedBy(spacing.itemGap),
            ) {
                Text(
                    text = "图文解读",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "最多 8 张，自动校正压缩",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                captureActionRow()

                if (selectedUris.isNotEmpty()) {
                    val safeIdx = activePreviewIdx.coerceIn(0, selectedUris.lastIndex)
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, extColors.hairline),
                    ) {
                        Column(
                            modifier = Modifier.padding(spacing.cardPadding),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "已选 ${selectedUris.size} 页 · 合并深度解读",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                if (highResSmallText) {
                                    Text("高清小字已开", style = MaterialTheme.typography.labelSmall, color = extColors.brandWarm)
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                            ) {
                                AsyncImage(
                                    model = selectedUris[safeIdx],
                                    contentDescription = "当前预览第 ${safeIdx + 1} 页",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = Color.Black.copy(alpha = 0.68f),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(10.dp),
                                ) {
                                    Text(
                                        text = "第 ${safeIdx + 1} / ${selectedUris.size} 页",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }

                            thumbnailStrip()
                        }
                    }
                }

                configSectionContent()

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
