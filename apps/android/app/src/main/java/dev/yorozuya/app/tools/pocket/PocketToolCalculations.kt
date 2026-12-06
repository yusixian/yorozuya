package dev.yorozuya.app.tools.pocket

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

/**
 * 日本和历与西历换算引擎（纯本地离线、零依赖）。
 */
enum class JapaneseEra(
    val label: String,
    val kanji: String,
    val startYear: Int,
    val endYear: Int?,
) {
    REIWA("令和", "令和", 2019, null),
    HEISEI("平成", "平成", 1989, 2019),
    SHOWA("昭和", "昭和", 1926, 1989),
    TAISHO("大正", "大正", 1912, 1926),
}

data class EraConversionResult(
    val gregorianYear: Int,
    val primaryEra: JapaneseEra?,
    val eraYear: Int?,
    val displayLabel: String,
    val age: Int?,
)

object JapaneseEraEngine {

    fun toGregorian(era: JapaneseEra, eraYear: Int): Int? {
        if (eraYear < 1) return null
        val year = era.startYear + eraYear - 1
        if (era.endYear != null && year > era.endYear) return null
        return year
    }

    fun maxEraYear(era: JapaneseEra, currentYear: Int = 2026): Int {
        val end = era.endYear ?: (currentYear + 10)
        return (end - era.startYear + 1).coerceAtLeast(1)
    }

    fun fromGregorian(year: Int, currentYear: Int = 2026): EraConversionResult {
        val age = if (year in 1900..currentYear) (currentYear - year) else null
        val match = when {
            year >= 2019 -> JapaneseEra.REIWA to (year - 2019 + 1)
            year >= 1989 -> JapaneseEra.HEISEI to (year - 1989 + 1)
            year >= 1926 -> JapaneseEra.SHOWA to (year - 1926 + 1)
            year >= 1912 -> JapaneseEra.TAISHO to (year - 1912 + 1)
            else -> null
        }
        val label = when {
            match == null -> "${year}年"
            year == 2019 -> "令和元年 / 平成31年"
            year == 1989 -> "平成元年 / 昭和64年"
            match.second == 1 -> "${match.first.kanji}元年"
            else -> "${match.first.kanji}${match.second}年"
        }
        return EraConversionResult(
            gregorianYear = year,
            primaryEra = match?.first,
            eraYear = match?.second,
            displayLabel = label,
            age = age,
        )
    }
}

/**
 * 日本消费税（8% 外带 / 10% 堂食 / Tax-Free 免税）与汇率速算引擎。
 */
enum class TaxCalcMode(val label: String, val shortLabel: String) {
    TAKEOUT_8("8% 外带加税", "8% 外带"),
    DINE_IN_10("10% 堂食加税", "10% 堂食"),
    TAX_FREE_FROM_10("含税反算免税 (-10%)", "免税价"),
    REVERSE_FROM_8("含税反算未税 (8%)", "反算 8%"),
}

data class TaxFxResult(
    val inputJpy: Double,
    val finalJpy: Double,
    val taxDeltaJpy: Double,
    val finalCny: Double,
    val primaryLabel: String,
    val deltaLabel: String,
)

object TaxFxEngine {
    fun cnyToJpy(amountCny: Double, jpyToCnyRate: Double): Double {
        val safeRate = jpyToCnyRate.coerceIn(0.001, 10.0)
        return (amountCny.coerceAtLeast(0.0) / safeRate).roundToInt().toDouble()
    }

    fun calculate(amountJpy: Double, mode: TaxCalcMode, jpyToCnyRate: Double): TaxFxResult {
        val safeAmt = amountJpy.coerceAtLeast(0.0)
        val safeRate = jpyToCnyRate.coerceIn(0.001, 10.0)
        return when (mode) {
            TaxCalcMode.TAKEOUT_8 -> {
                val final = (safeAmt * 1.08).roundToInt().toDouble()
                TaxFxResult(
                    inputJpy = safeAmt,
                    finalJpy = final,
                    taxDeltaJpy = final - safeAmt,
                    finalCny = final * safeRate,
                    primaryLabel = "含税实付 (8%)",
                    deltaLabel = "消费税 +¥${(final - safeAmt).roundToInt()}",
                )
            }
            TaxCalcMode.DINE_IN_10 -> {
                val final = (safeAmt * 1.10).roundToInt().toDouble()
                TaxFxResult(
                    inputJpy = safeAmt,
                    finalJpy = final,
                    taxDeltaJpy = final - safeAmt,
                    finalCny = final * safeRate,
                    primaryLabel = "含税实付 (10%)",
                    deltaLabel = "消费税 +¥${(final - safeAmt).roundToInt()}",
                )
            }
            TaxCalcMode.TAX_FREE_FROM_10 -> {
                val base = (safeAmt / 1.10).roundToInt().toDouble()
                TaxFxResult(
                    inputJpy = safeAmt,
                    finalJpy = base,
                    taxDeltaJpy = safeAmt - base,
                    finalCny = base * safeRate,
                    primaryLabel = "免税实付 (Tax-Free)",
                    deltaLabel = "立省税额 -¥${(safeAmt - base).roundToInt()}",
                )
            }
            TaxCalcMode.REVERSE_FROM_8 -> {
                val base = (safeAmt / 1.08).roundToInt().toDouble()
                TaxFxResult(
                    inputJpy = safeAmt,
                    finalJpy = base,
                    taxDeltaJpy = safeAmt - base,
                    finalCny = base * safeRate,
                    primaryLabel = "未税原价 (反算 8%)",
                    deltaLabel = "内含税额 ¥${(safeAmt - base).roundToInt()}",
                )
            }
        }
    }
}

/**
 * 日本生活单位（坪 / 畳 ↔ ㎡）与常见鞋服尺码换算。
 */
data class ShoeSizeRow(val jpCm: String, val cnEur: String, val usMen: String, val usWomen: String)
data class ClothingSizeRow(val jp: String, val cnRef: String, val heightCm: String)

