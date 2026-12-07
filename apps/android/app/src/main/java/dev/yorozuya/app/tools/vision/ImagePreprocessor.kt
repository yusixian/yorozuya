package dev.yorozuya.app.tools.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import dev.yorozuya.app.core.model.MediaItem
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.util.HashUtil
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import dev.yorozuya.app.tools.pocket.isPdfUri
import dev.yorozuya.app.tools.pocket.renderPdfPagesToBitmaps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 端侧图片预处理：
 * 1. 读取 EXIF 方向并自动校正旋转；
 * 2. 长边压缩至 <= 2048px（细密合同/药袋小字高清档 2560px），JPEG 85%；
 * 3. 落盘至应用私有 media/records/{recordId}/ 目录并计算 SHA-256。
 */
class ImagePreprocessor(
    private val context: Context,
    private val mediaRootDir: File,
) {
    suspend fun importAndCompress(
        recordId: String,
        sourceUris: List<Uri>,
        highResSmallText: Boolean,
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val maxEdge = if (highResSmallText) 2560 else 2048
        val recordDir = File(mediaRootDir, "records/$recordId").apply { mkdirs() }
        val result = mutableListOf<MediaItem>()

        fun saveBitmapAsMediaItem(bitmap: Bitmap): MediaItem? {
            val idx = result.size
            if (idx >= MAX_IMAGES_PER_RECORD) return null
            val outFile = File(recordDir, "img_${"%03d".format(idx + 1)}.jpg")
            val jpegBytes = ByteArrayOutputStream().use { bos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, bos)
                bos.toByteArray()
            }
            FileOutputStream(outFile).use { it.write(jpegBytes) }
            return MediaItem(
                id = UuidV7.generate(),
                kind = MediaKind.IMAGE,
                mimeType = "image/jpeg",
                relativePath = "records/$recordId/${outFile.name}",
                sizeBytes = jpegBytes.size.toLong(),
                sha256 = HashUtil.sha256Hex(jpegBytes),
                chunkIndex = idx,
                width = bitmap.width,
                height = bitmap.height,
                capturedAt = TimeUtil.nowIsoUtc(),
            )
        }

        for (uri in sourceUris) {
            if (result.size >= MAX_IMAGES_PER_RECORD) break
            runCatching {
                val remaining = MAX_IMAGES_PER_RECORD - result.size
                if (isPdfUri(context, uri)) {
                    val pages = renderPdfPagesToBitmaps(context, uri, maxPages = remaining, maxEdge = maxEdge)
                    try {
                        for (pageBmp in pages) {
                            if (result.size >= MAX_IMAGES_PER_RECORD) break
                            saveBitmapAsMediaItem(pageBmp)?.let { result += it }
                        }
                    } finally {
                        pages.forEach { if (!it.isRecycled) it.recycle() }
                    }
                } else {
                    val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@runCatching
                    val rotationDegrees = readExifRotation(rawBytes)
                    val decoded = decodeSampledBitmap(rawBytes, maxEdge) ?: return@runCatching
                    val oriented = rotateIfNeeded(decoded, rotationDegrees)
                    val scaled = scaleDownIfNeeded(oriented, maxEdge)
                    try {
                        saveBitmapAsMediaItem(scaled)?.let { result += it }
                    } finally {
                        if (scaled !== oriented) scaled.recycle()
                        if (oriented !== decoded) oriented.recycle()
                        decoded.recycle()
                    }
                }
            }
        }
        result
    }

    private fun readExifRotation(bytes: ByteArray): Int = runCatching {
        val exif = ExifInterface(bytes.inputStream())
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)

    private fun decodeSampledBitmap(bytes: ByteArray, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val longest = max(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (longest / (sampleSize * 2) >= maxEdge) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun rotateIfNeeded(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / longest.toFloat()
        val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    companion object {
        const val MAX_IMAGES_PER_RECORD = 8
        private const val JPEG_QUALITY = 85
    }
}
