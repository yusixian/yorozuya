package dev.yorozuya.app.tools.audio

import dev.yorozuya.app.core.model.ChunkStatus
import dev.yorozuya.app.core.model.MediaItem
import dev.yorozuya.app.core.model.MediaKind

data class ChunkSeekTarget(
    val mediaItemIndex: Int,
    val positionInChunkMs: Long,
)

/**
 * 音频多切片定位与状态汇总纯逻辑（与 Android Framework 解耦，便于单元测试）。
 */
object AudioChunkLocator {
    fun resolveSeekTarget(chunks: List<MediaItem>, globalOffsetMs: Long): ChunkSeekTarget {
        val ordered = chunks
            .filter { it.kind == MediaKind.AUDIO_CHUNK }
            .sortedBy { it.chunkIndex ?: Int.MAX_VALUE }
        if (ordered.isEmpty()) return ChunkSeekTarget(0, 0L)

        var remaining = globalOffsetMs.coerceAtLeast(0L)
        ordered.forEachIndexed { idx, chunk ->
            val dur = (chunk.durationMs ?: 0L).coerceAtLeast(0L)
            if (dur > 0L && remaining < dur) {
                return ChunkSeekTarget(idx, remaining)
            }
            if (idx == ordered.lastIndex) {
                return ChunkSeekTarget(idx, remaining.coerceAtMost(dur.coerceAtLeast(remaining)))
            }
            remaining -= dur
        }
        return ChunkSeekTarget(0, 0L)
    }

    fun countPendingOrFailedChunks(chunks: List<MediaItem>): Int =
        chunks.count { item ->
            item.kind == MediaKind.AUDIO_CHUNK &&
                (item.chunkStatus == null || item.chunkStatus == ChunkStatus.SAVED || item.chunkStatus == ChunkStatus.FAILED)
        }

    fun totalDurationMs(chunks: List<MediaItem>): Long =
        chunks.filter { it.kind == MediaKind.AUDIO_CHUNK }.sumOf { it.durationMs ?: 0L }
}
