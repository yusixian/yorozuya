package dev.yorozuya.app.tools.audio

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.tools.lens.ScreenLensRuntime
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 后台长录音状态显示方式（三档互斥，杜绝系统实况岛与自绘胶囊重影）。
 */
enum class RecordingBackgroundDisplayMode(
    val prefValue: String,
    val label: String,
    val summary: String,
) {
    AUTO(
        prefValue = "auto",
        label = "自动",
        summary = "系统支持原生实况通知时优先用系统岛，否则自动使用悬浮胶囊",
    ),
    SYSTEM_LIVE(
        prefValue = "system_live",
        label = "系统实况",
        summary = "仅用系统原生实况通知或通知栏计时，不显示悬浮胶囊",
    ),
    FLOATING_CAPSULE(
        prefValue = "floating_capsule",
        label = "悬浮胶囊",
        summary = "切后台显示墨玉胶囊与实时双语字幕，通知栏保持安静不叠窗",
    );

    companion object {
        fun fromPref(raw: String?): RecordingBackgroundDisplayMode =
            entries.firstOrNull { it.prefValue == raw } ?: AUTO
    }
}

enum class EffectiveRecordingDisplay {
    SYSTEM_LIVE,
    FLOATING_CAPSULE,
}

data class RecordingKeepAliveStatus(
    val batteryIgnored: Boolean,
    val autoStartConfirmed: Boolean,
    val notificationsEnabled: Boolean,
    val liveUpdatesAllowed: Boolean,
    val overlayAvailable: Boolean,
    val displayMode: RecordingBackgroundDisplayMode,
) {
    val effectiveDisplay: EffectiveRecordingDisplay
        get() = RecordingKeepAliveHelper.resolveEffectiveDisplay(
            mode = displayMode,
            systemLiveUpdatesSupported = notificationsEnabled && liveUpdatesAllowed,
        )

    val displayReady: Boolean
        get() = when (effectiveDisplay) {
            EffectiveRecordingDisplay.SYSTEM_LIVE -> notificationsEnabled
            EffectiveRecordingDisplay.FLOATING_CAPSULE -> overlayAvailable
        }

    val readyCount: Int
        get() = listOf(
            batteryIgnored,
            autoStartConfirmed,
            notificationsEnabled,
            displayReady,
        ).count { it }

    val totalCount: Int
        get() = 4

    val allReady: Boolean
        get() = readyCount == totalCount
}

/**
 * 长录音后台保活检查、厂商自启动引导与后台状态显示模式存储。
 */
object RecordingKeepAliveHelper {
    private const val PREFS_NAME = "yorozuya_recording_keepalive"
    private const val KEY_LEGACY_FLOATING_ISLAND_ENABLED = "floating_island_enabled"
    private const val KEY_BACKGROUND_DISPLAY_MODE = "background_display_mode"
    private const val KEY_PROMPT_DISMISSED = "keepalive_prompt_dismissed"
    private const val KEY_AUTO_START_CONFIRMED = "auto_start_confirmed"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _displayMode = MutableStateFlow(RecordingBackgroundDisplayMode.AUTO)
    val displayMode: StateFlow<RecordingBackgroundDisplayMode> = _displayMode.asStateFlow()

    private val _promptDismissed = MutableStateFlow(false)
    val promptDismissed: StateFlow<Boolean> = _promptDismissed.asStateFlow()

    private val _autoStartConfirmed = MutableStateFlow(false)
    val autoStartConfirmed: StateFlow<Boolean> = _autoStartConfirmed.asStateFlow()

    fun init(context: Context) {
        val sp = ensurePrefs(context)
        _displayMode.value = readDisplayMode(sp)
        _promptDismissed.value = sp.getBoolean(KEY_PROMPT_DISMISSED, false)
        _autoStartConfirmed.value = sp.getBoolean(KEY_AUTO_START_CONFIRMED, false)
    }

    private fun readDisplayMode(sp: SharedPreferences): RecordingBackgroundDisplayMode {
        val stored = sp.getString(KEY_BACKGROUND_DISPLAY_MODE, null)
        if (stored != null) return RecordingBackgroundDisplayMode.fromPref(stored)
        // 兼容旧版开关：若之前手动关闭了自绘胶囊，平滑迁移为「系统实况」，否则默认「自动」
        if (sp.contains(KEY_LEGACY_FLOATING_ISLAND_ENABLED) &&
            !sp.getBoolean(KEY_LEGACY_FLOATING_ISLAND_ENABLED, true)
        ) {
            return RecordingBackgroundDisplayMode.SYSTEM_LIVE
        }
        return RecordingBackgroundDisplayMode.AUTO
    }

