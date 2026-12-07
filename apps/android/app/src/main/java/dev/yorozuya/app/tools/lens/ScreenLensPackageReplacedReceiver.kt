package dev.yorozuya.app.tools.lens

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 应用覆盖安装升级完成后，自动恢复更新前已开启的屏幕翻译悬浮球。
 * ACTION_MY_PACKAGE_REPLACED 属于系统前台服务启动豁免广播，可安全唤醒悬浮球宿主服务。
 */
class ScreenLensPackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        FloatingLensController.restoreIfNeeded(
            context = context.applicationContext,
            allowForegroundService = true,
        )
    }
}
