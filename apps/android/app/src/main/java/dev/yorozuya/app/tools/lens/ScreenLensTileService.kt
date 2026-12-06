package dev.yorozuya.app.tools.lens

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.yorozuya.app.MainActivity

/**
 * 系统下拉快捷开关磁贴：
 * - 已就绪时一键显隐屏幕翻译悬浮球；
 * - 未授权时按 Android 14+ 规范使用 startActivityAndCollapse(PendingIntent) 打开万事屋引导开启。
 */
class ScreenLensTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        ScreenLensRuntime.refreshPermissions(this)
        val runtime = ScreenLensRuntime.state.value
        if (runtime.floatingVisible) {
            FloatingLensController.hide(applicationContext, keepNotification = false)
            syncTileState()
            return
        }
        if (runtime.canShowFloating) {
            FloatingLensController.show(applicationContext)
            // attachInternal 的配置首帧读取在异步协程中完成，延迟一拍同步磁贴亮起状态
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ syncTileState() }, 220L)
            return
        }

        // 尚未授予权限：跳转主应用屏幕翻译页引导开启
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_OPEN_SCREEN_LENS, true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this,
                4301,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        ScreenLensRuntime.refreshPermissions(this)
        val s = ScreenLensRuntime.state.value
        tile.state = if (s.floatingVisible) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                s.floatingVisible -> s.activeChannelSummary
                s.canShowFloating -> "点击唤出"
                else -> "待授权"
            }
        }
        tile.updateTile()
    }

    companion object {
        const val EXTRA_OPEN_SCREEN_LENS = "extra_open_screen_lens"
    }
}
