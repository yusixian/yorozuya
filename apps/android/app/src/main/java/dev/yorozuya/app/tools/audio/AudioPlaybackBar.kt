package dev.yorozuya.app.tools.audio

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.theme.LocalYorozuyaSpacing
import dev.yorozuya.app.core.util.TimeUtil
import kotlinx.coroutines.delay
import java.io.File

private val PLAYBACK_SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

/**
 * 基于 Media3 ExoPlayer 的多切片无缝倍速播放器，配置标准媒体音频焦点与异常反馈。
 */
@Composable
fun AudioPlaybackBar(
    record: CaptureRecord,
    mediaRootDir: File,
    modifier: Modifier = Modifier,
) {
    val audioChunks = remember(record.mediaItems) {
        record.mediaItems
            .filter { it.kind == MediaKind.AUDIO_CHUNK }
            .sortedBy { it.chunkIndex ?: Int.MAX_VALUE }
    }
    if (audioChunks.isEmpty()) return

    val context = LocalContext.current
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current

    var playbackError by remember(record.id) { mutableStateOf<String?>(null) }
    val totalBytes = remember(audioChunks) { audioChunks.sumOf { it.sizeBytes } }

    val player = remember(record.id, audioChunks.size) {
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        ExoPlayer.Builder(context)
            .setAudioAttributes(attrs, true)
            .build()
            .apply {
                val items = audioChunks.mapNotNull { chunk ->
                    val file = File(mediaRootDir, chunk.relativePath)
                    if (file.exists() && file.length() > 0L) ExoMediaItem.fromUri(Uri.fromFile(file)) else null
                }
                if (items.isNotEmpty()) {
                    setMediaItems(items)
                    prepare()
                } else {
                    playbackError = "音频文件不存在或为空"
                }
            }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playbackError = "播放失败：${error.errorCodeName}"
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    player.seekTo(0, 0L)
                    player.pause()
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    var isPlaying by remember(player) { mutableStateOf(false) }
    var speed by remember(player) { mutableFloatStateOf(1.0f) }
    var currentChunkIdx by remember(player) { mutableIntStateOf(0) }
    var currentPosMs by remember(player) { mutableLongStateOf(0L) }
    val totalMs = remember(audioChunks) { AudioChunkLocator.totalDurationMs(audioChunks) }

    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            currentChunkIdx = player.currentMediaItemIndex
            currentPosMs = player.currentPosition.coerceAtLeast(0L)
            delay(350L)
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, extColors.hairline),
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            playbackError = null
                            if (player.isPlaying) {
                                player.pause()
                            } else {
                                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                                player.play()
                            }
                            isPlaying = player.isPlaying
                        },
                        modifier = Modifier.defaultMinSize(48.dp, 48.dp),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = extColors.brandWarm,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Column {
                        Text(
                            text = "第 ${currentChunkIdx + 1}/${audioChunks.size} 段 · ${(totalBytes / 1024L).coerceAtLeast(1L)} KB",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "${TimeUtil.formatDurationMs(currentPosMs)} / ${TimeUtil.formatDurationMs(totalMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            playbackError?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PLAYBACK_SPEEDS.forEach { sp ->
                    FilterChip(
                        selected = speed == sp,
                        onClick = {
                            speed = sp
                            player.playbackParameters = PlaybackParameters(sp)
                        },
                        label = { Text("${sp}x", style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            if (record.marks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    record.marks.forEach { mark ->
                        AssistChip(
                            onClick = {
                                val target = AudioChunkLocator.resolveSeekTarget(audioChunks, mark.offsetMs)
                                player.seekTo(target.mediaItemIndex, target.positionInChunkMs)
                                player.play()
                            },
                            leadingIcon = { Icon(Icons.Outlined.Bookmark, contentDescription = null) },
                            label = {
                                Text(
                                    text = "${TimeUtil.formatDurationMs(mark.offsetMs)} ${mark.label.orEmpty()}".trim(),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}
