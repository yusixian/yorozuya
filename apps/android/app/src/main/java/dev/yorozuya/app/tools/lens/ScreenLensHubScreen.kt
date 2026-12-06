package dev.yorozuya.app.tools.lens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Shield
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
import dev.yorozuya.app.core.di.AppContainer
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.ui.components.YorozuyaCard
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaGhostIconButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaSectionLabel
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import dev.yorozuya.app.ui.components.YorozuyaSwitch
import dev.yorozuya.app.ui.components.YorozuyaTextField
import kotlinx.coroutines.launch

/**
 * 屏幕翻译控制中心（1:1 对齐 Anjian Page 7 lens-hub.html）：
 * - 宽屏（>= 560dp 折叠屏展开态）左右双栏：左列启动与三通道权限，右列翻译策略、手势与隐私开关；
 * - 窄屏（外屏/直板机）单栏纵向滚动。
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
    val providers by container.repository.observeProviders().collectAsState(initial = emptyList())
    val defaultProvider = remember(providers) { providers.firstOrNull { it.isDefault } ?: providers.firstOrNull() }

    var editingModel by remember(config.fastModelOverride) { mutableStateOf(config.fastModelOverride) }

    // 每次返回前台即时刷新权限状态（例如刚从系统无障碍/悬浮窗设置回来）
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                ScreenLensRuntime.refreshPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        ScreenLensRuntime.refreshPermissions(context)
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

            val statusColor = if (runtime.floatingVisible) extColors.success else MaterialTheme.colorScheme.onSurfaceVariant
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

            val leftColumn: @Composable (Modifier) -> Unit = { colMod ->
                Column(
                    modifier = colMod
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // 主控卡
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
                                        .background(
                                            Brush.linearGradient(
                                                listOf(Color(0xFFE7BA85), Color(0xFFB87A4B)),
                                            ),
                                        ),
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
                                        text = "拖出译段落，图片可圈选",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }

                            // 语种方向栏
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(extColors.recessedSurface)
                                    .border(1.dp, extColors.hairline, RoundedCornerShape(11.dp))
                                    .clickable {
                                        val nextTarget = when (config.targetLanguage) {
                                            "zh-Hans" -> "ja"
                                            "ja" -> "en"
                                            else -> "zh-Hans"
                                        }
                                        scope.launch {
                                            container.screenLensPreferences.update { it.copy(targetLanguage = nextTarget) }
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "自动检测",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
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
                                )
                            }

                            YorozuyaIvoryButton(
                                text = if (runtime.floatingVisible) "收起悬浮球" else "显示悬浮球",
                                icon = Icons.Outlined.AutoAwesome,
                                pill = false,
                                height = 42.dp,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    if (runtime.floatingVisible) {
                                        FloatingLensController.hide(context, keepNotification = false)
                                    } else if (runtime.canShowFloating) {
                                        FloatingLensController.show(context)
                                    } else {
                                        openAccessibilitySettings()
                                    }
                                },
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
                                    text = "可从下拉快捷开关随时启停",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    // 三通道权限卡片
                    val grantedCount = listOf(
                        runtime.overlayPermissionGranted,
                        runtime.accessibilityConnected,
                        runtime.projectionActive,
                    ).count { it }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        YorozuyaSectionLabel("权限与采集通道")
                        Text(
                            text = "$grantedCount / 3",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    YorozuyaCard(padding = 12.dp) {
                        PermissionChannelRow(
                            icon = Icons.Outlined.Layers,
                            title = "悬浮窗",
                            desc = "显示贴边浮球与译文卡片",
                            badge = if (runtime.overlayPermissionGranted) "已开启" else "去开启",
                            active = runtime.overlayPermissionGranted,
                            onClick = { openOverlaySettings() },
                        )
                        HorizontalDivider(color = extColors.hairline)
                        PermissionChannelRow(
                            icon = Icons.Outlined.AccessibilityNew,
                            title = "无障碍服务",
                            desc = "直读文字，单帧截屏免反复授权",
                            badge = if (runtime.accessibilityConnected) "已开启" else "去开启",
                            active = runtime.accessibilityConnected,
                            onClick = { openAccessibilitySettings() },
                        )
                        if (!runtime.accessibilityConnected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            YorozuyaGhostButton(
                                text = "侧载被拦截？去允许受限制设置",
                                height = 30.dp,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { openAppDetailsForRestrictedSettings() },
                            )
                        }
                        HorizontalDivider(color = extColors.hairline)
                        PermissionChannelRow(
                            icon = Icons.Outlined.Cast,
                            title = "屏幕共享",
                            desc = "支持单应用捕获，游戏与漫画零限频",
                            badge = if (runtime.projectionActive) "停止共享" else "按需开启",
                            active = runtime.projectionActive,
                            onClick = {
                                if (runtime.projectionActive) {
                                    ScreenProjectionService.stop(context)
                                } else {
                                    ScreenCaptureProxyActivity.launch(context)
                                }
                            },
                        )
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = extColors.inputSurface,
                        border = BorderStroke(1.dp, extColors.hairline),
                    ) {
                        Text(
                            text = "日常优先走无障碍直读与单帧截屏；打游戏、连看漫画或遇反作弊风控时，可一键切到屏幕共享模式。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(11.dp),
                        )
                    }
                }
            }

            val rightColumn: @Composable (Modifier) -> Unit = { colMod ->
                Column(
                    modifier = colMod
                        .background(extColors.detailCanvas)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    YorozuyaSectionLabel("采集与翻译策略")
                    YorozuyaCard(padding = 14.dp) {
                        val modes = LensTranslationMode.entries
                        YorozuyaSegmentedBar(
                            options = modes.map { it.label },
                            selectedIndex = modes.indexOf(config.translationMode).coerceAtLeast(0),
                            onSelect = { idx ->
                                scope.launch {
                                    container.screenLensPreferences.update {
                                        it.copy(translationMode = modes[idx])
                                    }
                                }
                            },
                        )
                        Text(
                            text = config.translationMode.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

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
                            onSelect = { idx ->
                                scope.launch {
                                    container.screenLensPreferences.update {
                                        it.copy(capturePreference = prefs[idx])
                                    }
                                }
                            },
                        )

                        HorizontalDivider(color = extColors.hairline)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "快速翻译模型（可选覆盖）",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "留空则跟随默认接口：${defaultProvider?.defaultModel ?: "未配置"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            YorozuyaTextField(
                                value = editingModel,
                                onValueChange = { editingModel = it },
                                placeholder = "如 gemini-2.5-flash-lite / gpt-4.1-mini",
                                modifier = Modifier.weight(1f),
                                minHeight = 36.dp,
                            )
                            YorozuyaGhostButton(
                                text = "保存",
                                height = 36.dp,
                                onClick = {
                                    scope.launch {
                                        container.screenLensPreferences.update {
                                            it.copy(fastModelOverride = editingModel.trim())
                                        }
                                    }
                                },
                            )
                        }
                    }

                    YorozuyaSectionLabel("悬浮球手势")
                    YorozuyaCard(padding = 12.dp) {
                        GestureConfigRow(
                            key = "拖出",
                            title = "选区秒译",
                            hint = "吸附文字段落，图片自动识别",
                            value = "默认",
                            onClick = null,
                        )
                        HorizontalDivider(color = extColors.hairline)
                        GestureConfigRow(
                            key = "轻点",
                            title = "主快捷动作",
                            hint = "点一下即可切换功能",
                            value = config.tapAction.label,
                            onClick = {
                                val next = nextQuickAction(config.tapAction)
                                scope.launch { container.screenLensPreferences.update { it.copy(tapAction = next) } }
                            },
                        )
                        HorizontalDivider(color = extColors.hairline)
                        GestureConfigRow(
                            key = "双击",
                            title = "双击动作",
                            hint = "快速直达全屏译或圈选",
                            value = config.doubleTapAction.label,
                            onClick = {
                                val next = nextQuickAction(config.doubleTapAction)
                                scope.launch { container.screenLensPreferences.update { it.copy(doubleTapAction = next) } }
                            },
                        )
                        HorizontalDivider(color = extColors.hairline)
                        GestureConfigRow(
                            key = "长按",
                            title = "长按动作",
                            hint = "适合漫画、菜单与图片细读",
                            value = config.longPressAction.label,
                            onClick = {
                                val next = nextQuickAction(config.longPressAction)
                                scope.launch { container.screenLensPreferences.update { it.copy(longPressAction = next) } }
                            },
                        )
                    }

                    YorozuyaSectionLabel("显示与隐私")
                    YorozuyaCard(padding = 12.dp) {
                        LensSwitchRow(
                            title = "贴边自动半隐",
                            subtitle = "闲置 2 秒收为暖琥珀细条",
                            checked = config.edgeAutoHide,
                            onCheckedChange = { v ->
                                scope.launch { container.screenLensPreferences.update { it.copy(edgeAutoHide = v) } }
                            },
                        )
                        HorizontalDivider(color = extColors.hairline)
                        LensSwitchRow(
                            title = "显示假名注音",
                            subtitle = "译文下方标注重点汉字读音",
                            checked = config.showFuriganaHint,
                            onCheckedChange = { v ->
                                scope.launch { container.screenLensPreferences.update { it.copy(showFuriganaHint = v) } }
                            },
                        )
                        HorizontalDivider(color = extColors.hairline)
                        LensSwitchRow(
                            title = "折叠屏避中缝",
                            subtitle = "展开态译卡自动靠对侧半屏",
                            checked = config.avoidFoldHinge,
                            onCheckedChange = { v ->
                                scope.launch { container.screenLensPreferences.update { it.copy(avoidFoldHinge = v) } }
                            },
                        )
                        HorizontalDivider(color = extColors.hairline)
                        LensSwitchRow(
                            title = "敏感页自动隐藏",
                            subtitle = "银行与密码页面自动暂隐拒读",
                            checked = config.hideOnSensitiveApps,
                            onCheckedChange = { v ->
                                scope.launch { container.screenLensPreferences.update { it.copy(hideOnSensitiveApps = v) } }
                            },
                        )
                    }
                }
            }

            if (isWide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    leftColumn(Modifier.width(296.dp).fillMaxHeight())
                    VerticalDivider(color = extColors.hairline)
                    rightColumn(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    // 窄屏复用单栏渲染
                    NarrowHubBody(
                        container = container,
                        config = config,
                        runtime = runtime,
                        defaultModel = defaultProvider?.defaultModel,
                        editingModel = editingModel,
                        onEditingModelChange = { editingModel = it },
                        onOpenOverlay = ::openOverlaySettings,
                        onOpenAccessibility = ::openAccessibilitySettings,
                        onOpenRestricted = ::openAppDetailsForRestrictedSettings,
                    )
                }
            }
        }
    }
}

@Composable
private fun NarrowHubBody(
    container: AppContainer,
    config: ScreenLensConfig,
    runtime: ScreenLensRuntimeState,
    defaultModel: String?,
    editingModel: String,
    onEditingModelChange: (String) -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenRestricted: () -> Unit,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        YorozuyaCard(padding = 14.dp) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFFE7BA85), Color(0xFFB87A4B)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CenterFocusWeak,
                        contentDescription = null,
                        tint = Color(0xFF161412),
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column {
                    Text(
                        text = "悬浮球取词与译屏",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "当前：${runtime.activeChannelSummary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            YorozuyaIvoryButton(
                text = if (runtime.floatingVisible) "收起悬浮球" else "显示悬浮球",
                icon = Icons.Outlined.AutoAwesome,
                pill = false,
                height = 42.dp,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (runtime.floatingVisible) {
                        FloatingLensController.hide(context, keepNotification = false)
                    } else if (runtime.canShowFloating) {
                        FloatingLensController.show(context)
                    } else {
                        onOpenAccessibility()
                    }
                },
            )
        }

        YorozuyaSectionLabel("权限与采集通道")
        YorozuyaCard(padding = 12.dp) {
            PermissionChannelRow(
                icon = Icons.Outlined.Layers,
                title = "悬浮窗",
                desc = "显示贴边浮球与译文卡片",
                badge = if (runtime.overlayPermissionGranted) "已开启" else "去开启",
                active = runtime.overlayPermissionGranted,
                onClick = onOpenOverlay,
            )
            HorizontalDivider(color = extColors.hairline)
            PermissionChannelRow(
                icon = Icons.Outlined.AccessibilityNew,
                title = "无障碍服务",
                desc = "直读文字，单帧截屏免反复授权",
                badge = if (runtime.accessibilityConnected) "已开启" else "去开启",
                active = runtime.accessibilityConnected,
                onClick = onOpenAccessibility,
            )
            if (!runtime.accessibilityConnected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                YorozuyaGhostButton(
                    text = "侧载被拦截？去允许受限制设置",
                    height = 30.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenRestricted,
                )
            }
            HorizontalDivider(color = extColors.hairline)
            PermissionChannelRow(
                icon = Icons.Outlined.Cast,
                title = "屏幕共享",
                desc = "支持单应用捕获，游戏与漫画零限频",
                badge = if (runtime.projectionActive) "停止共享" else "按需开启",
                active = runtime.projectionActive,
                onClick = {
                    if (runtime.projectionActive) {
                        ScreenProjectionService.stop(context)
                    } else {
                        ScreenCaptureProxyActivity.launch(context)
                    }
                },
            )
        }

        YorozuyaSectionLabel("翻译策略与快速模型")
        YorozuyaCard(padding = 14.dp) {
            val modes = LensTranslationMode.entries
            YorozuyaSegmentedBar(
                options = modes.map { it.label },
                selectedIndex = modes.indexOf(config.translationMode).coerceAtLeast(0),
                onSelect = { idx ->
                    scope.launch { container.screenLensPreferences.update { it.copy(translationMode = modes[idx]) } }
                },
            )
            Text(
                text = "快速模型留空则跟随默认接口（${defaultModel ?: "未配置"}）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YorozuyaTextField(
                    value = editingModel,
                    onValueChange = onEditingModelChange,
                    placeholder = "如 flash-lite",
                    modifier = Modifier.weight(1f),
                    minHeight = 36.dp,
                )
                YorozuyaGhostButton(
                    text = "保存",
                    height = 36.dp,
                    onClick = {
                        scope.launch {
                            container.screenLensPreferences.update { it.copy(fastModelOverride = editingModel.trim()) }
                        }
                    },
                )
            }
        }

        YorozuyaSectionLabel("显示与隐私")
        YorozuyaCard(padding = 12.dp) {
            LensSwitchRow(
                title = "贴边自动半隐",
                subtitle = "闲置 2 秒收为细条",
                checked = config.edgeAutoHide,
                onCheckedChange = { v ->
                    scope.launch { container.screenLensPreferences.update { it.copy(edgeAutoHide = v) } }
                },
            )
            HorizontalDivider(color = extColors.hairline)
            LensSwitchRow(
                title = "显示假名注音",
                subtitle = "译文下方标注重点汉字读音",
                checked = config.showFuriganaHint,
                onCheckedChange = { v ->
                    scope.launch { container.screenLensPreferences.update { it.copy(showFuriganaHint = v) } }
                },
            )
            HorizontalDivider(color = extColors.hairline)
            LensSwitchRow(
                title = "敏感页自动隐藏",
                subtitle = "银行与密码页面自动暂隐拒读",
                checked = config.hideOnSensitiveApps,
                onCheckedChange = { v ->
                    scope.launch { container.screenLensPreferences.update { it.copy(hideOnSensitiveApps = v) } }
                },
            )
        }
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
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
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
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 3.dp),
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
                    .width(56.dp)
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
    val extColors = LocalYorozuyaColors.current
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
