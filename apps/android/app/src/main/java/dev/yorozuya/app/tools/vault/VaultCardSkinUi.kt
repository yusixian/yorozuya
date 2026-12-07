package dev.yorozuya.app.tools.vault

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.tools.pocket.AssistFieldSchema
import dev.yorozuya.app.tools.pocket.PocketToolAiAssistCard
import dev.yorozuya.app.tools.pocket.ToolAssistRuntime
import dev.yorozuya.app.ui.components.YorozuyaChoiceChip
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaLabeledField
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ResolvedCardVisual(
    val bgStart: Color,
    val bgEnd: Color,
    val stripe: Color,
    val fg: Color,
    val badge: Color,
    val border: Color,
    val isPhotoCover: Boolean,
    val svgViewBox: Float = 100f,
    val svgLayers: List<VaultSvgPathLayer> = emptyList(),
)

private fun parseColorOr(hex: String, fallback: Color): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(fallback)

@Composable
private fun resolveCardVisual(item: VaultDocumentItem): ResolvedCardVisual {
    val extColors = LocalYorozuyaColors.current
    val custom = item.customSkin
    if (custom != null) {
        val bgStart = parseColorOr(custom.bgStartHex, Color(0xFF27231F))
        val bgEnd = parseColorOr(custom.bgEndHex, bgStart)
        val stripe = parseColorOr(custom.stripeHex, extColors.brandWarm)
        val fg = parseColorOr(custom.fgHex, Color(0xFFF4EFE6))
        val badge = parseColorOr(custom.badgeHex, stripe)
        return ResolvedCardVisual(
            bgStart = bgStart,
            bgEnd = bgEnd,
            stripe = stripe,
            fg = fg,
            badge = badge,
            border = stripe.copy(alpha = 0.28f),
            isPhotoCover = false,
            svgViewBox = custom.svgViewBoxSize.coerceIn(24f, 512f),
            svgLayers = custom.svgLayers,
        )
    }

    return when (item.cardTheme) {
        VaultCardTheme.PASSPORT -> ResolvedCardVisual(
            bgStart = Color(0xFF62252E),
            bgEnd = Color(0xFF3E151B),
            stripe = Color(0xFFE2B47E),
            fg = Color(0xFFFAF3E8),
            badge = Color(0xFFF1D3A2),
            border = Color(0x42F1D3A2),
            isPhotoCover = false,
        )
        VaultCardTheme.ZAIRYU -> ResolvedCardVisual(
            bgStart = Color(0xFFF4EFE6),
            bgEnd = Color(0xFFECE5D8),
            stripe = Color(0xFF476A7C),
            fg = Color(0xFF191714),
            badge = Color(0xFF355666),
            border = Color(0x18000000),
            isPhotoCover = false,
        )
        VaultCardTheme.HOKEN -> ResolvedCardVisual(
            bgStart = Color(0xFFE8EFEA),
            bgEnd = Color(0xFFDDE7E0),
            stripe = Color(0xFF4F7A65),
            fg = Color(0xFF17201A),
            badge = Color(0xFF2E5B45),
            border = Color(0x18000000),
            isPhotoCover = false,
        )
        VaultCardTheme.MYNUMBER -> ResolvedCardVisual(
            bgStart = Color(0xFFF5EAEC),
            bgEnd = Color(0xFFECDEE1),
            stripe = Color(0xFFB87B87),
            fg = Color(0xFF23191B),
            badge = Color(0xFF8A4D5A),
            border = Color(0x18000000),
            isPhotoCover = false,
        )
        VaultCardTheme.DARK_FOLIO -> ResolvedCardVisual(
            bgStart = Color(0xFF27231F),
            bgEnd = Color(0xFF1B1815),
            stripe = extColors.brandWarm,
            fg = Color(0xFFF4EFE6),
            badge = extColors.brandWarm,
            border = Color(0x1AFFFFFF),
            isPhotoCover = false,
        )
        VaultCardTheme.PHOTO_COVER -> ResolvedCardVisual(
            bgStart = Color(0xFF253442),
            bgEnd = Color(0xFF172029),
            stripe = Color(0xFF88B397),
            fg = Color(0xFFF4EFE6),
            badge = Color(0xFFA6D1B5),
            border = Color(0x24FFFFFF),
            isPhotoCover = true,
        )
    }
}