object UnitSizeEngine {
    const val SQM_PER_TSUBO = 3.305785
    const val SQM_PER_TATAMI_STD = 1.62 // 首都圈/不动产公正竞争规约标准 1 帖 = 1.62 ㎡

    fun sqmFromTsubo(tsubo: Double): Double = tsubo.coerceAtLeast(0.0) * SQM_PER_TSUBO
    fun sqmFromTatami(tatami: Double): Double = tatami.coerceAtLeast(0.0) * SQM_PER_TATAMI_STD
    fun tsuboFromSqm(sqm: Double): Double = sqm.coerceAtLeast(0.0) / SQM_PER_TSUBO
    fun tatamiFromSqm(sqm: Double): Double = sqm.coerceAtLeast(0.0) / SQM_PER_TATAMI_STD

    val shoeSizes: List<ShoeSizeRow> = listOf(
        ShoeSizeRow("22.5 cm", "35 / 35.5", "4.5", "5.5"),
        ShoeSizeRow("23.0 cm", "36", "5.0", "6.0"),
        ShoeSizeRow("23.5 cm", "37", "5.5", "6.5"),
        ShoeSizeRow("24.0 cm", "38", "6.0", "7.0"),
        ShoeSizeRow("24.5 cm", "39", "6.5", "7.5"),
        ShoeSizeRow("25.0 cm", "40", "7.0", "8.0"),
        ShoeSizeRow("25.5 cm", "40.5 / 41", "7.5", "8.5"),
        ShoeSizeRow("26.0 cm", "41 / 42", "8.0", "9.0"),
        ShoeSizeRow("26.5 cm", "42 / 42.5", "8.5", "9.5"),
        ShoeSizeRow("27.0 cm", "43", "9.0", "10.0"),
        ShoeSizeRow("27.5 cm", "43.5 / 44", "9.5", "10.5"),
        ShoeSizeRow("28.0 cm", "44 / 44.5", "10.0", "11.0"),
        ShoeSizeRow("28.5 cm", "45", "10.5", "11.5"),
    )

    val clothingSizes: List<ClothingSizeRow> = listOf(
        ClothingSizeRow("XS / SS", "155–160 (XS)", "150–160 cm"),
        ClothingSizeRow("S", "160–165 (S)", "155–165 cm"),
        ClothingSizeRow("M", "165–170 (M)", "165–175 cm"),
        ClothingSizeRow("L", "175 (L)", "172–180 cm"),
        ClothingSizeRow("XL / LL", "180 (XL)", "175–185 cm"),
        ClothingSizeRow("XXL / 3L", "185 (XXL)", "180–190 cm"),
    )
}

/**
 * 五十音速查数据（含常见易混字提示）。
 */
enum class KanaGroup(val label: String) {
    SEION("清音"),
    DAKUON("浊音 / 半浊"),
    YOON("拗音"),
}

data class KanaCell(
    val hira: String,
    val kata: String,
    val roma: String,
    val tip: String = "",
)

object GojuonCatalog {
    private val confusableTips = mapOf(
        "し" to "易混：シ (shi) 两点横排、从下往上挑；ツ (tsu) 两点竖排、从上往下撇",
        "つ" to "易混：ツ (tsu) 两点竖排、从上往下撇；シ (shi) 两点横排、从下往上挑",
        "そ" to "易混：ソ (so) 一点一撇由上往下；ン (n) 一点一提由下往上",
        "ん" to "易混：ン (n) 由下往上提；ソ (so) 由上往下撇",
        "あ" to "易混：あ (a) 内部呈圆环交叉；お (o) 右上角多一点",
        "お" to "易混：お (o) 右上角有一点；あ (a) 无点",
        "ぬ" to "易混：ぬ (nu) 结尾打小圈（像“奴”）；め (me) 结尾不打圈（像“女”）",
        "め" to "易混：め (me) 结尾不打圈；ぬ (nu) 结尾打小圈",
        "わ" to "易混：わ (wa) 右侧圆润收笔；れ (re) 往外翘；ね (ne) 结尾打小圈",
        "れ" to "易混：れ (re) 右下角向外翘起；わ (wa) 向内收；ね (ne) 打圈",
        "ね" to "易混：ね (ne) 结尾打圈；わ/れ 不打圈",
        "る" to "易混：る (ru) 底部有小圈；ろ (ro) 底部无圈",
        "ろ" to "易混：ろ (ro) 底部无圈；る (ru) 底部有圈",
        "く" to "易混：片假名 ク (ku) 顶部不封口；ワ (wa) 左侧竖起；ケ (ke) 多一横",
        "ま" to "易混：片假名 マ (ma) 底部点在右；ア (a) 下面是一撇",
        "こ" to "易混：片假名 コ (ko) 开口向左；ユ (yu) 底横更长出头",
    )

    private fun c(h: String, k: String, r: String): KanaCell =
        KanaCell(h, k, r, confusableTips[h].orEmpty())

    val seion: List<KanaCell?> = listOf(
        c("あ", "ア", "a"), c("い", "イ", "i"), c("う", "ウ", "u"), c("え", "エ", "e"), c("お", "オ", "o"),
        c("か", "カ", "ka"), c("き", "キ", "ki"), c("く", "ク", "ku"), c("け", "ケ", "ke"), c("こ", "コ", "ko"),
        c("さ", "サ", "sa"), c("し", "シ", "shi"), c("す", "ス", "su"), c("せ", "セ", "se"), c("そ", "ソ", "so"),
        c("た", "タ", "ta"), c("ち", "チ", "chi"), c("つ", "ツ", "tsu"), c("て", "テ", "te"), c("と", "ト", "to"),
        c("な", "ナ", "na"), c("に", "ニ", "ni"), c("ぬ", "ヌ", "nu"), c("ね", "ネ", "ne"), c("の", "ノ", "no"),
        c("は", "ハ", "ha"), c("ひ", "ヒ", "hi"), c("ふ", "フ", "fu"), c("へ", "ヘ", "he"), c("ほ", "ホ", "ho"),
        c("ま", "マ", "ma"), c("み", "ミ", "mi"), c("む", "ム", "mu"), c("め", "メ", "me"), c("も", "モ", "mo"),
        c("や", "ヤ", "ya"), null, c("ゆ", "ユ", "yu"), null, c("よ", "ヨ", "yo"),
        c("ら", "ラ", "ra"), c("り", "リ", "ri"), c("る", "ル", "ru"), c("れ", "レ", "re"), c("ろ", "ロ", "ro"),
        c("わ", "ワ", "wa"), null, null, null, c("を", "ヲ", "o"),
        c("ん", "ン", "n"), null, null, null, null,
    )

