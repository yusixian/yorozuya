package dev.yorozuya.app.core.update

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * YDP1（Yorozuya Delta Patch v1）零依赖二进制增量补丁引擎。
 *
 * 二进制格式（大端序）：
 * - Magic: 4 bytes ASCII "YDP1"
 * - baseSize: uint64 (8 bytes)
 * - baseSha256: 32 bytes raw digest
 * - targetSize: uint64 (8 bytes)
 * - targetSha256: 32 bytes raw digest
 * - Payload: GZIP 压缩的顺序指令流：
 *   - op = 0x00 (EOF): 结束
 *   - op = 0x01 (COPY): offset: uint64 (8B) + length: uint32 (4B)，从旧 APK 指定偏移原样复制
 *   - op = 0x02 (INSERT): length: uint32 (4B) + rawBytes[length]，写入新增或变动的字节
 *
 * 特性：
 * - 零第三方库、零 native .so 依赖；
 * - 100% 字节级精确还原目标 APK（完整保留 APK V2/V3 签名块）；
 * - 合并前后双重 SHA-256 强校验，任何不匹配立即报错并由上层自动回退全量下载。
 */
object ApkDeltaPatcher {
    private val MAGIC = byteArrayOf('Y'.code.toByte(), 'D'.code.toByte(), 'P'.code.toByte(), '1'.code.toByte())
    private const val OP_EOF = 0
    private const val OP_COPY = 1
    private const val OP_INSERT = 2
    private const val IO_BUFFER_SIZE = 64 * 1024

