package dev.yorozuya.app.tools.lens

import dev.yorozuya.app.core.util.HashUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class PaddleOcrModelPaths(
    val detModelFile: File,
    val recModelFile: File,
    val dictFile: File,
)

sealed interface OcrModelInstallState {
    data object NotInstalled : OcrModelInstallState
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val stepLabel: String,
    ) : OcrModelInstallState

    data class Installed(
        val paths: PaddleOcrModelPaths,
        val sizeBytes: Long,
    ) : OcrModelInstallState

    data class Error(val message: String) : OcrModelInstallState
}

/**
 * PP-OCRv5 端侧离线识字模型包管理器（按需下载，不打入 APK）：
 * - 存储目录：`filesDir/ocr_models/ppocr_v5/`
 * - 包含 DBNet 检测模型 + PP-OCRv5 多语种识别模型（日/中/英）+ 18,383 字符字典；
 * - 支持原子临时文件写入、SHA-256 完整性校验、实时进度上报、取消下载与一键移除。
 */
class OcrModelManager(
    private val modelsRootDir: File,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJob = AtomicReference<Job?>(null)

    private val _state = MutableStateFlow<OcrModelInstallState>(OcrModelInstallState.NotInstalled)
    val state: StateFlow<OcrModelInstallState> = _state.asStateFlow()

    init {
        modelsRootDir.mkdirs()
        refreshState()
    }

    fun packDir(): File = File(modelsRootDir, PACK_DIR_NAME)

    fun refreshState() {
        val cur = _state.value
        if (cur is OcrModelInstallState.Downloading) return
        val paths = resolveInstalledPaths()
        _state.value = if (paths != null) {
            OcrModelInstallState.Installed(
                paths = paths,
                sizeBytes = paths.detModelFile.length() + paths.recModelFile.length() + paths.dictFile.length(),
            )
        } else {
            OcrModelInstallState.NotInstalled
        }
    }

    fun isInstalled(): Boolean = resolveInstalledPaths() != null

    fun resolveInstalledPaths(): PaddleOcrModelPaths? {
        val dir = packDir()
        if (!File(dir, READY_MARKER).exists()) return null
        val det = File(dir, DET_FILE_NAME)
        val rec = File(dir, REC_FILE_NAME)
        val dict = File(dir, DICT_FILE_NAME)
        if (!det.isFile || det.length() <= 0L) return null
        if (!rec.isFile || rec.length() <= 0L) return null
        if (!dict.isFile || dict.length() <= 0L) return null
        return PaddleOcrModelPaths(detModelFile = det, recModelFile = rec, dictFile = dict)
    }

    fun download(onInstalled: (() -> Unit)? = null) {
        if (activeJob.get()?.isActive == true) return
        val job = scope.launch {
            val dir = packDir().apply { mkdirs() }
            val readyMarker = File(dir, READY_MARKER)
            readyMarker.delete()
            try {
                val specs = MODEL_FILES
                val approxTotal = specs.sumOf { it.approxBytes }.coerceAtLeast(1L)
                var completedBytes = 0L

                for ((index, spec) in specs.withIndex()) {
                    val target = File(dir, spec.fileName)
                    val alreadyValid = target.isFile && target.length() > 0L && (
                        spec.expectedSha256 == null ||
                            spec.expectedSha256.equals(runCatching { HashUtil.sha256Hex(target) }.getOrNull(), ignoreCase = true)
                        )
                    if (alreadyValid) {
                        completedBytes += target.length()
                        continue
                    }

                    val stepLabel = "${index + 1}/${specs.size} ${spec.label}"
                    val partFile = File(dir, "${spec.fileName}.part")
                    partFile.delete()

                    val req = Request.Builder().url(spec.url).build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IllegalStateException("下载 ${spec.label} 失败（HTTP ${resp.code}）")
                        }
                        val body = resp.body ?: throw IllegalStateException("下载响应为空：${spec.label}")
                        val contentLen = body.contentLength().takeIf { it > 0L } ?: spec.approxBytes
                        val dynamicTotal = maxOf(approxTotal, completedBytes + contentLen)

                        var fileRead = 0L
                        var lastEmitAt = 0L
                        body.byteStream().use { input ->
                            FileOutputStream(partFile).use { output ->
                                val buf = ByteArray(32 * 1024)
                                while (true) {
                                    if (!isActive) throw CancellationException()
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    output.write(buf, 0, n)
                                    fileRead += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmitAt >= 80L) {
                                        lastEmitAt = now
                                        val downloaded = completedBytes + fileRead
                                        _state.value = OcrModelInstallState.Downloading(
                                            progress = (downloaded.toFloat() / dynamicTotal.toFloat()).coerceIn(0f, 0.99f),
                                            downloadedBytes = downloaded,
                                            totalBytes = dynamicTotal,
                                            stepLabel = stepLabel,
                                        )
                                    }
                                }
                                output.flush()
                            }
                        }
                        completedBytes += fileRead
                    }

                    if (spec.expectedSha256 != null) {
                        val actualSha = HashUtil.sha256Hex(partFile)
                        if (!spec.expectedSha256.equals(actualSha, ignoreCase = true)) {
                            partFile.delete()
                            throw IllegalStateException("${spec.label} 校验失败，请重试")
                        }
                    }

                    if (target.exists()) target.delete()
                    if (!partFile.renameTo(target)) {
                        partFile.copyTo(target, overwrite = true)
                        partFile.delete()
                    }
                }

                readyMarker.writeText("ppocr_v5_ok\n")
                val paths = resolveInstalledPaths()
                    ?: throw IllegalStateException("模型文件安装不完整，请重试")
                _state.value = OcrModelInstallState.Installed(
                    paths = paths,
                    sizeBytes = paths.detModelFile.length() + paths.recModelFile.length() + paths.dictFile.length(),
                )
                onInstalled?.invoke()
            } catch (_: CancellationException) {
                cleanupPartFiles(dir)
                _state.value = OcrModelInstallState.NotInstalled
            } catch (t: Throwable) {
                cleanupPartFiles(dir)
                _state.value = OcrModelInstallState.Error(t.message ?: "模型包下载失败")
            } finally {
                activeJob.compareAndSet(coroutineContext[Job], null)
            }
        }
        activeJob.set(job)
    }

    fun cancelDownload() {
        activeJob.getAndSet(null)?.cancel()
        cleanupPartFiles(packDir())
        refreshState()
    }

    fun deleteModel(onDeleted: (() -> Unit)? = null) {
        activeJob.getAndSet(null)?.cancel()
        runCatching { packDir().deleteRecursively() }
        _state.value = OcrModelInstallState.NotInstalled
        onDeleted?.invoke()
    }

    private fun cleanupPartFiles(dir: File) {
        if (!dir.exists()) return
        dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
    }

    private data class OcrFileSpec(
        val fileName: String,
        val label: String,
        val url: String,
        val expectedSha256: String?,
        val approxBytes: Long,
    )

    companion object {
        const val PACK_DIR_NAME = "ppocr_v5"
        const val READY_MARKER = ".ready"
        const val DET_FILE_NAME = "ch_PP-OCRv5_det_mobile.onnx"
        const val REC_FILE_NAME = "ch_PP-OCRv5_rec_mobile.onnx"
        const val DICT_FILE_NAME = "ppocrv5_dict.txt"
        const val APPROX_TOTAL_MB_TEXT = "18.4 MB"

        private val MODEL_FILES = listOf(
            OcrFileSpec(
                fileName = DET_FILE_NAME,
                label = "文本检测模型",
                url = "https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/onnx/PP-OCRv5/det/ch_PP-OCRv5_det_mobile.onnx",
                expectedSha256 = "4d97c44a20d30a81aad087d6a396b08f786c4635742afc391f6621f5c6ae78ae",
                approxBytes = 4_800_000L,
            ),
            OcrFileSpec(
                fileName = REC_FILE_NAME,
                label = "多语种识别模型",
                url = "https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/onnx/PP-OCRv5/rec/ch_PP-OCRv5_rec_mobile.onnx",
                expectedSha256 = "5825fc7ebf84ae7a412be049820b4d86d77620f204a041697b0494669b1742c5",
                approxBytes = 14_400_000L,
            ),
            OcrFileSpec(
                fileName = DICT_FILE_NAME,
                label = "日/中/英字符表",
                url = "https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/paddle/PP-OCRv5/rec/ch_PP-OCRv5_rec_mobile/ppocrv5_dict.txt",
                expectedSha256 = null,
                approxBytes = 76_000L,
            ),
        )
    }
}
