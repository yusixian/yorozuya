package dev.yorozuya.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.yorozuya.app.tools.audio.AudioRecordingService
import dev.yorozuya.app.tools.lens.FloatingLensController
import dev.yorozuya.app.tools.lens.ScreenLensTileService
import dev.yorozuya.app.ui.YorozuyaApp

class MainActivity : ComponentActivity() {
    private var sharedImageUris by mutableStateOf<List<Uri>>(emptyList())
    private var sharedAudioUri by mutableStateOf<Uri?>(null)
    private var openScreenLensRequested by mutableStateOf(false)
    private var openAudioToolRequested by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        val container = (application as YorozuyaApplication).container
        setContent {
            YorozuyaApp(
                container = container,
                incomingSharedImages = sharedImageUris,
                onConsumeSharedImages = { sharedImageUris = emptyList() },
                incomingSharedAudio = sharedAudioUri,
                onConsumeSharedAudio = { sharedAudioUri = null },
                openScreenLensRequest = openScreenLensRequested,
                onConsumeOpenScreenLens = { openScreenLensRequested = false },
                openAudioToolRequest = openAudioToolRequested,
                onConsumeOpenAudioTool = { openAudioToolRequested = false },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        // 前台兜底：若覆盖更新后系统拦截了升级广播，打开应用时自动恢复悬浮球
        FloatingLensController.restoreIfNeeded(applicationContext, allowForegroundService = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        intent ?: return
        if (intent.getBooleanExtra(ScreenLensTileService.EXTRA_OPEN_SCREEN_LENS, false)) {
            openScreenLensRequested = true
            intent.removeExtra(ScreenLensTileService.EXTRA_OPEN_SCREEN_LENS)
        }
        if (intent.getBooleanExtra(AudioRecordingService.EXTRA_OPEN_AUDIO_TOOL, false)) {
            openAudioToolRequested = true
            intent.removeExtra(AudioRecordingService.EXTRA_OPEN_AUDIO_TOOL)
        }
        val type = intent.type.orEmpty()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = extractSingleStreamUri(intent) ?: return
                when {
                    type.startsWith("image/") -> sharedImageUris = listOf(uri)
                    type.startsWith("audio/") -> sharedAudioUri = uri
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                if (type.startsWith("image/")) {
                    val uris = extractMultipleStreamUris(intent)
                    if (uris.isNotEmpty()) sharedImageUris = uris
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSingleStreamUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    @Suppress("DEPRECATION")
    private fun extractMultipleStreamUris(intent: Intent): List<Uri> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }
}
