package dev.yorozuya.app.tools.pocket

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI

/**
 * 统一表单字段描述：供「地址 & 片假名卡」「日文出示卡」「声明式 AI 表单」共享同一套 AI 帮填与审查能力。
 */
data class AssistFieldSchema(
    val key: String,
    val label: String,
    val currentValue: String = "",
    val hint: String = "",
    val options: List<String> = emptyList(),
)

/**
 * AI 解析出的单个字段变更建议（绝不静默覆盖，须由用户核对 Diff 后勾选写入）。
 */
data class FieldPatchProposal(
    val key: String,
    val label: String,
    val oldValue: String,
    val newValue: String,
    val tag: String = "AI 建议",
    val reason: String = "",
    val isNewField: Boolean = false,
    val newFieldKind: String = "custom",
)

enum class ReviewSeverity(val label: String) {
    OK("通过"),
    WARNING("留意"),
    ERROR("需修正"),
}

data class FieldReviewFinding(
    val fieldKey: String,
    val fieldLabel: String,
    val severity: ReviewSeverity,
    val message: String,
    val suggestedValue: String? = null,
)

data class FormReviewReport(
    val overallSummary: String,
    val scoreLabel: String,
    val findings: List<FieldReviewFinding>,
)

/**
 * 工具箱 AI 协助填表 & 审查校验核心引擎（纯 Kotlin，可独立单测）。
 */