    val dakuon: List<KanaCell?> = listOf(
        c("が", "ガ", "ga"), c("ぎ", "ギ", "gi"), c("ぐ", "グ", "gu"), c("げ", "ゲ", "ge"), c("ご", "ゴ", "go"),
        c("ざ", "ザ", "za"), c("じ", "ジ", "ji"), c("ず", "ズ", "zu"), c("ぜ", "ゼ", "ze"), c("ぞ", "ゾ", "zo"),
        c("だ", "ダ", "da"), c("ぢ", "ヂ", "ji"), c("づ", "ヅ", "zu"), c("で", "デ", "de"), c("ど", "ド", "do"),
        c("ば", "バ", "ba"), c("び", "ビ", "bi"), c("ぶ", "ブ", "bu"), c("べ", "ベ", "be"), c("ぼ", "ボ", "bo"),
        c("ぱ", "パ", "pa"), c("ぴ", "ピ", "pi"), c("ぷ", "プ", "pu"), c("ぺ", "ペ", "pe"), c("ぽ", "ポ", "po"),
    )

    val yoon: List<KanaCell?> = listOf(
        c("きゃ", "キャ", "kya"), c("きゅ", "キュ", "kyu"), c("きょ", "キョ", "kyo"),
        c("しゃ", "シャ", "sha"), c("しゅ", "シュ", "shu"), c("しょ", "ショ", "sho"),
        c("ちゃ", "チャ", "cha"), c("ちゅ", "チュ", "chu"), c("ちょ", "チョ", "cho"),
        c("にゃ", "ニャ", "nya"), c("にゅ", "ニュ", "nyu"), c("にょ", "ニョ", "nyo"),
        c("ひゃ", "ヒャ", "hya"), c("ひゅ", "ヒュ", "hyu"), c("ひょ", "ヒョ", "hyo"),
        c("みゃ", "ミャ", "mya"), c("みゅ", "ミュ", "myu"), c("みょ", "ミョ", "myo"),
        c("りゃ", "リャ", "rya"), c("りゅ", "リュ", "ryu"), c("りょ", "リョ", "ryo"),
        c("ぎゃ", "ギャ", "gya"), c("ぎゅ", "ギュ", "gyu"), c("ぎょ", "ギョ", "gyo"),
        c("じゃ", "ジャ", "ja"), c("じゅ", "ジュ", "ju"), c("じょ", "ジョ", "jo"),
        c("びゃ", "ビャ", "bya"), c("びゅ", "ビュ", "byu"), c("びょ", "ビョ", "byo"),
        c("ぴゃ", "ピャ", "pya"), c("ぴゅ", "ピュ", "pyu"), c("ぴょ", "ピョ", "pyo"),
    )

    private val lookupMap: Map<String, String> by lazy {
        val map = mutableMapOf<String, String>()
        (seion + dakuon + yoon).filterNotNull().forEach { cell ->
            map[cell.hira] = cell.roma
            map[cell.kata] = cell.roma
        }
        // 外来语常见片假名组合（药袋/菜单高频）
        mapOf(
            "ファ" to "fa", "フィ" to "fi", "フェ" to "fe", "フォ" to "fo",
            "ティ" to "ti", "ディ" to "di", "トゥ" to "tu", "ドゥ" to "du",
            "ウィ" to "wi", "ウェ" to "we", "ウォ" to "wo",
            "チェ" to "che", "シェ" to "she", "ジェ" to "je",
            "ヴァ" to "va", "ヴィ" to "vi", "ヴ" to "vu", "ヴェ" to "ve", "ヴォ" to "vo",
            "ツァ" to "tsa", "ツィ" to "tsi", "ツェ" to "tse", "ツォ" to "tso",
            "ぁ" to "a", "ぃ" to "i", "ぅ" to "u", "ぇ" to "e", "ぉ" to "o",
            "ァ" to "a", "ィ" to "i", "ゥ" to "u", "ェ" to "e", "ォ" to "o",
            "ゃ" to "ya", "ゅ" to "yu", "ょ" to "yo",
            "ャ" to "ya", "ュ" to "yu", "ョ" to "yo",
        ).forEach { (k, v) -> map[k] = v }
        map
    }

