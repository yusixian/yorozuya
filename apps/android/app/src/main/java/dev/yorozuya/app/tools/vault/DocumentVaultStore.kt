package dev.yorozuya.app.tools.vault

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.util.HashUtil
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 纯本机私有证件与文件夹存储仓库：
 * - 所有原件保存在 `filesDir/document_vault/` 并自动写入 `.nomedia`，绝不进入系统相册；
 * - 记录采用 UUIDv7 主键、原件 SHA-256 校验和与软删除字段，目录结构规范以直接对接后续整应用备份；
 * - 支持一键无损下载原件到手机 Downloads、多图合成高清 PDF 导出，以及从「拍照解读」记录一键归档。
 */
class DocumentVaultStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val mutex = Mutex()
    private val vaultRootDir: File = File(context.filesDir, "document_vault")
    private val manifestFile: File = File(vaultRootDir, "vault_manifest.json")

    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(loadInitialState())
    val stateFlow: StateFlow<DocumentVaultState> = _state.asStateFlow()

    private val _busyByItemId = MutableStateFlow<Map<String, String>>(emptyMap())
    val busyByItemId: StateFlow<Map<String, String>> = _busyByItemId.asStateFlow()

    /**
     * 在仓库级协程作用域执行耗时 AI 任务（识别 / 条款速问），避免离开或刷新详情页时协程被取消而丢失结果。
     */
    fun launchItemTask(
        itemId: String,
        busyMessage: String,
        block: suspend () -> Unit,
    ) {
        if (_busyByItemId.value.containsKey(itemId)) return
        _busyByItemId.value = _busyByItemId.value + (itemId to busyMessage)
        storeScope.launch {
            try {
                block()
            } finally {
                _busyByItemId.value = _busyByItemId.value - itemId
            }
        }
    }

    fun resolvePageFile(page: VaultPageItem): File = File(vaultRootDir, page.relativePath)

    private fun ensureVaultDir() {
        if (!vaultRootDir.exists()) vaultRootDir.mkdirs()
        val nomedia = File(vaultRootDir, ".nomedia")
        if (!nomedia.exists()) {
            runCatching { nomedia.createNewFile() }
        }
    }

    private fun loadInitialState(): DocumentVaultState {
        ensureVaultDir()
        val parsed = if (manifestFile.exists()) {
            runCatching {
                json.decodeFromString<DocumentVaultState>(manifestFile.readText(Charsets.UTF_8))
            }.getOrNull()
        } else {
            null
        }
        val base = parsed ?: DocumentVaultState()
        return if (!base.samplesDismissed && base.items.none { it.deletedAt == null }) {
            val seeded = base.copy(items = DocumentVaultEngine.defaultSampleItems(TimeUtil.nowIsoUtc()))
            persistUnsafe(seeded)
            seeded
        } else {
            base
        }
    }

    private fun persistUnsafe(state: DocumentVaultState) {
        ensureVaultDir()
        val tmp = File(vaultRootDir, "vault_manifest.json.tmp")
        tmp.writeText(json.encodeToString(state), Charsets.UTF_8)
        if (!tmp.renameTo(manifestFile)) {
            manifestFile.writeText(json.encodeToString(state), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private suspend fun updateState(transform: (DocumentVaultState) -> DocumentVaultState): DocumentVaultState =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val next = transform(_state.value)
                persistUnsafe(next)
                _state.value = next
                next
            }
        }

    suspend fun setSecurityOptions(biometricLock: Boolean, flagSecure: Boolean) {
        updateState {
            it.copy(
                biometricLockEnabled = biometricLock,
                flagSecureEnabled = flagSecure,
            )
        }
    }

    suspend fun setSkinModelConfig(providerId: String, modelOverride: String) {
        updateState {
            it.copy(
                skinModelProviderId = providerId.trim(),
                skinModelOverride = modelOverride.trim(),
            )
        }
    }

    suspend fun updateItemSkin(
        itemId: String,
        cardTheme: VaultCardTheme,
        customSkin: VaultCustomSkin?,
        eyebrowOverride: String? = null,
    ) {
        val now = TimeUtil.nowIsoUtc()
        updateState { st ->
            st.copy(
                items = st.items.map { item ->
                    if (item.id == itemId) {
                        item.copy(
                            cardTheme = cardTheme,
                            customSkin = customSkin,
                            eyebrow = eyebrowOverride?.trim()?.takeIf { it.isNotEmpty() } ?: item.eyebrow,
                            updatedAt = now,
                        )
                    } else {
                        item
                    }
                },
            )
        }
    }

    suspend fun updateItemMeta(
        itemId: String,
        kind: VaultItemKind,
        title: String,
        eyebrow: String,
        subtitle: String,
        codeNumber: String,
        expiryDate: String,
        cardTheme: VaultCardTheme,
        customSkin: VaultCustomSkin?,
    ) {
        val now = TimeUtil.nowIsoUtc()
        updateState { st ->
            st.copy(
                items = st.items.map { item ->
                    if (item.id == itemId) {
                        item.copy(
                            kind = kind,
                            title = title.trim().ifBlank { item.title },
                            eyebrow = eyebrow.trim(),
                            subtitle = subtitle.trim(),
                            codeNumber = codeNumber.trim(),
                            expiryDate = expiryDate.trim(),
                            cardTheme = cardTheme,
                            customSkin = customSkin,
                            updatedAt = now,
                        )
                    } else {
                        item
                    }
                },
            )
        }
    }

    suspend fun clearSampleItems() {
        val now = TimeUtil.nowIsoUtc()
        updateState { st ->
            st.copy(
                samplesDismissed = true,
                items = st.items.map { item ->
                    if (item.isSample && item.deletedAt == null) {
                        item.copy(deletedAt = now, updatedAt = now)
                    } else {
                        item
                    }
                },
            )
        }
    }

    suspend fun deleteItem(itemId: String) {
        val now = TimeUtil.nowIsoUtc()
        updateState { st ->
            val target = st.items.firstOrNull { it.id == itemId }
            val anySampleLeft = st.items.any { it.isSample && it.id != itemId && it.deletedAt == null }
            st.copy(
                samplesDismissed = st.samplesDismissed || (target?.isSample == true && !anySampleLeft),
                items = st.items.map { item ->
                    if (item.id == itemId) item.copy(deletedAt = now, updatedAt = now) else item
                },
            )
        }
    }

    suspend fun updateItemMetadata(
        itemId: String,
        title: String,
        eyebrow: String,
        expiryDate: String,
        codeNumber: String,
    ) {
        val now = TimeUtil.nowIsoUtc()
        updateState { st ->
            st.copy(
                items = st.items.map { item ->
                    if (item.id == itemId) {
                        item.copy(
                            title = title.trim().ifBlank { item.title },
                            eyebrow = eyebrow.trim(),
                            expiryDate = expiryDate.trim(),
                            codeNumber = codeNumber.trim(),
                            updatedAt = now,
                        )
                    } else {
                        item
                    }
                },
            )
        }
    }

    suspend fun applyAiExtraction(itemId: String, result: VaultAiExtractResult) {
        val now = TimeUtil.nowIsoUtc()
        updateState { st ->
            st.copy(
                items = st.items.map { item ->
                    if (item.id == itemId) {
                        item.copy(
                            extractedFields = if (result.fields.isNotEmpty()) result.fields else item.extractedFields,
                            expiryDate = result.expiryDate.ifBlank { item.expiryDate },
                            codeNumber = result.codeNumber.ifBlank { item.codeNumber },
                            aiSummary = result.summary.ifBlank { item.aiSummary },
                            updatedAt = now,
                        )
                    } else {
                        item
                    }
                },
            )
        }
    }

    suspend fun appendQaEntry(itemId: String, question: String, answer: String) {
        val cleanQ = question.trim()
        val cleanA = answer.trim()
        if (cleanQ.isBlank() || cleanA.isBlank()) return
        val now = TimeUtil.nowIsoUtc()
        val entry = VaultQaEntry(
            id = UuidV7.generate(),
            question = cleanQ,
            answer = cleanA,
            createdAt = now,
        )
        updateState { st ->
            st.copy(
                items = st.items.map { item ->
                    if (item.id != itemId) item else item.copy(qaHistory = item.qaHistory + entry, updatedAt = now)
                },
            )
        }
    }

    suspend fun deleteQaEntry(itemId: String, entryId: String) {
        val now = TimeUtil.nowIsoUtc()
        updateState { st ->
            st.copy(
                items = st.items.map { item ->
                    if (item.id != itemId) item else item.copy(qaHistory = item.qaHistory.filterNot { it.id == entryId }, updatedAt = now)
                },
            )
        }
    }

    suspend fun clearQaHistory(itemId: String) {
        val now = TimeUtil.nowIsoUtc()
        updateState { st ->
            st.copy(
                items = st.items.map { item ->
                    if (item.id != itemId) item else item.copy(qaHistory = emptyList(), updatedAt = now)
                },
            )
        }
    }

    /**
     * 离线秒存原件（支持多张图片或 PDF 文件），不压缩画质，记录完整 SHA-256。
     */
    suspend fun createItemFromUris(
        kind: VaultItemKind,
        title: String,
        eyebrow: String,
        cardTheme: VaultCardTheme,
        expiryDate: String,
        uris: List<Uri>,
    ): Result<VaultDocumentItem> = withContext(Dispatchers.IO) {
        runCatching {
            ensureVaultDir()
            val itemId = UuidV7.generate()
            val now = TimeUtil.nowIsoUtc()
            val itemDir = File(vaultRootDir, "items/$itemId")
            itemDir.mkdirs()

            val pages = uris.mapIndexedNotNull { idx, uri ->
                val mime = context.contentResolver.getType(uri).orEmpty()
                    .ifBlank { inferMimeFromUri(uri) }
                val ext = when {
                    mime.contains("pdf", ignoreCase = true) -> "pdf"
                    mime.contains("png", ignoreCase = true) -> "png"
                    mime.contains("webp", ignoreCase = true) -> "webp"
                    else -> "jpg"
                }
                val pageId = UuidV7.generate()
                val fileName = "page_${idx + 1}.$ext"
                val dest = File(itemDir, fileName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                } ?: return@mapIndexedNotNull null

                var w = 0
                var h = 0
                if (ext != "pdf") {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(dest.absolutePath, opts)
                    w = opts.outWidth.coerceAtLeast(0)
                    h = opts.outHeight.coerceAtLeast(0)
                }
                val label = when {
                    ext == "pdf" -> queryDisplayName(uri)?.removeSuffix(".pdf") ?: "PDF 原件"
                    kind == VaultItemKind.CARD && uris.size == 2 && idx == 0 -> "正面"
                    kind == VaultItemKind.CARD && uris.size == 2 && idx == 1 -> "背面"
                    else -> "第 ${idx + 1} 页"
                }
                VaultPageItem(
                    id = pageId,
                    label = label,
                    relativePath = "items/$itemId/$fileName",
                    mimeType = mime.ifBlank { if (ext == "pdf") "application/pdf" else "image/jpeg" },
                    sizeBytes = dest.length(),
                    sha256 = HashUtil.sha256Hex(dest),
                    width = w,
                    height = h,
                    createdAt = now,
                )
            }

            val cleanTitle = title.trim().ifBlank {
                if (kind == VaultItemKind.CARD) "未命名证件" else "未命名文件"
            }
            val newItem = VaultDocumentItem(
                id = itemId,
                kind = kind,
                title = cleanTitle,
                eyebrow = eyebrow.trim().ifBlank { cleanTitle },
                subtitle = if (pages.any { it.mimeType.contains("pdf", true) }) "PDF 原件" else "${pages.size} 页原图",
                cardTheme = cardTheme,
                expiryDate = expiryDate.trim(),
                pages = pages,
                isSample = false,
                createdAt = now,
                updatedAt = now,
            )
            updateState { st -> st.copy(items = listOf(newItem) + st.items) }
            newItem
        }
    }

    /**
     * 从「拍照解读」记录一键归档到证件夹：完整复制原图并保留 AI 摘要。
     */
    suspend fun archiveFromCaptureRecord(
        record: CaptureRecord,
        mediaRootDir: File,
        kind: VaultItemKind = VaultItemKind.FILE,
    ): Result<VaultDocumentItem> = withContext(Dispatchers.IO) {
        runCatching {
            ensureVaultDir()
            val itemId = UuidV7.generate()
            val now = TimeUtil.nowIsoUtc()
            val itemDir = File(vaultRootDir, "items/$itemId")
            itemDir.mkdirs()

            val imageItems = record.mediaItems.filter { it.kind == MediaKind.IMAGE }
            val pages = imageItems.mapIndexedNotNull { idx, media ->
                val src = File(mediaRootDir, media.relativePath)
                if (!src.exists()) return@mapIndexedNotNull null
                val ext = src.extension.ifBlank { "jpg" }
                val fileName = "page_${idx + 1}.$ext"
                val dest = File(itemDir, fileName)
                src.copyTo(dest, overwrite = true)
                VaultPageItem(
                    id = UuidV7.generate(),
                    label = "第 ${idx + 1} 页",
                    relativePath = "items/$itemId/$fileName",
                    mimeType = media.mimeType.ifBlank { "image/jpeg" },
                    sizeBytes = dest.length(),
                    sha256 = HashUtil.sha256Hex(dest),
                    width = media.width ?: 0,
                    height = media.height ?: 0,
                    createdAt = now,
                )
            }
            require(pages.isNotEmpty()) { "该记录中没有可归档的原图" }

            val summary = record.analyses.firstOrNull()?.markdown
                ?.lineSequence()
                ?.map { it.trim().removePrefix("#").removePrefix("-").removePrefix("*").trim() }
                ?.firstOrNull { it.length >= 6 }
                ?.take(80)
                .orEmpty()

            val archived = VaultDocumentItem(
                id = itemId,
                kind = kind,
                title = record.title.ifBlank { "归档文件" },
                eyebrow = "拍照归档",
                subtitle = "${pages.size} 页原图",
                cardTheme = VaultCardTheme.DARK_FOLIO,
                pages = pages,
                aiSummary = summary,
                isSample = false,
                createdAt = now,
                updatedAt = now,
            )
            updateState { st -> st.copy(items = listOf(archived) + st.items) }
            archived
        }
    }

    /**
     * 将该文档的所有原件无损导出到手机系统 Downloads/Yorozuya 目录。
     */
    suspend fun exportOriginalsToDownloads(item: VaultDocumentItem): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val validPages = item.pages.filter { resolvePageFile(it).exists() }
            require(validPages.isNotEmpty()) {
                if (item.isSample) "示例条目无本地原图，录入真实证件后可下载原件" else "未找到本地原件文件"
            }
            val safeTitle = sanitizeFileName(item.title)
            var saved = 0
            validPages.forEachIndexed { idx, page ->
                val src = resolvePageFile(page)
                val ext = src.extension.ifBlank { if (page.mimeType.contains("pdf", true)) "pdf" else "jpg" }
                val outName = if (validPages.size == 1) {
                    "${safeTitle}.$ext"
                } else {
                    "${safeTitle}_${idx + 1}.$ext"
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, outName)
                        put(MediaStore.Downloads.MIME_TYPE, page.mimeType.ifBlank { "application/octet-stream" })
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Yorozuya")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("无法写入系统下载目录")
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        src.inputStream().use { inp -> inp.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                    saved++
                } else {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "Yorozuya",
                    ).apply { mkdirs() }
                    src.copyTo(File(dir, outName), overwrite = true)
                    saved++
                }
            }
            saved
        }
    }

    /**
     * 合成整本高清 PDF 到 `cacheDir/exports/`（若原件本身就是单份 PDF 则直接复制），便于系统分享或打印。
     */
    suspend fun exportPdfToCache(item: VaultDocumentItem): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val validPages = item.pages.filter { resolvePageFile(it).exists() }
            require(validPages.isNotEmpty()) {
                if (item.isSample) "示例条目无本地原件，录入真实文件后可导出 PDF" else "未找到本地原件文件"
            }
            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val outFile = File(exportsDir, "${sanitizeFileName(item.title)}.pdf")

            if (validPages.size == 1 && validPages.first().mimeType.contains("pdf", ignoreCase = true)) {
                resolvePageFile(validPages.first()).copyTo(outFile, overwrite = true)
                return@runCatching outFile
            }

            val pdf = PdfDocument()
            try {
                val pageWidth = 1240
                val pageHeight = 1754
                var pageNum = 1
                validPages.forEach { p ->
                    val f = resolvePageFile(p)
                    if (p.mimeType.contains("pdf", ignoreCase = true)) return@forEach
                    val bmp = decodeBoundedBitmap(f, maxEdge = 1600) ?: return@forEach
                    try {
                        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum++).create()
                        val page = pdf.startPage(pageInfo)
                        val canvas = page.canvas
                        canvas.drawColor(Color.WHITE)
                        val margin = 48
                        val availW = pageWidth - margin * 2
                        val availH = pageHeight - margin * 2
                        val scale = minOf(availW.toFloat() / bmp.width, availH.toFloat() / bmp.height)
                        val drawW = (bmp.width * scale).toInt()
                        val drawH = (bmp.height * scale).toInt()
                        val left = (pageWidth - drawW) / 2
                        val top = (pageHeight - drawH) / 2
                        canvas.drawBitmap(bmp, null, Rect(left, top, left + drawW, top + drawH), Paint(Paint.FILTER_BITMAP_FLAG))
                        pdf.finishPage(page)
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                }
                require(pageNum > 1) { "没有可合成 PDF 的图片页面" }
                outFile.outputStream().use { pdf.writeTo(it) }
            } finally {
                pdf.close()
            }
            outFile
        }
    }

    private fun decodeBoundedBitmap(file: File, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longest / sample > maxEdge * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun inferMimeFromUri(uri: Uri): String {
        val s = uri.toString().lowercase()
        return when {
            s.endsWith(".pdf") -> "application/pdf"
            s.endsWith(".png") -> "image/png"
            s.endsWith(".webp") -> "image/webp"
            else -> "image/jpeg"
        }
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .take(40)
            .ifBlank { "yorozuya_doc" }
    }
}
