package dev.yorozuya.app.tools.audio

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.ui.components.yorozuyaClickable
import dev.yorozuya.app.ui.components.yorozuyaPressScale
import kotlinx.coroutines.delay
import java.io.File

private val PLAYBACK_SPEEDS = listOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)

/**
 * 极简一行式多切片倍速播放器（1:1 对齐 Anjian fold-v2-workspace .player）。
 * 左侧象牙白圆形播放键 + 中部细进度轨道与等宽时间 + 右侧单击循环倍速胶囊。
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
    val extColors = LocalYorozuyaColors.current

    var playbackError by remember(record.id) { mutableStateOf<String?>(null) }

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
    val chunkOffsets = remember(audioChunks) {
        var acc = 0L
        audioChunks.map { chunk ->
            val start = acc
            acc += (chunk.durationMs ?: 0L).coerceAtLeast(0L)
            start
        }
    }

    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            currentChunkIdx = player.currentMediaItemIndex.coerceIn(0, (audioChunks.lastIndex).coerceAtLeast(0))
            currentPosMs = player.currentPosition.coerceAtLeast(0L)
            delay(250L)
        }
    }

    val haptic = LocalHapticFeedback.current
    var isScrubbing by remember(player) { mutableStateOf(false) }
    var scrubRatio by remember(player) { mutableFloatStateOf(0f) }

    val globalPosMs = (chunkOffsets.getOrElse(currentChunkIdx) { 0L } + currentPosMs).coerceAtMost(totalMs.coerceAtLeast(1L))
    val playbackProgress = if (totalMs > 0L) (globalPosMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) else 0f
    val effectiveProgress = if (isScrubbing) scrubRatio else playbackProgress
    val displayedPosMs = if (isScrubbing && totalMs > 0L) (scrubRatio * totalMs).toLong() else globalPosMs

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = extColors.cardSurface,
        border = BorderStroke(1.dp, extColors.hairline),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 34dp 象牙白圆形播放键（含按压微缩、图标淡变与光学居中微调）
                val playInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .yorozuyaPressScale(playInteraction, pressedScale = 0.92f)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(
                            interactionSource = playInteraction,
                            indication = null,
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            playbackError = null
                            if (player.isPlaying) {
                                player.pause()
                            } else {
                                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                                player.play()
                            }
                            isPlaying = player.isPlaying
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = isPlaying,
                        transitionSpec = {
                            (fadeIn(tween(140)) + scaleIn(initialScale = 0.72f, animationSpec = tween(140))) togetherWith
                                (fadeOut(tween(100)) + scaleOut(targetScale = 0.72f, animationSpec = tween(100)))
                        },
                        label = "playPauseIcon",
                    ) { playing ->
                        Icon(
                            imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playing) "暂停" else "播放",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .size(18.dp)
                                .padding(start = if (playing) 0.dp else 1.dp),
                        )
                    }
                }

                // 细进度轨道（24dp 舒适热区，支持点按跳转 + 横向拖拽寻址）+ 底部等宽时间戳
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val trackHeight by animateDpAsState(
                        targetValue = if (isScrubbing) 6.dp else 4.dp,
                        animationSpec = tween(140),
                        label = "audioTrackHeight",
                    )
                    val thumbSize by animateDpAsState(
                        targetValue = if (isScrubbing) 11.dp else 0.dp,
                        animationSpec = tween(140),
                        label = "audioThumbSize",
                    )
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .pointerInput(totalMs, audioChunks) {
                                detectTapGestures { offset ->
                                    if (size.width > 0 && totalMs > 0L) {
                                        val ratio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        val targetMs = (ratio * totalMs).toLong()
                                        val target = AudioChunkLocator.resolveSeekTarget(audioChunks, targetMs)
                                        player.seekTo(target.mediaItemIndex, target.positionInChunkMs)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }
                            .pointerInput(totalMs, audioChunks) {
                                detectHorizontalDragGestures(
                                    onDragStart = { offset ->
                                        if (size.width > 0 && totalMs > 0L) {
                                            isScrubbing = true
                                            scrubRatio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        }
                                    },
                                    onHorizontalDrag = { change, _ ->
                                        if (size.width > 0 && totalMs > 0L) {
                                            change.consume()
                                            scrubRatio = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        }
                                    },
                                    onDragEnd = {
                                        if (isScrubbing && totalMs > 0L) {
                                            val targetMs = (scrubRatio * totalMs).toLong()
                                            val target = AudioChunkLocator.resolveSeekTarget(audioChunks, targetMs)
                                            player.seekTo(target.mediaItemIndex, target.positionInChunkMs)
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        isScrubbing = false
                                    },
                                    onDragCancel = {
                                        isScrubbing = false
                                    },
                                )
                            },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(trackHeight)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (extColors.isDark) Color(0x1AF4EFE6) else Color(0x1A1F1C19),
                                ),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(effectiveProgress)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(extColors.brandWarm),
                            )
                        }
                        if (thumbSize > 0.dp) {
                            Box(
                                modifier = Modifier
                                    .offset(x = ((maxWidth - thumbSize) * effectiveProgress).coerceAtLeast(0.dp))
                                    .size(thumbSize)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = TimeUtil.formatDurationMs(displayedPosMs),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = if (isScrubbing) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = buildString {
                                if (audioChunks.size > 1) append("${currentChunkIdx + 1}/${audioChunks.size}段 · ")
                                append(TimeUtil.formatDurationMs(totalMs))
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 单击循环倍速胶囊（按压微缩 + 轻触触感）
                val speedInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .yorozuyaPressScale(speedInteraction, pressedScale = 0.94f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(extColors.brandWarm.copy(alpha = 0.14f))
                        .clickable(
                            interactionSource = speedInteraction,
                            indication = null,
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val nextIdx = (PLAYBACK_SPEEDS.indexOf(speed) + 1) % PLAYBACK_SPEEDS.size
                            speed = PLAYBACK_SPEEDS[nextIdx]
                            player.playbackParameters = PlaybackParameters(speed)
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${speed}x",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        ),
                        color = extColors.brandWarm,
                    )
                }
            }

            playbackError?.let { err ->
                Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }

            if (record.marks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    record.marks.forEach { mark ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(extColors.brandWarm.copy(alpha = 0.10f))
                                .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                                    val target = AudioChunkLocator.resolveSeekTarget(audioChunks, mark.offsetMs)
                                    player.seekTo(target.mediaItemIndex, target.positionInChunkMs)
                                    player.play()
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Bookmark,
                                contentDescription = null,
                                tint = extColors.brandWarm,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "${TimeUtil.formatDurationMs(mark.offsetMs)} ${mark.label.orEmpty()}".trim(),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = extColors.brandWarm,
                            )
                        }
                    }
                }
            }
        }
    }
}
