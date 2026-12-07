package dev.yorozuya.app.tools.pocket

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.ai.AiMediaAttachment
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.tools.lens.LensOcrEngineType
import dev.yorozuya.app.tools.lens.OcrModelInstallState
import dev.yorozuya.app.tools.lens.OcrModelManager
import dev.yorozuya.app.tools.vision.ImagePreprocessor
import dev.yorozuya.app.ui.components.YorozuyaCheckbox
import dev.yorozuya.app.ui.components.YorozuyaChoiceChip
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaLabeledField
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import dev.yorozuya.app.ui.components.YorozuyaSwitch
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 透传给各个需填表小工具的统一 AI 帮填 & 审查运行时上下文。
 */
data class ToolAssistRuntime(
    val config: PocketToolsConfig,
    val providers: List<ProviderProfile>,
    val imagePreprocessor: ImagePreprocessor,
    val onAskAssistAi: suspend (
        systemPrompt: String,
        userPrompt: String,
        attachments: List<AiMediaAttachment>,
    ) -> Result<String>,
    val onAskAiWithOverride: suspend (
        providerIdOverride: String,
        modelOverride: String,
        scene: String,
        systemPrompt: String,
        userPrompt: String,
        attachments: List<AiMediaAttachment>,
    ) -> Result<String> = { _, _, _, sys, usr, att -> onAskAssistAi(sys, usr, att) },
    val onExtractLocalOcr: suspend (Uri) -> Result<String>,
    val ocrEngineType: LensOcrEngineType = LensOcrEngineType.PADDLE_PP_OCR_V5,
    val ocrModelState: OcrModelInstallState = OcrModelInstallState.NotInstalled,
    val onSelectOcrEngine: (LensOcrEngineType) -> Unit = {},
    val onDownloadPaddleOcr: () -> Unit = {},
    val onCancelPaddleOcrDownload: () -> Unit = {},
    val onTestLocalEndpoint: suspend (baseUrl: String) -> Result<List<String>>,
    val onSaveAssistModelConfig: (
        mode: ToolAssistModelMode,
        localBaseUrl: String,
        localModel: String,
        localVision: Boolean,
        providerId: String,
        modelOverride: String,
    ) -> Unit,
)

private data class ResolvedAssistBadge(
    val label: String,
    val isLocalPrivacy: Boolean,
    val usesLocalOcrForImages: Boolean,
)

private fun resolveAssistBadge(config: PocketToolsConfig, providers: List<ProviderProfile>): ResolvedAssistBadge {
    val mode = PocketToolAiAssistEngine.resolveAssistMode(config)
    return if (mode == ToolAssistModelMode.ON_DEVICE_LOCAL) {
        val model = config.toolAssistLocalModel.ifBlank { "未填模型" }
        val local = PocketToolAiAssistEngine.isLocalEndpoint(config.toolAssistLocalBaseUrl)
        ResolvedAssistBadge(
            label = if (local) "端侧本地 · $model" else "自定义端点 · $model",
            isLocalPrivacy = local,
            usesLocalOcrForImages = !config.toolAssistLocalVision,
        )
    } else {
        val provider = providers.firstOrNull { it.id == config.toolAssistProviderId && config.toolAssistProviderId.isNotBlank() }
            ?: providers.firstOrNull { it.isDefault }
            ?: providers.firstOrNull()
        if (provider == null) {
            ResolvedAssistBadge(
                label = "未配置模型",
                isLocalPrivacy = false,
                usesLocalOcrForImages = true,
            )
        } else {
            val local = PocketToolAiAssistEngine.isLocalEndpoint(provider.baseUrl)
            val model = config.toolAssistModelOverride.ifBlank { provider.defaultModel }
            ResolvedAssistBadge(
                label = if (local) "本地 · $model" else "云端 · $model",
                isLocalPrivacy = local,
                usesLocalOcrForImages = !provider.capabilities.vision,
            )
        }
    }
}