    private fun ensurePrefs(context: Context): SharedPreferences {
        prefs?.let { return it }
        return synchronized(this) {
            prefs ?: context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .also { sp ->
                    prefs = sp
                    _displayMode.value = readDisplayMode(sp)
                    _promptDismissed.value = sp.getBoolean(KEY_PROMPT_DISMISSED, false)
                    _autoStartConfirmed.value = sp.getBoolean(KEY_AUTO_START_CONFIRMED, false)
                }
        }
    }

    fun setDisplayMode(context: Context, mode: RecordingBackgroundDisplayMode) {
        ensurePrefs(context).edit().putString(KEY_BACKGROUND_DISPLAY_MODE, mode.prefValue).apply()
        _displayMode.value = mode
        val appCtx = context.applicationContext
        RecordingFloatingIsland.refreshVisibility(appCtx)
        // 若正在后台/前台录音，即时同步通知形态（避免切换模式后通知仍停留在旧通道）
        val phase = AudioRecordingService.state.value.phase
        if (phase == RecordingPhase.RECORDING || phase == RecordingPhase.PAUSED) {
            AudioRecordingService.sendAction(appCtx, AudioRecordingService.ACTION_REFRESH_NOTIFICATION)
        }
    }

    fun setPromptDismissed(context: Context, dismissed: Boolean) {
        ensurePrefs(context).edit().putBoolean(KEY_PROMPT_DISMISSED, dismissed).apply()
        _promptDismissed.value = dismissed
    }

    fun markAutoStartConfirmed(context: Context, confirmed: Boolean = true) {
        ensurePrefs(context).edit().putBoolean(KEY_AUTO_START_CONFIRMED, confirmed).apply()
        _autoStartConfirmed.value = confirmed
    }

    fun resolveEffectiveDisplay(
        mode: RecordingBackgroundDisplayMode,
        systemLiveUpdatesSupported: Boolean,
    ): EffectiveRecordingDisplay = when (mode) {
        RecordingBackgroundDisplayMode.AUTO ->
            if (systemLiveUpdatesSupported) {
                EffectiveRecordingDisplay.SYSTEM_LIVE
            } else {
                EffectiveRecordingDisplay.FLOATING_CAPSULE
            }
        RecordingBackgroundDisplayMode.SYSTEM_LIVE -> EffectiveRecordingDisplay.SYSTEM_LIVE
        RecordingBackgroundDisplayMode.FLOATING_CAPSULE -> EffectiveRecordingDisplay.FLOATING_CAPSULE
    }

    fun resolveEffectiveDisplay(context: Context): EffectiveRecordingDisplay {
        ensurePrefs(context)
        val systemLiveReady = areNotificationsEnabled(context) && canPostPromotedLiveUpdates(context)
        return resolveEffectiveDisplay(_displayMode.value, systemLiveReady)
    }

    fun inspectStatus(context: Context): RecordingKeepAliveStatus {
        ensurePrefs(context)
        val batteryIgnored = isIgnoringBatteryOptimizations(context)
        val notificationsEnabled = areNotificationsEnabled(context)
        val liveUpdatesAllowed = canPostPromotedLiveUpdates(context)
        val overlayAvailable = canShowFloatingIsland(context)
        return RecordingKeepAliveStatus(
            batteryIgnored = batteryIgnored,
            autoStartConfirmed = _autoStartConfirmed.value,
            notificationsEnabled = notificationsEnabled,
            liveUpdatesAllowed = liveUpdatesAllowed,
            overlayAvailable = overlayAvailable,
            displayMode = _displayMode.value,
        )
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    fun areNotificationsEnabled(context: Context): Boolean =
        runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(true)

    /**
     * Android 16 (API 36+) 原生实况通知能力检查（兼容 compileSdk 35，通过反射探测）。
     */
    fun canPostPromotedLiveUpdates(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return runCatching {
            val method = NotificationManager::class.java.getMethod("canPostPromotedNotifications")
            (method.invoke(nm) as? Boolean) ?: false
        }.getOrDefault(false)
    }

    fun canShowFloatingIsland(context: Context): Boolean {
        if (ScreenLensRuntime.accessibilityBridge != null) return true
        return runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
    }

    fun describeEffectiveDisplay(status: RecordingKeepAliveStatus): String = when (status.displayMode) {
        RecordingBackgroundDisplayMode.AUTO -> when (status.effectiveDisplay) {
            EffectiveRecordingDisplay.SYSTEM_LIVE -> "当前自动使用系统原生实况岛，不叠加自绘悬浮窗"
            EffectiveRecordingDisplay.FLOATING_CAPSULE -> if (status.overlayAvailable) {
                "当前自动使用悬浮胶囊（支持实时字幕预览），通知栏保持安静"
            } else {
                "开启悬浮窗权限后，切到后台自动显示顶部录音胶囊"
            }
        }
        RecordingBackgroundDisplayMode.SYSTEM_LIVE -> when {
            !status.notificationsEnabled -> "需开启通知权限以在状态栏和锁屏显示录音计时"
            status.liveUpdatesAllowed -> "使用系统原生实况岛，不占用悬浮窗"
            Build.VERSION.SDK_INT >= 36 -> "基础通知已开，可在系统通知页打开「实况更新」获得岛状提示"
            else -> "录音时仅在通知栏显示计时与快捷按钮，不弹悬浮胶囊"
        }
        RecordingBackgroundDisplayMode.FLOATING_CAPSULE -> if (status.overlayAvailable) {
            "切到后台显示墨玉胶囊与实时双语字幕，通知栏安静不叠窗"
        } else {
            "需要开启悬浮窗权限才能在后台显示悬浮胶囊"
        }
    }

    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationSettings(context: Context) {
        val pkgUri = Uri.parse("package:${context.packageName}")
        val candidates = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply { data = pkgUri },
            Intent().setComponent(
                ComponentName(
                    "com.miui.powerkeeper",
                    "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
                ),
            ).apply {
                putExtra("package_name", context.packageName)
                putExtra("package_label", "万事屋")
            },
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            appDetailsIntent(context),
        )
        launchFirstAvailable(context, candidates)
    }