object PocketToolAiAssistEngine {

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * 判断接口地址是否属于本机 / 局域网私有端点（用于端侧离线隐私徽章与免 API Key 放行）。
     */
    fun isLocalEndpoint(baseUrl: String): Boolean {
        val raw = baseUrl.trim()
        if (raw.isBlank()) return false
        val host = runCatching {
            val normalized = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) raw else "http://$raw"
            URI(normalized).host?.lowercase().orEmpty()
        }.getOrDefault("")
        if (host.isBlank()) return false
        if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]" || host == "10.0.2.2") {
            return true
        }
        if (host.endsWith(".local")) return true
        val parts = host.split(".")
        if (parts.size == 4) {
            val a = parts[0].toIntOrNull() ?: return false
            val b = parts[1].toIntOrNull() ?: return false
            if (a == 10) return true
            if (a == 192 && b == 168) return true
            if (a == 172 && b in 16..31) return true
            if (a == 100 && b in 64..127) return true // Tailscale / CGNAT 私网
        }
        return false
    }

    fun resolveAssistMode(config: PocketToolsConfig): ToolAssistModelMode {
        return ToolAssistModelMode.entries.firstOrNull { it.name == config.toolAssistMode }
            ?: ToolAssistModelMode.SAVED_PROVIDER
    }

    /**
     * 构造「AI 帮填」系统提示词与用户提示词，要求严格返回 JSON。
     */
    fun buildFillPrompts(
        toolTitle: String,
        fields: List<AssistFieldSchema>,
        userInput: String,
        ocrText: String = "",
        allowNewFields: Boolean = false,
    ): Pair<String, String> {
        val dynamicFieldRule = if (allowNewFields) {
            """
            5. 动态新增字段：若用户提供了重要但不在「表单字段清单」里的信息（如公司名称、部门、楼层门禁、第二个住址、备用电话、邮箱、医保/合同号等），不要丢弃！请用 "key":"new_1"（依次递增 new_1、new_2…）额外输出，并附带 "label":"简短中文名称（2-8字）"、"kind":"address|phone|medical|custom"、"tag":"新增字段"。
            """.trimIndent()
        } else {
            ""
        }
        val systemPrompt = buildString {
            appendLine("你是「万事屋（Yorozuya）」日本生活工具箱的表单帮填助手。")
            appendLine("请根据用户提供的中文/日文口述、粘贴文本或图片 OCR 文字，按目标表单字段拆解并规范化信息。")
            appendLine("规则：")
            appendLine("1. 只输出合法 JSON，不要包含 Markdown 解释或多余文字。")
            appendLine("""2. JSON 格式：{"patches":[{"key":"字段key","value":"建议填入的值","tag":"2-6字标签如自动注音/反查邮编/格式化","reason":"简短中文理由，可为空"}]}""")
            appendLine("3. 仅返回确实需要新增或修改的字段；用户输入未提及且无法可靠推断的字段不要编造。")
            appendLine("4. 日本填表规范：")
            appendLine("   - 姓名片假名请使用标准全角片假名（フリガナ），姓与名之间留半角空格；")
            appendLine("   - 日本邮编统一为 XXX-XXXX（不带〒符号）；")
            appendLine("   - 过敏史/血型优先使用日本诊所易读格式（例：アレルギー：エビ・カニ / 血液型：O）；")
            appendLine("   - 若字段提供了 options 枚举列表，value 必须严格匹配其中一个选项；")
            appendLine("   - 日文出示卡的敬语保持礼貌自然，假名读音与正文一致。")
            if (dynamicFieldRule.isNotBlank()) {
                appendLine(dynamicFieldRule)
            }
        }.trim()

        val fieldLines = fields.joinToString("\n") { f ->
            val optPart = if (f.options.isNotEmpty()) " | 可选项=${f.options.joinToString("/")}" else ""
            val hintPart = if (f.hint.isNotBlank()) " | 说明=${f.hint}" else ""
            "- key=${f.key} | 标签=${f.label} | 当前值=${f.currentValue.ifBlank { "(空)" }}$optPart$hintPart"
        }

        val userPrompt = buildString {
            appendLine("目标工具：$toolTitle")
            appendLine("表单字段清单：")
            appendLine(fieldLines)
            if (userInput.isNotBlank()) {
                appendLine()
                appendLine("用户输入内容：")
                appendLine(userInput.trim())
            }
            if (ocrText.isNotBlank()) {
                appendLine()
                appendLine("端侧离线 OCR 识别文字：")
                appendLine(ocrText.trim())
            }
            appendLine()
            append("请仅返回符合格式的 JSON。")
        }
        return systemPrompt to userPrompt
    }

    /**
     * 容错解析 AI 返回的帮填 JSON，生成字段 Diff 提案列表。
     */
    fun parseFillResponse(
        raw: String,
        fields: List<AssistFieldSchema>,
        allowNewFields: Boolean = false,
    ): Result<List<FieldPatchProposal>> = runCatching {
        val jsonText = extractJsonObjectText(raw)
        val root = lenientJson.parseToJsonElement(jsonText).jsonObject
        val fieldByKey = fields.associateBy { it.key }
        val patches = mutableListOf<FieldPatchProposal>()
        val usedKeys = mutableSetOf<String>()

        val patchesArray: JsonArray? = root["patches"]?.let { it as? JsonArray }
        if (patchesArray != null) {
            patchesArray.forEach { elem ->
                val obj = elem as? JsonObject ?: return@forEach
                val key = obj["key"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (key.isBlank() || key in usedKeys) return@forEach
                val schema = fieldByKey[key]
                val rawVal = obj["value"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (rawVal.isBlank()) return@forEach
                if (schema != null) {
                    val normalizedVal = normalizeOptionValue(rawVal, schema.options)
                    if (normalizedVal == schema.currentValue.trim()) return@forEach
                    val tag = obj["tag"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "AI 预填" }
                    val reason = obj["reason"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    usedKeys += key
                    patches += FieldPatchProposal(
                        key = key,
                        label = schema.label,
                        oldValue = schema.currentValue.trim(),
                        newValue = normalizedVal,
                        tag = tag,
                        reason = reason,
                    )
                } else if (allowNewFields && key.startsWith("new_", ignoreCase = true)) {
                    val tag = obj["tag"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "新增字段" }
                    val label = obj["label"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        .ifBlank { tag.takeIf { it != "新增字段" } ?: "补充信息" }
                    val kindRaw = obj["kind"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
                    val normalizedKind = when (kindRaw) {
                        "address", "phone", "medical", "custom" -> kindRaw
                        else -> inferAddressFieldKindKey(label, rawVal)
                    }
                    val reason = obj["reason"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    usedKeys += key
                    patches += FieldPatchProposal(
                        key = key,
                        label = label,
                        oldValue = "",
                        newValue = rawVal,
                        tag = tag,
                        reason = reason,
                        isNewField = true,
                        newFieldKind = normalizedKind,
                    )
                }
            }
        } else {
            // 兼容小模型直接返回 {"fieldKey": "value"} 扁平对象
            root.entries.forEach { (key, elem) ->
                val schema = fieldByKey[key] ?: return@forEach
                val rawVal = runCatching { elem.jsonPrimitive.contentOrNull }.getOrNull()?.trim().orEmpty()
                if (rawVal.isBlank()) return@forEach
                val normalizedVal = normalizeOptionValue(rawVal, schema.options)
                if (normalizedVal == schema.currentValue.trim()) return@forEach
                patches += FieldPatchProposal(
                    key = key,
                    label = schema.label,
                    oldValue = schema.currentValue.trim(),
                    newValue = normalizedVal,
                    tag = "AI 预填",
                )
            }
        }
        patches
    }

    /**
     * 将 AI 解析出的动态新增字段提案转为地址档案扩展字段列表。
     */
    fun toAddressExtraFields(
        newFieldProposals: List<FieldPatchProposal>,
        baseTimestamp: Long = System.currentTimeMillis(),
    ): List<AddressProfileField> {
        return newFieldProposals.filter { it.isNewField && it.newValue.isNotBlank() }.mapIndexed { idx, p ->
            AddressProfileField(
                id = "fld_${baseTimestamp}_$idx",
                kind = mapAddressFieldKind(p.newFieldKind),
                tag = p.label.take(16),
                value = p.newValue.trim(),
            )
        }
    }

    /**
     * 将地址卡主页 AI 解析出的提案直接建成一个新角色/地点档案（不覆盖当前本人资料）。
     */
    fun buildNewAddressProfileFromPatches(
        patches: List<FieldPatchProposal>,
        id: String,
        baseTimestamp: Long = System.currentTimeMillis(),
    ): AddressProfile {
        val byKey = patches.associateBy { it.key }
        val explicitName = (byKey["nameKanji"] ?: byKey["name"])?.newValue?.trim().orEmpty()
        val promotedNameProposal = if (explicitName.isBlank()) {
            patches.firstOrNull { p ->
                p.isNewField && listOf("公司", "企业", "机构", "单位", "学校", "房东", "姓名", "名称", "地点").any {
                    p.label.contains(it, ignoreCase = true)
                }
            }
        } else {
            null
        }

        val combinedHints = patches.joinToString(" ") { "${it.label} ${it.tag} ${it.reason} ${it.newValue}" }
        val explicitRel = byKey["relation"]?.newValue?.trim().orEmpty()
        val (avatar, relation) = resolveRelationAndAvatar(explicitRel, combinedHints)

        val resolvedName = explicitName
            .ifBlank { promotedNameProposal?.newValue?.trim().orEmpty() }
            .ifBlank { relation }
        val shortName = resolvedName
            .substringBefore("（")
            .substringBefore("(")
            .trim()
            .take(8)
            .ifBlank { relation }

        val remainingNewFields = patches.filter { p ->
            p.isNewField && p.key != promotedNameProposal?.key
        }

        return AddressProfile(
            id = id,
            name = shortName,
            avatarLabel = avatar,
            relation = relation,
            isSelf = false,
            card = PersonalAddressCard(
                nameKanji = resolvedName,
                nameKatakana = (byKey["nameKatakana"] ?: byKey["kana"])?.newValue?.trim().orEmpty(),
                postalCode = (byKey["postalCode"] ?: byKey["postal"])?.newValue?.trim()?.removePrefix("〒").orEmpty(),
                addressJa = (byKey["addressJa"] ?: byKey["addr"])?.newValue?.trim().orEmpty(),
                buildingJa = (byKey["buildingJa"] ?: byKey["building"])?.newValue?.trim().orEmpty(),
                phone = byKey["phone"]?.newValue?.trim().orEmpty(),
                emergencyContact = byKey["emergencyContact"]?.newValue?.trim().orEmpty(),
                bloodAndAllergy = byKey["bloodAndAllergy"]?.newValue?.trim().orEmpty(),
            ),
            extraFields = toAddressExtraFields(remainingNewFields, baseTimestamp),
        )
    }

    /**
     * 将地址卡主页 AI 解析出的提案作为扩展字段追加到当前档案（保留原主住址/电话不被覆盖）。
     */
    fun buildAppendedExtraFieldsFromPatches(
        patches: List<FieldPatchProposal>,
        baseTimestamp: Long = System.currentTimeMillis(),
    ): List<AddressProfileField> {
        val byKey = patches.associateBy { it.key }
        val result = mutableListOf<AddressProfileField>()
        var seq = 0

        val combinedHints = patches.joinToString(" ") { "${it.label} ${it.tag} ${it.reason} ${it.newValue}" }
        val (_, inferredRel) = resolveRelationAndAvatar("", combinedHints)
        val addrTag = if (inferredRel != "其他") inferredRel else "新住址"

        val postal = byKey["postalCode"]?.newValue?.trim()?.removePrefix("〒").orEmpty()
        val addrJa = byKey["addressJa"]?.newValue?.trim().orEmpty()
        val building = byKey["buildingJa"]?.newValue?.trim().orEmpty()
        val fullAddress = listOfNotNull(
            postal.takeIf { it.isNotBlank() }?.let { "〒$it" },
            addrJa.takeIf { it.isNotBlank() },
            building.takeIf { it.isNotBlank() },
        ).joinToString(" ")
        if (fullAddress.isNotBlank()) {
            result += AddressProfileField(
                id = "fld_${baseTimestamp}_${seq++}",
                kind = AddressFieldKind.ADDRESS,
                tag = addrTag,
                value = fullAddress,
            )
        }

        byKey["phone"]?.newValue?.trim()?.takeIf { it.isNotBlank() }?.let { phone ->
            result += AddressProfileField(
                id = "fld_${baseTimestamp}_${seq++}",
                kind = AddressFieldKind.PHONE,
                tag = if (inferredRel != "其他") "$inferredRel 电话" else "备用电话",
                value = phone,
            )
        }

        byKey["bloodAndAllergy"]?.newValue?.trim()?.takeIf { it.isNotBlank() }?.let { med ->
            result += AddressProfileField(
                id = "fld_${baseTimestamp}_${seq++}",
                kind = AddressFieldKind.MEDICAL,
                tag = "医疗备注",
                value = med,
            )
        }

        byKey["emergencyContact"]?.newValue?.trim()?.takeIf { it.isNotBlank() }?.let { emg ->
            result += AddressProfileField(
                id = "fld_${baseTimestamp}_${seq++}",
                kind = AddressFieldKind.PHONE,
                tag = "紧急联系人",
                value = emg,
            )
        }

        patches.filter { it.isNewField && it.newValue.isNotBlank() }.forEach { p ->
            result += AddressProfileField(
                id = "fld_${baseTimestamp}_${seq++}",
                kind = mapAddressFieldKind(p.newFieldKind),
                tag = p.label.take(16),
                value = p.newValue.trim(),
            )
        }

        return result
    }

    private fun mapAddressFieldKind(raw: String): AddressFieldKind = when (raw.lowercase()) {
        "address" -> AddressFieldKind.ADDRESS
        "phone" -> AddressFieldKind.PHONE
        "medical" -> AddressFieldKind.MEDICAL
        else -> AddressFieldKind.CUSTOM
    }

    private fun inferAddressFieldKindKey(label: String, value: String): String {
        val text = "$label $value"
        return when {
            listOf("住址", "地址", "住所", "丁目", "都", "府", "県").any { text.contains(it) } -> "address"
            listOf("电话", "手机", "总机", "TEL", "tel", "連絡").any { text.contains(it, ignoreCase = true) } -> "phone"
            listOf("过敏", "血型", "药", "医疗", "保険", "アレルギー").any { text.contains(it) } -> "medical"
            else -> "custom"
        }
    }

    private fun resolveRelationAndAvatar(explicitRel: String, hints: String): Pair<String, String> {
        val presets = listOf("家" to "家人", "友" to "朋友", "司" to "公司", "房" to "房东", "他" to "其他")
        presets.firstOrNull { (_, rel) -> explicitRel.contains(rel) }?.let { return it }
        return when {
            listOf("公司", "会社", "株式会社", "有限会社", "オフィス", "office", "inc", "corp", "llc", "pmo", "ビル")
                .any { hints.contains(it, ignoreCase = true) } -> "司" to "公司"
            listOf("房东", "管理会社", "不動産", "大家", "仲介").any { hints.contains(it) } -> "房" to "房东"
            listOf("家人", "伴侣", "配偶", "父母", "母", "父", "妻", "夫", "孩子").any { hints.contains(it) } -> "家" to "家人"
            listOf("朋友", "友人", "同事", "同学").any { hints.contains(it) } -> "友" to "朋友"
            else -> "他" to "其他"
        }
    }

    /**
     * 构造「AI 审查校验」提示词：检查格式、日本邮编/地址一致性、片假名、敬语自然度与漏填项。
     */
    fun buildReviewPrompts(
        toolTitle: String,
        fields: List<AssistFieldSchema>,
    ): Pair<String, String> {
        val systemPrompt = """
            你是「万事屋（Yorozuya）」日本生活表单审查专家。
            请逐项审查用户当前已填的表单内容，重点检查：
            1. 格式与准确性（如日本邮编 7 位 XXX-XXXX 与都道府县市区是否一致、手机号位数、是否用了全角片假名フリガナ）；
            2. 日本实际使用场景是否地道/无歧义（如就医过敏备注、出示卡敬语语气与假名读音）；
            3. 是否有关键字段漏填或仍保留“示例”占位文字。
            规则：
            - 只输出合法 JSON，不要多余解释。
            - JSON 格式：
              {
                "score": "通过 | 需留意 | 建议修正",
                "summary": "一句话总结整体检查结论",
                "findings": [
                  {
                    "key": "字段key（全局提醒可用 general）",
                    "severity": "ok | warning | error",
                    "message": "简明中文审查意见",
                    "suggestedValue": "若可直接一键修正，给出修正后的字段纯文本值；否则省略或为空字符串"
                  }
                ]
              }
            - 如果某字段没问题可以不列出，或仅在全部通过时返回 1 条 ok 结论。
        """.trimIndent()

        val fieldLines = fields.joinToString("\n") { f ->
            val optPart = if (f.options.isNotEmpty()) " | 可选项=${f.options.joinToString("/")}" else ""
            "- key=${f.key} | 标签=${f.label} | 当前值=${f.currentValue.ifBlank { "(空)" }}$optPart"
        }

        val userPrompt = """
            请审查以下工具的当前填写内容：
            工具名称：$toolTitle
            当前字段：
            $fieldLines

            请仅返回 JSON 审查报告。
        """.trimIndent()
        return systemPrompt to userPrompt
    }

    /**
     * 容错解析 AI 审查报告 JSON。
     */
    fun parseReviewResponse(
        raw: String,
        fields: List<AssistFieldSchema>,
    ): Result<FormReviewReport> = runCatching {
        val jsonText = extractJsonObjectText(raw)
        val root = lenientJson.parseToJsonElement(jsonText).jsonObject
        val fieldByKey = fields.associateBy { it.key }
        val score = root["score"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "已完成审查" }
        val summary = root["summary"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "已完成当前字段检查。" }
        val findings = mutableListOf<FieldReviewFinding>()

        val arr = root["findings"]?.let { it as? JsonArray } ?: JsonArray(emptyList())
        arr.forEach { elem ->
            val obj = elem as? JsonObject ?: return@forEach
            val key = obj["key"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "general" }
            val schema = fieldByKey[key]
            val severityStr = obj["severity"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
            val severity = when (severityStr) {
                "error", "high", "fail" -> ReviewSeverity.ERROR
                "warning", "warn", "medium" -> ReviewSeverity.WARNING
                else -> ReviewSeverity.OK
            }
            val msg = obj["message"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (msg.isBlank()) return@forEach
            val suggestedRaw = obj["suggestedValue"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val suggested = if (suggestedRaw.isNotBlank() && schema != null) {
                val norm = normalizeOptionValue(suggestedRaw, schema.options)
                norm.takeIf { it != schema.currentValue.trim() }
            } else {
                null
            }
            findings += FieldReviewFinding(
                fieldKey = key,
                fieldLabel = schema?.label ?: "整体建议",
                severity = severity,
                message = msg,
                suggestedValue = suggested,
            )
        }
        FormReviewReport(
            overallSummary = summary,
            scoreLabel = score,
            findings = findings,
        )
    }

    private fun normalizeOptionValue(value: String, options: List<String>): String {
        if (options.isEmpty()) return value
        return options.firstOrNull { it.equals(value, ignoreCase = true) }
            ?: options.firstOrNull { it.contains(value, ignoreCase = true) || value.contains(it, ignoreCase = true) }
            ?: value
    }

    private fun extractJsonObjectText(raw: String): String {
        val stripped = PocketToolAiGenerator.stripCodeFence(raw).trim()
        val start = stripped.indexOf('{')
        val end = stripped.lastIndexOf('}')
        require(start >= 0 && end > start) { "AI 返回内容中未找到合法 JSON 对象" }
        return stripped.substring(start, end + 1)
    }
}
