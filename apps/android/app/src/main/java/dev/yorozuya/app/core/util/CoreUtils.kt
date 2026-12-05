package dev.yorozuya.app.core.util

import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * RFC 9562 UUIDv7 生成器：高 48 位为毫秒级 Unix 时间戳，保证按创建时间单调递增。
 */
object UuidV7 {
    private val random = SecureRandom()

    fun generate(nowEpochMs: Long = System.currentTimeMillis()): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)

        // 48-bit big-endian Unix timestamp in ms
        bytes[0] = ((nowEpochMs ushr 40) and 0xFF).toByte()
        bytes[1] = ((nowEpochMs ushr 32) and 0xFF).toByte()
        bytes[2] = ((nowEpochMs ushr 24) and 0xFF).toByte()
        bytes[3] = ((nowEpochMs ushr 16) and 0xFF).toByte()
        bytes[4] = ((nowEpochMs ushr 8) and 0xFF).toByte()
        bytes[5] = (nowEpochMs and 0xFF).toByte()

        // Version 7 (0111)
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x70).toByte()
        // Variant RFC 4122 (10xx)
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()

        val hex = bytes.joinToString("") { "%02x".format(it) }
        return buildString(36) {
            append(hex.substring(0, 8))
            append('-')
            append(hex.substring(8, 12))
            append('-')
            append(hex.substring(12, 16))
            append('-')
            append(hex.substring(16, 20))
            append('-')
            append(hex.substring(20, 32))
        }
    }
}

object HashUtil {
    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

object TimeUtil {
    private val localDateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", Locale.US)
    private val localShortTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun nowIsoUtc(): String = DateTimeFormatter.ISO_INSTANT.format(Instant.now())

    fun formatLocalTime(isoUtc: String): String = runCatching {
        Instant.parse(isoUtc).atZone(ZoneId.systemDefault()).format(localDateTimeFormatter)
    }.getOrElse { isoUtc.take(19).replace('T', ' ') }

    fun formatLocalShortTime(isoUtc: String): String = runCatching {
        Instant.parse(isoUtc).atZone(ZoneId.systemDefault()).format(localShortTimeFormatter)
    }.getOrElse { isoUtc.substring(11, 16) }

    fun formatDurationMs(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