/**
 * AI 帮填确认区的额外去向按钮（例如在地址卡主页一键「建为新角色」或「追加为扩展字段」）。
 */
data class AssistApplyAction(
    val label: String,
    val onApply: (selectedProposals: List<FieldPatchProposal>) -> Unit,
)

/**
 * 方案 A 统一行内「AI 帮填与审查条」：
 * - 默认克制折叠为单行入口，不侵占高频亮屏空间；
 * - 展开后支持口述/粘贴文本 + 选图（端侧模式下自动走全局端侧离线 OCR 引擎提字，默认优先 PP-OCRv5）；
 * - 解析结果以字段级 Diff 勾选确认，绝不静默覆盖；
 * - 支持一键「AI 审查校验」并逐条采纳修正建议；
 * - 随时可点击模型徽章单独配置端侧/本地模型。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PocketToolAiAssistCard(
    toolTitle: String,
    fields: List<AssistFieldSchema>,
    runtime: ToolAssistRuntime,
    placeholder: String,
    onApplyPatches: (Map<String, String>) -> Unit,
    modifier: Modifier = Modifier,
    initialExpanded: Boolean = false,
    sensitiveLocalHint: Boolean = false,
    allowNewFields: Boolean = false,
    onApplyAllProposals: ((existingPatches: Map<String, String>, newFields: List<FieldPatchProposal>) -> Unit)? = null,
    secondaryApplyActions: List<AssistApplyAction> = emptyList(),
    showReviewButton: Boolean = true,
    headerTitle: String = if (showReviewButton) "AI 帮填与审查" else "AI 帮填",
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    val badge = remember(runtime.config, runtime.providers) {
        resolveAssistBadge(runtime.config, runtime.providers)
    }

    var expanded by remember(toolTitle) { mutableStateOf(initialExpanded) }
    var userInput by remember(toolTitle) { mutableStateOf("") }
    var pickedImageUri by remember(toolTitle) { mutableStateOf<Uri?>(null) }
    var extractedOcrText by remember(toolTitle) { mutableStateOf("") }
    var busyLabel by remember(toolTitle) { mutableStateOf<String?>(null) }
    var errorMsg by remember(toolTitle) { mutableStateOf<String?>(null) }

    var proposals by remember(toolTitle) { mutableStateOf<List<FieldPatchProposal>>(emptyList()) }
    val checkedPatchKeys = remember(toolTitle) { mutableStateMapOf<String, Boolean>() }
    var reviewReport by remember(toolTitle) { mutableStateOf<FormReviewReport?>(null) }
    var showModelDialog by remember { mutableStateOf(false) }

    fun handlePickedUri(uri: Uri) {
        pickedImageUri = uri
        extractedOcrText = ""
        errorMsg = null
        if (badge.usesLocalOcrForImages) {
            scope.launch {
                busyLabel = "端侧离线识字中…"
                val ocrRes = runtime.onExtractLocalOcr(uri)
                busyLabel = null
                ocrRes.onSuccess { text ->
                    extractedOcrText = text.trim()
                    if (extractedOcrText.isBlank()) {
                        errorMsg = if (isPdfUri(context, uri)) {
                            "PDF 未识别到清晰文字，可尝试切换云端识图模型或直接粘贴文本"
                        } else {
                            "图片未识别到清晰文字，可换一张清晰照片或直接粘贴文本"
                        }
                    } else {
                        Toast.makeText(context, "已端侧离线提取 ${extractedOcrText.length} 字，点「解析并预填」即可拆解", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure { err ->
                    errorMsg = "端侧识字失败：${err.message}"
                }
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) handlePickedUri(uri)
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) handlePickedUri(uri)
    }

    fun triggerFill() {
        val text = userInput.trim()
        val hasImage = pickedImageUri != null
        if (text.isBlank() && !hasImage && extractedOcrText.isBlank()) {
            Toast.makeText(context, "先输入一段说明，或选一张证件/表格照片吧", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            busyLabel = "AI 正在拆解字段…"
            errorMsg = null
            reviewReport = null

            var ocrForPrompt = extractedOcrText
            val attachments = mutableListOf<AiMediaAttachment>()
            val uri = pickedImageUri
            if (uri != null) {
                if (badge.usesLocalOcrForImages) {
                    if (ocrForPrompt.isBlank()) {
                        val ocrRes = runtime.onExtractLocalOcr(uri)
                        ocrRes.onSuccess { ocrForPrompt = it.trim(); extractedOcrText = ocrForPrompt }
                            .onFailure {
                                busyLabel = null
                                errorMsg = "端侧离线识字失败：${it.message}"
                                return@launch
                            }
                    }
                } else {
                    val pages = withContext(Dispatchers.IO) {
                        readCompressedJpegPages(context, uri)
                    }
                    if (pages.isNotEmpty()) {
                        pages.forEachIndexed { idx, bytes ->
                            attachments += AiMediaAttachment(
                                mimeType = "image/jpeg",
                                bytes = bytes,
                                fileName = "tool_assist_${idx + 1}.jpg",
                            )
                        }
                    } else {
                        busyLabel = null
                        errorMsg = "文件读取失败，请重新选择图片或 PDF"
                        return@launch
                    }
                }
            }

            val (sys, user) = PocketToolAiAssistEngine.buildFillPrompts(
                toolTitle = toolTitle,
                fields = fields,
                userInput = text,
                ocrText = ocrForPrompt,
                allowNewFields = allowNewFields,
            )
            val aiRes = runtime.onAskAssistAi(sys, user, attachments)
            busyLabel = null
            aiRes.onSuccess { raw ->
                PocketToolAiAssistEngine.parseFillResponse(raw, fields, allowNewFields = allowNewFields)
                    .onSuccess { list ->
                        proposals = list
                        checkedPatchKeys.clear()
                        list.forEach { checkedPatchKeys[it.key] = true }
                        if (list.isEmpty()) {
                            Toast.makeText(context, "未发现需要新增或更新的字段", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .onFailure { err ->
                        errorMsg = "解析 AI 结果失败：${err.message}"
                    }
            }.onFailure { err ->
                errorMsg = err.message ?: "AI 帮填请求失败"
            }
        }
    }

    fun triggerReview() {
        expanded = true
        scope.launch {
            busyLabel = "AI 正在审查校验…"
            errorMsg = null
            proposals = emptyList()
            val (sys, user) = PocketToolAiAssistEngine.buildReviewPrompts(
                toolTitle = toolTitle,
                fields = fields,
            )
            val aiRes = runtime.onAskAssistAi(sys, user, emptyList())
            busyLabel = null
            aiRes.onSuccess { raw ->
                PocketToolAiAssistEngine.parseReviewResponse(raw, fields)
                    .onSuccess { report -> reviewReport = report }
                    .onFailure { err -> errorMsg = "解析审查报告失败：${err.message}" }
            }.onFailure { err ->
                errorMsg = err.message ?: "AI 审查失败"
            }
        }
    }

    val privacyTint = if (badge.isLocalPrivacy) Color(0xFF88B397) else extColors.brandWarm

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = extColors.cardSurface,
        border = BorderStroke(
            1.dp,
            if (expanded || proposals.isNotEmpty() || reviewReport != null) {
                extColors.brandWarm.copy(alpha = 0.42f)
            } else {
                extColors.hairline
            },
        ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 顶行：标题 + 模型配置徽章 + 快捷审查 + 展开/收起
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .yorozuyaClickable(pressedScale = 0.99f) { expanded = !expanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = extColors.brandWarm,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = headerTitle,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (showReviewButton) {
                        // 一键审查小按钮（折叠态也可直接点）
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(extColors.recessedSurface)
                                .border(1.dp, extColors.hairline, RoundedCornerShape(999.dp))
                                .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                                    if (busyLabel == null) triggerReview()
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(Icons.Outlined.CheckCircle, null, tint = extColors.brandWarm, modifier = Modifier.size(13.dp))
                            Text("审查", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }

                    // 展开/收起
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(extColors.recessedSurface)
                            .yorozuyaClickable(pressedScale = 0.92f) { expanded = !expanded },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (expanded) "收起" else "展开",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            // 模型状态与端侧配置直达条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(privacyTint.copy(alpha = 0.10f))
                    .border(1.dp, privacyTint.copy(alpha = 0.30f), RoundedCornerShape(9.dp))
                    .yorozuyaClickable(pressedScale = 0.99f, haptic = true) { showModelDialog = true }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.Shield, null, tint = privacyTint, modifier = Modifier.size(13.dp))
                    Text(
                        text = badge.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = privacyTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Outlined.Tune, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
                    Text(
                        text = "切换端侧/模型",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (sensitiveLocalHint && !badge.isLocalPrivacy) {
                        Text(
                            text = "隐私提示：当前走云端接口，仅在你主动点击时发送本次素材；敏感资料建议点上方切换为「端侧 / 本地模型」。",
                            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    YorozuyaTextField(
                        value = userInput,
                        onValueChange = { userInput = it },
                        placeholder = placeholder,
                        singleLine = false,
                        minHeight = 62.dp,
                    )

                    if (pickedImageUri != null) {
                        val isPickedPdf = remember(pickedImageUri) {
                            pickedImageUri?.let { isPdfUri(context, it) } == true
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(extColors.recessedSurface)
                                .border(1.dp, extColors.hairline, RoundedCornerShape(9.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = when {
                                    extractedOcrText.isNotBlank() ->
                                        "已端侧离线提取 ${extractedOcrText.length} 字（不上传原件）"
                                    isPickedPdf && badge.usesLocalOcrForImages ->
                                        "已选 PDF · 解析时将走端侧离线 OCR"
                                    isPickedPdf ->
                                        "已附带 PDF（前 3 页）用于识图填表"
                                    badge.usesLocalOcrForImages ->
                                        "已选图片 · 解析时将走端侧离线 OCR"
                                    else ->
                                        "已附带 1 张图片用于识图填表"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.brandWarm,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "移除文件",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(16.dp)
                                    .yorozuyaClickable {
                                        pickedImageUri = null
                                        extractedOcrText = ""
                                    },
                            )
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        YorozuyaGhostButton(
                            text = if (pickedImageUri == null) "选图" else "换图",
                            icon = Icons.Outlined.PhotoLibrary,
                            height = 34.dp,
                            enabled = busyLabel == null,
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                        )
                        YorozuyaGhostButton(
                            text = "PDF",
                            icon = Icons.Outlined.Description,
                            height = 34.dp,
                            enabled = busyLabel == null,
                            onClick = {
                                pdfPicker.launch(arrayOf("application/pdf"))
                            },
                        )
                        if (showReviewButton) {
                            YorozuyaGhostButton(
                                text = "审查校验",
                                icon = Icons.Outlined.CheckCircle,
                                height = 34.dp,
                                enabled = busyLabel == null,
                                onClick = { triggerReview() },
                            )
                        }
                        YorozuyaIvoryButton(
                            text = "解析预填",
                            icon = Icons.Outlined.AutoAwesome,
                            height = 34.dp,
                            enabled = busyLabel == null,
                            onClick = { triggerFill() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (busyLabel != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = extColors.brandWarm,
                    )
                    Text(
                        text = busyLabel!!,
                        style = MaterialTheme.typography.labelMedium,
                        color = extColors.brandWarm,
                    )
                }
            }

            if (!errorMsg.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(15.dp))
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            // 字段级 Diff 确认区
            if (proposals.isNotEmpty()) {
                val selectedProposals = proposals.filter { checkedPatchKeys[it.key] == true }
                val selectedCount = selectedProposals.size
                HorizontalDivider(color = extColors.hairline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "AI 建议填入 ${proposals.size} 项（已勾 $selectedCount）",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = extColors.brandWarm,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        YorozuyaGhostButton(
                            text = "丢弃",
                            height = 30.dp,
                            onClick = {
                                proposals = emptyList()
                                checkedPatchKeys.clear()
                            },
                        )
                        YorozuyaIvoryButton(
                            text = "确认填入 ($selectedCount)",
                            height = 30.dp,
                            enabled = selectedCount > 0,
                            onClick = {
                                val existingPatches = selectedProposals
                                    .filterNot { it.isNewField }
                                    .associate { it.key to it.newValue }
                                val newFieldPatches = selectedProposals.filter { it.isNewField }
                                if (onApplyAllProposals != null) {
                                    onApplyAllProposals(existingPatches, newFieldPatches)
                                } else if (existingPatches.isNotEmpty()) {
                                    onApplyPatches(existingPatches)
                                }
                                proposals = emptyList()
                                checkedPatchKeys.clear()
                                Toast.makeText(context, "已填入 ${selectedProposals.size} 项", Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                }

                if (secondaryApplyActions.isNotEmpty() && selectedCount > 0) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        secondaryApplyActions.forEach { action ->
                            YorozuyaGhostButton(
                                text = action.label,
                                height = 30.dp,
                                onClick = {
                                    action.onApply(selectedProposals)
                                    proposals = emptyList()
                                    checkedPatchKeys.clear()
                                },
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(extColors.recessedSurface)
                        .border(1.dp, extColors.hairline, RoundedCornerShape(11.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    proposals.forEachIndexed { idx, p ->
                        if (idx > 0) HorizontalDivider(color = extColors.hairline)
                        val checked = checkedPatchKeys[p.key] == true
                        val badgeTint = if (p.isNewField) Color(0xFF88B397) else extColors.brandWarm
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            YorozuyaCheckbox(
                                checked = checked,
                                onCheckedChange = { checkedPatchKeys[p.key] = !checked },
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = if (p.isNewField) "+ ${p.label}" else p.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(badgeTint.copy(alpha = 0.14f))
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            text = p.tag,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                            color = badgeTint,
                                        )
                                    }
                                }
                                if (p.oldValue.isNotBlank()) {
                                    Text(
                                        text = p.oldValue,
                                        style = MaterialTheme.typography.labelSmall.copy(textDecoration = TextDecoration.LineThrough),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                    )
                                }
                                Text(
                                    text = p.newValue,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = extColors.brandWarm,
                                )
                                if (p.reason.isNotBlank()) {
                                    Text(
                                        text = p.reason,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // AI 审查报告区
            reviewReport?.let { report ->
                HorizontalDivider(color = extColors.hairline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Outlined.CheckCircle, null, tint = extColors.brandWarm, modifier = Modifier.size(15.dp))
                        Text(
                            text = "AI 审查结论 · ${report.scoreLabel}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭审查报告",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(16.dp)
                            .yorozuyaClickable { reviewReport = null },
                    )
                }
                Text(
                    text = report.overallSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (report.findings.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(extColors.recessedSurface)
                            .border(1.dp, extColors.hairline, RoundedCornerShape(11.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        report.findings.forEachIndexed { idx, f ->
                            if (idx > 0) HorizontalDivider(color = extColors.hairline)
                            val tint = when (f.severity) {
                                ReviewSeverity.OK -> Color(0xFF88B397)
                                ReviewSeverity.WARNING -> extColors.brandWarm
                                ReviewSeverity.ERROR -> MaterialTheme.colorScheme.error
                            }
                            val sevIcon = when (f.severity) {
                                ReviewSeverity.OK -> Icons.Outlined.CheckCircle
                                ReviewSeverity.WARNING -> Icons.Outlined.Info
                                ReviewSeverity.ERROR -> Icons.Outlined.ErrorOutline
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 7.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(sevIcon, null, tint = tint, modifier = Modifier.padding(top = 1.dp).size(15.dp))
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = "${f.fieldLabel} · ${f.severity.label}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = tint,
                                    )
                                    Text(
                                        text = f.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (!f.suggestedValue.isNullOrBlank()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "建议：${f.suggestedValue}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = extColors.brandWarm,
                                                modifier = Modifier.weight(1f),
                                            )
                                            YorozuyaGhostButton(
                                                text = "采纳修正",
                                                height = 28.dp,
                                                textColor = extColors.brandWarm,
                                                borderColor = extColors.brandWarm.copy(alpha = 0.4f),
                                                onClick = {
                                                    onApplyPatches(mapOf(f.fieldKey to f.suggestedValue))
                                                    reviewReport = report.copy(
                                                        findings = report.findings.filterNot { it === f },
                                                    )
                                                    Toast.makeText(context, "已修正：${f.fieldLabel}", Toast.LENGTH_SHORT).show()
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showModelDialog) {
        ToolAssistModelConfigDialog(
            config = runtime.config,
            providers = runtime.providers,
            ocrEngineType = runtime.ocrEngineType,
            ocrModelState = runtime.ocrModelState,
            onSelectOcrEngine = runtime.onSelectOcrEngine,
            onDownloadPaddleOcr = runtime.onDownloadPaddleOcr,
            onCancelPaddleOcrDownload = runtime.onCancelPaddleOcrDownload,
            onTestLocalEndpoint = runtime.onTestLocalEndpoint,
            onDismiss = { showModelDialog = false },
            onSave = { mode, localUrl, localModel, localVision, pid, override ->
                runtime.onSaveAssistModelConfig(mode, localUrl, localModel, localVision, pid, override)
                showModelDialog = false
                Toast.makeText(context, "已保存工具帮填模型配置", Toast.LENGTH_SHORT).show()
            },
        )
    }
}

/**
 * 工具箱「AI 帮填 & 审查」专属模型配置弹窗：
 * 支持单独绑定端侧/本地 OpenAI 兼容服务（Ollama / llama.cpp / LM Studio，免 API Key），
 * 或选用已保存接口，彻底与全局云端分析模型解耦。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolAssistModelConfigDialog(
    config: PocketToolsConfig,
    providers: List<ProviderProfile>,
    ocrEngineType: LensOcrEngineType = LensOcrEngineType.PADDLE_PP_OCR_V5,
    ocrModelState: OcrModelInstallState = OcrModelInstallState.NotInstalled,
    onSelectOcrEngine: (LensOcrEngineType) -> Unit = {},
    onDownloadPaddleOcr: () -> Unit = {},
    onCancelPaddleOcrDownload: () -> Unit = {},
    onTestLocalEndpoint: suspend (baseUrl: String) -> Result<List<String>>,
    onDismiss: () -> Unit,
    onSave: (
        mode: ToolAssistModelMode,
        localBaseUrl: String,
        localModel: String,
        localVision: Boolean,
        providerId: String,
        modelOverride: String,
    ) -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    var mode by remember(config) { mutableStateOf(PocketToolAiAssistEngine.resolveAssistMode(config)) }
    var localBaseUrl by remember(config) { mutableStateOf(config.toolAssistLocalBaseUrl) }
    var localModel by remember(config) { mutableStateOf(config.toolAssistLocalModel) }
    var localVision by remember(config) { mutableStateOf(config.toolAssistLocalVision) }
    var selectedProviderId by remember(config) { mutableStateOf(config.toolAssistProviderId) }
    var modelOverride by remember(config) { mutableStateOf(config.toolAssistModelOverride) }

    var probing by remember { mutableStateOf(false) }
    var probedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var probeStatus by remember { mutableStateOf<String?>(null) }

    YorozuyaDialog(
        title = "工具帮填 & 审查模型设置",
        onDismissRequest = onDismiss,
        actions = {
            YorozuyaGhostButton(text = "取消", height = 36.dp, onClick = onDismiss)
            YorozuyaIvoryButton(
                text = "保存设置",
                height = 36.dp,
                onClick = {
                    onSave(mode, localBaseUrl, localModel, localVision, selectedProviderId, modelOverride)
                },
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            YorozuyaSegmentedBar(
                options = ToolAssistModelMode.entries.map { it.label },
                selectedIndex = ToolAssistModelMode.entries.indexOf(mode),
                onSelect = { idx -> mode = ToolAssistModelMode.entries[idx] },
                modifier = Modifier.fillMaxWidth(),
            )

            if (mode == ToolAssistModelMode.ON_DEVICE_LOCAL) {
                Text(
                    text = "直连本机或局域网 OpenAI 兼容服务（免 API Key），地址卡与个人资料全程不出私有网络。",
                    style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // 快捷端侧预设模板
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val presets = listOf(
                        Triple("本机 Ollama", "http://127.0.0.1:11434/v1", "qwen2.5:3b"),
                        Triple("本机 llama.cpp", "http://127.0.0.1:8080/v1", "gemma-3-4b"),
                        Triple("局域网 LM Studio", "http://192.168.1.10:1234/v1", "qwen2.5-7b-instruct"),
                    )
                    presets.forEach { (lbl, url, mdl) ->
                        YorozuyaChoiceChip(
                            label = lbl,
                            selected = localBaseUrl.trim() == url,
                            onClick = {
                                localBaseUrl = url
                                if (localModel.isBlank()) localModel = mdl
                            },
                        )
                    }
                }

                YorozuyaLabeledField(
                    label = "端侧 / 本地服务地址（Base URL）",
                    value = localBaseUrl,
                    onValueChange = { localBaseUrl = it },
                    placeholder = "http://127.0.0.1:11434/v1",
                    singleLine = true,
                )

                YorozuyaLabeledField(
                    label = "本地模型名称",
                    value = localModel,
                    onValueChange = { localModel = it },
                    placeholder = "例如：qwen2.5:3b / gemma3:4b",
                    singleLine = true,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    YorozuyaGhostButton(
                        text = if (probing) "探测中…" else "拉取本地模型列表",
                        icon = Icons.Outlined.Refresh,
                        height = 32.dp,
                        enabled = !probing && localBaseUrl.isNotBlank(),
                        onClick = {
                            scope.launch {
                                probing = true
                                probeStatus = null
                                val res = onTestLocalEndpoint(localBaseUrl.trim())
                                probing = false
                                res.onSuccess { list ->
                                    probedModels = list
                                    probeStatus = if (list.isEmpty()) "连接成功，但服务未返回模型名，可手动输入" else "连接成功，发现 ${list.size} 个本地模型"
                                    if (localModel.isBlank() && list.isNotEmpty()) localModel = list.first()
                                }.onFailure { err ->
                                    probeStatus = "无法连接：${err.message}"
                                }
                            }
                        },
                    )
                    val isPrivate = PocketToolAiAssistEngine.isLocalEndpoint(localBaseUrl)
                    Text(
                        text = if (isPrivate) "● 本机/私网" else "● 公网地址",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = if (isPrivate) Color(0xFF88B397) else extColors.brandWarm,
                    )
                }

                if (!probeStatus.isNullOrBlank()) {
                    Text(
                        text = probeStatus!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (probedModels.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        probedModels.take(10).forEach { m ->
                            YorozuyaChoiceChip(
                                label = m,
                                selected = localModel == m,
                                onClick = { localModel = m },
                            )
                        }
                    }
                }

                HorizontalDivider(color = extColors.hairline)
                val isPaddleSelected = ocrEngineType == LensOcrEngineType.PADDLE_PP_OCR_V5
                val isPaddleInstalled = ocrModelState is OcrModelInstallState.Installed
                val ocrSubtitle = when {
                    isPaddleSelected && isPaddleInstalled ->
                        "关闭时，选图将优先使用本机 PP-OCRv5 高精度离线提字，再交由纯文本小模型拆解。"
                    isPaddleSelected && ocrModelState is OcrModelInstallState.Downloading ->
                        "关闭时，正在后台下载 PP-OCRv5 高精度包（${(ocrModelState.progress * 100).toInt()}%），期间暂用内置轻量 OCR 离线提字。"
                    isPaddleSelected ->
                        "关闭时，默认优先走 PP-OCRv5 高精度离线提字（未下载前自动暂用内置轻量 OCR 兜底）。"
                    else ->
                        "关闭时，选图将使用当前全局配置的 ML Kit 内置轻量离线提字，再交由纯文本小模型拆解。"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("端侧模型支持直接识图", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
                        Text(
                            text = ocrSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    YorozuyaSwitch(checked = localVision, onCheckedChange = { localVision = it })
                }

                if (!localVision) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(extColors.detailCanvas)
                            .border(1.dp, extColors.hairline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            val statusColor = if (isPaddleSelected && isPaddleInstalled) {
                                extColors.success
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                            Text(
                                text = when {
                                    isPaddleSelected && isPaddleInstalled -> "端侧 OCR：PP-OCRv5 高精度 · 已就绪"
                                    isPaddleSelected && ocrModelState is OcrModelInstallState.Downloading ->
                                        "正在下载 PP-OCRv5 · ${(ocrModelState.progress * 100).toInt()}%"
                                    isPaddleSelected -> "端侧 OCR：PP-OCRv5 未下载（暂用轻量）"
                                    else -> "端侧 OCR：ML Kit 内置轻量"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = statusColor,
                            )
                            Text(
                                text = "与「设置 → 离线与端侧引擎」及屏幕翻译全局同步",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        when {
                            !isPaddleSelected -> {
                                YorozuyaGhostButton(
                                    text = "改用 PP-OCRv5",
                                    height = 28.dp,
                                    textColor = extColors.brandWarm,
                                    borderColor = extColors.brandWarm.copy(alpha = 0.4f),
                                    onClick = { onSelectOcrEngine(LensOcrEngineType.PADDLE_PP_OCR_V5) },
                                )
                            }
                            ocrModelState is OcrModelInstallState.Downloading -> {
                                YorozuyaGhostButton(
                                    text = "取消",
                                    height = 28.dp,
                                    onClick = onCancelPaddleOcrDownload,
                                )
                            }
                            !isPaddleInstalled -> {
                                YorozuyaGhostButton(
                                    text = "下载 (${OcrModelManager.APPROX_TOTAL_MB_TEXT})",
                                    icon = Icons.Outlined.Download,
                                    height = 28.dp,
                                    textColor = extColors.brandWarm,
                                    borderColor = extColors.brandWarm.copy(alpha = 0.4f),
                                    onClick = onDownloadPaddleOcr,
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "选择「设置」中已保存的接口，也可留空跟随全局默认。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    YorozuyaChoiceChip(
                        label = "跟随全局默认",
                        selected = selectedProviderId.isBlank(),
                        onClick = { selectedProviderId = "" },
                    )
                    providers.forEach { p ->
                        val tag = if (PocketToolAiAssistEngine.isLocalEndpoint(p.baseUrl)) " [本地]" else ""
                        YorozuyaChoiceChip(
                            label = "${p.name}$tag",
                            selected = selectedProviderId == p.id,
                            onClick = { selectedProviderId = p.id },
                        )
                    }
                }
                YorozuyaLabeledField(
                    label = "指定模型名（留空使用接口默认）",
                    value = modelOverride,
                    onValueChange = { modelOverride = it },
                    placeholder = "例如：gemini-2.5-flash / gpt-4o-mini",
                    singleLine = true,
                )
            }
        }
    }
}