    /**
     * 将任意平/片假名或外来语词逐音节拆解为 (假名片段, 罗马音)，方便认店名/药袋/菜单。
     */
    fun transliterateKana(input: String): List<Pair<String, String>> {
        val text = input.trim()
        if (text.isEmpty()) return emptyList()
        val out = mutableListOf<Pair<String, String>>()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch.isWhitespace()) {
                i++
                continue
            }
            if (ch == 'ー') {
                val prevVowel = out.lastOrNull()?.second?.lastOrNull()?.takeIf { it in "aeiou" }
                out.add("ー" to (prevVowel?.toString() ?: "-"))
                i++
                continue
            }
            if (ch == 'っ' || ch == 'ッ') {
                val nextRoma = if (i + 1 < text.length) {
                    val two = if (i + 2 < text.length) text.substring(i + 1, i + 3) else ""
                    lookupMap[two] ?: lookupMap[text[i + 1].toString()]
                } else null
                val doubled = nextRoma?.firstOrNull()?.takeIf { it.isLetter() }?.toString() ?: "t"
                out.add(ch.toString() to doubled)
                i++
                continue
            }
            if (i + 1 < text.length) {
                val pair = text.substring(i, i + 2)
                val pairRoma = lookupMap[pair]
                if (pairRoma != null) {
                    out.add(pair to pairRoma)
                    i += 2
                    continue
                }
            }
            val single = ch.toString()
            val singleRoma = lookupMap[single]
            if (singleRoma != null) {
                out.add(single to singleRoma)
            }
            i++
        }
        return out
    }

    private val romajiAliases: Map<String, String> = mapOf(
        "tu" to "tsu",
        "si" to "shi",
        "ti" to "chi",
        "hu" to "fu",
        "zi" to "ji",
        "di" to "ji",
        "du" to "zu",
        "sya" to "sha",
        "syu" to "shu",
        "syo" to "sho",
        "tya" to "cha",
        "tyu" to "chu",
        "tyo" to "cho",
        "cya" to "cha",
        "cyu" to "chu",
        "cyo" to "cho",
        "zya" to "ja",
        "zyu" to "ju",
        "zyo" to "jo",
        "jya" to "ja",
        "jyu" to "ju",
        "jyo" to "jo",
        "nn" to "n",
    )

    /**
     * 跨清音、浊音/半浊音、拗音全表搜索假名（支持罗马音及其常见训令式别名、平假名、片假名）。
     * 结果按精确命中 > 前缀命中 > 包含命中排序。
     */
    fun search(query: String): List<Pair<KanaGroup, KanaCell>> {
        val raw = query.trim()
        if (raw.isEmpty()) return emptyList()
        val lower = raw.lowercase()
        val canonical = romajiAliases[lower] ?: lower

        val all: List<Pair<KanaGroup, KanaCell>> = buildList {
            seion.filterNotNull().forEach { add(KanaGroup.SEION to it) }
            dakuon.filterNotNull().forEach { add(KanaGroup.DAKUON to it) }
            yoon.filterNotNull().forEach { add(KanaGroup.YOON to it) }
        }

        fun score(cell: KanaCell): Int {
            val roma = cell.roma.lowercase()
            return when {
                cell.hira == raw || cell.kata == raw -> 0
                roma == lower || roma == canonical -> 1
                roma.startsWith(lower) || roma.startsWith(canonical) -> 2
                cell.hira.contains(raw) || cell.kata.contains(raw) -> 3
                roma.contains(lower) || roma.contains(canonical) -> 4
                else -> Int.MAX_VALUE
            }
        }

        return all
            .map { it to score(it.second) }
            .filter { it.second != Int.MAX_VALUE }
            .sortedWith(compareBy({ it.second }, { it.first.second.roma.length }))
            .map { it.first }
    }
}

/**
 * 常用日文出示卡与应急求助卡内置词库（全部为脱敏日本生活高频刚需）。
 */
data class EmergencyNumberItem(
    val number: String,
    val title: String,
    val subtitle: String,
    val urgent: Boolean = false,
)

object BuiltinPhraseCatalog {
    val categories: List<String> = listOf("点餐忌口", "诊所就医", "区役所", "便利店", "交通出行", "自定义")

    val builtinPhrases: List<PhraseCardItem> = listOf(
        PhraseCardItem(
            id = "p_allergy",
            category = "点餐忌口",
            zhTitle = "海鲜 / 过敏食材声明",
            jaText = "すみません、エビ・カニのアレルギーがあります。抜いていただけますか？",
            furigana = "えび・かに の あれるぎー が あります。ぬいて いただけますか？",
            zhExplain = "不好意思，我对虾蟹过敏，可以帮我去掉吗？（含高汤也请确认）",
            extraOptions = listOf("不要葱（ネギ抜き）", "少冰（氷少なめ）", "少辣（辛さ控えめ）", "不要香菜（パクチー抜き）"),
            pinned = true,
        ),
        PhraseCardItem(
            id = "p_no_raw",
            category = "点餐忌口",
            zhTitle = "不吃生食 / 内脏",
            jaText = "生ものとホルモンが苦手なので、よく焼いた料理をおすすめしていただけますか？",
            furigana = "なまもの と ほるもん が にがて なので、よく やいた りょうり を おすすめ して いただけますか？",
            zhExplain = "我不太能吃生食和内脏，可以推荐熟食菜品吗？",
            extraOptions = listOf("少盐（薄味で）", "不要芥末（わさび抜き）"),
        ),
        PhraseCardItem(
            id = "p_takeout",
            category = "点餐忌口",
            zhTitle = "打包外带 / 分开结账",
            jaText = "持ち帰り用に包んでいただけますか？お会計は別々でも大丈夫ですか？",
            furigana = "もちかえりよう に つつんで いただけますか？おかいけい は べつべつ でも だいじょうぶ ですか？",
            zhExplain = "可以帮我打包带走吗？另外请问可以分开结账吗？",
        ),
        PhraseCardItem(
            id = "p_clinic_first",
            category = "诊所就医",
            zhTitle = "初诊挂号（有保险证）",
            jaText = "初めて受診します。健康保険証を持っています。問診票を記入すればよいですか？",
            furigana = "はじめて じゅしん します。けんこうほけんしょう を もっています。",
            zhExplain = "我是第一次来就诊，带了健康保险证。请问需要填写初诊问诊单吗？",
            extraOptions = listOf("发热（熱があります）", "喉咙痛（喉が痛いです）", "胃不舒服（胃の調子が悪いです）", "药物过敏（薬のアレルギーあり）"),
        ),
        PhraseCardItem(
            id = "p_clinic_slow",
            category = "诊所就医",
            zhTitle = "请说慢一点 / 正在用翻译记录",
            jaText = "日本語がまだ不慣れなので、少しゆっくり話していただけますか？翻訳アプリでメモを取っています。",
            furigana = "にほんご が まだ ふなれ なので、すこし ゆっくり はなして いただけますか？",
            zhExplain = "我的日语还不太熟练，可以稍微说慢一点吗？我正在用翻译工具记录要点。",
        ),
        PhraseCardItem(
            id = "p_ward_juminhyo",
            category = "区役所",
            zhTitle = "办理住民票 / 迁入手续",
            jaText = "住民票の写しを取りたいのですが、申請書はどれに記入すればよろしいでしょうか？",
            furigana = "じゅうみんひょう の うつし を とりたい のですが、しんせいしょ は どれ に きにゅう すれば よろしいでしょうか？",
            zhExplain = "我想开一份住民票副本，请问应该填写哪张申请表？",
            extraOptions = listOf("不要个人番号（マイナンバー省略）", "需要记载国籍与在留资格"),
        ),
        PhraseCardItem(
            id = "p_konbini_pay",
            category = "便利店",
            zhTitle = "扫码付账单 / 寄快递",
            jaText = "こちらの払込票のお支払いをお願いします。クレジットカードか現金で払えますか？",
            furigana = "こちら の はらいこみひょう の おしはらい を おねがいします。",
            zhExplain = "麻烦帮我缴纳这张账单，请问可以刷卡还是只能付现金？",
            extraOptions = listOf("需要塑料袋（袋お願いします）", "需要加热（温めお願いします）", "需要小票（レシートください）"),
        ),
        PhraseCardItem(
            id = "p_taxi_dest",
            category = "交通出行",
            zhTitle = "打车请看导航地址",
            jaText = "こちらの住所までお願いします。一番分かりやすい場所で停めていただいて大丈夫です。",
            furigana = "こちら の じゅうしょ まで おねがいします。",
            zhExplain = "麻烦送我到这个地址，在最方便停车的位置停下就可以。",
        ),
    )

