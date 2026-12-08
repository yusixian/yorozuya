package dev.yorozuya.app.tools.lens

import java.util.Locale

/**
 * 快译输入窗语气风格（供写外文回复或改写润色使用）。
 */
enum class ComposerTone(val label: String, val promptHint: String) {
    NATURAL("自然", "自然地道、贴近母语者日常表达"),
    POLITE("敬语", "礼貌得体，日语优先使用丁宁语/敬语，英语使用客气礼貌语气"),
    CASUAL("口语", "轻松自然的口语表达，适合朋友或熟人聊天"),
    SHORT("极简", "尽量简短直白、去掉客套修饰，适合快速沟通"),
}

/**
 * 全屏智能读屏展示形态。
 */
enum class FullScreenDisplayMode(val label: String, val shortLabel: String) {
    READER_DRAWER("阅读抽屉", "抽屉"),
    CLEAN_OVERLAY("净版贴译", "原位"),
}

/**
 * 悬浮轮盘二级工具标识。
 */
enum class FloatingWorkbenchTool(val label: String) {
    ASK_YOROZUYA("问万事屋"),
    FX_TAX("汇率算税"),
    SHOW_CARD("出示短语卡"),
    QUICK_NOTE("速记待办"),
}

/**
 * 折叠屏悬浮副屏 Tab。
 */
enum class FoldableWorkbenchTab(val label: String) {
    COMPOSER("快译输入"),
    READER("智能读屏"),
    ASK("问万事屋"),
    TOOLS("工具"),
}

/**
 * 悬浮语种项（供轮盘快切、快译输入与语种选择器共享）。
 */
data class LensLanguageOption(
    val code: String,
    val label: String,
    val shortLabel: String,
    val englishName: String,
    val offlineMlKitCode: String? = null,
)

object LensSupportedLanguages {
    val ALL: List<LensLanguageOption> = listOf(
        LensLanguageOption("zh-Hans", "简体中文", "中文", "Simplified Chinese", "zh"),
        LensLanguageOption("ja", "日本語", "日语", "Japanese", "ja"),
        LensLanguageOption("en", "English", "英语", "English", "en"),
        LensLanguageOption("ko", "한국어", "韩语", "Korean", "ko"),
        LensLanguageOption("zh-Hant", "繁體中文", "繁中", "Traditional Chinese", "zh"),
        LensLanguageOption("fr", "Français", "法语", "French", null),
        LensLanguageOption("de", "Deutsch", "德语", "German", null),
        LensLanguageOption("es", "Español", "西语", "Spanish", null),
    )

    val DEFAULT_FAVORITE_CODES: List<String> = listOf("zh-Hans", "ja", "en")

    fun byCode(code: String): LensLanguageOption {
        return ALL.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ALL.first()
    }

    fun shortLabel(code: String): String = byCode(code).shortLabel

    fun label(code: String): String = byCode(code).label

    fun effectiveFavorites(savedCodes: List<String>): List<LensLanguageOption> {
        val valid = savedCodes.mapNotNull { code -> ALL.firstOrNull { it.code == code } }.distinctBy { it.code }
        return if (valid.size >= 2) valid else DEFAULT_FAVORITE_CODES.map(::byCode)
    }

    fun nextFavoriteTarget(currentTarget: String, favorites: List<String>): String {
        val list = effectiveFavorites(favorites)
        val idx = list.indexOfFirst { it.code == currentTarget }
        val nextIdx = if (idx < 0) 0 else (idx + 1) % list.size
        return list[nextIdx].code
    }
}

/**
 * 同语种防撞结果。
 */
data class LanguageCollisionResolution(
    val detectedSourceCode: String,
    val resolvedTargetCode: String,
    val autoSwitched: Boolean,
)

/**
 * 端侧零延迟语种检测与同语种防撞解析器：
 * - 精准识别日文（假名）、韩文（谚文）、简体/繁体中文、英文；
 * - 当输入语种与当前目标语种一致时，自动切换到第一个非同源的常用星标目标语种。
 */
object ScreenLanguageDetector {

    fun detectCode(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return "auto"

        var kanaCount = 0
        var hangulCount = 0
        var cjkCount = 0
        var latinCount = 0

        for (ch in trimmed) {
            when (ch.code) {
                in 0x3040..0x30FF, in 0x31F0..0x31FF -> kanaCount++
                in 0xAC00..0xD7AF, in 0x1100..0x11FF -> hangulCount++
                in 0x4E00..0x9FFF, in 0x3400..0x4DBF -> cjkCount++
                in 'A'.code..'Z'.code, in 'a'.code..'z'.code -> latinCount++
            }
        }

        return when {
            kanaCount >= 1 -> "ja"
            hangulCount >= 1 -> "ko"
            cjkCount >= 1 && cjkCount * 2 >= latinCount -> "zh-Hans"
            latinCount >= 2 -> "en"
            cjkCount >= 1 -> "zh-Hans"
            else -> "auto"
        }
    }

