package dev.yorozuya.app.tools.lens

import android.content.Context
import android.content.SharedPreferences

/**
 * 悬浮球期望状态（仅记录用户意图，进程被系统回收或版本覆盖更新时保持不变）。
 */
enum class PersistedFloatingState(val wireValue: String) {
    OFF("off"),
    VISIBLE("visible"),
    STASHED("stashed");

    companion object {
        fun fromWire(raw: String?): PersistedFloatingState =
            entries.firstOrNull { it.wireValue == raw } ?: OFF
    }
}

enum class FloatingRestoreAction {
    NONE,
    ATTACH_ACCESSIBILITY,
    START_OVERLAY_SHOW,
    START_OVERLAY_STASH,
}

object ScreenLensFloatingStateStore {
    private const val PREFS_NAME = "yorozuya_screen_lens_floating_state"
    private const val KEY_DESIRED_STATE = "desired_floating_state"

    @Volatile
    private var prefs: SharedPreferences? = null

    private fun ensurePrefs(context: Context): SharedPreferences {
        prefs?.let { return it }
        return synchronized(this) {
            prefs ?: context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .also { prefs = it }
        }
    }

    fun readDesiredState(context: Context): PersistedFloatingState {
        val raw = ensurePrefs(context).getString(KEY_DESIRED_STATE, null)
        return PersistedFloatingState.fromWire(raw)
    }

    fun saveDesiredState(context: Context, state: PersistedFloatingState) {
        ensurePrefs(context).edit().putString(KEY_DESIRED_STATE, state.wireValue).apply()
    }

    /**
     * 纯函数决策器：根据用户持久化意图、当前是否已显示、宿主权限与是否允许启动 FGS，决定如何恢复悬浮球。
     */
    fun decideRestoreAction(
        desired: PersistedFloatingState,
        alreadyVisible: Boolean,
        alreadyStashed: Boolean,
        hasAccessibilityHost: Boolean,
        canDrawOverlays: Boolean,
        allowForegroundService: Boolean,
    ): FloatingRestoreAction = when (desired) {
        PersistedFloatingState.OFF -> FloatingRestoreAction.NONE
        PersistedFloatingState.VISIBLE -> when {
            alreadyVisible -> FloatingRestoreAction.NONE
            hasAccessibilityHost -> FloatingRestoreAction.ATTACH_ACCESSIBILITY
            canDrawOverlays && allowForegroundService -> FloatingRestoreAction.START_OVERLAY_SHOW
            else -> FloatingRestoreAction.NONE
        }
        PersistedFloatingState.STASHED -> when {
            alreadyVisible || alreadyStashed -> FloatingRestoreAction.NONE
            allowForegroundService && (hasAccessibilityHost || canDrawOverlays) -> FloatingRestoreAction.START_OVERLAY_STASH
            else -> FloatingRestoreAction.NONE
        }
    }
}