    val emergencyNumbers: List<EmergencyNumberItem> = listOf(
        EmergencyNumberItem("110", "日本警察（事件・事故）", "失窃、纠纷、交通事故与紧急人身安全", urgent = true),
        EmergencyNumberItem("119", "救护车・火警", "突发急病、外伤急救、火灾（免通话费）", urgent = true),
        EmergencyNumberItem("#7119", "夜间救急安心中心", "不确定是否要叫救护车时 24h 医疗咨询（东京/大阪等）"),
        EmergencyNumberItem("#9110", "警察综合咨询热线", "非紧急诈骗咨询、丢东西或邻里困扰"),
        EmergencyNumberItem("#8000", "儿童夜间医疗咨询", "小朋友夜间发烧或突发不适的护士/医生专线"),
    )

    val emergencyHelpCards: List<PhraseCardItem> = listOf(
        PhraseCardItem(
            id = "em_ambulance",
            category = "应急",
            zhTitle = "请帮我叫救护车（119）",
            jaText = "気分がとても悪いです。日本語がうまく話せません。119番（救急車）を呼んでいただけますか？",
            furigana = "きぶん が とても わるい です。きゅうきゅうしゃ を よんで いただけますか？",
            zhExplain = "我现在非常不舒服，日语说不好，能麻烦帮我拨打 119 叫救护车吗？",
        ),
        PhraseCardItem(
            id = "em_lost",
            category = "应急",
            zhTitle = "重要证件/手机遗失求助",
            jaText = "財布（または在留カード）を落としてしまいました。近くの交番（警察）の場所を教えていただけますか？",
            furigana = "さいふ を おとして しまいました。ちかく の こうばん の ばしょ を おしえて いただけますか？",
            zhExplain = "我不小心弄丢了钱包（或在留卡），可以告诉我最近的派出所（交番）在哪吗？",
        ),
    )
}

/**
 * 2 个官方开箱即用的双轨示范工具（1 个声明式原生表单 + 1 个本地沙箱交互微应用）。
 */
