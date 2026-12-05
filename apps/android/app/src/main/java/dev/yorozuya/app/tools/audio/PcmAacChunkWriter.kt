package dev.yorozuya.app.tools.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

interface PcmAudioChunkWriter {
    val outputFile: File
    val mimeType: String
    fun writePcm(samples: ShortArray, count: Int)
    fun finishAndClose()
}

/**
 * 将 `AudioRecord` 采集的 16kHz Mono 16-bit PCM 实时硬件编码为标准 M4A (AAC-LC) 音频分片。
 * 若部分机型硬件编码器不支持 16kHz AAC，可通过 [createBestEffort] 自动降级为标准 WAV 写入，绝不闪退或丢音频。
 */
class PcmAacChunkWriter(
    override val outputFile: File,
    private val sampleRate: Int = 16_000,
    private val bitRate: Int = 48_000,
) : PcmAudioChunkWriter {
    override val mimeType: String = "audio/mp4"

    private val codec: MediaCodec
    private val muxer: MediaMuxer
    private val bufferInfo = MediaCodec.BufferInfo()
    private var trackIndex = -1
    private var muxerStarted = false
    private var totalSamplesWritten = 0L
    private var closed = false

    init {
        outputFile.parentFile?.mkdirs()
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    override fun writePcm(samples: ShortArray, count: Int) {
        if (closed || count <= 0) return
        val pcmBytes = ByteArray(count * 2)
        ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples, 0, count)

        var offset = 0
        var emptySpins = 0
        while (offset < pcmBytes.size && emptySpins < 20) {
            val inputIndex = codec.dequeueInputBuffer(10_000L)
            if (inputIndex >= 0) {
                emptySpins = 0
                val inputBuffer = codec.getInputBuffer(inputIndex) ?: break
                inputBuffer.clear()
                val toCopy = minOf(inputBuffer.remaining(), pcmBytes.size - offset)
                inputBuffer.put(pcmBytes, offset, toCopy)
                val ptsUs = (totalSamplesWritten * 1_000_000L) / sampleRate
                codec.queueInputBuffer(inputIndex, 0, toCopy, ptsUs, 0)
                totalSamplesWritten += (toCopy / 2)
                offset += toCopy
            } else {
                emptySpins += 1
            }
            drainEncoder(endOfStream = false)
        }
    }

    override fun finishAndClose() {
        if (closed) return
        closed = true
        runCatching {
            val inputIndex = codec.dequeueInputBuffer(10_000L)
            if (inputIndex >= 0) {
                val ptsUs = (totalSamplesWritten * 1_000_000L) / sampleRate
                codec.queueInputBuffer(inputIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            drainEncoder(endOfStream = true)
        }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { if (muxerStarted) muxer.stop() }
        runCatching { muxer.release() }
    }

    private fun drainEncoder(endOfStream: Boolean) {
        val timeoutUs = if (endOfStream) 10_000L else 0L
        var tries = 0
        while (tries < 64) {
            tries += 1
            val outputIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                outputIndex >= 0 -> {
                    val encodedData = codec.getOutputBuffer(outputIndex)
                    if (encodedData != null && bufferInfo.size > 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                        muxerStarted
                    ) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                    }
                    codec.releaseOutputBuffer(outputIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    companion object {
        fun createBestEffort(dir: File, chunkIndex: Int, sampleRate: Int = 16_000): PcmAudioChunkWriter {
            dir.mkdirs()
            val m4aFile = File(dir, "chunk_${"%03d".format(chunkIndex)}.m4a")
            return runCatching {
                PcmAacChunkWriter(m4aFile, sampleRate = sampleRate, bitRate = 48_000)
            }.getOrElse {
                m4aFile.delete()
                val wavFile = File(dir, "chunk_${"%03d".format(chunkIndex)}.wav")
                PcmWavChunkWriter(wavFile, sampleRate = sampleRate)
            }
        }
    }
}

/**
 * 纯 Kotlin 标准 16kHz 16-bit Mono WAV 写入器（零 MediaCodec 依赖，作为任何机型硬件编码异常时的兜底）。
 */
class PcmWavChunkWriter(
    override val outputFile: File,
    private val sampleRate: Int = 16_000,
) : PcmAudioChunkWriter {
    override val mimeType: String = "audio/wav"

    private val raf: RandomAccessFile
    private var dataBytesWritten: Long = 0L
    private var closed = false

    init {
        outputFile.parentFile?.mkdirs()
        raf = RandomAccessFile(outputFile, "rw")
        raf.setLength(0L)
        raf.write(ByteArray(44))
    }

    override fun writePcm(samples: ShortArray, count: Int) {
        if (closed || count <= 0) return
        val bytes = ByteArray(count * 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples, 0, count)
        raf.write(bytes)
        dataBytesWritten += bytes.size
    }

    override fun finishAndClose() {
        if (closed) return
        closed = true
        runCatching {
            val totalDataLen = dataBytesWritten
            val totalFileLen = totalDataLen + 36L
            val byteRate = sampleRate * 2L
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(totalFileLen.toInt())
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16) // PCM chunk size
                putShort(1) // PCM format
                putShort(1) // Mono
                putInt(sampleRate)
                putInt(byteRate.toInt())
                putShort(2) // block align
                putShort(16) // bits per sample
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(totalDataLen.toInt())
            }.array()
            raf.seek(0L)
            raf.write(header)
        }
        runCatching { raf.close() }
    }
}