fun vaultThemeSwatchColor(theme: VaultCardTheme): Color = when (theme) {
    VaultCardTheme.PASSPORT -> Color(0xFF62252E)
    VaultCardTheme.ZAIRYU -> Color(0xFFF4EFE6)
    VaultCardTheme.HOKEN -> Color(0xFF5A8C6F)
    VaultCardTheme.MYNUMBER -> Color(0xFFD9A8B2)
    VaultCardTheme.DARK_FOLIO -> Color(0xFF27231F)
    VaultCardTheme.PHOTO_COVER -> Color(0xFF3A4E60)
}

@Composable
fun VaultCardFace(
    item: VaultDocumentItem,
    vaultStore: DocumentVaultStore?,
    modifier: Modifier = Modifier,
) {
    val visual = resolveCardVisual(item)
    val expiry = remember(item.expiryDate) { DocumentVaultEngine.computeExpiryInfo(item.expiryDate) }

    val parsedPaths = remember(visual.svgLayers) {
        visual.svgLayers.mapNotNull { layer ->
            runCatching {
                val path = PathParser().parsePathString(layer.pathData).toPath()
                Triple(path, layer, parseColorOr(layer.colorHex, visual.badge))
            }.getOrNull()
        }
    }

    var coverThumb by remember(item.id, item.pages.firstOrNull()?.relativePath, visual.isPhotoCover) {
        mutableStateOf<ImageBitmap?>(null)
    }
    LaunchedEffect(item.id, item.pages.firstOrNull()?.relativePath, visual.isPhotoCover) {
        if (!visual.isPhotoCover || vaultStore == null) {
            coverThumb = null
            return@LaunchedEffect
        }
        val firstImage = item.pages.firstOrNull { it.mimeType.startsWith("image/") }
        if (firstImage == null) {
            coverThumb = null
            return@LaunchedEffect
        }
        coverThumb = withContext(Dispatchers.IO) {
            runCatching {
                val file = vaultStore.resolvePageFile(firstImage)
                if (!file.exists()) return@runCatching null
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(17.dp),
        color = visual.bgStart,
        border = BorderStroke(1.dp, visual.border),
        shadowElevation = 6.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(listOf(visual.bgStart, visual.bgEnd))),
        ) {
            // 原生 Compose Canvas 渲染 AI 定制的矢量小 SVG 水印
            if (parsedPaths.isNotEmpty()) {
                Canvas(
                    modifier = Modifier
                        .size(116.dp)
                        .align(Alignment.BottomEnd)
                        .padding(end = 10.dp, bottom = 8.dp),
                ) {
                    val scaleFactor = minOf(size.width, size.height) / visual.svgViewBox
                    scale(scale = scaleFactor, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                        parsedPaths.forEach { (path: Path, layer: VaultSvgPathLayer, color: Color) ->
                            val drawColor = color.copy(alpha = layer.alpha.coerceIn(0.08f, 0.30f))
                            if (layer.style == "fill") {
                                drawPath(path = path, color = drawColor, style = Fill)
                            } else {
                                drawPath(
                                    path = path,
                                    color = drawColor,
                                    style = Stroke(
                                        width = layer.strokeWidth.coerceIn(0.8f, 6f),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            // 原图封面模式：右侧展示第一页原图缩略
            if (visual.isPhotoCover && coverThumb != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 16.dp, top = 6.dp)
                        .size(width = 64.dp, height = 84.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .border(1.5.dp, Color(0xAAFAF3E8), RoundedCornerShape(9.dp)),
                ) {
                    Image(
                        bitmap = coverThumb!!,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(visual.stripe),
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            start = 18.dp,
                            end = if (visual.isPhotoCover && coverThumb != null) 92.dp else 18.dp,
                            top = 14.dp,
                            bottom = 14.dp,
                        ),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = item.eyebrow.ifBlank { item.customSkin?.eyebrow.orEmpty() }.ifBlank { item.title },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.6.sp,
                            ),
                            color = visual.fg.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = expiry?.badgeText ?: if (item.isSample) "示例" else "${item.pages.size} 页",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = visual.badge,
                            maxLines = 1,
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = visual.fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (item.codeNumber.isNotBlank()) {
                            Text(
                                text = item.codeNumber,
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                color = visual.fg.copy(alpha = 0.64f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = item.subtitle.ifBlank { "本机原件" },
                            style = MaterialTheme.typography.labelSmall,
                            color = visual.fg.copy(alpha = 0.64f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (item.expiryDate.isNotBlank()) {
                            Text(
                                text = item.expiryDate,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = visual.fg.copy(alpha = 0.74f),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 详情页卡面预览下方的一行快捷换肤条：6 个内置色点 + 「AI 定制」入口。
 */
@Composable
fun VaultInlineStyleBar(
    item: VaultDocumentItem,
    onSelectTheme: (VaultCardTheme) -> Unit,
    onOpenAiStudio: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = extColors.cardSurface,
        border = BorderStroke(1.dp, extColors.hairline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VaultCardTheme.entries.forEach { theme ->
                    val selected = item.customSkin == null && item.cardTheme == theme
                    val swatchColor = vaultThemeSwatchColor(theme)
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else Color(0x33FFFFFF),
                                shape = CircleShape,
                            )
                            .yorozuyaClickable(pressedScale = 0.9f, haptic = true) {
                                onSelectTheme(theme)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (theme == VaultCardTheme.PHOTO_COVER) {
                            Icon(
                                imageVector = Icons.Outlined.Image,
                                contentDescription = theme.label,
                                tint = Color(0xFFF4EFE6),
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(extColors.brandWarm.copy(alpha = 0.14f))
                    .border(1.dp, extColors.brandWarm.copy(alpha = 0.40f), RoundedCornerShape(999.dp))
                    .yorozuyaClickable(pressedScale = 0.96f, haptic = true, onClick = onOpenAiStudio)
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = extColors.brandWarm,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = if (item.customSkin != null) item.customSkin.skinName.take(8) else "AI 定制",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = extColors.brandWarm,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 详情页右上角「编辑」弹窗：修改名称、眉标、编号、有效期、类型与皮肤。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VaultEditItemDialog(
    item: VaultDocumentItem,
    vaultStore: DocumentVaultStore,
    assistRuntime: ToolAssistRuntime? = null,
    onDismiss: () -> Unit,
    onOpenAiStudio: () -> Unit,
    onSave: (
        kind: VaultItemKind,
        title: String,
        eyebrow: String,
        subtitle: String,
        codeNumber: String,
        expiryDate: String,
        cardTheme: VaultCardTheme,
        customSkin: VaultCustomSkin?,
    ) -> Unit,
) {
    var kind by remember(item.id) { mutableStateOf(item.kind) }
    var title by remember(item.id) { mutableStateOf(item.title) }
    var eyebrow by remember(item.id) { mutableStateOf(item.eyebrow) }
    var subtitle by remember(item.id) { mutableStateOf(item.subtitle) }
    var codeNumber by remember(item.id) { mutableStateOf(item.codeNumber) }
    var expiryDate by remember(item.id) { mutableStateOf(item.expiryDate) }
    var cardTheme by remember(item.id) { mutableStateOf(item.cardTheme) }
    var customSkin by remember(item.id) { mutableStateOf(item.customSkin) }

    val previewItem = remember(kind, title, eyebrow, subtitle, codeNumber, expiryDate, cardTheme, customSkin) {
        item.copy(
            kind = kind,
            title = title.ifBlank { item.title },
            eyebrow = eyebrow,
            subtitle = subtitle,
            codeNumber = codeNumber,
            expiryDate = expiryDate,
            cardTheme = cardTheme,
            customSkin = customSkin,
        )
    }

    YorozuyaDialog(
        title = "编辑证件",
        maxWidth = 440.dp,
        onDismissRequest = onDismiss,
        headerAction = {
            YorozuyaGhostButton(
                text = "AI 定制",
                icon = Icons.Outlined.AutoAwesome,
                height = 28.dp,
                onClick = {
                    onDismiss()
                    onOpenAiStudio()
                },
            )
        },
        actions = {
            YorozuyaGhostButton(text = "取消", height = 36.dp, onClick = onDismiss)
            YorozuyaIvoryButton(
                text = "保存",
                height = 36.dp,
                enabled = title.trim().isNotEmpty(),
                onClick = {
                    onSave(kind, title, eyebrow, subtitle, codeNumber, expiryDate, cardTheme, customSkin)
                },
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (assistRuntime != null) {
                val editVaultFields = remember(kind, title, eyebrow, codeNumber, expiryDate, subtitle) {
                    listOf(
                        AssistFieldSchema(
                            key = "kind",
                            label = "类别",
                            currentValue = kind.label,
                            options = VaultItemKind.entries.map { it.label },
                        ),
                        AssistFieldSchema("title", "名称", title, "如：护照 / 在留卡"),
                        AssistFieldSchema("eyebrow", "眉标", eyebrow, "如：PASSPORT · 旅券"),
                        AssistFieldSchema("codeNumber", "编号", codeNumber, "证件号或关键编号"),
                        AssistFieldSchema("expiryDate", "有效期", expiryDate, "统一格式 YYYY-MM-DD"),
                        AssistFieldSchema("subtitle", "副标题", subtitle, "补充说明，如发证机构或备注"),
                    )
                }
                PocketToolAiAssistCard(
                    toolTitle = "编辑证件 · ${item.title}",
                    fields = editVaultFields,
                    runtime = assistRuntime,
                    placeholder = "粘贴证件信息或选照片自动更新名称、编号与有效期…",
                    sensitiveLocalHint = true,
                    showReviewButton = false,
                    onApplyPatches = { patches ->
                        patches["kind"]?.let { label ->
                            VaultItemKind.entries.firstOrNull { it.label == label }?.let { kind = it }
                        }
                        patches["title"]?.let { title = it }
                        patches["eyebrow"]?.let { eyebrow = it }
                        patches["codeNumber"]?.let { codeNumber = it }
                        patches["expiryDate"]?.let { expiryDate = it }
                        patches["subtitle"]?.let { subtitle = it }
                    },
                )
            }
            if (kind == VaultItemKind.CARD) {
                VaultCardFace(
                    item = previewItem,
                    vaultStore = vaultStore,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp),
                )
            }

            YorozuyaSegmentedBar(
                options = listOf("证件卡", "重要文件"),
                selectedIndex = if (kind == VaultItemKind.CARD) 0 else 1,
                onSelect = { idx -> kind = if (idx == 0) VaultItemKind.CARD else VaultItemKind.FILE },
            )

            if (kind == VaultItemKind.CARD) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    VaultCardTheme.entries.forEach { t ->
                        YorozuyaChoiceChip(
                            label = t.label,
                            selected = customSkin == null && cardTheme == t,
                            onClick = {
                                cardTheme = t
                                customSkin = null
                            },
                        )
                    }
                }
            }

            YorozuyaLabeledField(
                label = "名称",
                value = title,
                onValueChange = { title = it },
                placeholder = "如：护照、在留卡",
                singleLine = true,
            )
            YorozuyaLabeledField(
                label = "眉标",
                value = eyebrow,
                onValueChange = { eyebrow = it },
                placeholder = "如：PASSPORT · 旅券",
                singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(modifier = Modifier.weight(1f)) {
                    YorozuyaLabeledField(
                        label = "编号",
                        value = codeNumber,
                        onValueChange = { codeNumber = it },
                        placeholder = "选填",
                        singleLine = true,
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    YorozuyaLabeledField(
                        label = "有效期",
                        value = expiryDate,
                        onValueChange = { expiryDate = it },
                        placeholder = "YYYY-MM-DD",
                        singleLine = true,
                    )
                }
            }
            YorozuyaLabeledField(
                label = "副标题",
                value = subtitle,
                onValueChange = { subtitle = it },
                placeholder = "选填",
                singleLine = true,
            )
        }
    }
}

/**
 * AI 定制专属卡面弹窗：生成自定义双色渐变 + 矢量小 SVG 水印，支持独立配置专用模型。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VaultAiSkinStudioDialog(
    item: VaultDocumentItem,
    vaultStore: DocumentVaultStore,
    assistRuntime: ToolAssistRuntime?,
    skinProviderId: String,
    skinModelOverride: String,
    onSaveModelConfig: (providerId: String, modelOverride: String) -> Unit,
    onApplySkin: (VaultCustomSkin) -> Unit,
    onResetBuiltin: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    var draftSkin by remember(item.id) { mutableStateOf(item.customSkin) }
    var styleHint by remember { mutableStateOf("") }
    var generating by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showModelConfig by remember { mutableStateOf(false) }

    var editingProviderId by remember(skinProviderId) { mutableStateOf(skinProviderId) }
    var editingModelOverride by remember(skinModelOverride) { mutableStateOf(skinModelOverride) }

    val providers = assistRuntime?.providers.orEmpty()
    val activeProvider = providers.firstOrNull { it.id == editingProviderId && editingProviderId.isNotBlank() }
        ?: providers.firstOrNull { it.isDefault }
        ?: providers.firstOrNull()
    val activeModelLabel = editingModelOverride.trim().ifBlank { activeProvider?.defaultModel.orEmpty() }
        .ifBlank { "默认模型" }

    val previewItem = remember(item, draftSkin) {
        item.copy(
            customSkin = draftSkin,
            eyebrow = draftSkin?.eyebrow?.takeIf { it.isNotBlank() } ?: item.eyebrow,
        )
    }

    fun triggerGenerate() {
        val rt = assistRuntime
        if (rt == null) {
            errorMsg = "未配置 AI 接口"
            return
        }
        generating = true
        errorMsg = null
        scope.launch {
            val (sys, usr) = DocumentVaultEngine.buildCustomSkinPrompts(item, styleHint)
            val res = rt.onAskAiWithOverride(
                editingProviderId,
                editingModelOverride,
                "vault_skin",
                sys,
                usr,
                emptyList(),
            )
            res.fold(
                onSuccess = { raw ->
                    val parsed = DocumentVaultEngine.parseCustomSkinResponse(raw)
                    if (parsed != null) {
                        draftSkin = parsed
                    } else {
                        errorMsg = "生成格式解析失败，请重试"
                    }
                },
                onFailure = { e ->
                    errorMsg = e.message ?: "生成失败"
                },
            )
            generating = false
        }
    }

    YorozuyaDialog(
        title = "AI 定制卡面",
        maxWidth = 440.dp,
        onDismissRequest = onDismiss,
        headerAction = {
            YorozuyaGhostButton(
                text = activeModelLabel.take(18),
                height = 28.dp,
                onClick = { showModelConfig = !showModelConfig },
            )
        },
        actions = {
            if (item.customSkin != null) {
                YorozuyaGhostButton(
                    text = "恢复内置",
                    height = 36.dp,
                    onClick = {
                        onResetBuiltin()
                        onDismiss()
                    },
                )
            } else {
                YorozuyaGhostButton(text = "取消", height = 36.dp, onClick = onDismiss)
            }
            YorozuyaIvoryButton(
                text = if (draftSkin != null) "应用皮肤" else "开始生成",
                height = 36.dp,
                enabled = !generating,
                onClick = {
                    val ready = draftSkin
                    if (ready != null) {
                        onApplySkin(ready)
                        Toast.makeText(context, "已应用「${ready.skinName}」", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    } else {
                        triggerGenerate()
                    }
                },
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            VaultCardFace(
                item = previewItem,
                vaultStore = vaultStore,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp),
            )

            if (draftSkin != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = extColors.brandWarm.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.36f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = draftSkin!!.skinName,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                color = extColors.brandWarm,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${draftSkin!!.svgLayers.size} 层矢量纹 · ${draftSkin!!.bgStartHex}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        YorozuyaGhostButton(
                            text = if (generating) "生成中..." else "换个灵感",
                            icon = Icons.Outlined.Refresh,
                            height = 28.dp,
                            enabled = !generating,
                            onClick = { triggerGenerate() },
                        )
                    }
                }
            } else if (generating) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = extColors.brandWarm,
                    )
                    Text(
                        text = "正在创作配色与小 SVG…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (errorMsg != null) {
                Text(
                    text = errorMsg!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            YorozuyaLabeledField(
                label = "风格提示（选填）",
                value = styleHint,
                onValueChange = { styleHint = it },
                placeholder = "如：暗夜烫金、樱花手账感、小猫元素",
                singleLine = true,
            )

            // 可展开的皮肤专用模型独立配置
            if (showModelConfig) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = extColors.recessedSurface,
                    border = BorderStroke(1.dp, extColors.hairline),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Text(
                            text = "皮肤专用模型",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        if (providers.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                YorozuyaChoiceChip(
                                    label = "跟随默认",
                                    selected = editingProviderId.isBlank(),
                                    onClick = {
                                        editingProviderId = ""
                                        onSaveModelConfig("", editingModelOverride)
                                    },
                                )
                                providers.forEach { p ->
                                    YorozuyaChoiceChip(
                                        label = p.name,
                                        selected = editingProviderId == p.id,
                                        onClick = {
                                            editingProviderId = p.id
                                            onSaveModelConfig(p.id, editingModelOverride)
                                        },
                                    )
                                }
                            }
                        }
                        YorozuyaTextField(
                            value = editingModelOverride,
                            onValueChange = {
                                editingModelOverride = it
                                onSaveModelConfig(editingProviderId, it)
                            },
                            placeholder = "模型覆写（留空使用接口默认）",
                        )
                    }
                }
            }
        }
    }
}
