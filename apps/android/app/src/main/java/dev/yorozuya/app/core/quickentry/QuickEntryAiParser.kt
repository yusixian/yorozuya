package dev.yorozuya.app.core.quickentry

import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiMediaAttachment
import dev.yorozuya.app.core.ai.AiRequest
import dev.yorozuya.app.core.ai.AiStreamEvent
import dev.yorozuya.app.core.data.repository.YorozuyaRepository
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.spec.SpecAssetLoader
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class QuickParseResult(
    val cards: List<QuickEntryDraftCard>,
    val usedAi: Boolean,
    val rawNotice: String? = null,
)

/**
 * 一句话 AI 万事记拆解引擎：
 * - 支持文本 + 语音转写 + 小票/照片附件混合输入；
 * - 优先走用户已配置的 BYOK AI 接口流式拆解为多张结构化卡片（Todo / 记账 / 笔记 / 任意生活碎片）；
 * - 当未配接口、断网或返回异常时，自动回退端侧规则拆解引擎，保证离线也可零阻塞记录。
 */
class QuickEntryAiParser(
    private val aiClient: AiClient,
    private val resolveCredentials: suspend () -> Pair<ProviderProfile, String>?,
    private val json: Json = SpecAssetLoader.DefaultSpecJson,
) {
    constructor(
        repository: YorozuyaRepository,
        aiClient: AiClient,
    ) : this(
        aiClient = aiClient,
        resolveCredentials = {
            val provider = repository.getDefaultProvider()
            val apiKey = provider?.let { repository.getProviderApiKey(it) }
            if (provider != null && apiKey != null) provider to apiKey else null
        },
    )

    @Serializable
    private data class RawAiDraftItem(
        val kind: String = "note",
        val domain: String = "日常",
        val title: String = "",
        val body: String = "",
        val attributes: Map<String, String> = emptyMap(),
        val amountValue: Double? = null,
        val amountCurrency: String? = null,
        val expenseCategory: String? = null,
        val dueAt: String? = null,
        val placeQuery: String? = null,
    )

    @Serializable
    private data class RawAiEnvelope(
        val items: List<RawAiDraftItem> = emptyList(),
    )

    suspend fun parseInput(
        rawText: String,
        attachments: List<AiMediaAttachment> = emptyList(),
        onStreamProgress: (String) -> Unit = {},
    ): QuickParseResult = withContext(Dispatchers.IO) {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty() && attachments.isEmpty()) {
            return@withContext QuickParseResult(emptyList(), usedAi = false)
        }

        val creds = resolveCredentials()
        if (creds == null) {
            return@withContext QuickParseResult(
                cards = parseOfflineHeuristic(cleaned.ifEmpty { "小票记录" }),
                usedAi = false,
                rawNotice = "离线拆解",
            )
        }

        val (provider, apiKey) = creds
        val sb = StringBuilder()
        var errMsg: String? = null
        val userPrompt = buildString {
            if (cleaned.isNotEmpty()) {
                appendLine("用户输入：$cleaned")
            }
            if (attachments.isNotEmpty()) {
                appendLine("附带 ${attachments.size} 张图片（可能是日本小票、公文、药袋或店铺信息），请一并提取消费金额/待办/关键属性。")
            }
            append("请严格只输出 JSON，不要包含解释。")
        }

        runCatching {
            aiClient.streamAnalyze(
                request = AiRequest(
                    profile = provider,
                    systemPrompt = SYSTEM_PROMPT,
                    userPrompt = userPrompt,
                    attachments = attachments,
                    scene = "quick_entry",
                ),
                apiKey = apiKey,
            ).collect { ev ->
                when (ev) {
                    is AiStreamEvent.Delta -> {
                        sb.append(ev.text)
                        onStreamProgress(sb.toString())
                    }
                    is AiStreamEvent.Error -> errMsg = ev.message
                    is AiStreamEvent.Completed -> Unit
                }
            }
        }.onFailure { errMsg = it.message }

        val parsed = parseAiJsonPayload(sb.toString())
        if (parsed.isNotEmpty()) {
            QuickParseResult(cards = parsed, usedAi = true)
        } else {
            QuickParseResult(
                cards = parseOfflineHeuristic(cleaned.ifEmpty { "图片记录" }),
                usedAi = false,
                rawNotice = errMsg?.take(48) ?: "离线拆解",
            )
        }
    }

    internal fun parseAiJsonPayload(raw: String): List<QuickEntryDraftCard> {
        val stripped = stripCodeFence(raw).trim()
        if (stripped.isEmpty()) return emptyList()

        val items: List<RawAiDraftItem> = runCatching {
            if (stripped.startsWith("[")) {
                json.decodeFromString<List<RawAiDraftItem>>(stripped)
            } else {
                val startObj = stripped.indexOf('{')
                val endObj = stripped.lastIndexOf('}')
                val startArr = stripped.indexOf('[')
                val endArr = stripped.lastIndexOf(']')
                when {
                    startObj >= 0 && endObj > startObj && (startArr < 0 || startObj < startArr) ->
                        json.decodeFromString<RawAiEnvelope>(stripped.substring(startObj, endObj + 1)).items
                    startArr >= 0 && endArr > startArr ->
                        json.decodeFromString<List<RawAiDraftItem>>(stripped.substring(startArr, endArr + 1))
                    else -> emptyList()
                }
            }
        }.getOrDefault(emptyList())

        return items.mapNotNull { item ->
            val title = item.title.trim()
            if (title.isEmpty()) return@mapNotNull null
            val kind = when (item.kind.lowercase()) {
                "todo" -> QuickEntryKind.TODO
                "expense" -> QuickEntryKind.EXPENSE
                "fragment" -> QuickEntryKind.FRAGMENT
                else -> QuickEntryKind.NOTE
            }
            val cleanAttrs = item.attributes
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .entries.take(5)
                .associate { (k, v) -> k.trim().take(12) to v.trim().take(24) }
            QuickEntryDraftCard(
                id = UuidV7.generate(),
                selected = true,
                kind = kind,
                domain = item.domain.trim().ifBlank { defaultDomainFor(kind) }.take(12),
                title = title.take(80),
                body = item.body.trim(),
                attributes = cleanAttrs,
                amountValue = item.amountValue?.takeIf { it > 0.0 },
                amountCurrency = if (item.amountCurrency.equals("CNY", ignoreCase = true)) "CNY" else "JPY",
                expenseCategory = item.expenseCategory?.trim()?.ifBlank { "其他" } ?: "其他",
                dueAt = item.dueAt?.trim()?.takeIf { it.isNotEmpty() },
                placeQuery = item.placeQuery?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
    }

    companion object {
        private val CLAUSE_SPLIT_REGEX = Regex("[\\n；;]+|(?<=[。！？!?])|\\s*(?:另外|顺便|还有|以及)\\s*|(?<!\\d),(?!\\d)|，")
        private val JPY_AMOUNT_REGEX = Regex("(?:¥|￥)\\s*([0-9,]+(?:\\.\\d{1,2})?)|([0-9,]+(?:\\.\\d{1,2})?)\\s*(?:日元|円|JPY|jpy)")
        private val CNY_AMOUNT_REGEX = Regex("([0-9,]+(?:\\.\\d{1,2})?)\\s*(?:元|块|人民币|CNY|cny|RMB|rmb)")
        private val DUE_TIME_REGEX = Regex("(今天|明天|后天|下周[一二三四五六日天]|本周[一二三四五六日天]|周[一二三四五六日天]|\\d{1,2}[月/-]\\d{1,2}日?)(?:\\s*(?:上午|下午|晚上)?\\s*\\d{1,2}[:点时]\\d{0,2})?")
        private val WEIGHT_REGEX = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:kg|KG|公斤|斤)")
        private val CLOSED_DAY_REGEX = Regex("([月火水木金土日]曜|周[一二三四五六日天])\\s*定休|定休[：: ]*([月火水木金土日]曜|周[一二三四五六日天])")
        private val TRASH_DAY_REGEX = Regex("(周[一二三四五六日天、·和]+|[月火水木金土日]曜[・、和]*)")

        private val TODO_HINTS = listOf("明天", "后天", "下周", "记得", "提醒", "去办", "办理", "打疫苗", "复诊", "预约", "缴费", "交房租", "续约", "要买")
        private val PET_HINTS = listOf("猫", "狗", "驱虫", "疫苗", "猫粮", "动物医院", "宠物", "体重")
        private val TRASH_HINTS = listOf("垃圾", "可燃", "不可燃", "资源回收", "粗大")
        private val CAFE_HINTS = listOf("定休", "咖啡", "喫茶", "拉面", "居酒屋", "餐厅", "探店", "布丁", "手冲")
        private val PLACE_SUFFIXES = listOf("区役所", "动物医院", "動物病院", "病院", "诊所", "喫茶", "珈琲", "车站", "郵便局", "超市", "罗森", "ローソン", "全家", "711")

        /**
         * 确定性端侧启发式拆解（无网络/未配 AI Key 时零延迟产出结构化卡片）。
         */
        fun parseOfflineHeuristic(rawText: String): List<QuickEntryDraftCard> {
            val cleaned = rawText.trim()
            if (cleaned.isEmpty()) return emptyList()

            val clauses = cleaned
                .split(CLAUSE_SPLIT_REGEX)
                .map { it.trim().trimEnd('。', '，', ',', ';', '；') }
                .filter { it.length >= 2 }
                .ifEmpty { listOf(cleaned) }

            return clauses.map { clause -> classifyClause(clause) }
        }

        private fun classifyClause(clause: String): QuickEntryDraftCard {
            val jpyMatch = JPY_AMOUNT_REGEX.find(clause)
            val cnyMatch = if (jpyMatch == null) CNY_AMOUNT_REGEX.find(clause) else null
            val placeHint = extractPlaceHint(clause)

            // 1. 记账识别
            if (jpyMatch != null || cnyMatch != null) {
                val numRaw = (jpyMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: jpyMatch?.groupValues?.getOrNull(2)
                    ?: cnyMatch?.groupValues?.getOrNull(1))
                    .orEmpty()
                    .replace(",", "")
                val value = numRaw.toDoubleOrNull()
                if (value != null && value > 0.0) {
                    val currency = if (cnyMatch != null) "CNY" else "JPY"
                    val category = inferExpenseCategory(clause)
                    val title = clause
                        .replace(JPY_AMOUNT_REGEX, "")
                        .replace(CNY_AMOUNT_REGEX, "")
                        .replace(Regex("^(?:刚买了?|花了?|买了?|消费了?|付了?)\\s*"), "")
                        .trim()
                        .ifBlank { category }
                    return QuickEntryDraftCard(
                        id = UuidV7.generate(),
                        kind = QuickEntryKind.EXPENSE,
                        domain = category,
                        title = title.take(40),
                        body = clause,
                        amountValue = value,
                        amountCurrency = currency,
                        expenseCategory = category,
                        placeQuery = placeHint,
                    )
                }
            }

            // 2. 任意生活碎片（垃圾日 / 探店定休 / 宠物档案）
            if (TRASH_HINTS.any { clause.contains(it) }) {
                val attrs = linkedMapOf<String, String>()
                TRASH_DAY_REGEX.find(clause)?.value?.let { attrs["周期"] = it }
                if (clause.contains("可燃")) attrs["分类"] = "可燃"
                else if (clause.contains("不可燃")) attrs["分类"] = "不可燃"
                else if (clause.contains("塑料") || clause.contains("资源")) attrs["分类"] = "资源"
                if (clause.contains("8点") || clause.contains("8:00")) attrs["投放"] = "8:00 前"
                return QuickEntryDraftCard(
                    id = UuidV7.generate(),
                    kind = QuickEntryKind.FRAGMENT,
                    domain = "垃圾日",
                    title = clause.take(28),
                    body = clause,
                    attributes = attrs,
                )
            }

            val closedMatch = CLOSED_DAY_REGEX.find(clause)
            if (closedMatch != null || (CAFE_HINTS.any { clause.contains(it) } && !TODO_HINTS.any { clause.contains(it) })) {
                val attrs = linkedMapOf<String, String>()
                val closedDay = closedMatch?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
                if (!closedDay.isNullOrBlank()) attrs["定休"] = closedDay
                if (clause.contains("现金")) attrs["支付"] = "仅现金"
                return QuickEntryDraftCard(
                    id = UuidV7.generate(),
                    kind = QuickEntryKind.FRAGMENT,
                    domain = "探店",
                    title = placeHint ?: clause.take(28),
                    body = clause,
                    attributes = attrs,
                    placeQuery = placeHint,
                )
            }

            val weightMatch = WEIGHT_REGEX.find(clause)
            if (weightMatch != null && PET_HINTS.any { clause.contains(it) }) {
                val attrs = linkedMapOf("体重" to weightMatch.value.trim())
                if (clause.contains("驱虫")) attrs["项目"] = "驱虫"
                return QuickEntryDraftCard(
                    id = UuidV7.generate(),
                    kind = QuickEntryKind.FRAGMENT,
                    domain = "宠物",
                    title = clause.take(28),
                    body = clause,
                    attributes = attrs,
                    placeQuery = placeHint,
                )
            }

            // 3. 待办识别
            val dueMatch = DUE_TIME_REGEX.find(clause)
            if (dueMatch != null || TODO_HINTS.any { clause.contains(it) }) {
                val dueAt = dueMatch?.value?.trim()
                val title = if (dueAt != null) {
                    clause.replace(dueAt, "").replace(Regex("^[，, ]+|^(?:记得|提醒我?)"), "").trim().ifBlank { clause }
                } else {
                    clause.replace(Regex("^(?:记得|提醒我?)"), "").trim().ifBlank { clause }
                }
                val domain = when {
                    PET_HINTS.any { clause.contains(it) } -> "宠物"
                    clause.contains("区役所") || clause.contains("住民票") -> "行政"
                    clause.contains("医院") || clause.contains("复诊") || clause.contains("齿科") -> "医疗"
                    else -> "待办"
                }
                return QuickEntryDraftCard(
                    id = UuidV7.generate(),
                    kind = QuickEntryKind.TODO,
                    domain = domain,
                    title = title.take(40),
                    body = clause,
                    dueAt = dueAt,
                    placeQuery = placeHint,
                )
            }

            // 4. 通用笔记
            return QuickEntryDraftCard(
                id = UuidV7.generate(),
                kind = QuickEntryKind.NOTE,
                domain = if (PET_HINTS.any { clause.contains(it) }) "宠物" else "随手记",
                title = clause.take(36),
                body = clause,
                placeQuery = placeHint,
            )
        }

        private fun inferExpenseCategory(text: String): String = when {
            PET_HINTS.any { text.contains(it) } -> "宠物"
            listOf("Suica", "PASMO", "电车", "地铁", "打车", "交通", "新干线").any { text.contains(it, ignoreCase = true) } -> "交通"
            listOf("医院", "药局", "药", "看病", "齿科").any { text.contains(it) } -> "医疗"
            listOf("咖啡", "拿铁", "拉面", "饭团", "便当", "餐厅", "居酒屋", "午饭", "晚饭", "早饭", "ローソン", "全家", "711", "奶茶", "布丁").any { text.contains(it) } -> "餐饮"
            listOf("超市", "药妆", "マツモトキヨシ", "纸巾", "洗发", "日用", "生活").any { text.contains(it) } -> "日用"
            else -> "其他"
        }

        private fun extractPlaceHint(clause: String): String? {
            for (suffix in PLACE_SUFFIXES) {
                val idx = clause.indexOf(suffix)
                if (idx >= 0) {
                    val start = (idx - 6).coerceAtLeast(0)
                    val end = (idx + suffix.length).coerceAtMost(clause.length)
                    val candidate = clause.substring(start, end)
                        .replace(Regex("^[去到在的买逛了]+"), "")
                        .trim()
                    if (candidate.length >= 2) return candidate
                }
            }
            return null
        }

        private fun defaultDomainFor(kind: QuickEntryKind): String = when (kind) {
            QuickEntryKind.TODO -> "待办"
            QuickEntryKind.EXPENSE -> "餐饮"
            QuickEntryKind.NOTE -> "随手记"
            QuickEntryKind.FRAGMENT -> "生活"
        }

        private fun stripCodeFence(raw: String): String {
            var s = raw.trim()
            if (s.startsWith("```")) {
                s = s.substringAfter("\n", s.removePrefix("```"))
                if (s.endsWith("```")) s = s.removeSuffix("```")
            }
            return s.trim()
        }

        private const val SYSTEM_PROMPT = """
你是 Yorozuya（万事屋）的「全量 AI 万事记」拆解助手。用户会输入一句包含多件事的日常口语、语音转写或小票照片。
请将其拆解为 1 到 6 条结构化生活记录，覆盖：
- todo（待办/提醒/预约，提取 dueAt 如 "明天 10:00" 或 "12/25"）
- expense（消费记账，提取 amountValue 数字、amountCurrency "JPY" 或 "CNY"、expenseCategory 归类为 餐饮/日用/交通/宠物/医疗/居住/其他）
- fragment（任意生活碎片：宠物驱虫体重、探店定休规则、垃圾分类日、密码/Wi-Fi备忘等，提炼 1~3 个简短中文 attributes 键值对）
- note（普通备忘笔记）

如句子提到具体店铺、医院、区役所等地点，请写入 placeQuery（否则 null）。
严格只输出以下 JSON 对象，严禁任何解释文字：
{
  "items": [
    {
      "kind": "todo|expense|fragment|note",
      "domain": "简短中文域如 宠物/探店/垃圾日/行政/餐饮",
      "title": "极简精炼标题",
      "body": "补充正文（可空）",
      "attributes": {"键": "值"},
      "amountValue": 3480,
      "amountCurrency": "JPY",
      "expenseCategory": "宠物",
      "dueAt": "明天 10:00",
      "placeQuery": "渋谷動物病院"
    }
  ]
}
"""
    }
}
