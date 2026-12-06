package dev.yorozuya.app.tools.audio

import dev.yorozuya.app.AppForegroundTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingKeepAliveTest {

    @Test
    fun `resolveEffectiveDisplay enforces mutual exclusion across all three modes`() {
        // 自动模式：系统支持实况岛 -> 仅用系统实况，不叠悬浮胶囊
        assertEquals(
            EffectiveRecordingDisplay.SYSTEM_LIVE,
            RecordingKeepAliveHelper.resolveEffectiveDisplay(
                mode = RecordingBackgroundDisplayMode.AUTO,
                systemLiveUpdatesSupported = true,
            ),
        )
        // 自动模式：老系统或未开实况 -> 回退悬浮胶囊
        assertEquals(
            EffectiveRecordingDisplay.FLOATING_CAPSULE,
            RecordingKeepAliveHelper.resolveEffectiveDisplay(
                mode = RecordingBackgroundDisplayMode.AUTO,
                systemLiveUpdatesSupported = false,
            ),
        )
        // 手动指定系统实况 -> 绝不走悬浮胶囊
        assertEquals(
            EffectiveRecordingDisplay.SYSTEM_LIVE,
            RecordingKeepAliveHelper.resolveEffectiveDisplay(
                mode = RecordingBackgroundDisplayMode.SYSTEM_LIVE,
                systemLiveUpdatesSupported = false,
            ),
        )
        // 手动指定悬浮胶囊 -> 即使系统支持实况岛也只走悬浮胶囊（通知降回安静常驻）
        assertEquals(
            EffectiveRecordingDisplay.FLOATING_CAPSULE,
            RecordingKeepAliveHelper.resolveEffectiveDisplay(
                mode = RecordingBackgroundDisplayMode.FLOATING_CAPSULE,
                systemLiveUpdatesSupported = true,
            ),
        )
    }

    @Test
    fun `keep alive status counts all four protections accurately`() {
        val autoWithSystemLive = RecordingKeepAliveStatus(
            batteryIgnored = true,
            autoStartConfirmed = true,
            notificationsEnabled = true,
            liveUpdatesAllowed = true,
            overlayAvailable = false, // 系统实况就绪时不要求悬浮窗权限
            displayMode = RecordingBackgroundDisplayMode.AUTO,
        )
        assertEquals(EffectiveRecordingDisplay.SYSTEM_LIVE, autoWithSystemLive.effectiveDisplay)
        assertTrue(autoWithSystemLive.displayReady)
        assertEquals(4, autoWithSystemLive.readyCount)
        assertTrue(autoWithSystemLive.allReady)

        val autoFallbackWithoutOverlay = autoWithSystemLive.copy(
            liveUpdatesAllowed = false,
            overlayAvailable = false,
        )
        assertEquals(EffectiveRecordingDisplay.FLOATING_CAPSULE, autoFallbackWithoutOverlay.effectiveDisplay)
        assertFalse(autoFallbackWithoutOverlay.displayReady)
        assertEquals(3, autoFallbackWithoutOverlay.readyCount)
        assertFalse(autoFallbackWithoutOverlay.allReady)

        val floatingCapsuleReady = autoFallbackWithoutOverlay.copy(
            overlayAvailable = true,
            displayMode = RecordingBackgroundDisplayMode.FLOATING_CAPSULE,
        )
        assertTrue(floatingCapsuleReady.displayReady)
        assertEquals(4, floatingCapsuleReady.readyCount)
        assertTrue(floatingCapsuleReady.allReady)
    }

    @Test
    fun `foreground tracker toggles on start stop and ignores configuration changes`() {
        AppForegroundTracker.onActivityStarted()
        assertTrue(AppForegroundTracker.isInForeground.value)

        AppForegroundTracker.onActivityStopped(isChangingConfigurations = true)
        assertTrue(AppForegroundTracker.isInForeground.value)

        AppForegroundTracker.onActivityStopped(isChangingConfigurations = false)
        assertFalse(AppForegroundTracker.isInForeground.value)

        AppForegroundTracker.onActivityStarted()
        assertTrue(AppForegroundTracker.isInForeground.value)
    }
}