    fun resolveTargetWithCollisionGuard(
        text: String,
        currentTargetCode: String,
        favoriteTargetCodes: List<String> = LensSupportedLanguages.DEFAULT_FAVORITE_CODES,
    ): LanguageCollisionResolution {
        val detected = detectCode(text)
        if (detected == "auto" || text.trim().length < 2) {
            return LanguageCollisionResolution(
                detectedSourceCode = detected,
                resolvedTargetCode = currentTargetCode,
                autoSwitched = false,
            )
        }
        val sameFamily = detected == currentTargetCode ||
            (detected.startsWith("zh") && currentTargetCode.startsWith("zh"))
        if (!sameFamily) {
            return LanguageCollisionResolution(
                detectedSourceCode = detected,
                resolvedTargetCode = currentTargetCode,
                autoSwitched = false,
            )
        }

        val favorites = LensSupportedLanguages.effectiveFavorites(favoriteTargetCodes)
        val fallback = favorites.firstOrNull { opt ->
            opt.code != detected && !(detected.startsWith("zh") && opt.code.startsWith("zh"))
        }?.code ?: if (detected.startsWith("zh")) "ja" else "zh-Hans"

        return LanguageCollisionResolution(
            detectedSourceCode = detected,
            resolvedTargetCode = fallback,
            autoSwitched = fallback != currentTargetCode,
        )
    }
}

/**
 * 从当前屏幕或译卡文本中本地正则抽取的智能实体（零延迟、零 Token 消耗）。
 */
data class DetectedCurrencyAmount(
    val amount: Double,
    val currencyCode: String,
    val rawDisplay: String,
)

data class ScreenSmartEntities(
    val primaryAmount: DetectedCurrencyAmount? = null,
    val dateOrTimeHint: String? = null,
)

object ScreenEntityExtractor {

    private val JPY_PREFIX_REGEX = Regex("""[¥￥]\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{2,8})(?:\.[0-9]{1,2})?""")
    private val JPY_SUFFIX_REGEX = Regex("""([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{2,8})\s*(?:円|JPY|日元)""", RegexOption.IGNORE_CASE)
    private val USD_REGEX = Regex("""(?:\$|USD\s*)([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,7}(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
    private val DATE_TIME_REGEX = Regex(
        """(?:\d{1,2}\s*[月/.\-]\s*\d{1,2}\s*日?(?:\s*[（(][月火水木金土日周一二三四五六日]+[)）])?(?:\s*\d{1,2}:\d{2})?|\d{1,2}:\d{2}\s*[〜~\-–]?\s*(?:\d{1,2}:\d{2})?)""",
    )

    fun extract(text: String): ScreenSmartEntities {
        if (text.isBlank()) return ScreenSmartEntities()

        val jpyMatch = JPY_PREFIX_REGEX.find(text) ?: JPY_SUFFIX_REGEX.find(text)
        val amount = if (jpyMatch != null) {
            val numeric = jpyMatch.groupValues[1].replace(",", "").toDoubleOrNull()
            if (numeric != null && numeric >= 10.0) {
                DetectedCurrencyAmount(
                    amount = numeric,
                    currencyCode = "JPY",
                    rawDisplay = "¥${String.format(Locale.US, "%,.0f", numeric)}",
                )
            } else {
                null
            }
        } else {
            val usdMatch = USD_REGEX.find(text)
            val numeric = usdMatch?.groupValues?.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()
            if (numeric != null && numeric > 0.0) {
                DetectedCurrencyAmount(
                    amount = numeric,
                    currencyCode = "USD",
                    rawDisplay = "$${String.format(Locale.US, "%,.2f", numeric)}",
                )
            } else {
                null
            }
        }

        val dateHint = DATE_TIME_REGEX.find(text)?.value?.trim()?.takeIf { it.isNotEmpty() }
        return ScreenSmartEntities(
            primaryAmount = amount,
            dateOrTimeHint = dateHint,
        )
    }

    fun formatJpyToCnyBadge(jpyAmount: Double, jpyToCnyRate: Double): String {
        val cny = jpyAmount * jpyToCnyRate
        return "¥${String.format(Locale.US, "%,.0f", jpyAmount)} ≈ ¥${String.format(Locale.US, "%.1f", cny)}"
    }
}
