package dev.yorozuya.app.tools.lens

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.yorozuya.app.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference

/**
 * 屏幕共享/投影前台服务（MediaProjection）：
 * - 严格遵守 Android 14–16 规范：先 startForeground(FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)，再获取 MediaProjection。
 * - 支持 Android 14+ 单应用捕获，监听 onCapturedContentResize 动态重建 ImageReader/VirtualDisplay，折叠屏开合不拉伸变形。
 * - 严格处理 ImageReader rowStride 对齐，零花屏、零限频毫秒级取帧。
 */
class ScreenProjectionService : Service(), ProjectionCaptureBridge {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    @Volatile
    private var reusablePaddedBitmap: Bitmap? = null
    @Volatile
    private var cachedFrameWidth: Int = 0
    @Volatile
    private var cachedFrameHeight: Int = 0
    @Volatile
    private var lastFrameCopiedAtMs: Long = 0L
    private val pendingCapture = AtomicReference<CompletableDeferred<Bitmap>?>(null)
    private val frameLock = Any()

    private var currentWidth: Int = 0
    private var currentHeight: Int = 0
    private var currentDpi: Int = 320

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopProjectionAndSelf()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (width <= 0 || height <= 0) return
            if (width == currentWidth && height == currentHeight) return
            rebuildSurface(width, height)
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            ScreenLensRuntime.setProjectionState(active = mediaProjection != null, visible = isVisible)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopProjectionAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startAsMediaProjectionForeground()
                startProjection(resultCode, resultData)
            }
        }
        return START_NOT_STICKY
    }

    private fun startAsMediaProjectionForeground() {
        ensureNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startProjection(resultCode: Int, resultData: Intent) {
        releaseProjectionResources()

        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching { mgr.getMediaProjection(resultCode, resultData) }.getOrNull()
        if (projection == null) {
            ScreenLensRuntime.reportError("无法建立屏幕共享会话，请重新授权")
            stopProjectionAndSelf()
            return
        }

        val thread = HandlerThread("yorozuya-projection").apply { start() }
        captureThread = thread
        captureHandler = Handler(thread.looper)

        mediaProjection = projection
        projection.registerCallback(projectionCallback, captureHandler)

        val metrics = resolveDisplayBounds()
        currentWidth = metrics.first
        currentHeight = metrics.second
        currentDpi = resources.displayMetrics.densityDpi

        val reader = createImageReader(currentWidth, currentHeight)
        imageReader = reader
        virtualDisplay = projection.createVirtualDisplay(
            "YorozuyaScreenLens",
            currentWidth,
            currentHeight,
            currentDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            captureHandler,
        )

        ScreenLensRuntime.projectionBridge = this
        ScreenLensRuntime.setProjectionState(active = true, visible = true)
        ScreenLensRuntime.reportError(null)

        // 若用户未开悬浮球，开启投影后自动唤起悬浮耳标
        FloatingLensController.show(applicationContext)
    }

    private fun rebuildSurface(width: Int, height: Int) {
        currentWidth = width
        currentHeight = height
        val oldReader = imageReader
        val newReader = createImageReader(width, height)
        imageReader = newReader
        virtualDisplay?.apply {
            resize(width, height, currentDpi)
            surface = newReader.surface
        }
        oldReader?.setOnImageAvailableListener(null, null)
        runCatching { oldReader?.close() }
    }

    private fun createImageReader(width: Int, height: Int): ImageReader {
        return ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener(
                { reader ->
                    var image: Image? = null
                    try {
                        image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                        val waiting = pendingCapture.getAndSet(null)
                        val now = SystemClock.uptimeMillis()
                        // 平时刷屏 60~120fps 时直接跳过 98% 的帧（0 堆分配、0 GC），
                        // 仅当主动请求截帧或距上次缓存 >= 450ms 时复用单张 Bitmap 更新画面！
                        if (waiting == null && reusablePaddedBitmap != null && now - lastFrameCopiedAtMs < IDLE_CACHE_INTERVAL_MS) {
                            return@setOnImageAvailableListener
                        }
                        val snapshot = copyImageIntoReusableAndSnapshot(image, needSnapshot = waiting != null)
                        lastFrameCopiedAtMs = now
                        if (waiting != null && snapshot != null) {
                            waiting.complete(snapshot)
                        }
                    } catch (_: Throwable) {
                        // 单帧异常忽略，继续等下一帧
                    } finally {
                        runCatching { image?.close() }
                    }
                },
                captureHandler,
            )
        }
    }

    private fun copyImageIntoReusableAndSnapshot(image: Image, needSnapshot: Boolean): Bitmap? {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val width = image.width
        val height = image.height
        val rowPadding = rowStride - pixelStride * width
        val paddedWidth = width + rowPadding / pixelStride

        synchronized(frameLock) {
            var reusable = reusablePaddedBitmap
            if (reusable == null || reusable.isRecycled || reusable.width != paddedWidth || reusable.height != height) {
                reusable = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
                reusablePaddedBitmap = reusable
            }
            buffer.rewind()
            reusable.copyPixelsFromBuffer(buffer)
            cachedFrameWidth = width
            cachedFrameHeight = height
            if (!needSnapshot) return null
            return cropExactFrameLocked(reusable, width, height)
        }
    }

    private fun cropExactFrameLocked(padded: Bitmap, width: Int, height: Int): Bitmap {
        val w = width.coerceIn(1, padded.width)
        val h = height.coerceIn(1, padded.height)
        return Bitmap.createBitmap(padded, 0, 0, w, h)
    }

    private fun resolveDisplayBounds(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            b.width().coerceAtLeast(360) to b.height().coerceAtLeast(640)
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels.coerceAtLeast(360) to dm.heightPixels.coerceAtLeast(640)
        }
    }

    override fun isActive(): Boolean = mediaProjection != null

    override suspend fun acquireLatestFrame(): Result<Bitmap> = withContext(Dispatchers.Default) {
        // 优先等待 90ms 拿到最新一帧；若画面静止无新帧刷入，直接拷贝复用缓存帧（< 5ms）
        val deferred = CompletableDeferred<Bitmap>()
        pendingCapture.getAndSet(deferred)?.cancel()
        val fresh = withTimeoutOrNull(90L) { deferred.await() }
        if (fresh != null && !fresh.isRecycled) {
            return@withContext Result.success(fresh)
        }
        pendingCapture.compareAndSet(deferred, null)

        repeat(6) {
            synchronized(frameLock) {
                val frame = reusablePaddedBitmap
                if (frame != null && !frame.isRecycled && cachedFrameWidth > 0 && cachedFrameHeight > 0) {
                    return@withContext Result.success(cropExactFrameLocked(frame, cachedFrameWidth, cachedFrameHeight))
                }
            }
            delay(35)
        }
        Result.failure(IllegalStateException("尚未收到投影画面，请确认目标应用在前台显示"))
    }

    private fun releaseProjectionResources() {
        if (ScreenLensRuntime.projectionBridge === this) {
            ScreenLensRuntime.projectionBridge = null
        }
        ScreenLensRuntime.setProjectionState(active = false, visible = false)

        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
        }
        imageReader = null
        runCatching {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        }
        mediaProjection = null
        runCatching { captureThread?.quitSafely() }
        captureThread = null
        captureHandler = null
        pendingCapture.getAndSet(null)?.cancel()
        synchronized(frameLock) {
            reusablePaddedBitmap = null
            cachedFrameWidth = 0
            cachedFrameHeight = 0
            lastFrameCopiedAtMs = 0L
        }
    }

    private fun stopProjectionAndSelf() {
        releaseProjectionResources()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        releaseProjectionResources()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "屏幕翻译 · 投影采集",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = "仅在启用屏幕共享模式时运行，可随时停止。"
                    },
                )
            }
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, ScreenProjectionService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            3001,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("万事屋 · 屏幕共享模式运行中")
            .setContentText("支持游戏/漫画零限频译屏，点此可随时停止")
            .setOngoing(true)
            .addAction(0, "停止共享", stopPending)
            .build()
    }

    companion object {
        private const val IDLE_CACHE_INTERVAL_MS = 450L
        private const val CHANNEL_ID = "yorozuya_screen_projection"
        private const val NOTIFICATION_ID = 4202
        const val ACTION_START = "dev.yorozuya.app.lens.ACTION_START_PROJECTION"
        const val ACTION_STOP = "dev.yorozuya.app.lens.ACTION_STOP_PROJECTION"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenProjectionService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ScreenProjectionService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
