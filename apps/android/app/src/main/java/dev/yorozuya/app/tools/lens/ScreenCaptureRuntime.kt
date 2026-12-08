package dev.yorozuya.app.tools.lens

import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class CaptureSourceKind(val label: String) {
    ACCESSIBILITY_NODE("屏幕识别"),
    MEDIA_PROJECTION("屏幕共享"),
    ACCESSIBILITY_SCREENSHOT("单帧截屏"),
}

data class CapturedFrame(
    val bitmap: Bitmap,
    val source: CaptureSourceKind,
    val capturedAtMs: Long = System.currentTimeMillis(),
)

data class ScreenLensRuntimeState(
    val overlayPermissionGranted: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val accessibilityEnabledInSystem: Boolean = false,
    val projectionActive: Boolean = false,
    val projectionContentVisible: Boolean = true,
    val floatingVisible: Boolean = false,
    val temporarilyStashed: Boolean = false,
    val activePackageName: String? = null,
    val lastError: String? = null,
) {
    val canShowFloating: Boolean
        get() = accessibilityConnected || overlayPermissionGranted

    val activeChannelSummary: String
        get() = when {
            accessibilityConnected && projectionActive -> "无障碍 + 屏幕共享"
            projectionActive -> "屏幕共享模式"
            accessibilityConnected -> "无障碍主力模式"
            accessibilityEnabledInSystem -> "无障碍待重连"
            else -> "未开启采集通道"
        }
}

/**
 * 屏幕翻译双通道运行态注册表与统一采集调度器（单进程全局共享）。
 */
object ScreenLensRuntime {

    private val _state = MutableStateFlow(ScreenLensRuntimeState())
    val state: StateFlow<ScreenLensRuntimeState> = _state.asStateFlow()

    @Volatile
    var accessibilityBridge: AccessibilityCaptureBridge? = null

    @Volatile
    var projectionBridge: ProjectionCaptureBridge? = null

    @Volatile
    var onScrollOrWindowChanged: (() -> Unit)? = null

    @Volatile
    var onSensitivePackageStateChanged: ((isSensitive: Boolean) -> Unit)? = null

    fun refreshPermissions(context: Context) {
        val overlayOk = Settings.canDrawOverlays(context)
        val enabledInSystem = isAccessibilityEnabledInSettings(context)
        _state.update {
            it.copy(
                overlayPermissionGranted = overlayOk,
                accessibilityConnected = accessibilityBridge != null,
                accessibilityEnabledInSystem = enabledInSystem,
                projectionActive = projectionBridge?.isActive() == true,
            )
        }
    }

    private fun isAccessibilityEnabledInSettings(context: Context): Boolean = runCatching {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        val pkg = context.packageName
        val fullName = "$pkg/${ScreenLensAccessibilityService::class.java.name}"
        val shortName = "$pkg/.tools.lens.ScreenLensAccessibilityService"
        enabled.split(':').any { token ->
            val t = token.trim()
            t.equals(fullName, ignoreCase = true) || t.equals(shortName, ignoreCase = true)
        }
    }.getOrDefault(false)

    fun setAccessibilityConnected(connected: Boolean) {
        _state.update { it.copy(accessibilityConnected = connected) }
    }

    fun setProjectionState(active: Boolean, visible: Boolean = true) {
        _state.update {
            it.copy(
                projectionActive = active,
                projectionContentVisible = visible,
            )
        }
    }

    fun setFloatingVisibility(visible: Boolean, stashed: Boolean = false) {
        _state.update { it.copy(floatingVisible = visible, temporarilyStashed = stashed) }
    }

    fun updateActivePackage(packageName: String?) {
        _state.update { it.copy(activePackageName = packageName) }
    }

    fun reportError(message: String?) {
        _state.update { it.copy(lastError = message) }
    }

    /**
     * 按偏好与通道可用性抓取单帧屏幕画面：
     * - 优先使用活跃的 MediaProjection（0 限频、毫秒级）；
     * - 其次使用无障碍 Android 11+ 免弹窗 takeScreenshot()（内置 380ms 节流与显存安全释放）。
     */
    suspend fun captureScreenFrame(
        preference: CapturePreference,
        beforeCaptureHideOverlay: suspend () -> Unit = {},
        afterCaptureRestoreOverlay: suspend () -> Unit = {},
    ): Result<CapturedFrame> {
        val proj = projectionBridge
        val a11y = accessibilityBridge

        val tryProjectionFirst = preference != CapturePreference.ACCESSIBILITY_ONLY && proj?.isActive() == true
        if (tryProjectionFirst) {
            // Android 14+ 单应用捕获本身不包含外部悬浮窗；全屏投影时同样快速隐身 1 帧防自拍
            beforeCaptureHideOverlay()
            val frameResult = try {
                proj!!.acquireLatestFrame()
            } finally {
                afterCaptureRestoreOverlay()
            }
            if (frameResult.isSuccess) {
                return frameResult.map { CapturedFrame(bitmap = it, source = CaptureSourceKind.MEDIA_PROJECTION) }
            }
        }

        if (preference != CapturePreference.PROJECTION_ONLY && a11y != null) {
            beforeCaptureHideOverlay()
            val shotResult = try {
                a11y.takeScreenshotSafe()
            } finally {
                afterCaptureRestoreOverlay()
            }
            if (shotResult.isSuccess) {
                return shotResult.map { CapturedFrame(bitmap = it, source = CaptureSourceKind.ACCESSIBILITY_SCREENSHOT) }
            }
            return shotResult.map { CapturedFrame(bitmap = it, source = CaptureSourceKind.ACCESSIBILITY_SCREENSHOT) }
        }

        return Result.failure(
            IllegalStateException("请先开启「无障碍服务」或「屏幕共享」后再使用图像识别"),
        )
    }

    fun snapshotAccessibilityNodes(selfPackageName: String): List<ScreenTextNode> {
        return accessibilityBridge?.snapshotTextNodes(selfPackageName).orEmpty()
    }

    fun hitTestAccessibilityNodeAt(
        x: Int,
        y: Int,
        selfPackageName: String,
        tolerancePx: Int = 0,
    ): ScreenTextNode? {
        return accessibilityBridge?.hitTestTextNodeAt(
            x = x,
            y = y,
            selfPackageName = selfPackageName,
            tolerancePx = tolerancePx,
        )
    }

    fun fillFocusedInputText(selfPackageName: String, text: String): Boolean {
        return accessibilityBridge?.fillFocusedInputText(selfPackageName, text) == true
    }
}

interface AccessibilityCaptureBridge {
    fun snapshotTextNodes(selfPackageName: String): List<ScreenTextNode>
    fun hitTestTextNodeAt(
        x: Int,
        y: Int,
        selfPackageName: String,
        tolerancePx: Int = 0,
    ): ScreenTextNode? = null
    fun fillFocusedInputText(selfPackageName: String, text: String): Boolean = false
    suspend fun takeScreenshotSafe(): Result<Bitmap>
    fun getOverlayHostContext(): Context
}

interface ProjectionCaptureBridge {
    fun isActive(): Boolean
    suspend fun acquireLatestFrame(): Result<Bitmap>
}
