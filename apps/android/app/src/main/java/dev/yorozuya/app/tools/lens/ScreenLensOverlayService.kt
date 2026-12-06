package dev.yorozuya.app.tools.lens

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.yorozuya.app.R

/**
 * 悬浮球独立保活与通知栏恢复服务：
 * - 当未开无障碍服务、仅开投影/悬浮窗时，作为稳定的 TYPE_APPLICATION_OVERLAY 宿主；
 * - 当用户将悬浮耳标拖到底部暂隐至通知栏时，点通知一键恢复显示。
 */
class ScreenLensOverlayService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        when (intent?.action) {
            ACTION_STOP -> {
                // 仅卸载自己托管的窗口（若由用户点通知栏「关闭」，同时清理无障碍窗口；不跨宿主误杀刚重开的悬浮球）
                val fromNotification = intent.getBooleanExtra(EXTRA_FROM_NOTIFICATION, false)
                if (fromNotification) {
                    FloatingLensController.hideFromNotification(applicationContext)
                } else {
                    FloatingLensController.detachIfHostedBy(this)
                }
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STASH -> {
                startForegroundCompat(stashed = true)
                FloatingLensController.stashToNotification(applicationContext)
                return START_STICKY
            }
            else -> {
                // 通知栏点击「恢复显示」：优先走已连接的无障碍宿主，否则走本 Service 的悬浮窗宿主，彻底消除无障碍用户点通知无反应的问题
                if (ScreenLensRuntime.accessibilityBridge != null) {
                    FloatingLensController.show(applicationContext)
                    stopForegroundCompat()
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundCompat(stashed = false)
                FloatingLensController.attachFromService(this)
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        isRunning = false
        FloatingLensController.detachIfHostedBy(this)
        super.onDestroy()
    }

    private fun startForegroundCompat(stashed: Boolean) {
        val notification = buildNotification(stashed)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "屏幕翻译悬浮球",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = "保持屏幕翻译悬浮耳标就绪，可一键显隐。"
                    },
                )
            }
        }
    }

    private fun buildNotification(stashed: Boolean): Notification {
        val toggleActionIntent = Intent(this, ScreenLensOverlayService::class.java).apply {
            action = if (stashed) ACTION_SHOW else ACTION_STASH
        }
        val togglePending = PendingIntent.getService(
            this,
            4101,
            toggleActionIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = Intent(this, ScreenLensOverlayService::class.java).apply {
            action = ACTION_STOP
            putExtra(EXTRA_FROM_NOTIFICATION, true)
        }
        val stopPending = PendingIntent.getService(
            this,
            4102,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(if (stashed) "万事屋译屏已暂隐" else "万事屋 · 屏幕翻译已就绪")
            .setContentText(if (stashed) "点击此处立即恢复悬浮耳标" else "拖出贴边琥珀耳标即可选段翻译")
            .setContentIntent(togglePending)
            .setOngoing(true)
            .addAction(0, if (stashed) "恢复显示" else "暂隐", togglePending)
            .addAction(0, "关闭", stopPending)
            .build()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        private const val CHANNEL_ID = "yorozuya_screen_lens_overlay"
        private const val NOTIFICATION_ID = 4201
        const val ACTION_SHOW = "dev.yorozuya.app.lens.ACTION_SHOW_OVERLAY"
        const val ACTION_STASH = "dev.yorozuya.app.lens.ACTION_STASH_OVERLAY"
        const val ACTION_STOP = "dev.yorozuya.app.lens.ACTION_STOP_OVERLAY"
        private const val EXTRA_FROM_NOTIFICATION = "extra_from_notification"

        fun startShow(context: Context) {
            val intent = Intent(context, ScreenLensOverlayService::class.java).apply {
                action = ACTION_SHOW
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startStash(context: Context) {
            val intent = Intent(context, ScreenLensOverlayService::class.java).apply {
                action = ACTION_STASH
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            if (!isRunning) return
            val intent = Intent(context, ScreenLensOverlayService::class.java).apply {
                action = ACTION_STOP
                putExtra(EXTRA_FROM_NOTIFICATION, false)
            }
            runCatching { context.startService(intent) }
        }
    }
}
