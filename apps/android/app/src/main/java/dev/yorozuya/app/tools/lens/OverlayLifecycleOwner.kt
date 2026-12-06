package dev.yorozuya.app.tools.lens

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * 为 WindowManager 承载的 ComposeView 提供完整 Lifecycle / SavedState / ViewModelStore 宿主。
 */
internal class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    fun onCreateAndResume() {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        lifecycleRegistry.currentState = Lifecycle.State.STARTED
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    fun onDestroy() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        store.clear()
    }

    fun attachTo(view: View) {
        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
        view.setViewTreeViewModelStoreOwner(this)
    }
}

internal object LensHaptics {
    private const val TICK_COOLDOWN_MS = 28L
    private var lastTickAtMs: Long = 0L

    private fun resolveVibrator(context: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()?.takeIf { it.hasVibrator() }

    private fun isSystemHapticEnabled(context: Context): Boolean = runCatching {
        Settings.System.getInt(
            context.contentResolver,
            Settings.System.HAPTIC_FEEDBACK_ENABLED,
            1,
        ) != 0
    }.getOrDefault(true)

    @SuppressLint("MissingPermission")
    private fun vibrateTouch(vibrator: Vibrator, effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attrs = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_TOUCH)
                .build()
            vibrator.vibrate(effect, attrs)
        } else {
            vibrator.vibrate(effect)
        }
    }

    /**
     * 拖拽划过不同文本气泡时的清脆线性马达“哒”微震：
     * 直接通过 Vibrator + USAGE_TOUCH 驱动硬件 PRIMITIVE_TICK / EFFECT_TICK，
     * 解决 Android 14–16 / 澎湃 OS 上无焦点悬浮窗调用 performHapticFeedback 被静音或过弱的问题。
     */
    fun tickSnap(view: View?) {
        if (view == null) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTickAtMs < TICK_COOLDOWN_MS) return
        lastTickAtMs = now

        val ctx = view.context
        if (!isSystemHapticEnabled(ctx)) return
        val vibrator = resolveVibrator(ctx)
        if (vibrator != null) {
            val dispatched = runCatching {
                val effect = when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK) -> {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.72f)
                            .compose()
                    }
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                        VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                    }
                    else -> {
                        VibrationEffect.createOneShot(12L, 160)
                    }
                }
                vibrateTouch(vibrator, effect)
                true
            }.getOrDefault(false)
            if (dispatched) return
        }

        @Suppress("DEPRECATION")
        view.performHapticFeedback(
            HapticFeedbackConstants.CLOCK_TICK,
            HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING,
        )
    }

    /**
     * 拖进左右贴边磁吸区或底部暂隐区时的磁吸“咔哒”反馈。
     */
    fun edgeSnap(view: View?) {
        if (view == null) return
        val ctx = view.context
        if (!isSystemHapticEnabled(ctx)) return
        val vibrator = resolveVibrator(ctx)
        if (vibrator != null) {
            val dispatched = runCatching {
                val effect = when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK) -> {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.78f)
                            .compose()
                    }
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                        VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                    }
                    else -> {
                        VibrationEffect.createOneShot(16L, 200)
                    }
                }
                vibrateTouch(vibrator, effect)
                true
            }.getOrDefault(false)
            if (dispatched) return
        }

        @Suppress("DEPRECATION")
        view.performHapticFeedback(
            HapticFeedbackConstants.VIRTUAL_KEY,
            HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING,
        )
    }

    fun confirm(view: View?) {
        if (view == null) return
        val ctx = view.context
        if (!isSystemHapticEnabled(ctx)) return
        val vibrator = resolveVibrator(ctx)
        if (vibrator != null) {
            val dispatched = runCatching {
                val effect = when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK) -> {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.92f)
                            .compose()
                    }
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                        VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                    }
                    else -> {
                        VibrationEffect.createOneShot(20L, 220)
                    }
                }
                vibrateTouch(vibrator, effect)
                true
            }.getOrDefault(false)
            if (dispatched) return
        }

        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        @Suppress("DEPRECATION")
        view.performHapticFeedback(constant, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
    }
}

/**
 * 为贴边悬浮耳标精确配置系统边缘返回手势排除区（仅排除自身高度，避免全面屏侧滑误返回）。
 */
internal fun View.applyEdgeGestureExclusion() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
    addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
        if (v.width > 0 && v.height > 0) {
            v.systemGestureExclusionRects = listOf(Rect(0, 0, v.width, v.height))
        }
    }
}

/**
 * 等待下一帧 VSync 提交，确保 alpha = 0 隐藏自身浮层已生效再截取硬件帧。
 */
internal suspend fun awaitNextFrame() = suspendCancellableCoroutine { cont ->
    val callback = Choreographer.FrameCallback {
        if (cont.isActive) cont.resume(Unit)
    }
    Choreographer.getInstance().postFrameCallback(callback)
    cont.invokeOnCancellation {
        Choreographer.getInstance().removeFrameCallback(callback)
    }
}
