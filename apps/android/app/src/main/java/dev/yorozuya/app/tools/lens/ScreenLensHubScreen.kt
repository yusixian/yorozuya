package dev.yorozuya.app.tools.lens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.nl.translate.TranslateLanguage
import dev.yorozuya.app.core.di.AppContainer
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.translate.OfflinePackStatus
import dev.yorozuya.app.ui.components.ProviderModelPickerDialog
import dev.yorozuya.app.ui.components.YorozuyaCard
import dev.yorozuya.app.ui.components.YorozuyaChoiceChip
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaGhostIconButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaMotion
import dev.yorozuya.app.ui.components.YorozuyaSectionLabel
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import dev.yorozuya.app.ui.components.YorozuyaSwitch
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import kotlinx.coroutines.launch

/**
 * 屏幕翻译控制中心（宽屏双栏 / 窄屏单栏，支持本地优先、离线包管理、独立模型接口与全量悬浮球外观配置）。
 */
@Composable
fun ScreenLensHubScreen(
    container: AppContainer,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val config by container.screenLensPreferences.configFlow.collectAsState(initial = ScreenLensConfig())
    val runtime by ScreenLensRuntime.state.collectAsState()
    val packStatus by container.localTranslateEngine.packStatus.collectAsState()
    val ocrModelState by container.ocrModelManager.state.collectAsState()
    val providers by container.repository.observeProviders().collectAsState(initial = emptyList())

    var editingModel by remember(config.fastModelOverride) { mutableStateOf(config.fastModelOverride) }
    var showPermissionGuideDialog by remember { mutableStateOf(false) }
    var showModelPickerDialog by remember { mutableStateOf(false) }
    var cacheCount by remember { mutableIntStateOf(container.screenTranslationEngine.cacheSize()) }

    val hasCaptureChannel = runtime.accessibilityConnected || runtime.projectionActive
    val isReadyToUse = runtime.canShowFloating && hasCaptureChannel

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                ScreenLensRuntime.refreshPermissions(context)
                cacheCount = container.screenTranslationEngine.cacheSize()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        ScreenLensRuntime.refreshPermissions(context)
        container.localTranslateEngine.refreshDownloadedModels()
        container.ocrModelManager.refreshState()
    }

    fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openAppDetailsForRestrictedSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun updateCfg(transform: (ScreenLensConfig) -> ScreenLensConfig) {
        scope.launch { container.screenLensPreferences.update(transform) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // 顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                YorozuyaGhostIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    onClick = onBack,
                )
                Text(
                    text = "屏幕翻译",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }

            val statusColor by animateColorAsState(
                targetValue = if (runtime.floatingVisible) extColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = tween(180),
                label = "lensStatusColor",
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .border(1.dp, statusColor.copy(alpha = 0.28f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusColor),
                )
                Text(
                    text = if (runtime.floatingVisible) "已开启" else "未启动",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = statusColor,
                    maxLines = 1,
                )
            }
        }
        HorizontalDivider(color = extColors.hairline)

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val isWide = maxWidth >= 560.dp

            val leftContent: @Composable () -> Unit = {
                LensHeroControlCard(
                    config = config,
                    runtime = runtime,
                    isReadyToUse = isReadyToUse,
                    onCycleSource = {
                        val nextSrc = when (config.sourceLanguage) {
                            "auto" -> "ja"
                            "ja" -> "en"
                            "en" -> "ko"
                            else -> "auto"
                        }
                        updateCfg { it.copy(sourceLanguage = nextSrc) }
                    },
                    onCycleTarget = {
                        val nextTarget = when (config.targetLanguage) {
                            "zh-Hans" -> "ja"
                            "ja" -> "en"
                            else -> "zh-Hans"
                        }
                        updateCfg { it.copy(targetLanguage = nextTarget) }
                    },
                    onPrimaryAction = {
                        when {
                            runtime.floatingVisible -> FloatingLensController.hide(context, keepNotification = false)
                            isReadyToUse -> FloatingLensController.show(context)
                            runtime.accessibilityEnabledInSystem && !runtime.accessibilityConnected -> {
                                Toast.makeText(context, "无障碍被系统暂停，重开开关即可恢复", Toast.LENGTH_SHORT).show()
                                openAccessibilitySettings()
                            }
                            else -> showPermissionGuideDialog = true
                        }
                    },
                )

                ScreenLensPermissionSection(
                    runtime = runtime,
                    onOpenOverlay = ::openOverlaySettings,
                    onOpenAccessibility = ::openAccessibilitySettings,
                    onOpenRestricted = ::openAppDetailsForRestrictedSettings,
                    onOpenGuideDialog = { showPermissionGuideDialog = true },
                    onToggleProjection = {
                        if (runtime.projectionActive) {
                            ScreenProjectionService.stop(context)
                        } else {
                            ScreenCaptureProxyActivity.launch(context)
                        }
                    },
                )
            }

            val rightContent: @Composable () -> Unit = {
                LensSettingsBlocks(
                    config = config,
                    packStatus = packStatus,
                    providers = providers,
                    editingModel = editingModel,
                    cacheCount = cacheCount,
                    onEditingModelChange = { editingModel = it },
                    onSaveModel = {
                        updateCfg { it.copy(fastModelOverride = editingModel.trim()) }
                        Toast.makeText(context, "已保存快速翻译模型", Toast.LENGTH_SHORT).show()
                    },
                    onOpenModelPicker = { showModelPickerDialog = true },
                    onUpdateConfig = ::updateCfg,
                    onDownloadPack = { langCode ->
                        scope.launch {
                            val res = container.localTranslateEngine.ensureLanguagePack(langCode)
                            if (res.isFailure) {
                                Toast.makeText(context, "下载失败：${res.exceptionOrNull()?.message}", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "离线语言包已就绪", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onDeletePack = { langCode ->
                        scope.launch {
                            container.localTranslateEngine.deleteLanguagePack(langCode)
                            Toast.makeText(context, "已移除离线语言包", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onClearCache = {
                        container.screenTranslationEngine.clearCache()
                        cacheCount = 0
                        Toast.makeText(context, "已清空本地翻译缓存", Toast.LENGTH_SHORT).show()
                    },
                    ocrModelState = ocrModelState,
                    onDownloadPaddleOcr = {
                        container.ocrModelManager.download {
                            scope.launch {
                                Toast.makeText(context, "PP-OCRv5 高精度识字包已就绪", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onCancelPaddleOcrDownload = {
                        container.ocrModelManager.cancelDownload()
                    },
                    onDeletePaddleOcr = {
                        scope.launch { container.paddleOcrEngine.reset() }
                        container.ocrModelManager.deleteModel {
                            scope.launch {
                                Toast.makeText(context, "已移除 PP-OCRv5 识字包", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                )
            }

            if (isWide) {
                dev.yorozuya.app.ui.components.YorozuyaResizableSplitPane(
                    paneKey = "lens_hub",
                    defaultWidthDp = 304.dp,
                    minWidthDp = 224.dp,
                    maxWidthDp = 380.dp,
                    maxWidthFraction = 0.50f,
                    collapseThresholdDp = 152.dp,
                    collapsedWidthDp = 0.dp,
                    collapseLabel = "松手收起控制栏",
                    leftContent = { _ ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            leftContent()
                        }
                    },
                    rightContent = { isCollapsed, onExpand ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(extColors.detailCanvas)
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (isCollapsed) {
                                dev.yorozuya.app.ui.components.YorozuyaExpandPaneChip(
                                    label = "屏幕翻译",
                                    onClick = onExpand,
                                )
                            }
                            rightContent()
                        }
                    },
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    leftContent()
                    rightContent()
                }
            }
        }
    }

    if (showPermissionGuideDialog) {
        ScreenLensPermissionGuideDialog(
            runtime = runtime,
            onOpenOverlay = { openOverlaySettings() },
            onOpenAppInfo = { openAppDetailsForRestrictedSettings() },
            onOpenAccessibility = { openAccessibilitySettings() },
            onStartProjection = {
                showPermissionGuideDialog = false
                ScreenCaptureProxyActivity.launch(context)
            },
            onDismiss = { showPermissionGuideDialog = false },
        )
    }

    if (showModelPickerDialog) {
        ProviderModelPickerDialog(
            title = "屏幕翻译接口与模型",
            providers = providers,
            modelCatalog = container.providerModelCatalog,
            initialProviderId = config.providerIdOverride,
            initialModelOverride = config.fastModelOverride,
            allowFollowDefaultProvider = true,
            onDismiss = { showModelPickerDialog = false },
            onConfirm = { pid, model ->
                editingModel = model
                updateCfg { it.copy(providerIdOverride = pid, fastModelOverride = model) }
                Toast.makeText(
                    context,
                    if (model.isBlank()) "已切回接口默认模型" else "已切换屏幕翻译模型：$model",
                    Toast.LENGTH_SHORT,
                ).show()
            },
        )
    }
}

@Composable
private fun LensHeroControlCard(
    config: ScreenLensConfig,
    runtime: ScreenLensRuntimeState,
    isReadyToUse: Boolean,
    onCycleSource: () -> Unit,
    onCycleTarget: () -> Unit,
    onPrimaryAction: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = extColors.cardSurface,
        border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.28f)),
    ) {
        Column(
            modifier = Modifier.padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFFE7BA85), Color(0xFFB87A4B)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CenterFocusWeak,
                        contentDescription = null,
                        tint = Color(0xFF161412),
                        modifier = Modifier.size(21.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "悬浮球译屏",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = "${config.translationMode.shortLabel} · ${runtime.activeChannelSummary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(extColors.recessedSurface)
                    .border(1.dp, extColors.hairline, RoundedCornerShape(11.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = when (config.sourceLanguage) {
                        "ja" -> "日语"
                        "en" -> "英语"
                        "ko" -> "韩语"
                        else -> "自动检测"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .yorozuyaClickable(pressedScale = 0.96f, haptic = true, onClick = onCycleSource)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(extColors.brandWarm.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                        contentDescription = null,
                        tint = extColors.brandWarm,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    text = when (config.targetLanguage) {
                        "ja" -> "日本語"
                        "en" -> "English"
                        else -> "简体中文"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .yorozuyaClickable(pressedScale = 0.96f, haptic = true, onClick = onCycleTarget)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }

            YorozuyaIvoryButton(
                text = when {
                    runtime.floatingVisible -> "收起悬浮球"
                    isReadyToUse -> "显示悬浮球"
                    runtime.accessibilityEnabledInSystem && !runtime.accessibilityConnected -> "重连无障碍"
                    else -> "开启权限"
                },
                icon = if (isReadyToUse || runtime.floatingVisible) Icons.Outlined.AutoAwesome else Icons.AutoMirrored.Outlined.HelpOutline,
                pill = false,
                height = 42.dp,
                modifier = Modifier.fillMaxWidth(),
                onClick = onPrimaryAction,
            )

            if (!isReadyToUse) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = "需先开启下方权限",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LensSettingsBlocks(
    config: ScreenLensConfig,
    packStatus: OfflinePackStatus,
    providers: List<ProviderProfile>,
    editingModel: String,
    cacheCount: Int,
    onEditingModelChange: (String) -> Unit,
    onSaveModel: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onUpdateConfig: ((ScreenLensConfig) -> ScreenLensConfig) -> Unit,
    onDownloadPack: (String) -> Unit,
    onDeletePack: (String) -> Unit,
    onClearCache: () -> Unit,
    ocrModelState: OcrModelInstallState = OcrModelInstallState.NotInstalled,
    onDownloadPaddleOcr: () -> Unit = {},
    onCancelPaddleOcrDownload: () -> Unit = {},
    onDeletePaddleOcr: () -> Unit = {},
) {
    val extColors = LocalYorozuyaColors.current
    val defaultProvider = remember(providers) { providers.firstOrNull { it.isDefault } ?: providers.firstOrNull() }
    val selectedProvider = remember(providers, config.providerIdOverride) {
        providers.firstOrNull { it.id == config.providerIdOverride }
    }

    // 1. 翻译引擎与本地优先策略
    YorozuyaSectionLabel("翻译引擎")
    YorozuyaCard(padding = 14.dp) {
        val modes = LensTranslationMode.entries
        YorozuyaSegmentedBar(
            options = modes.map { it.shortLabel },
            selectedIndex = modes.indexOf(config.translationMode).coerceAtLeast(0),
            onSelect = { idx -> onUpdateConfig { it.copy(translationMode = modes[idx]) } },
        )
        Text(
            text = config.translationMode.summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider(color = extColors.hairline)

        Text(
            text = "离线语言包",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        val offlinePacks = listOf(
            Triple(TranslateLanguage.JAPANESE, "日语 (JA)", "约 30 MB"),
            Triple(TranslateLanguage.CHINESE, "中文 (ZH)", "约 30 MB"),
            Triple(TranslateLanguage.ENGLISH, "英语 (EN)", "约 30 MB"),
        )
        offlinePacks.forEachIndexed { idx, (code, title, sub) ->
            if (idx > 0) HorizontalDivider(color = extColors.hairline)
            val downloaded = code in packStatus.downloadedLanguages
            val downloading = code in packStatus.downloadingLanguages
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (downloaded) "已就绪" else sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (downloaded) extColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when {
                    downloading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 1.8.dp,
                                color = extColors.brandWarm,
                            )
                            Text("下载中", style = MaterialTheme.typography.labelSmall, color = extColors.brandWarm)
                        }
                    }
                    downloaded -> {
                        YorozuyaGhostButton(
                            text = "移除",
                            icon = Icons.Outlined.DeleteOutline,
                            height = 30.dp,
                            onClick = { onDeletePack(code) },
                        )
                    }
                    else -> {
                        YorozuyaGhostButton(
                            text = "下载",
                            icon = Icons.Outlined.Download,
                            height = 30.dp,
                            onClick = { onDownloadPack(code) },
                        )
                    }
                }
            }
        }
    }

    // 1.5 识图精度与精读提示词
    var showDeepReadPromptDialog by remember { mutableStateOf(false) }
    var promptDraft by remember(config.deepReadSystemPrompt) {
        mutableStateOf(
            config.deepReadSystemPrompt.ifBlank { ScreenTranslationEngine.DEFAULT_DEEP_READ_SYSTEM_PROMPT },
        )
    }

    YorozuyaSectionLabel("识图与精读")
    YorozuyaCard(padding = 14.dp) {
        Text(
            text = "端侧识字引擎（OCR）",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )

        // 方案 A：引擎与模型包一体化卡片（同源离线语音模型选型）
        val isPaddleSelected = config.ocrEngineType == LensOcrEngineType.PADDLE_PP_OCR_V5
        val isPaddleInstalled = ocrModelState is OcrModelInstallState.Installed

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 选项 1：PP-OCRv5 高精度引擎（默认推荐）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(13.dp))
                    .background(
                        if (isPaddleSelected) extColors.brandWarm.copy(alpha = 0.08f)
                        else extColors.detailCanvas,
                    )
                    .border(
                        width = if (isPaddleSelected) 1.2.dp else 1.dp,
                        color = if (isPaddleSelected) extColors.brandWarm.copy(alpha = 0.48f) else extColors.hairline,
                        shape = RoundedCornerShape(13.dp),
                    )
                    .yorozuyaClickable(pressedScale = 0.99f, haptic = true) {
                        onUpdateConfig { it.copy(ocrEngineType = LensOcrEngineType.PADDLE_PP_OCR_V5) }
                    }
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OcrEngineRadioDot(selected = isPaddleSelected, activeColor = extColors.brandWarm)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "PP-OCRv5 高精度",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                            OcrEnginePill(
                                text = "推荐",
                                fg = extColors.brandWarm,
                                bg = extColors.brandWarm.copy(alpha = 0.14f),
                            )
                            if (isPaddleInstalled) {
                                OcrEnginePill(
                                    text = "已就绪",
                                    fg = extColors.success,
                                    bg = extColors.success.copy(alpha = 0.14f),
                                )
                            }
                        }
                        Text(
                            text = "针对屏幕机器字、UI 按钮、暗底白字与密排小字优化，日 / 中 / 英混排一次精准召回。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 内嵌模型包下载/状态条
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, extColors.hairline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = when (ocrModelState) {
                                    is OcrModelInstallState.Installed -> "离线识字包已就绪 · ${String.format(java.util.Locale.US, "%.1f", ocrModelState.sizeBytes / (1024f * 1024f))} MB"
                                    is OcrModelInstallState.Downloading -> "正在下载 ${ocrModelState.stepLabel} · ${(ocrModelState.progress * 100).toInt()}%"
                                    is OcrModelInstallState.Error -> "下载失败，请重试"
                                    OcrModelInstallState.NotInstalled -> "离线识字包 · 约 ${OcrModelManager.APPROX_TOTAL_MB_TEXT}"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isPaddleInstalled) extColors.success else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                            Text(
                                text = when (ocrModelState) {
                                    is OcrModelInstallState.Installed -> "DBNet 检测 + 多语种识别 · 本地离线运行"
                                    is OcrModelInstallState.Downloading -> {
                                        val dlMb = ocrModelState.downloadedBytes / (1024f * 1024f)
                                        val totMb = ocrModelState.totalBytes / (1024f * 1024f)
                                        "已下载 ${String.format(java.util.Locale.US, "%.1f", dlMb)} / ${String.format(java.util.Locale.US, "%.1f", totMb)} MB"
                                    }
                                    is OcrModelInstallState.Error -> ocrModelState.message
                                    OcrModelInstallState.NotInstalled -> "按需下载到本地，不占 APK 体积，全程离线运行"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        when (ocrModelState) {
                            is OcrModelInstallState.Installed -> {
                                YorozuyaGhostButton(
                                    text = "移除",
                                    icon = Icons.Outlined.DeleteOutline,
                                    height = 30.dp,
                                    onClick = onDeletePaddleOcr,
                                )
                            }
                            is OcrModelInstallState.Downloading -> {
                                YorozuyaGhostButton(
                                    text = "取消",
                                    height = 30.dp,
                                    onClick = onCancelPaddleOcrDownload,
                                )
                            }
                            else -> {
                                YorozuyaGhostButton(
                                    text = "下载",
                                    icon = Icons.Outlined.Download,
                                    height = 30.dp,
                                    onClick = onDownloadPaddleOcr,
                                )
                            }
                        }
                    }

                    if (ocrModelState is OcrModelInstallState.Downloading) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(extColors.hairline),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(ocrModelState.progress.coerceIn(0.04f, 1f))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(extColors.brandWarm),
                            )
                        }
                    }
                }

                if (isPaddleSelected && !isPaddleInstalled) {
                    Text(
                        text = "当前模型包尚未下载：拖拽与全屏翻译仍可立即使用，会自动临时回退到「内置轻量引擎」，下载完成后自动切换。",
                        style = MaterialTheme.typography.labelSmall,
                        color = extColors.brandWarm,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(extColors.brandWarm.copy(alpha = 0.10f))
                            .border(1.dp, extColors.brandWarm.copy(alpha = 0.25f), RoundedCornerShape(9.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            }

            // 选项 2：内置轻量引擎（ML Kit）
            val isMlKitSelected = config.ocrEngineType == LensOcrEngineType.MLKIT_LIGHT
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(13.dp))
                    .background(
                        if (isMlKitSelected) extColors.brandWarm.copy(alpha = 0.08f)
                        else extColors.detailCanvas,
                    )
                    .border(
                        width = if (isMlKitSelected) 1.2.dp else 1.dp,
                        color = if (isMlKitSelected) extColors.brandWarm.copy(alpha = 0.48f) else extColors.hairline,
                        shape = RoundedCornerShape(13.dp),
                    )
                    .yorozuyaClickable(pressedScale = 0.99f, haptic = true) {
                        onUpdateConfig { it.copy(ocrEngineType = LensOcrEngineType.MLKIT_LIGHT) }
                    }
                    .padding(12.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OcrEngineRadioDot(selected = isMlKitSelected, activeColor = extColors.brandWarm)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "ML Kit 内置轻量",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                        OcrEnginePill(
                            text = "免下载",
                            fg = MaterialTheme.colorScheme.onSurfaceVariant,
                            bg = extColors.hairline,
                        )
                    }
                    Text(
                        text = "随应用内置、零额外存储占用；适合常规大号正文，小号 UI 字与暗底画面召回率较弱。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        HorizontalDivider(color = extColors.hairline)

        val ocrModes = LensOcrQualityMode.entries
        Text(
            text = "识图速度与精度",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        YorozuyaSegmentedBar(
            options = ocrModes.map { it.label },
            selectedIndex = ocrModes.indexOf(config.ocrQualityMode).coerceAtLeast(0),
            onSelect = { idx -> onUpdateConfig { it.copy(ocrQualityMode = ocrModes[idx]) } },
        )
        Text(
            text = when (config.ocrQualityMode) {
                LensOcrQualityMode.FAST -> "单路极速出字，省电低延迟"
                LensOcrQualityMode.ENHANCED -> "第一路原图干净放大直出 + 竖排重排 + 漏字/低信心反色二路精校"
                LensOcrQualityMode.VISUAL -> "图片区域直接交由视觉模型直译，断网自动回退离线"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (config.ocrQualityMode != LensOcrQualityMode.VISUAL) {
            HorizontalDivider(color = extColors.hairline)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "把握低时自动看图直译",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    )
                    Text(
                        text = "花体或模糊字自动改用视觉直译",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(10.dp))
                YorozuyaSwitch(
                    checked = config.autoVisualOnLowConfidence,
                    onCheckedChange = { enabled ->
                        onUpdateConfig { it.copy(autoVisualOnLowConfidence = enabled) }
                    },
                )
            }
        }

        HorizontalDivider(color = extColors.hairline)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "译卡标注来源",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                )
                Text(
                    text = "区分「原字 / 识图 / 看图」",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(10.dp))
            YorozuyaSwitch(
                checked = config.showSourceTrustBadge,
                onCheckedChange = { enabled ->
                    onUpdateConfig { it.copy(showSourceTrustBadge = enabled) }
                },
            )
        }

        HorizontalDivider(color = extColors.hairline)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "精读 / 看图提示词",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                )
                Text(
                    text = if (config.deepReadSystemPrompt.isBlank()) "当前：默认" else "当前：已自定义",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (config.deepReadSystemPrompt.isBlank()) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        extColors.brandWarm
                    },
                )
            }
            YorozuyaGhostButton(
                text = "自定义",
                height = 30.dp,
                onClick = {
                    promptDraft = config.deepReadSystemPrompt.ifBlank {
                        ScreenTranslationEngine.DEFAULT_DEEP_READ_SYSTEM_PROMPT
                    }
                    showDeepReadPromptDialog = true
                },
            )
        }
    }

    if (showDeepReadPromptDialog) {
        YorozuyaDialog(
            title = "精读 / 看图提示词",
            onDismissRequest = { showDeepReadPromptDialog = false },
            scrollableBody = true,
            actions = {
                YorozuyaGhostButton(
                    text = "恢复默认",
                    height = 36.dp,
                    onClick = {
                        promptDraft = ScreenTranslationEngine.DEFAULT_DEEP_READ_SYSTEM_PROMPT
                        onUpdateConfig { it.copy(deepReadSystemPrompt = "") }
                        showDeepReadPromptDialog = false
                    },
                )
                Spacer(Modifier.weight(1f))
                YorozuyaIvoryButton(
                    text = "保存",
                    height = 36.dp,
                    onClick = {
                        val cleaned = promptDraft.trim()
                        val toStore = if (cleaned == ScreenTranslationEngine.DEFAULT_DEEP_READ_SYSTEM_PROMPT.trim()) {
                            ""
                        } else {
                            cleaned
                        }
                        onUpdateConfig { it.copy(deepReadSystemPrompt = toStore) }
                        showDeepReadPromptDialog = false
                    },
                )
            },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScreenTranslationEngine.DEEP_READ_PROMPT_PRESETS.forEach { (presetLabel, presetBody) ->
                    YorozuyaChoiceChip(
                        label = presetLabel,
                        selected = promptDraft.trim() == presetBody.trim(),
                        onClick = { promptDraft = presetBody },
                    )
                }
            }
            YorozuyaTextField(
                value = promptDraft,
                onValueChange = { promptDraft = it },
                placeholder = "输入你希望视觉模型遵循的翻译或精读规则",
                singleLine = false,
                minHeight = 136.dp,
            )
        }
    }

    // 2. 专用 AI 接口、模型与采集偏好
    YorozuyaSectionLabel("接口与采集")
    YorozuyaCard(padding = 14.dp) {
        Text(
            text = "翻译接口",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ProviderSelectChip(
                label = "默认 (${defaultProvider?.name ?: "未配"})",
                selected = config.providerIdOverride.isBlank(),
                onClick = { onUpdateConfig { it.copy(providerIdOverride = "") } },
            )
            providers.forEach { p ->
                ProviderSelectChip(
                    label = p.name,
                    selected = config.providerIdOverride == p.id,
                    onClick = { onUpdateConfig { it.copy(providerIdOverride = p.id) } },
                )
            }
        }

        HorizontalDivider(color = extColors.hairline)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "快速模型（留空用 ${selectedProvider?.defaultModel ?: defaultProvider?.defaultModel ?: "默认"}）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            YorozuyaGhostButton(
                text = "拉取模型",
                height = 28.dp,
                onClick = onOpenModelPicker,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            YorozuyaTextField(
                value = editingModel,
                onValueChange = onEditingModelChange,
                placeholder = "gemini-2.5-flash-lite / gpt-4.1-mini",
                modifier = Modifier.weight(1f),
                minHeight = 36.dp,
            )
            YorozuyaGhostButton(
                text = "保存",
                height = 36.dp,
                onClick = onSaveModel,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("gemini-2.5-flash-lite", "gpt-4.1-mini", "deepseek-chat", "").forEach { presetModel ->
                val label = if (presetModel.isEmpty()) "清除覆盖" else presetModel
                ProviderSelectChip(
                    label = label,
                    selected = config.fastModelOverride == presetModel && presetModel.isNotEmpty(),
                    onClick = {
                        onEditingModelChange(presetModel)
                        onUpdateConfig { it.copy(fastModelOverride = presetModel) }
                    },
                )
            }
        }

        HorizontalDivider(color = extColors.hairline)

        Text(
            text = "采集通道偏好",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        val prefs = CapturePreference.entries
        YorozuyaSegmentedBar(
            options = prefs.map { it.label },
            selectedIndex = prefs.indexOf(config.capturePreference).coerceAtLeast(0),
            onSelect = { idx -> onUpdateConfig { it.copy(capturePreference = prefs[idx]) } },
        )
    }

    // 3. 悬浮球外观与手势
    YorozuyaSectionLabel("悬浮球外观与手势")
    YorozuyaCard(padding = 14.dp) {
        Text(
            text = "停靠边缘",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        YorozuyaSegmentedBar(
            options = listOf("贴靠左侧", "贴靠右侧"),
            selectedIndex = if (config.dockOnRight) 1 else 0,
            onSelect = { idx -> onUpdateConfig { it.copy(dockOnRight = idx == 1) } },
        )

        HorizontalDivider(color = extColors.hairline)

        Text(
            text = "半隐透明度 / 自动半隐等待时长",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val opacities = LensDockOpacity.entries
            YorozuyaSegmentedBar(
                options = opacities.map { it.label },
                selectedIndex = opacities.indexOf(config.dockOpacity).coerceAtLeast(0),
                onSelect = { idx -> onUpdateConfig { it.copy(dockOpacity = opacities[idx]) } },
                modifier = Modifier.weight(1.1f),
            )
            val delays = listOf(1, 2, 5)
            YorozuyaSegmentedBar(
                options = delays.map { "${it}秒" },
                selectedIndex = delays.indexOf(config.autoHideDelaySeconds).coerceAtLeast(1),
                onSelect = { idx -> onUpdateConfig { it.copy(autoHideDelaySeconds = delays[idx]) } },
                modifier = Modifier.weight(0.9f),
            )
        }

        HorizontalDivider(color = extColors.hairline)

        GestureConfigRow(
            key = "拖出",
            title = "选区翻译",
            hint = "",
            value = "默认",
            onClick = null,
        )
        HorizontalDivider(color = extColors.hairline)
        GestureConfigRow(
            key = "轻点",
            title = "单击耳标",
            hint = "",
            value = config.tapAction.label,
            onClick = { onUpdateConfig { it.copy(tapAction = nextQuickAction(it.tapAction)) } },
        )
        HorizontalDivider(color = extColors.hairline)
        GestureConfigRow(
            key = "双击",
            title = "双击耳标",
            hint = "",
            value = config.doubleTapAction.label,
            onClick = { onUpdateConfig { it.copy(doubleTapAction = nextQuickAction(it.doubleTapAction)) } },
        )
        HorizontalDivider(color = extColors.hairline)
        GestureConfigRow(
            key = "长按",
            title = "长按耳标",
            hint = "",
            value = config.longPressAction.label,
            onClick = { onUpdateConfig { it.copy(longPressAction = nextQuickAction(it.longPressAction)) } },
        )
    }

    // 4. 译文浮卡样式、隐私与缓存
    YorozuyaSectionLabel("浮卡、隐私与缓存")
    YorozuyaCard(padding = 14.dp) {
        Text(
            text = "阅读模式与位置",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val readingModes = LensReadingMode.entries
            YorozuyaSegmentedBar(
                options = readingModes.map { it.label },
                selectedIndex = readingModes.indexOf(config.readingMode).coerceAtLeast(0),
                onSelect = { idx -> onUpdateConfig { it.copy(readingMode = readingModes[idx]) } },
                modifier = Modifier.weight(1.1f),
            )
            val resultStyles = LensResultStyle.entries
            YorozuyaSegmentedBar(
                options = resultStyles.map { it.label },
                selectedIndex = resultStyles.indexOf(config.resultStyle).coerceAtLeast(0),
                onSelect = { idx -> onUpdateConfig { it.copy(resultStyle = resultStyles[idx]) } },
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = config.readingMode.summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider(color = extColors.hairline)
        Text(
            text = "译文字号与浮卡底色",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val sizes = LensFontSize.entries
            YorozuyaSegmentedBar(
                options = sizes.map { it.label },
                selectedIndex = sizes.indexOf(config.resultFontSize).coerceAtLeast(0),
                onSelect = { idx -> onUpdateConfig { it.copy(resultFontSize = sizes[idx]) } },
                modifier = Modifier.weight(1.1f),
            )
            val cardOps = LensCardOpacity.entries
            YorozuyaSegmentedBar(
                options = cardOps.map { it.label },
                selectedIndex = cardOps.indexOf(config.cardOpacity).coerceAtLeast(0),
                onSelect = { idx -> onUpdateConfig { it.copy(cardOpacity = cardOps[idx]) } },
                modifier = Modifier.weight(1f),
            )
        }

        HorizontalDivider(color = extColors.hairline)
        LensSwitchRow(
            title = "贴边半隐",
            subtitle = "",
            checked = config.edgeAutoHide,
            onCheckedChange = { v -> onUpdateConfig { it.copy(edgeAutoHide = v) } },
        )
        HorizontalDivider(color = extColors.hairline)
        LensSwitchRow(
            title = "触感震动",
            subtitle = "",
            checked = config.hapticFeedback,
            onCheckedChange = { v -> onUpdateConfig { it.copy(hapticFeedback = v) } },
        )
        HorizontalDivider(color = extColors.hairline)
        LensSwitchRow(
            title = "假名注音",
            subtitle = "",
            checked = config.showFuriganaHint,
            onCheckedChange = { v -> onUpdateConfig { it.copy(showFuriganaHint = v) } },
        )
        HorizontalDivider(color = extColors.hairline)
        LensSwitchRow(
            title = "默认展开原文",
            subtitle = "",
            checked = config.expandOriginalByDefault,
            onCheckedChange = { v -> onUpdateConfig { it.copy(expandOriginalByDefault = v) } },
        )
        HorizontalDivider(color = extColors.hairline)
        LensSwitchRow(
            title = "折叠屏避中缝",
            subtitle = "",
            checked = config.avoidFoldHinge,
            onCheckedChange = { v -> onUpdateConfig { it.copy(avoidFoldHinge = v) } },
        )
        HorizontalDivider(color = extColors.hairline)
        LensSwitchRow(
            title = "敏感页隐藏",
            subtitle = "银行与支付页自动隐藏",
            checked = config.hideOnSensitiveApps,
            onCheckedChange = { v -> onUpdateConfig { it.copy(hideOnSensitiveApps = v) } },
        )
        HorizontalDivider(color = extColors.hairline)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "翻译缓存（$cacheCount / 256）",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "重复短语直接复用",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            YorozuyaGhostButton(
                text = "清空",
                icon = Icons.Outlined.DeleteSweep,
                height = 30.dp,
                onClick = onClearCache,
            )
        }
    }
}

@Composable
private fun ProviderSelectChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) extColors.brandWarm.copy(alpha = 0.20f) else extColors.recessedSurface)
            .border(
                1.dp,
                if (selected) extColors.brandWarm.copy(alpha = 0.55f) else extColors.hairline,
                RoundedCornerShape(999.dp),
            )
            .yorozuyaClickable(pressedScale = 0.95f, haptic = true, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun PermissionChannelRow(
    icon: ImageVector,
    title: String,
    desc: String,
    badge: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val badgeBg = if (active) extColors.success.copy(alpha = 0.16f) else extColors.recessedSurface
    val badgeFg = if (active) extColors.success else MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .yorozuyaClickable(pressedScale = 0.985f, haptic = true, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 5.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (active) extColors.brandWarm.copy(alpha = 0.15f) else extColors.recessedSurface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(badgeBg)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = badgeFg,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = desc,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GestureConfigRow(
    key: String,
    title: String,
    hint: String,
    value: String,
    onClick: (() -> Unit)?,
) {
    val extColors = LocalYorozuyaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (onClick != null) {
                    Modifier.yorozuyaClickable(pressedScale = 0.985f, haptic = true, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(extColors.recessedSurface)
                    .border(1.dp, extColors.hairline, RoundedCornerShape(8.dp))
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = key,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                if (hint.isNotBlank()) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = extColors.brandWarm,
                maxLines = 1,
            )
            if (onClick != null) {
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = extColors.brandWarm,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun LensSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        YorozuyaSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

private fun nextQuickAction(current: LensQuickAction): LensQuickAction {
    val all = LensQuickAction.entries
    return all[(all.indexOf(current) + 1) % all.size]
}

@Composable
private fun ScreenLensPermissionSection(
    runtime: ScreenLensRuntimeState,
    onOpenOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenRestricted: () -> Unit,
    onOpenGuideDialog: () -> Unit,
    onToggleProjection: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val readyCapture = runtime.accessibilityConnected || runtime.projectionActive
    val allCoreReady = runtime.canShowFloating && readyCapture

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YorozuyaSectionLabel("权限配置")
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .yorozuyaClickable(pressedScale = 0.94f, haptic = true, onClick = onOpenGuideDialog)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                contentDescription = null,
                tint = extColors.brandWarm,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "开启步骤",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = extColors.brandWarm,
            )
        }
    }

    AnimatedVisibility(
        visible = !allCoreReady,
        enter = YorozuyaMotion.drawerEnter,
        exit = YorozuyaMotion.drawerExit,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .yorozuyaClickable(pressedScale = 0.98f, haptic = true, onClick = onOpenGuideDialog),
            shape = RoundedCornerShape(12.dp),
            color = extColors.brandWarm.copy(alpha = 0.10f),
            border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.30f)),
        ) {
            Column(
                modifier = Modifier.padding(11.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "需开启「悬浮窗」和「无障碍服务」（或屏幕共享）",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "澎湃 OS 若受限：应用信息 → 权限管理 → 右上角 ⋮ → 允许获取权限。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp,
                )
            }
        }
    }

    YorozuyaCard(padding = 12.dp) {
        PermissionChannelRow(
            icon = Icons.Outlined.Layers,
            title = "1. 悬浮窗（必选）",
            desc = "显示贴边耳标与译文浮卡",
            badge = if (runtime.overlayPermissionGranted) "已开启" else "去开启",
            active = runtime.overlayPermissionGranted,
            onClick = onOpenOverlay,
        )
        HorizontalDivider(color = extColors.hairline)
        PermissionChannelRow(
            icon = Icons.Outlined.AccessibilityNew,
            title = "2. 无障碍服务（推荐）",
            desc = if (runtime.accessibilityEnabledInSystem && !runtime.accessibilityConnected) {
                "系统已开启但服务被暂停，点此关闭再重开即可恢复"
            } else {
                "已下载的应用 → 万事屋 · 屏幕翻译，仅开第一行开关"
            },
            badge = when {
                runtime.accessibilityConnected -> "已开启"
                runtime.accessibilityEnabledInSystem -> "去重连"
                else -> "去开启"
            },
            active = runtime.accessibilityConnected,
            onClick = onOpenAccessibility,
        )
        if (!runtime.accessibilityConnected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YorozuyaGhostButton(
                    text = "解除受限",
                    height = 30.dp,
                    modifier = Modifier.weight(1.1f),
                    onClick = onOpenRestricted,
                )
                YorozuyaGhostButton(
                    text = "看步骤",
                    height = 30.dp,
                    modifier = Modifier.weight(0.75f),
                    onClick = onOpenGuideDialog,
                )
            }
        }
        HorizontalDivider(color = extColors.hairline)
        PermissionChannelRow(
            icon = Icons.Outlined.Cast,
            title = "3. 屏幕共享（可选）",
            desc = "不愿开无障碍，或游戏/漫画场景按需开启",
            badge = if (runtime.projectionActive) "停止" else "开启",
            active = runtime.projectionActive,
            onClick = onToggleProjection,
        )
    }
}

@Composable
private fun ScreenLensPermissionGuideDialog(
    runtime: ScreenLensRuntimeState,
    onOpenOverlay: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onStartProjection: () -> Unit,
    onDismiss: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current

    YorozuyaDialog(
        title = "权限开启步骤",
        subtitle = "开启「悬浮窗」和「无障碍服务」即可使用",
        onDismissRequest = onDismiss,
        scrollableBody = true,
        actions = {
            YorozuyaGhostButton(text = "关闭", onClick = onDismiss)
            if (!runtime.overlayPermissionGranted) {
                YorozuyaIvoryButton(text = "去开悬浮窗", onClick = onOpenOverlay)
            } else if (!runtime.accessibilityConnected) {
                YorozuyaIvoryButton(text = "去开无障碍", onClick = onOpenAccessibility)
            }
        },
    ) {
        GuideStepCard(
            stepNumber = "1",
            title = "允许悬浮窗（必选）",
            done = runtime.overlayPermissionGranted,
            lines = listOf("用于显示边缘耳标与译文卡片。"),
            actionText = if (runtime.overlayPermissionGranted) null else "打开悬浮窗设置",
            onAction = onOpenOverlay,
        )
        GuideStepCard(
            stepNumber = "2",
            title = "若无障碍开关置灰，先解除受限",
            done = runtime.accessibilityConnected,
            lines = listOf(
                "小米 / 澎湃 OS：应用信息 → 权限管理 → ⋮ → 允许应用获取权限。",
                "其他安卓：应用信息 → ⋮ → 允许受限制的设置。",
            ),
            actionText = if (runtime.accessibilityConnected) null else "打开应用信息",
            onAction = onOpenAppInfo,
        )
        GuideStepCard(
            stepNumber = "3",
            title = "开启无障碍（推荐）",
            done = runtime.accessibilityConnected,
            lines = listOf(
                "无障碍 → 已下载的应用 → 万事屋 · 屏幕翻译，仅打开第一行开关。",
            ),
            actionText = if (runtime.accessibilityConnected) null else "打开无障碍设置",
            onAction = onOpenAccessibility,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = extColors.recessedSurface,
            border = BorderStroke(1.dp, extColors.hairline),
        ) {
            Column(
                modifier = Modifier.padding(11.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "也可改用「屏幕共享」模式",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "允许悬浮窗后，选择共享单个应用或整个屏幕即可直接译屏。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp,
                )
                YorozuyaGhostButton(
                    text = "开启屏幕共享",
                    height = 32.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onStartProjection,
                )
            }
        }
    }
}

@Composable
private fun GuideStepCard(
    stepNumber: String,
    title: String,
    done: Boolean,
    lines: List<String>,
    actionText: String?,
    onAction: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = extColors.recessedSurface,
        border = BorderStroke(
            1.dp,
            if (done) extColors.success.copy(alpha = 0.35f) else extColors.hairline,
        ),
    ) {
        Column(
            modifier = Modifier.padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (done) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = extColors.success,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(extColors.brandWarm.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stepNumber,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = extColors.brandWarm,
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            lines.forEach { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 17.sp,
                )
            }
            if (actionText != null) {
                YorozuyaGhostButton(
                    text = actionText,
                    height = 30.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onAction,
                )
            }
        }
    }
}

@Composable
private fun OcrEngineRadioDot(
    selected: Boolean,
    activeColor: androidx.compose.ui.graphics.Color,
) {
    val borderColor = if (selected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    Box(
        modifier = Modifier
            .padding(top = 2.dp)
            .size(18.dp)
            .clip(CircleShape)
            .border(1.5.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(activeColor),
            )
        }
    }
}

@Composable
private fun OcrEnginePill(
    text: String,
    fg: androidx.compose.ui.graphics.Color,
    bg: androidx.compose.ui.graphics.Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = fg,
            maxLines = 1,
            softWrap = false,
        )
    }
}
