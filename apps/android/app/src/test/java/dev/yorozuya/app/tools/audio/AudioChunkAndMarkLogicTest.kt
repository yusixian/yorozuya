package dev.yorozuya.app.tools.audio

import dev.yorozuya.app.core.model.ChunkStatus
import dev.yorozuya.app.core.model.MediaItem
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.util.UuidV7
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioChunkAndMarkLogicTest {

    private fun chunk(index: Int, durationMs: Long, status: ChunkStatus): MediaItem = MediaItem(
        id = UuidV7.generate(),
        kind = MediaKind.AUDIO_CHUNK,
        mimeType = "audio/mp4",
        relativePath = "records/rec/chunk_%03d.m4a".format(index),
        sizeBytes = 500_000L,
        sha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
        durationMs = durationMs,
        chunkIndex = index,
        capturedAt = "2026-06-15T06:20:00Z",
        chunkStatus = status,
        chunkTranscript = if (status == ChunkStatus.DONE) "cached transcript $index" else null,
    )

    @Test
    fun `resolveSeekTarget maps global mark offset across multiple chunks accurately`() {
        val chunks = listOf(
            chunk(index = 0, durationMs = 240_000L, status = ChunkStatus.DONE),
            chunk(index = 1, durationMs = 240_000L, status = ChunkStatus.DONE),
            chunk(index = 2, durationMs = 95_000L, status = ChunkStatus.SAVED),
        )

        val first = AudioChunkLocator.resolveSeekTarget(chunks, 125_000L)
        assertEquals(0, first.mediaItemIndex)
        assertEquals(125_000L, first.positionInChunkMs)

        val second = AudioChunkLocator.resolveSeekTarget(chunks, 255_000L)
        assertEquals(1, second.mediaItemIndex)
        assertEquals(15_000L, second.positionInChunkMs)

        val third = AudioChunkLocator.resolveSeekTarget(chunks, 500_000L)
        assertEquals(2, third.mediaItemIndex)
        assertEquals(20_000L, third.positionInChunkMs)
    }

    @Test
    fun `countPendingOrFailedChunks skips cached DONE chunks`() {
        val chunks = listOf(
            chunk(0, 240_000L, ChunkStatus.DONE),
            chunk(1, 240_000L, ChunkStatus.FAILED),
            chunk(2, 120_000L, ChunkStatus.SAVED),
        )

        assertEquals(2, AudioChunkLocator.countPendingOrFailedChunks(chunks))
        assertEquals(600_000L, AudioChunkLocator.totalDurationMs(chunks))
    }
}