object BuiltinCustomToolTemplates {
    fun defaults(): List<CustomPocketTool> = listOf(
        CustomPocketTool(
            id = PocketToolIds.BUILTIN_AI_TRASH_SORT,
            title = "垃圾分类 AI 速查",
            subtitle = "输入物品名或拍一张照片，秒查日本分拣规则与丢弃注意",
            kind = CustomToolKind.DECLARATIVE_FORM,
            iconKey = "delete",
            builtinTemplate = true,
            formSpec = DeclarativeFormSpec(
                systemPrompt = """
                    你是日本生活垃圾分类顾问。根据用户所在地区（若未填按东京都23区通用规则提醒核对区官网）与物品描述或照片，用简明中文给出：
                    1. **分类结论**（燃えるゴミ / 燃えないゴミ / 資源ゴミ / 粗大ゴミ / 不可投放需回收）及日文写法
                    2. **投放前处理步骤**（如洗净、撕标签、拆电池、压扁、是否要预约粗大垃圾券）
                    3. **容易踩坑的提醒**（1~2 句简短提醒）
                """.trimIndent(),
                outputMode = FormOutputMode.MARKDOWN,
                allowImage = true,
                submitLabel = "查垃圾分类",
                fields = listOf(
                    DeclarativeFormField(
                        key = "area",
                        label = "所在市区（可选）",
                        type = FormFieldType.TEXT,
                        placeholder = "例如：世田谷区 / 涩谷区 / 大阪市",
                        defaultValue = "东京都世田谷区",
                    ),
                    DeclarativeFormField(
                        key = "item",
                        label = "物品名称或材质",
                        type = FormFieldType.TEXT,
                        placeholder = "例如：带喷嘴的化妆品空瓶、旧充电宝、煎锅",
                    ),
                    DeclarativeFormField(
                        key = "size",
                        label = "尺寸是否超过 30cm",
                        type = FormFieldType.CHOICE,
                        defaultValue = "30cm 以内",
                        options = listOf("30cm 以内", "超过 30cm（可能属粗大垃圾）", "含电池/喷雾罐"),
                    ),
                ),
            ),
        ),
        CustomPocketTool(
            id = PocketToolIds.BUILTIN_APP_RENT_CALC,
            title = "租房初期费用估算",
            subtitle = "离线交互微应用：算清礼金、敷金、中介费、保证会社与首月总价",
            kind = CustomToolKind.HTML_MICRO_APP,
            iconKey = "home",
            builtinTemplate = true,
            allowNetwork = false,
            htmlContent = """
<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1"/>
<style>
  * { box-sizing: border-box; }
  body { margin: 0; padding: 14px; background: var(--bg); color: var(--text); font-family: -apple-system, sans-serif; }
  .card { background: var(--card); border: 1px solid var(--hairline); border-radius: 16px; padding: 14px; margin-bottom: 12px; }
  .title { font-size: 15px; font-weight: 700; margin-bottom: 4px; }
  .sub { font-size: 12px; color: var(--muted); margin-bottom: 12px; }
  .grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
  label { display: block; font-size: 11px; color: var(--muted); margin-bottom: 4px; }
  input { width: 100%; background: var(--recessed); color: var(--text); border: 1px solid var(--hairline); border-radius: 10px; padding: 9px 10px; font-size: 14px; outline: none; }
  input:focus { border-color: var(--accent); }
  .total-box { background: linear-gradient(135deg, rgba(217,167,115,0.16), var(--card)); border: 1px solid rgba(217,167,115,0.38); border-radius: 16px; padding: 14px; }
  .total-num { font-size: 28px; font-weight: 800; color: var(--accent); font-family: ui-monospace, monospace; margin: 4px 0; }
  .row { display: flex; justify-content: space-between; font-size: 12.5px; padding: 6px 0; border-top: 1px solid var(--hairline); }
  .row:first-of-type { border-top: none; }
  .btns { display: flex; gap: 8px; margin-top: 12px; }
  button { flex: 1; border: none; border-radius: 11px; padding: 10px 12px; font-size: 12.5px; font-weight: 700; cursor: pointer; }
  .btn-primary { background: var(--btn-primary-bg, var(--ivory)); color: var(--btn-primary-fg, #161412); }
  .btn-ghost { background: var(--recessed); color: var(--text); border: 1px solid var(--hairline); }
</style>
</head>
<body>
  <div class="card">
    <div class="title">日本租房初期费用估算器</div>
    <div class="sub">输入月租与各项月数，实时估算签约一次性总支出（纯离线秒算）</div>
    <div class="grid">
      <div><label>月房租（万円）</label><input id="rent" type="number" step="0.1" value="8.5"/></div>
      <div><label>管理/共益费（万円）</label><input id="mgmt" type="number" step="0.1" value="0.8"/></div>
      <div><label>敷金（个月）</label><input id="shiki" type="number" step="0.5" value="1"/></div>
      <div><label>礼金（个月）</label><input id="rei" type="number" step="0.5" value="1"/></div>
      <div><label>中介费（月，含税1.1）</label><input id="broker" type="number" step="0.5" value="1"/></div>
      <div><label>保证会社比例（%）</label><input id="guar" type="number" step="10" value="50"/></div>
      <div><label>火灾保险 + 换锁（万円）</label><input id="misc" type="number" step="0.5" value="4.0"/></div>
      <div><label>汇率（100日元≈人民币）</label><input id="fx" type="number" step="0.1" value="4.7"/></div>
    </div>
  </div>
  <div class="total-box">
    <div style="font-size:11.5px;color:var(--muted);">预计初期总费用（含首月房租+共益费）</div>
    <div class="total-num" id="totalJpy">¥ 0</div>
    <div style="font-size:12px;color:var(--muted);margin-bottom:10px;" id="totalCny">约合人民币 ¥ 0</div>
    <div id="breakdown"></div>
    <div class="btns">
      <button class="btn-ghost" onclick="copySummary()">复制清单</button>
      <button class="btn-primary" onclick="saveToNotes()">存入记录本</button>
    </div>
  </div>
<script>
  const ids = ['rent','mgmt','shiki','rei','broker','guar','misc','fx'];
  let lastSummary = '';
  function v(id){ return parseFloat(document.getElementById(id).value) || 0; }
  function calc(){
    const rent = v('rent') * 10000;
    const mgmt = v('mgmt') * 10000;
    const firstMonth = rent + mgmt;
    const shiki = rent * v('shiki');
    const rei = rent * v('rei');
    const broker = rent * v('broker') * 1.1;
    const guar = (rent + mgmt) * (v('guar') / 100);
    const misc = v('misc') * 10000;
    const total = Math.round(firstMonth + shiki + rei + broker + guar + misc);
    const cny = Math.round(total * (v('fx') / 100));
    document.getElementById('totalJpy').textContent = '¥ ' + total.toLocaleString();
    document.getElementById('totalCny').textContent = '约合人民币 ¥ ' + cny.toLocaleString() + '（约为月租的 ' + (rent > 0 ? (total / rent).toFixed(1) : '0') + ' 倍）';
    const items = [
      ['首月房租 + 共益费', firstMonth],
      ['敷金（押金）', shiki],
      ['礼金（不退）', rei],
      ['中介手续费（含10%税）', Math.round(broker)],
      ['保证会社初回费用', Math.round(guar)],
      ['火灾保险 / 换锁 / 清扫等', misc],
    ];
    document.getElementById('breakdown').innerHTML = items.map(([k,n]) =>
      '<div class="row"><span>'+k+'</span><b>¥ '+Math.round(n).toLocaleString()+'</b></div>'
    ).join('');
    lastSummary = '## 日本租房初期费用估算\n- **总计**：¥' + total.toLocaleString() + '（约人民币 ¥' + cny.toLocaleString() + '）\n' +
      items.map(([k,n]) => '- ' + k + '：¥' + Math.round(n).toLocaleString()).join('\n');
    const state = {}; ids.forEach(id => state[id] = document.getElementById(id).value);
    if (window.Yorozuya) window.Yorozuya.saveState(JSON.stringify(state));
  }
  function copySummary(){
    if (window.Yorozuya) { window.Yorozuya.copyText(lastSummary); window.Yorozuya.showToast('已复制费用明细'); }
  }
  function saveToNotes(){
    if (window.Yorozuya) { window.Yorozuya.saveRecord('租房初期费用估算', lastSummary); }
  }
  ids.forEach(id => document.getElementById(id).addEventListener('input', calc));
  (async function init(){
    try {
      if (window.Yorozuya) {
        const raw = await window.Yorozuya.loadState();
        if (raw) {
          const saved = JSON.parse(raw);
          ids.forEach(id => { if (saved[id] !== undefined) document.getElementById(id).value = saved[id]; });
        }
      }
    } catch(e){}
    calc();
  })();
</script>
</body>
</html>
            """.trimIndent(),
        ),
    )
}

