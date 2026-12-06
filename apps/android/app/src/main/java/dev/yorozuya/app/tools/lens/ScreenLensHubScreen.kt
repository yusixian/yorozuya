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
import dev.yorozuya.app.ui.components.YorozuyaCard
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
    val providers by container.repository.observeProviders().collectAsState(initial = emptyList())

    var editingModel by remember(config.fastModelOverride) { mutableStateOf(config.fastModelOverride) }
    var showPermissionGuideDialog by remember { mutableStateOf(false) }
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
                )
            }

            if (isWide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .width(304.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        leftContent()
                    }
                    VerticalDivider(color = extColors.hairline)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(extColors.detailCanvas)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        rightContent()
                    }
                }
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
                        text = "悬浮球取词与译屏",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = "当前：${config.translationMode.shortLabel} · ${runtime.activeChannelSummary}",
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
                    else -> "查看权限开启步骤"
                },
                icon = if (isReadyToUse || runtime.floatingVisible) Icons.Outlined.AutoAwesome else Icons.AutoMirrored.Outlined.HelpOutline,
                pill = false,
                height = 42.dp,
                modifier = Modifier.fillMaxWidth(),
                onClick = onPrimaryAction,
            )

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
                    text = if (isReadyToUse) "也可在轮盘里原地打开「快捷设置」" else "需先完成下方权限配置（约 30 秒）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun LensSettingsBlocks(
    config: ScreenLensConfig,
    packStatus: OfflinePackStatus,
    providers: List<ProviderProfile>,
    editingModel: String,
    cacheCount: Int,
    onEditingModelChange: (String) -> Unit,
    onSaveModel: () -> Unit,
    onUpdateConfig: ((ScreenLensConfig) -> ScreenLensConfig) -> Unit,
    onDownloadPack: (String) -> Unit,
    onDeletePack: (String) -> Unit,
    onClearCache: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val defaultProvider = remember(providers) { providers.firstOrNull { it.isDefault } ?: providers.firstOrNull() }
    val selectedProvider = remember(providers, config.providerIdOverride) {
        providers.firstOrNull { it.id == config.providerIdOverride }
    }

    // 1. 翻译引擎与本地优先策略
    YorozuyaSectionLabel("翻译引擎与本地优先")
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
            text = "端侧离线翻译语言包（支持本地优先与断网使用）",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        val offlinePacks = listOf(
            Triple(TranslateLanguage.JAPANESE, "日语离线包 (JA)", "约 30 MB · 日译中必备"),
            Triple(TranslateLanguage.CHINESE, "中文离线包 (ZH)", "约 30 MB · 输出简体中文必备"),
            Triple(TranslateLanguage.ENGLISH, "英语离线包 (EN)", "约 30 MB · 英译中/日可选"),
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
                        text = if (downloaded) "已下载 · 本地秒翻就绪" else sub,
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

    // 2. 专用 AI 接口、模型与采集偏好
    YorozuyaSectionLabel("AI 润色接口、快速模型与采集偏好")
    YorozuyaCard(padding = 14.dp) {
        Text(
            text = "屏幕翻译专用接口（可与文档解读分开）",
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
                label = "跟随默认(${defaultProvider?.name ?: "未配"})",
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

        Text(
            text = "快速翻译模型覆盖（留空则用 ${selectedProvider?.defaultModel ?: defaultProvider?.defaultModel ?: "接口默认"}）",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            YorozuyaTextField(
                value = editingModel,
                onValueChange = onEditingModelChange,
                placeholder = "如 gemini-2.5-flash-lite / gpt-4.1-mini",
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
            title = "选区秒译",
            hint = "横向拉出磁吸段落，纵向滑动调高度",
            value = "默认",
            onClick = null,
        )
        HorizontalDivider(color = extColors.hairline)
        GestureConfigRow(
            key = "轻点",
            title = "单击耳标",
            hint = "默认展开 5 键轮盘（含原地快捷设置）",
            value = config.tapAction.label,
            onClick = { onUpdateConfig { it.copy(tapAction = nextQuickAction(it.tapAction)) } },
        )
        HorizontalDivider(color = extColors.hairline)
        GestureConfigRow(
            key = "双击",
            title = "双击耳标",
            hint = "快速直达全屏双语或框选",
            value = config.doubleTapAction.label,
            onClick = { onUpdateConfig { it.copy(doubleTapAction = nextQuickAction(it.doubleTapAction)) } },
        )
        HorizontalDivider(color = extColors.hairline)
        GestureConfigRow(
            key = "长按",
            title = "长按耳标",
            hint = "直接冻结画面，可拖四角调框选大小",
            value = config.longPressAction.label,
            onClick = { onUpdateConfig { it.copy(longPressAction = nextQuickAction(it.longPressAction)) } },
        )
    }

    // 4. 译文浮卡样式、隐私与缓存
    YorozuyaSectionLabel("译文浮卡、隐私与缓存")
    YorozuyaCard(padding = 14.dp) {
        Text(
            text = "阅读模式与译卡默认位置",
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
            title = "贴边自动半隐",
            subtitle = "闲置 ${config.autoHideDelaySeconds} 秒后收窄为 8dp 暖琥珀细条",
            checked = config.edgeAutoHide,
            onCheckedChange = { v -> onUpdateConfig { it.copy(edgeAutoHide = v) } },
        )
        HorizontalDivider(color = extColors.hairline)
        LensSwitchRow(
            title = "吸附与按键触感震动",
            subtitle = "磁吸段落和展开轮盘时轻脆微震",
            checked = config.hapticFeedback,
            onCheckedChange = { v -> onUpdateConfig { it.copy(hapticFeedback = v) } },
        )
        HorizontalDivider(color = extColors.hairline)
        LensSwitchRow(
            title = "显示假名注音",
            subtitle = "译文下方标注重点日文汉字读音",
            checked = config.showFuriganaHint,
            onCheckedChange = { v -> onUpdateConfig { it.copy(showFuriganaHint = v) } },
        )
        HorizontalDivider(color = extColors.hairline)
        LensSwitchRow(
            title = "浮卡默认展开原文",
            subtitle = "对照学习日语时无需手动点「看原文」",
            checked = config.expandOriginalByDefault,
            onCheckedChange = { v -> onUpdateConfig { it.copy(expandOriginalByDefault = v) } },
        )
        HorizontalDivider(color = extColors.hairline)
        LensSwitchRow(
            title = "折叠屏避中缝",
            subtitle = "展开态译卡自动停靠在对侧半屏",
            checked = config.avoidFoldHinge,
            onCheckedChange = { v -> onUpdateConfig { it.copy(avoidFoldHinge = v) } },
        )
        HorizontalDivider(color = extColors.hairline)
        LensSwitchRow(
            title = "敏感页自动隐藏",
            subtitle = "银行、支付与密码框自动暂隐拒读",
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
                    text = "本地翻译缓存（$cacheCount / 256 条）",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "重复按钮与短语 0ms 秒出，改模型后可手动清空",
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
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
        YorozuyaSectionLabel("权限配置（开好即可用）")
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
                    text = "只需 2 步：开启「悬浮窗」+「无障碍服务」（或屏幕共享）",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "小米澎湃 OS 若提示受限：先去「应用信息 → 权限管理 → 右上角 ⋮ → 允许应用获取权限」，再开无障碍第一行即可。",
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
            desc = "用于显示贴边暖琥珀耳标与译文浮卡",
            badge = if (runtime.overlayPermissionGranted) "已开启" else "去开启",
            active = runtime.overlayPermissionGranted,
            onClick = onOpenOverlay,
        )
        HorizontalDivider(color = extColors.hairline)
        PermissionChannelRow(
            icon = Icons.Outlined.AccessibilityNew,
            title = "2. 无障碍服务（推荐）",
            desc = "进入「已下载的应用 → 万事屋 · 屏幕翻译」，只开第一行启用开关（下方快捷方式不用开）",
            badge = if (runtime.accessibilityConnected) "已开启" else "去开启",
            active = runtime.accessibilityConnected,
            onClick = onOpenAccessibility,
        )
        if (!runtime.accessibilityConnected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YorozuyaGhostButton(
                    text = "解除侧载限制",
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
            desc = "可跳过；不想开无障碍，或玩游戏/看漫画需要零限频截屏时再开启",
            badge = if (runtime.projectionActive) "停止共享" else "按需开启",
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
        title = "屏幕翻译 · 权限开启步骤",
        subtitle = "只需开启「悬浮窗」和「无障碍服务」两项即可日常使用",
        onDismissRequest = onDismiss,
        scrollableBody = true,
        actions = {
            YorozuyaGhostButton(text = "我知道了", onClick = onDismiss)
            if (!runtime.overlayPermissionGranted) {
                YorozuyaIvoryButton(text = "去开悬浮窗", onClick = onOpenOverlay)
            } else if (!runtime.accessibilityConnected) {
                YorozuyaIvoryButton(text = "去开无障碍", onClick = onOpenAccessibility)
            }
        },
    ) {
        GuideStepCard(
            stepNumber = "1",
            title = "允许显示悬浮窗（必选）",
            done = runtime.overlayPermissionGranted,
            lines = listOf("用于在屏幕边缘贴靠半隐耳标与弹出译文卡片。"),
            actionText = if (runtime.overlayPermissionGranted) null else "打开悬浮窗设置",
            onAction = onOpenOverlay,
        )
        GuideStepCard(
            stepNumber = "2",
            title = "如果无障碍开关是灰的，先解除侧载限制（仅需 1 次）",
            done = runtime.accessibilityConnected,
            lines = listOf(
                "小米 / 澎湃 OS：点下方「打开应用信息」→ 进入「权限管理」→ 点右上角「⋮」→ 选择「允许应用获取权限」。",
                "原生 / 其他安卓：点「打开应用信息」→ 点右上角「⋮」→ 选择「允许受限制的设置」。",
            ),
            actionText = if (runtime.accessibilityConnected) null else "打开应用信息",
            onAction = onOpenAppInfo,
        )
        GuideStepCard(
            stepNumber = "3",
            title = "开启无障碍「万事屋 · 屏幕翻译」（推荐）",
            done = runtime.accessibilityConnected,
            lines = listOf(
                "进入系统「无障碍 → 已下载的应用 → 万事屋 · 屏幕翻译」。",
                "只需打开第一行「启用“万事屋 · 屏幕翻译”」，下方的「快捷方式」保持关闭即可。",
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
                    text = "不想开无障碍？也可以直接用「屏幕共享」模式",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "只需允许悬浮窗，再点下方按钮选择「共享单个应用」或「整个屏幕」，即可直接圈选和翻译，打日服游戏或避开风控更省心。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp,
                )
                YorozuyaGhostButton(
                    text = "改用屏幕共享模式",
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
