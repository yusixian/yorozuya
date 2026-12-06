package dev.yorozuya.app.tools.audio

import dev.yorozuya.app.AppForegroundTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingKeepAliveTest {

    @Test
    fun `keep alive status counts all four protections accurately`() {
        val none = RecordingKeepAliveStatus(
            batteryIgnored = false,
            autoStartConfirmed = false,
            notificationsEnabled = false,
            liveUpdatesAllowed = false,
            overlayAvailable = false,
            floatingIslandEnabled = true,
        )
        assertEquals(0, none.readyCount)
        assertEquals(4, none.totalCount)
        assertFalse(none.allReady)
        assertFalse(none.islandReady)

        val partial = none.copy(
            batteryIgnored = true,
            notificationsEnabled = true,
            overlayAvailable = true,
            floatingIslandEnabled = false,
        )
        assertEquals(2, partial.readyCount)
        assertFalse(partial.islandReady)
        assertFalse(partial.allReady)

        val ready = partial.copy(
            autoStartConfirmed = true,
            floatingIslandEnabled = true,
        )
        assertEquals(4, ready.readyCount)
        assertTrue(ready.islandReady)
        assertTrue(ready.allReady)
    }

    @Test
    fun `foreground tracker toggles on start stop and ignores configuration changes`() {
        AppForegroundTracker.onActivityStarted()
        assertTrue(AppForegroundTracker.isInForeground.value)

        // 屏幕旋转 / 折叠屏展开不应误判为进入后台
        AppForegroundTracker.onActivityStopped(isChangingConfigurations = true)
        assertTrue(AppForegroundTracker.isInForeground.value)

        // 真正退到后台
        AppForegroundTracker.onActivityStopped(isChangingConfigurations = false)
        assertFalse(AppForegroundTracker.isInForeground.value)

        // 回到前台
        AppForegroundTracker.onActivityStarted()
        assertTrue(AppForegroundTracker.isInForeground.value)
    }
}