/**
 * 双轨「AI 一键自制小工具」的 Prompt 构造与响应解析器（纯 Kotlin，可单测）。
 */
enum class AiCreatorTrackChoice(val label: String) {
    AUTO("自动判断"),
    DECLARATIVE_FORM("原生表单"),
    HTML_MICRO_APP("交互微应用"),
}

object PocketToolAiGenerator {

    private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

    fun buildCreateSystemPrompt(choice: AiCreatorTrackChoice): String {
        val trackGuidance = when (choice) {
            AiCreatorTrackChoice.AUTO -> """
                请根据用户需求自动选择最合适的一种轨道：
                - 若以「输入若干信息/选几个标签 → 调用 AI 生成话术/解读/出示卡」为主，选择 "DECLARATIVE_FORM"。
                - 若需要「实时交互计算、本地列表/打卡/刷题、表单联动或无需每次联网的计算器」，选择 "HTML_MICRO_APP"。
            """.trimIndent()
            AiCreatorTrackChoice.DECLARATIVE_FORM -> "必须选择轨道 \"DECLARATIVE_FORM\"。"
            AiCreatorTrackChoice.HTML_MICRO_APP -> "必须选择轨道 \"HTML_MICRO_APP\"。"
        }
        return """
            你是「万事屋 Yorozuya」的便携小工具生成器。根据用户的中文需求，生成可直接运行的便携小工具规格。
            $trackGuidance

            严格只输出一个 JSON 对象（不要额外解释文字），格式如下：
            {
              "title": "6字以内简洁中文名",
              "subtitle": "24字以内一句话说明",
              "kind": "DECLARATIVE_FORM 或 HTML_MICRO_APP",
              "iconKey": "sparkles|calculator|translate|home|calendar|med|shopping|chat",
              "formSpec": {
                "systemPrompt": "运行该表单工具时发给 AI 的系统提示词（仅 DECLARATIVE_FORM 填写）",
                "outputMode": "MARKDOWN 或 SHOW_CARD",
                "allowImage": false,
                "submitLabel": "生成结果",
                "fields": [
                  { "key": "k1", "label": "字段名", "type": "TEXT|MULTILINE|CHOICE|SWITCH|NUMBER", "placeholder": "提示", "defaultValue": "", "options": ["选项1","选项2"] }
                ]
              },
              "htmlContent": "完整单文件自包含 HTML/CSS/JS（仅 HTML_MICRO_APP 填写）"
            }

            若生成 HTML_MICRO_APP，必须遵守：
            1. 零外部 CDN / 零外链脚本 / 零外部字体，所有 CSS 和 JS 内联。
            2. 直接使用宿主注入的 CSS 变量：var(--bg), var(--surface), var(--card), var(--recessed), var(--text), var(--muted), var(--accent), var(--ivory), var(--hairline)。
            3. 可调用异步桥 window.Yorozuya（全返回 Promise）：
               - await window.Yorozuya.askAi(prompt, systemPrompt)
               - await window.Yorozuya.speakJa(text, slowBool)
               - await window.Yorozuya.copyText(text)
               - await window.Yorozuya.loadState() / saveState(jsonStr)
               - await window.Yorozuya.saveRecord(title, markdown)
               - await window.Yorozuya.showFullScreenCard(ja, zh, furigana)
               - window.Yorozuya.showToast(msg) / window.Yorozuya.haptic()
            4. 移动端优先布局，圆角 14px，克制紧凑，按钮高对比度。
        """.trimIndent()
    }

    fun buildIterateSystemPrompt(existing: CustomPocketTool): String {
        return when (existing.kind) {
            CustomToolKind.DECLARATIVE_FORM -> """
                你是「万事屋」声明式小工具修改助手。根据用户新的修改建议，更新现有的 DECLARATIVE_FORM JSON。
                严格只输出完整的 JSON 对象（包含 title, subtitle, kind="DECLARATIVE_FORM", iconKey, formSpec），不要任何多余解释。
            """.trimIndent()
            CustomToolKind.HTML_MICRO_APP -> """
                你是「万事屋」本地沙箱 HTML 微应用修复与迭代助手。根据用户的修改要求或报错信息，直接输出修复后的完整单文件 HTML（从 <!doctype html> 到 </html>）。
                必须保持零外链/零 CDN，使用 CSS 变量 var(--bg), var(--card), var(--recessed), var(--text), var(--muted), var(--accent), var(--ivory), var(--hairline) 与 window.Yorozuya 桥。
                只输出完整 HTML 代码，不要多余说明。
            """.trimIndent()
        }
    }

