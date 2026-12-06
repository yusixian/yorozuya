package dev.yorozuya.app.tools.lens

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OfflinePackStatus(
    val downloadedLanguages: Set<String> = emptySet(),
    val downloadingLanguages: Set<String> = emptySet(),
    val lastError: String? = null,
) {
    fun isPairReady(sourceLang: String, targetLang: String): Boolean {
        return sourceLang in downloadedLanguages && targetLang in downloadedLanguages
    }
}

/**
 * 端侧离线神经翻译引擎（Google ML Kit On-Device Translate）：
 * - 支持按需下载「日语 / 英语 / 简体中文 / 韩语」离线语言包（约 30MB/包）。
 * - 离线包就绪后，端侧翻译通常 60~180ms 即可出字，无网络或地铁环境照样可用。
 */
class LocalTranslateEngine {

    private val modelManager: RemoteModelManager by lazy { RemoteModelManager.getInstance() }
    private val translators = ConcurrentHashMap<String, Translator>()

    private val _packStatus = MutableStateFlow(OfflinePackStatus())
    val packStatus: StateFlow<OfflinePackStatus> = _packStatus.asStateFlow()

    suspend fun refreshDownloadedModels(): Set<String> = withContext(Dispatchers.IO) {
        val result = runCatching {
            suspendCancellableCoroutine<Set<TranslateRemoteModel>> { cont ->
                modelManager.getDownloadedModels(TranslateRemoteModel::class.java)
                    .addOnSuccessListener { models -> if (cont.isActive) cont.resume(models) }
                    .addOnFailureListener { err -> if (cont.isActive) cont.resumeWithException(err) }
            }.map { it.language }.toSet()
        }
        val langs = result.getOrDefault(emptySet())
        _packStatus.value = _packStatus.value.copy(
            downloadedLanguages = langs,
            lastError = result.exceptionOrNull()?.message,
        )
        langs
    }

    suspend fun ensureLanguagePack(mlkitLangCode: String): Result<Unit> = withContext(Dispatchers.IO) {
        val existing = _packStatus.value.downloadedLanguages
        if (mlkitLangCode in existing) return@withContext Result.success(Unit)

        _packStatus.value = _packStatus.value.copy(
            downloadingLanguages = _packStatus.value.downloadingLanguages + mlkitLangCode,
            lastError = null,
        )
        val res = runCatching {
            val model = TranslateRemoteModel.Builder(mlkitLangCode).build()
            val conditions = DownloadConditions.Builder().build()
            suspendCancellableCoroutine<Unit> { cont ->
                modelManager.download(model, conditions)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(Unit) }
                    .addOnFailureListener { err -> if (cont.isActive) cont.resumeWithException(err) }
            }
        }
        val updated = refreshDownloadedModels()
        _packStatus.value = _packStatus.value.copy(
            downloadedLanguages = updated,
            downloadingLanguages = _packStatus.value.downloadingLanguages - mlkitLangCode,
            lastError = res.exceptionOrNull()?.message,
        )
        res
    }

    suspend fun deleteLanguagePack(mlkitLangCode: String): Result<Unit> = withContext(Dispatchers.IO) {
        val res = runCatching {
            val model = TranslateRemoteModel.Builder(mlkitLangCode).build()
            suspendCancellableCoroutine<Unit> { cont ->
                modelManager.deleteDownloadedModel(model)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(Unit) }
                    .addOnFailureListener { err -> if (cont.isActive) cont.resumeWithException(err) }
            }
        }
        refreshDownloadedModels()
        res
    }

    /**
     * 执行离线翻译：
     * - 若 autoDownloadIfMissing = false 且离线包尚未下载，则快速返回失败，不阻塞主链路；
     * - 若离线包已就绪，端侧直接翻出结果。
     */
    suspend fun translateOffline(
        sourceText: String,
        sourceLangHint: String,
        targetLanguage: String,
        autoDownloadIfMissing: Boolean = false,
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleaned = sourceText.trim()
        if (cleaned.isEmpty()) return@withContext Result.success("")

        val srcCode = resolveMlKitSourceLanguage(cleaned, sourceLangHint)
        val dstCode = mapTargetLanguage(targetLanguage)
        if (srcCode == dstCode) return@withContext Result.success(cleaned)

        val downloaded = _packStatus.value.downloadedLanguages.ifEmpty { refreshDownloadedModels() }
        if (srcCode !in downloaded || dstCode !in downloaded) {
            if (!autoDownloadIfMissing) {
                return@withContext Result.failure(
                    IllegalStateException("尚未下载离线语言包（可在屏幕翻译设置里一键下载）"),
                )
            }
            ensureLanguagePack(srcCode).onFailure { return@withContext Result.failure(it) }
            ensureLanguagePack(dstCode).onFailure { return@withContext Result.failure(it) }
        }

        runCatching {
            val key = "$srcCode->$dstCode"
            val translator = translators.getOrPut(key) {
                val options = TranslatorOptions.Builder()
                    .setSourceLanguage(srcCode)
                    .setTargetLanguage(dstCode)
                    .build()
                Translation.getClient(options)
            }
            suspendCancellableCoroutine<String> { cont ->
                translator.translate(cleaned)
                    .addOnSuccessListener { out -> if (cont.isActive) cont.resume(out.trim()) }
                    .addOnFailureListener { err -> if (cont.isActive) cont.resumeWithException(err) }
            }
        }
    }

    fun close() {
        translators.values.forEach { runCatching { it.close() } }
        translators.clear()
    }

    companion object {
        fun mapTargetLanguage(target: String): String = when (target) {
            "ja" -> TranslateLanguage.JAPANESE
            "en" -> TranslateLanguage.ENGLISH
            else -> TranslateLanguage.CHINESE
        }

        /**
         * 轻量启发式源语种检测（避免额外引入独立语言检测 SDK）：
         * - 含假名 → 日语
         * - 含谚文 → 韩语
         * - 明显拉丁字母占比高 → 英语
         * - 其他默认日语（万事屋主打日本生活场景）
         */
        fun resolveMlKitSourceLanguage(text: String, hint: String): String {
            when (hint) {
                "ja" -> return TranslateLanguage.JAPANESE
                "en" -> return TranslateLanguage.ENGLISH
                "ko" -> return TranslateLanguage.KOREAN
            }
            var kana = 0
            var hangul = 0
            var latin = 0
            var cjk = 0
            for (ch in text) {
                when (ch.code) {
                    in 0x3040..0x30FF -> kana++
                    in 0xAC00..0xD7AF -> hangul++
                    in 'A'.code..'Z'.code, in 'a'.code..'z'.code -> latin++
                    in 0x4E00..0x9FFF -> cjk++
                }
            }
            return when {
                kana > 0 -> TranslateLanguage.JAPANESE
                hangul > 0 -> TranslateLanguage.KOREAN
                latin > cjk * 2 && latin >= 3 -> TranslateLanguage.ENGLISH
                else -> TranslateLanguage.JAPANESE
            }
        }
    }
}