    fun openAutoStartSettings(context: Context) {
        val pkg = context.packageName
        val candidates = listOf(
            Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity",
                ),
            ),
            Intent().setComponent(
                ComponentName(
                    "com.hihonor.systemmanager",
                    "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                ),
            ),
            Intent().setComponent(
                ComponentName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                ),
            ),
            Intent().setComponent(
                ComponentName(
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.permission.startup.StartupAppListActivity",
                ),
            ),
            Intent().setComponent(
                ComponentName(
                    "com.oplus.battery",
                    "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity",
                ),
            ),
            Intent().setComponent(
                ComponentName(
                    "com.iqoo.secure",
                    "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
                ),
            ),
            appDetailsIntent(context).apply { putExtra("package", pkg) },
        )
        markAutoStartConfirmed(context, true)
        launchFirstAvailable(context, candidates)
    }

    fun openNotificationSettings(context: Context) {
        val candidates = listOf(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            },
            appDetailsIntent(context),
        )
        launchFirstAvailable(context, candidates)
    }

    fun openOverlayPermissionSettings(context: Context) {
        val candidates = listOf(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
            appDetailsIntent(context),
        )
        launchFirstAvailable(context, candidates)
    }

    private fun appDetailsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        )

    private fun launchFirstAvailable(context: Context, intents: List<Intent>) {
        val pm = context.packageManager
        for (raw in intents) {
            val intent = Intent(raw).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolvable = runCatching { pm.resolveActivity(intent, 0) != null }.getOrDefault(false)
            if (!resolvable) continue
            val started = runCatching { context.startActivity(intent) }.isSuccess
            if (started) return
        }
        runCatching {
            context.startActivity(appDetailsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun isXiaomiFamilyDevice(): Boolean {
        val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        return brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco")
    }
}

@Composable
fun RecordingKeepAliveDialog(
    onDismiss: () -> Unit,
    primaryButtonText: String = "完成",
    onPrimaryAction: () -> Unit = onDismiss,
    showDismissForever: Boolean = true,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val extColors = LocalYorozuyaColors.current

    val displayMode by RecordingKeepAliveHelper.displayMode.collectAsState()
    val autoStartDone by RecordingKeepAliveHelper.autoStartConfirmed.collectAsState()
    var status by remember(displayMode, autoStartDone) {
        mutableStateOf(RecordingKeepAliveHelper.inspectStatus(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                status = RecordingKeepAliveHelper.inspectStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isXiaomi = remember { RecordingKeepAliveHelper.isXiaomiFamilyDevice() }

    YorozuyaDialog(
        title = "后台录音防中断",
        subtitle = "切去回消息或锁屏时，开启以下设置可避免系统误杀录音（已就绪 ${status.readyCount}/${status.totalCount}）",
        onDismissRequest = onDismiss,
        scrollableBody = true,
        actions = {
            if (showDismissForever) {
                YorozuyaGhostButton(
                    text = "不再提醒",
                    height = 38.dp,
                    onClick = {
                        RecordingKeepAliveHelper.setPromptDismissed(context, true)
                        onPrimaryAction()
                    },
                )
            }
            Spacer(Modifier.weight(1f))
            YorozuyaIvoryButton(
                text = primaryButtonText,
                height = 38.dp,
                onClick = onPrimaryAction,
            )
        },
    ) {
        KeepAliveCheckItem(
            icon = Icons.Outlined.BatteryChargingFull,
            title = "电池策略设为「无限制」",
            subtitle = if (status.batteryIgnored) {
                "已允许后台持续运行"
            } else {
                "防止切到后台或锁屏后被省电策略中断"
            },
            ready = status.batteryIgnored,
            actionLabel = "去设置",
            onAction = { RecordingKeepAliveHelper.openBatteryOptimizationSettings(context) },
        )

        KeepAliveCheckItem(
            icon = Icons.Outlined.PowerSettingsNew,
            title = "允许后台自启动",
            subtitle = if (status.autoStartConfirmed) {
                "已引导配置，可随时复查"
            } else if (isXiaomi) {
                "澎湃 OS 请在自启动管理里打开「万事屋」"
            } else {
                "允许在后台保持录音服务稳定运行"
            },
            ready = status.autoStartConfirmed,
            actionLabel = if (status.autoStartConfirmed) "查看" else "去开启",
            onAction = { RecordingKeepAliveHelper.openAutoStartSettings(context) },
        )

        KeepAliveCheckItem(
            icon = Icons.Outlined.NotificationsActive,
            title = "常驻录音通知",
            subtitle = when {
                !status.notificationsEnabled -> "开启通知以在状态栏和锁屏显示录音计时"
                status.liveUpdatesAllowed -> "通知与实况提示已就绪"
                Build.VERSION.SDK_INT >= 36 -> "基础通知已开启，可在系统通知页打开「实况更新」"
                else -> "录音时将在通知栏显示计时与快捷按钮"
            },
            ready = status.notificationsEnabled,
            actionLabel = if (status.notificationsEnabled && Build.VERSION.SDK_INT >= 36 && !status.liveUpdatesAllowed) {
                "去开启"
            } else {
                "去设置"
            },
            onAction = { RecordingKeepAliveHelper.openNotificationSettings(context) },
        )

        // 第 4 项：后台显示样式三档互斥选择（自动 / 系统实况 / 悬浮胶囊）
        val modes = RecordingBackgroundDisplayMode.entries
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = extColors.inputSurface,
            border = BorderStroke(
                1.dp,
                if (status.displayReady) extColors.success.copy(alpha = 0.28f) else extColors.hairline,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(
                                if (status.displayReady) {
                                    extColors.success.copy(alpha = 0.14f)
                                } else {
                                    extColors.brandWarm.copy(alpha = 0.14f)
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PictureInPictureAlt,
                            contentDescription = null,
                            tint = if (status.displayReady) extColors.success else extColors.brandWarm,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "后台状态显示",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = RecordingKeepAliveHelper.describeEffectiveDisplay(status),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                YorozuyaSegmentedBar(
                    options = modes.map { it.label },
                    selectedIndex = modes.indexOf(displayMode).coerceAtLeast(0),
                    onSelect = { idx ->
                        RecordingKeepAliveHelper.setDisplayMode(context, modes[idx])
                        status = RecordingKeepAliveHelper.inspectStatus(context)
                    },
                )
                if (status.effectiveDisplay == EffectiveRecordingDisplay.FLOATING_CAPSULE && !status.overlayAvailable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        YorozuyaGhostButton(
                            text = "开启悬浮窗权限",
                            height = 30.dp,
                            onClick = { RecordingKeepAliveHelper.openOverlayPermissionSettings(context) },
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = extColors.hairline)

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = extColors.brandWarm.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.22f)),
        ) {
            Text(
                text = if (isXiaomi) {
                    "小技巧：长时间录音前，可在多任务界面长按「万事屋」卡片点击小锁图标，一键清理时不会误关录音。"
                } else {
                    "小技巧：在多任务列表里锁定「万事屋」卡片，可防止一键清理内存时意外中断录音。"
                },
                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 17.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            )
        }
    }
}

@Composable
private fun KeepAliveCheckItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    ready: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val accent: Color = if (ready) extColors.success else extColors.brandWarm

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = extColors.inputSurface,
        border = BorderStroke(
            1.dp,
            if (ready) extColors.success.copy(alpha = 0.28f) else extColors.hairline,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (ready) Icons.Outlined.CheckCircle else icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(17.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (ready) {
                Text(
                    text = "已就绪",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = extColors.success,
                )
            } else {
                YorozuyaGhostButton(
                    text = actionLabel,
                    height = 30.dp,
                    onClick = onAction,
                )
            }
        }
    }
}