    fun parseGeneratedTool(
        rawOutput: String,
        toolId: String,
        nowMs: Long,
        fallbackKind: CustomToolKind = CustomToolKind.DECLARATIVE_FORM,
    ): Result<CustomPocketTool> {
        val trimmed = rawOutput.trim()
        val jsonBlock = extractJsonObject(trimmed)
        if (jsonBlock != null) {
            val parsed = runCatching {
                val obj = lenientJson.parseToJsonElement(jsonBlock).jsonObject
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "自定义小工具" }
                val subtitle = obj["subtitle"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "AI 生成的专属便携工具" }
                val kindRaw = obj["kind"]?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty()
                val kind = when {
                    kindRaw.contains("HTML") || kindRaw.contains("MICRO") -> CustomToolKind.HTML_MICRO_APP
                    kindRaw.contains("FORM") || kindRaw.contains("DECL") -> CustomToolKind.DECLARATIVE_FORM
                    !obj["htmlContent"]?.jsonPrimitive?.contentOrNull.isNullOrBlank() -> CustomToolKind.HTML_MICRO_APP
                    else -> fallbackKind
                }
                val iconKey = obj["iconKey"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "sparkles" }
                val formSpec = obj["formSpec"]?.let { el ->
                    if (el is JsonObject) parseFormSpec(el) else null
                }
                val htmlContent = obj["htmlContent"]?.jsonPrimitive?.contentOrNull?.let { stripCodeFence(it) }

                require(
                    (kind == CustomToolKind.DECLARATIVE_FORM && formSpec != null) ||
                        (kind == CustomToolKind.HTML_MICRO_APP && !htmlContent.isNullOrBlank()),
                ) { "生成的工具缺少核心定义（formSpec 或 htmlContent）" }

                CustomPocketTool(
                    id = toolId,
                    title = title,
                    subtitle = subtitle,
                    kind = kind,
                    iconKey = iconKey,
                    builtinTemplate = false,
                    allowNetwork = false,
                    formSpec = if (kind == CustomToolKind.DECLARATIVE_FORM) formSpec else null,
                    htmlContent = if (kind == CustomToolKind.HTML_MICRO_APP) htmlContent else null,
                    createdAt = nowMs,
                    updatedAt = nowMs,
                )
            }
            if (parsed.isSuccess) return parsed
        }

        // 兜底：若模型直接吐出了 HTML 源码，也自动封装为 HTML_MICRO_APP
        val htmlCandidate = stripCodeFence(trimmed)
        if (htmlCandidate.contains("<html", ignoreCase = true) || htmlCandidate.contains("<body", ignoreCase = true)) {
            return Result.success(
                CustomPocketTool(
                    id = toolId,
                    title = "AI 交互小工具",
                    subtitle = "本地沙箱运行的自定义微应用",
                    kind = CustomToolKind.HTML_MICRO_APP,
                    iconKey = "sparkles",
                    htmlContent = htmlCandidate,
                    createdAt = nowMs,
                    updatedAt = nowMs,
                ),
            )
        }
        return Result.failure(IllegalArgumentException("未能解析 AI 生成的小工具结构，请重试或换一个更具体的描述"))
    }

    fun extractUpdatedHtml(rawOutput: String): String {
        val stripped = stripCodeFence(rawOutput.trim())
        val start = stripped.indexOf("<!doctype", ignoreCase = true).takeIf { it >= 0 }
            ?: stripped.indexOf("<html", ignoreCase = true).takeIf { it >= 0 }
            ?: 0
        val end = stripped.lastIndexOf("</html>", ignoreCase = true).takeIf { it >= 0 }?.plus(7) ?: stripped.length
        return stripped.substring(start, end).trim()
    }

    private fun parseFormSpec(obj: JsonObject): DeclarativeFormSpec {
        val sys = obj["systemPrompt"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            .ifBlank { "你是万事屋日本生活助手，请根据用户输入给出清晰、实用的中文与日文建议。" }
        val outRaw = obj["outputMode"]?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty()
        val outMode = if (outRaw.contains("SHOW") || outRaw.contains("CARD")) FormOutputMode.SHOW_CARD else FormOutputMode.MARKDOWN
        val allowImage = obj["allowImage"]?.jsonPrimitive?.booleanOrNull ?: false
        val submitLabel = obj["submitLabel"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "生成结果" }
        val fieldsArr = obj["fields"] as? JsonArray
        val fields = fieldsArr?.mapIndexedNotNull { idx, elem ->
            val f = elem as? JsonObject ?: return@mapIndexedNotNull null
            val key = f["key"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "field_$idx" }
            val label = f["label"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "输入项 ${idx + 1}" }
            val typeStr = f["type"]?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty()
            val type = when {
                typeStr.contains("MULTI") -> FormFieldType.MULTILINE
                typeStr.contains("CHOICE") || typeStr.contains("SELECT") -> FormFieldType.CHOICE
                typeStr.contains("SWITCH") || typeStr.contains("BOOL") -> FormFieldType.SWITCH
                typeStr.contains("NUM") -> FormFieldType.NUMBER
                else -> FormFieldType.TEXT
            }
            val options = (f["options"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotBlank) }.orEmpty()
            DeclarativeFormField(
                key = key,
                label = label,
                type = if (type == FormFieldType.CHOICE && options.isEmpty()) FormFieldType.TEXT else type,
                placeholder = f["placeholder"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                defaultValue = f["defaultValue"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                options = options,
            )
        }.orEmpty().ifEmpty {
            listOf(DeclarativeFormField(key = "input", label = "内容输入", type = FormFieldType.MULTILINE, placeholder = "请输入你想处理的内容"))
        }
        return DeclarativeFormSpec(
            systemPrompt = sys,
            outputMode = outMode,
            allowImage = allowImage,
            submitLabel = submitLabel,
            fields = fields,
        )
    }

    private fun extractJsonObject(raw: String): String? {
        val stripped = stripCodeFence(raw)
        val first = stripped.indexOf('{')
        val last = stripped.lastIndexOf('}')
        if (first < 0 || last <= first) return null
        return stripped.substring(first, last + 1)
    }

    fun stripCodeFence(raw: String): String {
        val s = raw.trim()
        if (!s.startsWith("```")) return s
        val firstNewline = s.indexOf('\n')
        if (firstNewline < 0) return s
        val body = s.substring(firstNewline + 1)
        val closeIdx = body.lastIndexOf("```")
        return if (closeIdx >= 0) body.substring(0, closeIdx).trim() else body.trim()
    }
}
