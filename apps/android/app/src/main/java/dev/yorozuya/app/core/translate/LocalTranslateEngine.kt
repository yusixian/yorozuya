package dev.yorozuya.app.core.translate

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

    fun isJaZhReady(): Boolean {
        return isPairReady(TranslateLanguage.JAPANESE, TranslateLanguage.CHINESE)
    }

    fun isAnyDownloading(vararg langCodes: String): Boolean {
        return langCodes.any { it in downloadingLanguages }
    }
}

/**
 * 端侧离线文本翻译抽象，供屏幕翻译与实时语音字幕共享并便于纯 JVM 单测。
 */
interface OfflineTextTranslator {
    val packStatus: StateFlow<OfflinePackStatus>

    suspend fun refreshDownloadedModels(): Set<String>

    suspend fun translateOffline(
        sourceText: String,
        sourceLangHint: String = "auto",
        targetLanguage: String = "zh-Hans",
        autoDownloadIfMissing: Boolean = false,
    ): Result<String>
}

/**
 * 端侧离线神经翻译引擎（Google ML Kit On-Device Translate）：
 * - 供「屏幕翻译」与「离线语音实时字幕」共用同一套离线语言包，无需重复下载。
 * - 支持按需下载「日语 / 英语 / 简体中文 / 韩语」离线语言包（约 30MB/包）。
 * - 离线包就绪后，端侧翻译通常 60~180ms 即可出字，无网络或地铁环境照样可用。
 */
class LocalTranslateEngine : OfflineTextTranslator {

    private val modelManager: RemoteModelManager by lazy { RemoteModelManager.getInstance() }
    private val translators = ConcurrentHashMap<String, Translator>()

    private val _packStatus = MutableStateFlow(OfflinePackStatus())
    override val packStatus: StateFlow<OfflinePackStatus> = _packStatus.asStateFlow()

    override suspend fun refreshDownloadedModels(): Set<String> = withContext(Dispatchers.IO) {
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

    suspend fun ensureLanguagePacks(vararg mlkitLangCodes: String): Result<Unit> = withContext(Dispatchers.IO) {
        refreshDownloadedModels()
        for (code in mlkitLangCodes.distinct()) {
            ensureLanguagePack(code).onFailure { return@withContext Result.failure(it) }
        }
        Result.success(Unit)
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
    override suspend fun translateOffline(
        sourceText: String,
        sourceLangHint: String,
        targetLanguage: String,
        autoDownloadIfMissing: Boolean,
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
                    IllegalStateException("尚未下载离线语言包（可在设置中一键下载）"),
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
        // 简体中文常见独有字与口语语气词（不出现在日文常用汉字中），用于避免多语种语音识别里的中文被误判为日语
        private const val SIMPLIFIED_ZH_ONLY_CHARS =
            "这们么说话请谢对错买卖钱现时间经验问题觉给还让过进远运动药车东长门开关电机场站书读听见视网络饭馆层边样种个两几块张帮找认识记录译语华办签证费账单价贵欢离线频脑备设置选项确吗呢吧啊哦嗯呀啦啥咱您你它谁哪怎总刚别跟从为虽须应该懂"

        private val ZH_COLLOQUIAL_BIGRAMS = listOf(
            "的是", "我的", "你的", "他的", "这个", "那个", "什么", "没有", "可以",
            "不是", "就是", "我们", "你们", "他们", "现在", "已经", "因为", "所以",
            "但是", "如果", "需要", "觉得", "知道", "谢谢", "请问", "一下", "一点",
            "怎么", "为什么", "哪里", "多少", "今天", "明天", "昨天", "好的", "不行",
        )

        fun mapTargetLanguage(target: String): String = when (target) {
            "ja" -> TranslateLanguage.JAPANESE
            "en" -> TranslateLanguage.ENGLISH
            else -> TranslateLanguage.CHINESE
        }

        /**
         * 轻量启发式源语种检测（避免额外引入独立语言检测 SDK）：
         * - 优先尊重显式语种提示（如 SenseVoice 标签 / 用户手动指定）
         * - 含假名 → 日语
         * - 含谚文 → 韩语
         * - 明显拉丁字母占比高 → 英语
         * - 无假名但命中明显简体中文独有字或高频中文双字词 → 中文（避免中英日混合对话里误把中文当日语翻）
         * - 其他纯汉字短语默认日语（如「完全予約制」「受付終了」，贴合日本生活场景）
         */
        fun resolveMlKitSourceLanguage(text: String, hint: String = "auto"): String {
            when (hint.trim().lowercase()) {
                "ja" -> return TranslateLanguage.JAPANESE
                "en" -> return TranslateLanguage.ENGLISH
                "ko" -> return TranslateLanguage.KOREAN
                "zh", "zh-hans", "zh-hant", "yue" -> return TranslateLanguage.CHINESE
            }
            var kana = 0
            var hangul = 0
            var latin = 0
            var cjk = 0
            var simplifiedZhHits = 0
            for (ch in text) {
                when (ch.code) {
                    in 0x3040..0x30FF -> kana++
                    in 0xAC00..0xD7AF -> hangul++
                    in 'A'.code..'Z'.code, in 'a'.code..'z'.code -> latin++
                    in 0x4E00..0x9FFF -> {
                        cjk++
                        if (ch in SIMPLIFIED_ZH_ONLY_CHARS) simplifiedZhHits++
                    }
                }
            }
            return when {
                kana > 0 -> TranslateLanguage.JAPANESE
                hangul > 0 -> TranslateLanguage.KOREAN
                latin > cjk * 2 && latin >= 3 -> TranslateLanguage.ENGLISH
                cjk > 0 && (simplifiedZhHits > 0 || (cjk >= 3 && ZH_COLLOQUIAL_BIGRAMS.any { it in text })) ->
                    TranslateLanguage.CHINESE
                else -> TranslateLanguage.JAPANESE
            }
        }
    }
}
