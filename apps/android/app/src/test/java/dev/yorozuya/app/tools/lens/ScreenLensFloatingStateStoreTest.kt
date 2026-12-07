package dev.yorozuya.app.tools.lens

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenLensFloatingStateStoreTest {

    @Test
    fun `off desired state never triggers restore`() {
        assertEquals(
            FloatingRestoreAction.NONE,
            ScreenLensFloatingStateStore.decideRestoreAction(
                desired = PersistedFloatingState.OFF,
                alreadyVisible = false,
                alreadyStashed = false,
                hasAccessibilityHost = true,
                canDrawOverlays = true,
                allowForegroundService = true,
            ),
        )
    }

    @Test
    fun `visible desired state prefers accessibility host and falls back to overlay service`() {
        // 无障碍宿主就绪 -> 即使不允许启动 FGS 也可直接秒恢复
        assertEquals(
            FloatingRestoreAction.ATTACH_ACCESSIBILITY,
            ScreenLensFloatingStateStore.decideRestoreAction(
                desired = PersistedFloatingState.VISIBLE,
                alreadyVisible = false,
                alreadyStashed = false,
                hasAccessibilityHost = true,
                canDrawOverlays = true,
                allowForegroundService = false,
            ),
        )
        // 无障碍未连但有悬浮窗权限 + 允许 FGS -> 启动 OverlayService 恢复
        assertEquals(
            FloatingRestoreAction.START_OVERLAY_SHOW,
            ScreenLensFloatingStateStore.decideRestoreAction(
                desired = PersistedFloatingState.VISIBLE,
                alreadyVisible = false,
                alreadyStashed = false,
                hasAccessibilityHost = false,
                canDrawOverlays = true,
                allowForegroundService = true,
            ),
        )
        // 已经显示时幂等不重复恢复
        assertEquals(
            FloatingRestoreAction.NONE,
            ScreenLensFloatingStateStore.decideRestoreAction(
                desired = PersistedFloatingState.VISIBLE,
                alreadyVisible = true,
                alreadyStashed = false,
                hasAccessibilityHost = true,
                canDrawOverlays = true,
                allowForegroundService = true,
            ),
        )
    }

    @Test
    fun `stashed desired state restores notification stash when allowed`() {
        assertEquals(
            FloatingRestoreAction.START_OVERLAY_STASH,
            ScreenLensFloatingStateStore.decideRestoreAction(
                desired = PersistedFloatingState.STASHED,
                alreadyVisible = false,
                alreadyStashed = false,
                hasAccessibilityHost = true,
                canDrawOverlays = false,
                allowForegroundService = true,
            ),
        )
        assertEquals(
            FloatingRestoreAction.NONE,
            ScreenLensFloatingStateStore.decideRestoreAction(
                desired = PersistedFloatingState.STASHED,
                alreadyVisible = false,
                alreadyStashed = true,
                hasAccessibilityHost = true,
                canDrawOverlays = true,
                allowForegroundService = true,
            ),
        )
    }
}