    data class PatchHeader(
        val baseSize: Long,
        val baseSha256Hex: String,
        val targetSize: Long,
        val targetSha256Hex: String,
    )

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(IO_BUFFER_SIZE)
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().toHexString()
    }

    fun readHeader(patchFile: File): PatchHeader {
        DataInputStream(BufferedInputStream(FileInputStream(patchFile), IO_BUFFER_SIZE)).use { dis ->
            return readHeaderFromStream(dis)
        }
    }

    /**
     * 基于本机已安装的 [baseApk] 与下载完成的 [patchFile] 流式合成完整目标 APK，
     * 校验大小与 SHA-256 一致后原子落盘至 [outputApk]。
     */
    fun applyPatch(
        baseApk: File,
        patchFile: File,
        outputApk: File,
        onProgress: ((Float) -> Unit)? = null,
    ): File {
        if (!baseApk.exists() || !baseApk.isFile) {
            throw IOException("基线安装包不存在：${baseApk.absolutePath}")
        }
        if (!patchFile.exists() || !patchFile.isFile) {
            throw IOException("增量补丁文件不存在：${patchFile.absolutePath}")
        }

        val tempOut = File(outputApk.parentFile ?: patchFile.parentFile, "${outputApk.name}.patching")
        tempOut.parentFile?.mkdirs()
        tempOut.delete()

        try {
            FileInputStream(patchFile).use { rawFis ->
                val bis = BufferedInputStream(rawFis, IO_BUFFER_SIZE)
                val headerDis = DataInputStream(bis)
                val header = readHeaderFromStream(headerDis)

                // 1. 强校验本机已安装基线 APK
                val actualBaseSize = baseApk.length()
                if (actualBaseSize != header.baseSize) {
                    throw IOException("基线 APK 大小不匹配（本机 $actualBaseSize vs 补丁要求 ${header.baseSize}）")
                }
                val actualBaseSha = sha256Hex(baseApk)
                if (!actualBaseSha.equals(header.baseSha256Hex, ignoreCase = true)) {
                    throw IOException("基线 APK 校验和不匹配（本机 ${actualBaseSha.take(8)} vs 补丁要求 ${header.baseSha256Hex.take(8)}）")
                }

                // 2. 流式执行 COPY / INSERT 指令并同步计算目标 SHA-256
                val targetDigest = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(IO_BUFFER_SIZE)
                var written = 0L
                var lastReportedFraction = -1f

                RandomAccessFile(baseApk, "r").use { baseRaf ->
                    BufferedOutputStream(FileOutputStream(tempOut), IO_BUFFER_SIZE).use { out ->
                        DataInputStream(GZIPInputStream(bis, IO_BUFFER_SIZE)).use { ops ->
                            while (true) {
                                val op = ops.read()
                                if (op == -1 || op == OP_EOF) break
                                when (op) {
                                    OP_COPY -> {
                                        val offset = ops.readLong()
                                        val length = ops.readInt()
                                        if (offset < 0L || length < 0 || offset + length > actualBaseSize) {
                                            throw IOException("补丁 COPY 偏移越界：offset=$offset length=$length baseSize=$actualBaseSize")
                                        }
                                        baseRaf.seek(offset)
                                        var remaining = length
                                        while (remaining > 0) {
                                            val chunk = minOf(remaining, buf.size)
                                            baseRaf.readFully(buf, 0, chunk)
                                            out.write(buf, 0, chunk)
                                            targetDigest.update(buf, 0, chunk)
                                            remaining -= chunk
                                            written += chunk
                                        }
                                    }

                                    OP_INSERT -> {
                                        val length = ops.readInt()
                                        if (length < 0) {
                                            throw IOException("补丁 INSERT 长度非法：$length")
                                        }
                                        var remaining = length
                                        while (remaining > 0) {
                                            val chunk = minOf(remaining, buf.size)
                                            ops.readFully(buf, 0, chunk)
                                            out.write(buf, 0, chunk)
                                            targetDigest.update(buf, 0, chunk)
                                            remaining -= chunk
                                            written += chunk
                                        }
                                    }

                                    else -> throw IOException("未知补丁指令：0x${op.toString(16)}")
                                }

                                if (onProgress != null && header.targetSize > 0L) {
                                    val fraction = (written.toFloat() / header.targetSize.toFloat()).coerceIn(0f, 1f)
                                    if (fraction - lastReportedFraction >= 0.02f || fraction >= 1f) {
                                        lastReportedFraction = fraction
                                        onProgress(fraction)
                                    }
                                }
                            }
                        }
                        out.flush()
                    }
                }

                // 3. 强校验合成后的目标 APK
                if (written != header.targetSize) {
                    throw IOException("合成 APK 大小不匹配（实际 $written vs 预期 ${header.targetSize}）")
                }
                val actualTargetSha = targetDigest.digest().toHexString()
                if (!actualTargetSha.equals(header.targetSha256Hex, ignoreCase = true)) {
                    throw IOException("合成 APK SHA-256 校验失败（实际 ${actualTargetSha.take(8)} vs 预期 ${header.targetSha256Hex.take(8)}）")
                }
            }

            if (outputApk.exists()) outputApk.delete()
            if (!tempOut.renameTo(outputApk)) {
                tempOut.copyTo(outputApk, overwrite = true)
                tempOut.delete()
            }
            return outputApk
        } catch (e: Exception) {
            tempOut.delete()
            throw e
        }
    }

    /**
     * 供单元测试或本地工具使用：生成 YDP1 增量补丁（块索引 + 双向精确扩展匹配）。
     */
    internal fun createPatch(
        baseApk: File,
        targetApk: File,
        patchOut: File,
        blockSize: Int = 4096,
    ): File {
        val baseBytes = baseApk.readBytes()
        val targetBytes = targetApk.readBytes()
        val baseSha = MessageDigest.getInstance("SHA-256").digest(baseBytes)
        val targetSha = MessageDigest.getInstance("SHA-256").digest(targetBytes)

        // 为 base 建立定长块哈希索引（key -> 偏移列表）
        val index = HashMap<Long, ArrayList<Int>>(baseBytes.size / blockSize + 16)
        if (baseBytes.size >= blockSize) {
            var pos = 0
            while (pos + blockSize <= baseBytes.size) {
                val h = fnv64(baseBytes, pos, blockSize)
                val list = index.getOrPut(h) { ArrayList(2) }
                if (list.size < 8) list.add(pos)
                pos += blockSize
            }
        }

        patchOut.parentFile?.mkdirs()
        BufferedOutputStream(FileOutputStream(patchOut), IO_BUFFER_SIZE).use { rawOut ->
            val headerOut = DataOutputStream(rawOut)
            headerOut.write(MAGIC)
            headerOut.writeLong(baseBytes.size.toLong())
            headerOut.write(baseSha)
            headerOut.writeLong(targetBytes.size.toLong())
            headerOut.write(targetSha)
            headerOut.flush()

            DataOutputStream(GZIPOutputStream(rawOut, IO_BUFFER_SIZE)).use { ops ->
                var cursor = 0
                var pendingInsertStart = 0

                fun flushInsert(end: Int) {
                    val len = end - pendingInsertStart
                    if (len > 0) {
                        ops.writeByte(OP_INSERT)
                        ops.writeInt(len)
                        ops.write(targetBytes, pendingInsertStart, len)
                    }
                    pendingInsertStart = end
                }

                while (cursor + blockSize <= targetBytes.size) {
                    val h = fnv64(targetBytes, cursor, blockSize)
                    val candidates = index[h]
                    var bestBaseStart = -1
                    var bestMatchLen = 0

                    if (candidates != null) {
                        for (cand in candidates) {
                            if (!regionEquals(baseBytes, cand, targetBytes, cursor, blockSize)) continue
                            // 向右贪心扩展匹配长度
                            var len = blockSize
                            val maxRight = minOf(baseBytes.size - cand, targetBytes.size - cursor)
                            while (len < maxRight && baseBytes[cand + len] == targetBytes[cursor + len]) {
                                len++
                            }
                            if (len > bestMatchLen) {
                                bestMatchLen = len
                                bestBaseStart = cand
                            }
                        }
                    }

                    if (bestMatchLen >= blockSize) {
                        // 尝试向左扩展到 pendingInsertStart
                        var back = 0
                        while (cursor - back > pendingInsertStart &&
                            bestBaseStart - back > 0 &&
                            baseBytes[bestBaseStart - back - 1] == targetBytes[cursor - back - 1]
                        ) {
                            back++
                        }
                        val matchTargetStart = cursor - back
                        val matchBaseStart = bestBaseStart - back
                        val matchLen = bestMatchLen + back

                        flushInsert(matchTargetStart)
                        ops.writeByte(OP_COPY)
                        ops.writeLong(matchBaseStart.toLong())
                        ops.writeInt(matchLen)

                        cursor = matchTargetStart + matchLen
                        pendingInsertStart = cursor
                    } else {
                        cursor += 1
                    }
                }

                flushInsert(targetBytes.size)
                ops.writeByte(OP_EOF)
                ops.flush()
            }
        }
        return patchOut
    }

    private fun readHeaderFromStream(dis: DataInputStream): PatchHeader {
        val magic = ByteArray(4)
        dis.readFully(magic)
        if (!magic.contentEquals(MAGIC)) {
            throw IOException("无效的增量补丁格式（Magic 不匹配）")
        }
        val baseSize = dis.readLong()
        val baseSha = ByteArray(32)
        dis.readFully(baseSha)
        val targetSize = dis.readLong()
        val targetSha = ByteArray(32)
        dis.readFully(targetSha)
        if (baseSize < 0L || targetSize < 0L) {
            throw IOException("增量补丁头部尺寸非法")
        }
        return PatchHeader(
            baseSize = baseSize,
            baseSha256Hex = baseSha.toHexString(),
            targetSize = targetSize,
            targetSha256Hex = targetSha.toHexString(),
        )
    }

    private fun fnv64(data: ByteArray, offset: Int, length: Int): Long {
        var h = -3750763034362895579L // 0xcbf29ce484222325
        val end = offset + length
        var i = offset
        while (i < end) {
            h = (h xor (data[i].toLong() and 0xFFL)) * 1099511628211L
            i++
        }
        return h
    }

    private fun regionEquals(a: ByteArray, aOff: Int, b: ByteArray, bOff: Int, len: Int): Boolean {
        var i = 0
        while (i < len) {
            if (a[aOff + i] != b[bOff + i]) return false
            i++
        }
        return true
    }

    private fun ByteArray.toHexString(): String {
        val hexChars = "0123456789abcdef"
        val out = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xFF
            out.append(hexChars[v ushr 4])
            out.append(hexChars[v and 0x0F])
        }
        return out.toString()
    }
}
