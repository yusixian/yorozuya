package dev.yorozuya.app.core.speech

import dev.yorozuya.app.core.util.HashUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

sealed interface ModelInstallState {
    data object NotInstalled : ModelInstallState
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : ModelInstallState

    data object Extracting : ModelInstallState
    data class Installed(
        val dirPath: String,
        val sizeBytes: Long,
    ) : ModelInstallState

    data class Error(val message: String) : ModelInstallState
}

/**
 * 离线语音模型按需下载、解压与空间管理器。
 * - 所有模型存放在 `filesDir/speech_models/<modelId>/`
 * - 支持取消下载、防目录穿越（Zip-Slip）解压、自动补齐 Silero VAD 依赖
 */
class SpeechModelManager(
    private val modelsRootDir: File,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val vadInstallMutex = Mutex()

    private val _states = MutableStateFlow<Map<String, ModelInstallState>>(emptyMap())
    val states: StateFlow<Map<String, ModelInstallState>> = _states.asStateFlow()

    init {
        modelsRootDir.mkdirs()
        refreshInstalledStates()
    }

    fun refreshInstalledStates() {
        val map = mutableMapOf<String, ModelInstallState>()
        SpeechModelCatalog.allModels.forEach { spec ->
            val current = _states.value[spec.id]
            if (current is ModelInstallState.Downloading || current is ModelInstallState.Extracting) {
                map[spec.id] = current
            } else {
                val dir = modelDir(spec.id)
                val readyMarker = File(dir, READY_MARKER)
                if (readyMarker.exists()) {
                    map[spec.id] = ModelInstallState.Installed(
                        dirPath = dir.absolutePath,
                        sizeBytes = directorySize(dir),
                    )
                } else {
                    map[spec.id] = ModelInstallState.NotInstalled
                }
            }
        }
        _states.value = map
    }

    fun isInstalled(modelId: String): Boolean {
        val dir = modelDir(modelId)
        return File(dir, READY_MARKER).exists()
    }

    fun modelDir(modelId: String): File = File(modelsRootDir, modelId)

    fun resolveVadModelPath(): String? {
        val dir = modelDir(SpeechModelCatalog.SILERO_VAD_ID)
        if (!File(dir, READY_MARKER).exists()) return null
        val file = dir.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".onnx") } ?: return null
        val expectedSha = SpeechModelCatalog.sileroVad.expectedSingleFileSha256
        if (!expectedSha.isNullOrBlank()) {
            val actualSha = runCatching { HashUtil.sha256Hex(file) }.getOrNull()
            if (!expectedSha.equals(actualSha, ignoreCase = true)) {
                // 检测到历史损坏/截断的 VAD 文件，立即清理等待自动重下
                dir.deleteRecursively()
                return null
            }
        }
        return file.absolutePath
    }

    /**
     * 确保 Silero VAD 模型存在且 SHA-256 完整；若缺失或损坏则自动串行重新下载修复。
     */
    suspend fun ensureVadInstalled(): String? = vadInstallMutex.withLock {
        resolveVadModelPath()?.let { return@withLock it }
        runCatching {
            installSingleSpec(SpeechModelCatalog.sileroVad, reportProgressToId = null)
        }
        resolveVadModelPath()
    }

    fun downloadModel(modelId: String, onInstalled: (() -> Unit)? = null) {
        val spec = SpeechModelCatalog.findById(modelId) ?: return
        if (activeJobs[modelId]?.isActive == true) return

        val job = scope.launch {
            try {
                // 需要 VAD 的模型串行拉取共享的 212KB silero_vad.int8.onnx，避免并发下载多个模型时竞争同一临时文件
                if (spec.requiresVad) {
                    vadInstallMutex.withLock {
                        if (!isInstalled(SpeechModelCatalog.SILERO_VAD_ID)) {
                            installSingleSpec(SpeechModelCatalog.sileroVad, reportProgressToId = null)
                        }
                    }
                }
                installSingleSpec(spec, reportProgressToId = spec.id)
                onInstalled?.invoke()
            } catch (_: CancellationException) {
                updateState(spec.id, ModelInstallState.NotInstalled)
            } catch (e: Exception) {
                updateState(spec.id, ModelInstallState.Error(e.message ?: "下载或解压失败"))
            } finally {
                activeJobs.remove(modelId)
            }
        }
        activeJobs[modelId] = job
    }

    fun cancelDownload(modelId: String) {
        activeJobs.remove(modelId)?.cancel()
        val tempArchive = File(modelsRootDir, "$modelId.part")
        tempArchive.delete()
        refreshInstalledStates()
    }

    fun deleteModel(modelId: String) {
        activeJobs.remove(modelId)?.cancel()
        modelDir(modelId).deleteRecursively()
        File(modelsRootDir, "$modelId.part").delete()
        updateState(modelId, ModelInstallState.NotInstalled)
    }

    private suspend fun installSingleSpec(
        spec: SpeechModelSpec,
        reportProgressToId: String?,
    ) = withContext(Dispatchers.IO) {
        val targetDir = modelDir(spec.id)
        val tempDir = File(modelsRootDir, "${spec.id}.staging")
        val partFile = File(modelsRootDir, "${spec.id}.part")

        tempDir.deleteRecursively()
        tempDir.mkdirs()
        partFile.delete()

        if (reportProgressToId != null) {
            updateState(reportProgressToId, ModelInstallState.Downloading(0f, 0L, spec.approxSizeBytes))
        }

        val req = Request.Builder()
            .url(spec.downloadUrl)
            .header("User-Agent", "Yorozuya-Android")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("模型下载失败（HTTP ${resp.code}）")
            }
            val body = resp.body ?: throw IllegalStateException("模型响应为空")
            val total = body.contentLength().takeIf { it > 0L } ?: spec.approxSizeBytes
            var downloaded = 0L
            var lastReportMs = 0L

            body.byteStream().use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (isActive) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (reportProgressToId != null && now - lastReportMs >= 150L) {
                            lastReportMs = now
                            val progress = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 0.99f)
                            updateState(reportProgressToId, ModelInstallState.Downloading(progress, downloaded, total))
                        }
                    }
                }
            }
        }

        if (reportProgressToId != null) {
            updateState(reportProgressToId, ModelInstallState.Extracting)
        }

        when (spec.archiveFormat) {
            ArchiveFormat.SINGLE_FILE -> {
                val expectedSha = spec.expectedSingleFileSha256
                if (!expectedSha.isNullOrBlank()) {
                    val actualSha = HashUtil.sha256Hex(partFile)
                    if (!expectedSha.equals(actualSha, ignoreCase = true)) {
                        partFile.delete()
                        throw IllegalStateException("文件校验失败（SHA-256 不匹配），请重试下载")
                    }
                }
                val outName = spec.singleFileName ?: "${spec.id}.onnx"
                val dest = File(tempDir, outName)
                partFile.copyTo(dest, overwrite = true)
            }
            ArchiveFormat.TAR_BZ2 -> {
                extractTarBz2Safely(partFile, tempDir)
            }
        }
        partFile.delete()

        File(tempDir, READY_MARKER).writeText("ok")
        targetDir.deleteRecursively()
        if (!tempDir.renameTo(targetDir)) {
            tempDir.copyRecursively(targetDir, overwrite = true)
            tempDir.deleteRecursively()
        }

        updateState(
            spec.id,
            ModelInstallState.Installed(
                dirPath = targetDir.absolutePath,
                sizeBytes = directorySize(targetDir),
            ),
        )
    }

    private fun updateState(modelId: String, state: ModelInstallState) {
        _states.update { it + (modelId to state) }
    }

    companion object {
        private const val READY_MARKER = ".ready"

        fun extractTarBz2Safely(archiveFile: File, destDir: File) {
            val destCanonical = destDir.canonicalFile
            FileInputStream(archiveFile).use { fis ->
                BufferedInputStream(fis).use { bis ->
                    BZip2CompressorInputStream(bis).use { bzis ->
                        TarArchiveInputStream(bzis).use { tis ->
                            val buffer = ByteArray(32 * 1024)
                            while (true) {
                                val entry = tis.nextEntry ?: break
                                val outFile = File(destCanonical, entry.name).canonicalFile
                                if (!outFile.path.startsWith(destCanonical.path + File.separator) &&
                                    outFile.path != destCanonical.path
                                ) {
                                    throw SecurityException("非法压缩包路径：${entry.name}")
                                }
                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    FileOutputStream(outFile).use { fos ->
                                        while (true) {
                                            val count = tis.read(buffer)
                                            if (count == -1) break
                                            fos.write(buffer, 0, count)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        fun directorySize(dir: File): Long {
            if (!dir.exists()) return 0L
            return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }

        fun formatSize(bytes: Long): String {
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return "%.0f KB".format(kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return "%.1f MB".format(mb)
            return "%.2f GB".format(mb / 1024.0)
        }
    }
}
