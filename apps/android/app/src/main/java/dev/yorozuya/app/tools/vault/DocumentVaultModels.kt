package dev.yorozuya.app.tools.vault

import dev.yorozuya.app.tools.pocket.PocketToolAiGenerator
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Serializable
enum class VaultItemKind(val label: String) {
    CARD("证件卡"),
    FILE("重要文件"),
}

@Serializable
enum class VaultCardTheme(val label: String) {
    PASSPORT("护照红"),
    ZAIRYU("在留白"),
    HOKEN("保险青"),
    MYNUMBER("樱花粉"),
    DARK_FOLIO("深炭金"),
    PHOTO_COVER("原图面"),
}

@Serializable
data class VaultSvgPathLayer(
    val pathData: String,
    val style: String = "stroke", // "stroke" | "fill"
    val strokeWidth: Float = 2.0f,
    val alpha: Float = 0.18f,
    val colorHex: String = "",
)

@Serializable
data class VaultCustomSkin(
    val skinName: String = "AI 定制皮肤",
    val eyebrow: String = "",
    val bgStartHex: String = "#27231F",
    val bgEndHex: String = "#1B1815",
    val stripeHex: String = "#D9A773",
    val fgHex: String = "#F4EFE6",
    val badgeHex: String = "#E2B47E",
    val svgViewBoxSize: Float = 100f,
    val svgLayers: List<VaultSvgPathLayer> = emptyList(),
)

@Serializable
data class VaultPageItem(
    val id: String,
    val label: String,
    val relativePath: String,
    val mimeType: String,
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val createdAt: String = "",
)

@Serializable
data class VaultExtractedField(
    val key: String,
    val label: String,
    val value: String,
)

@Serializable
data class VaultQaEntry(
    val id: String,
    val question: String,
    val answer: String,
    val createdAt: String = "",
)

@Serializable
data class VaultDocumentItem(
    val id: String,
    val kind: VaultItemKind,
    val title: String,
    val eyebrow: String = "",
    val subtitle: String = "",
    val codeNumber: String = "",
    val cardTheme: VaultCardTheme = VaultCardTheme.DARK_FOLIO,
    val customSkin: VaultCustomSkin? = null,
    val expiryDate: String = "",
    val pages: List<VaultPageItem> = emptyList(),
    val extractedFields: List<VaultExtractedField> = emptyList(),
    val aiSummary: String = "",
    val qaHistory: List<VaultQaEntry> = emptyList(),
    val isSample: Boolean = false,
    val createdAt: String = "",
    val updatedAt: String = "",
    val deletedAt: String? = null,
)

@Serializable
data class DocumentVaultState(
    val version: Int = 1,
    val items: List<VaultDocumentItem> = emptyList(),
    val samplesDismissed: Boolean = false,
    val biometricLockEnabled: Boolean = false,
    val flagSecureEnabled: Boolean = false,
    val skinModelProviderId: String = "",
    val skinModelOverride: String = "",
)

data class VaultExpiryInfo(
    val daysRemaining: Long,
    val badgeText: String,
    val isUrgent: Boolean,
)

data class VaultAiExtractResult(
    val fields: List<VaultExtractedField>,
    val expiryDate: String = "",
    val codeNumber: String = "",
    val summary: String = "",
    val addressCardPatches: Map<String, String> = emptyMap(),
)

/**
 * 证件夹核心纯业务逻辑（到期计算、冷启动脱敏示例、AI 识别提取与地址卡联动解析）。
 */
object DocumentVaultEngine {

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun computeExpiryInfo(
        expiryDate: String,
        today: LocalDate = LocalDate.now(),
    ): VaultExpiryInfo? {
        val raw = expiryDate.trim()
        if (raw.isBlank()) return null
        val parsed = runCatching { LocalDate.parse(raw) }.getOrNull() ?: return null
        val days = ChronoUnit.DAYS.between(today, parsed)
        val badge = when {
            days < 0 -> "已过期 ${-days} 天"
            days == 0L -> "今日到期"
            else -> "剩 $days 天"
        }
        return VaultExpiryInfo(
            daysRemaining = days,
            badgeText = badge,
            isUrgent = days <= 90L,
        )
    }

    /**
     * 冷启动脱敏示范数据：开箱即可体验叠卡滑动、翻面与文件列表，用户随时可单删或一键清空且不再复生。
     */
    fun defaultSampleItems(nowIso: String): List<VaultDocumentItem> = listOf(
        VaultDocumentItem(
            id = "sample_vault_zairyu",
            kind = VaultItemKind.CARD,
            title = "在留卡（示例）",
            eyebrow = "在留カード",
            subtitle = "技術・人文知識・国際業務",
            codeNumber = "AB00000000CD",
            cardTheme = VaultCardTheme.ZAIRYU,
            expiryDate = "2027-07-12",
            extractedFields = listOf(
                VaultExtractedField("nameKanji", "姓名", "LIN YUMA（示例）"),
                VaultExtractedField("codeNumber", "证件号", "AB00000000CD"),
                VaultExtractedField("status", "在留资格", "技術・人文知識・国際業務"),
                VaultExtractedField("expiryDate", "满期日", "2027-07-12"),
                VaultExtractedField("addressJa", "登记住址", "東京都世田谷区北沢2-14-8"),
            ),
            aiSummary = "示例卡片：录入真实在留卡后可随时一键删除或清空示例。",
            isSample = true,
            createdAt = nowIso,
            updatedAt = nowIso,
        ),
        VaultDocumentItem(
            id = "sample_vault_hoken",
            kind = VaultItemKind.CARD,
            title = "国民健康保险证（示例）",
            eyebrow = "健康保険証",
            subtitle = "東京都世田谷区",
            codeNumber = "記号 00-1234 · 番号 567890",
            cardTheme = VaultCardTheme.HOKEN,
            expiryDate = "",
            extractedFields = listOf(
                VaultExtractedField("symbol", "記号", "00-1234"),
                VaultExtractedField("number", "番号", "567890"),
                VaultExtractedField("insurer", "保険者", "東京都世田谷区"),
            ),
            isSample = true,
            createdAt = nowIso,
            updatedAt = nowIso,
        ),
        VaultDocumentItem(
            id = "sample_vault_idphoto",
            kind = VaultItemKind.CARD,
            title = "电子证件照（示例）",
            eyebrow = "証明写真",
            subtitle = "履历书 · 签证通用",
            codeNumber = "40×30mm / 45×35mm",
            cardTheme = VaultCardTheme.DARK_FOLIO,
            expiryDate = "",
            extractedFields = listOf(
                VaultExtractedField("spec", "规格", "40×30mm / 45×35mm"),
                VaultExtractedField("format", "格式", "300 DPI 原图"),
            ),
            isSample = true,
            createdAt = nowIso,
            updatedAt = nowIso,
        ),
        VaultDocumentItem(
            id = "sample_vault_rent",
            kind = VaultItemKind.FILE,
            title = "下北泽メゾン 租房契约书（示例）",
            eyebrow = "賃貸借契約書",
            subtitle = "2028-03 到期",
            codeNumber = "¥92,000 / 月",
            cardTheme = VaultCardTheme.DARK_FOLIO,
            expiryDate = "2028-03-31",
            extractedFields = listOf(
                VaultExtractedField("addressJa", "物件住址", "東京都世田谷区北沢2-14-8"),
                VaultExtractedField("buildingJa", "建筑 / 房号", "下北沢メゾン 302号室"),
                VaultExtractedField("notice", "解约预告", "须提前 1 个月书面通知"),
                VaultExtractedField("expiryDate", "契约满期", "2028-03-31"),
            ),
            aiSummary = "月租 ¥92,000 + 管理费 ¥5,000；解约须提前 1 个月书面通知。",
            isSample = true,
            createdAt = nowIso,
            updatedAt = nowIso,
        ),
    )

    /**
     * 从已提取字段中筛出可以安全同步到「地址 & 片假名卡」的字段集合。
     */
    fun extractAddressCardPatches(fields: List<VaultExtractedField>): Map<String, String> {
        val allowedKeys = setOf(
            "nameKanji",
            "nameKatakana",
            "postalCode",
            "addressJa",
            "buildingJa",
            "phone",
        )
        val result = linkedMapOf<String, String>()
        fields.forEach { f ->
            if (f.key in allowedKeys && f.value.isNotBlank()) {
                val cleaned = if (f.key == "postalCode") f.value.removePrefix("〒").trim() else f.value.trim()
                if (cleaned.isNotBlank()) result[f.key] = cleaned
            }
        }
        return result
    }

    fun buildExtractPrompts(
        doc: VaultDocumentItem,
        ocrText: String = "",
    ): Pair<String, String> {
        val systemPrompt = """
            你是「万事屋（Yorozuya）」日本生活证件与合同信息提取助手。
            请从用户提供的证件/文件图片或端侧 OCR 文字中提取最关键的结构化字段，便于办手续复制与核对。
            规则：
            1. 仅输出合法 JSON，不要多余解释。
            2. JSON 格式：
               {
                 "expiryDate": "YYYY-MM-DD（无明确到期日则为空字符串）",
                 "codeNumber": "最核心的证件号/口座番号/契约编号（无则为空）",
                 "summary": "一句极简中文摘要（30字以内，可选）",
                 "fields": [
                   {"key": "字段key", "label": "简短中文标签", "value": "提取的准确值"}
                 ]
               }
            3. 若出现以下可联动地址卡的信息，请务必使用对应标准 key：
               - 姓名汉字/罗马字: nameKanji
               - 片假名姓名: nameKatakana
               - 邮编(XXX-XXXX): postalCode
               - 日文住址(都道府县市区町村番地): addressJa
               - 建筑/房号: buildingJa
               - 日本手机号: phone
            4. 严格忠实原文，看不清或不存在的字段不要编造。
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("文件标题：${doc.title}")
            appendLine("类型：${doc.kind.label}")
            if (ocrText.isNotBlank()) {
                appendLine()
                appendLine("端侧离线 OCR 识别文字：")
                appendLine(ocrText.trim())
            }
            appendLine()
            append("请提取核心结构化字段并返回 JSON。")
        }
        return systemPrompt to userPrompt
    }

    fun parseExtractResponse(raw: String): Result<VaultAiExtractResult> = runCatching {
        val stripped = PocketToolAiGenerator.stripCodeFence(raw).trim()
        val start = stripped.indexOf('{')
        val end = stripped.lastIndexOf('}')
        require(start >= 0 && end > start) { "AI 返回内容中未找到合法 JSON" }
        val root = lenientJson.parseToJsonElement(stripped.substring(start, end + 1)).jsonObject

        val expiryDate = root["expiryDate"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val codeNumber = root["codeNumber"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val summary = root["summary"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

        val fields = mutableListOf<VaultExtractedField>()
        val arr = root["fields"] as? JsonArray
        arr?.forEach { elem ->
            val obj = elem as? JsonObject ?: return@forEach
            val key = obj["key"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "field_${fields.size}" }
            val label = obj["label"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val value = obj["value"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (label.isNotBlank() && value.isNotBlank()) {
                fields += VaultExtractedField(key = key, label = label, value = value)
            }
        }
        VaultAiExtractResult(
            fields = fields,
            expiryDate = expiryDate,
            codeNumber = codeNumber,
            summary = summary,
            addressCardPatches = extractAddressCardPatches(fields),
        )
    }

    fun buildContractQaPrompts(
        doc: VaultDocumentItem,
        question: String,
        ocrText: String = "",
    ): Pair<String, String> {
        val systemPrompt = """
            你是「万事屋（Yorozuya）」日本生活合同与文件解读助手。
            请结合文件已提取字段、摘要和图片/OCR 内容，用简洁清晰的中文直接回答用户关于条款的追问。
            若文件中未写明，请直接说明“当前页未见明确约定”，切勿编造。
        """.trimIndent()
        val userPrompt = buildString {
            appendLine("文件：${doc.title}")
            if (doc.aiSummary.isNotBlank()) appendLine("摘要：${doc.aiSummary}")
            if (doc.extractedFields.isNotEmpty()) {
                appendLine("已提取字段：")
                doc.extractedFields.forEach { appendLine("- ${it.label}：${it.value}") }
            }
            if (ocrText.isNotBlank()) {
                appendLine()
                appendLine("文件文字内容：")
                appendLine(ocrText.trim())
            }
            if (doc.qaHistory.isNotEmpty()) {
                appendLine()
                appendLine("近期问答记录：")
                doc.qaHistory.takeLast(4).forEach { entry ->
                    appendLine("问：${entry.question}")
                    appendLine("答：${entry.answer.take(400)}")
                }
            }
            appendLine()
            append("用户追问：${question.trim()}")
        }
        return systemPrompt to userPrompt
    }

    /**
     * 按证件名称零延迟自动推荐最贴合的内置卡面皮肤与双语眉标。
     */
    fun suggestThemeAndEyebrow(title: String, hasPages: Boolean = false): Pair<VaultCardTheme, String> {
        val t = title.trim().lowercase()
        return when {
            t.contains("护照") || t.contains("passport") || t.contains("旅券") || t.contains("签证") || t.contains("visa") ->
                VaultCardTheme.PASSPORT to "PASSPORT · 旅券"
            t.contains("在留") || t.contains("zairyu") || t.contains("驾照") || t.contains("免許") || t.contains("住民") ->
                VaultCardTheme.ZAIRYU to "RESIDENCE CARD · 在留カード"
            t.contains("保险") || t.contains("保険") || t.contains("医疗") || t.contains("診察") || t.contains("医保") ->
                VaultCardTheme.HOKEN to "HEALTH INSURANCE · 保険証"
            t.contains("mynumber") || t.contains("my number") || t.contains("マイナンバー") || t.contains("个人番号") || t.contains("社保") ->
                VaultCardTheme.MYNUMBER to "MY NUMBER · マイナンバー"
            t.contains("证件照") || t.contains("証明写真") || t.contains("照片") || t.contains("头像") || t.contains("票") ->
                VaultCardTheme.PHOTO_COVER to "ID PHOTO · 証明写真"
            hasPages && (t.contains("图") || t.contains("照")) ->
                VaultCardTheme.PHOTO_COVER to "PHOTO · 原件"
            else ->
                VaultCardTheme.DARK_FOLIO to ""
        }
    }

    /**
     * 构造「AI 定制卡面皮肤（配色 + 矢量小 SVG 水印）」的 System / User Prompt。
     */
    fun buildCustomSkinPrompts(
        item: VaultDocumentItem,
        styleHint: String = "",
    ): Pair<String, String> {
        val systemPrompt = """
            你是「万事屋」的平面设计师，专门为实体证件卡设计高级、克制、有辨识度的卡面配色与右下角极简矢量小 SVG 水印。
            只输出一个合法 JSON 对象，严禁输出 Markdown 围栏或任何解释文字，结构如下：
            {
              "skinName": "简短中文皮肤名（如：旅券 · 绛红鎏金）",
              "eyebrow": "精致双语眉标（如：PASSPORT · 旅券）",
              "bgStartHex": "#64242E",
              "bgEndHex": "#3A131A",
              "stripeHex": "#E2B47E",
              "fgHex": "#FAF3E8",
              "badgeHex": "#F3D9AA",
              "svgViewBoxSize": 100,
              "svgLayers": [
                {
                  "pathData": "M...（仅用标准 SVG Path 命令 M/L/H/V/C/S/Q/T/A/Z，坐标落在 0..100 内）",
                  "style": "stroke",
                  "strokeWidth": 2.2,
                  "alpha": 0.18,
                  "colorHex": "#F3D9AA"
                }
              ]
            }
            设计准则：
            1. 配色克制高级，bgStartHex 与 bgEndHex 形成柔和双色渐变，fgHex 必须与背景具备高对比度清晰可读。
            2. svgLayers 输出 1~4 条简洁优雅的线条/剪影，呼应证件主题（如护照画地球经纬线/飞机，在留卡画富士山/樱花，宠物证画猫爪，电车定期券画轨道/列车，银行卡画芯片纹路，保险证画十字徽章）。
            3. alpha 保持在 0.12~0.24 之间，作为精致水印绝不喧宾夺主。
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("证件名称：${item.title}")
            if (item.eyebrow.isNotBlank()) appendLine("现有眉标：${item.eyebrow}")
            if (item.subtitle.isNotBlank()) appendLine("副标题：${item.subtitle}")
            if (item.codeNumber.isNotBlank()) appendLine("编号特征：${item.codeNumber.take(24)}")
            if (item.aiSummary.isNotBlank()) appendLine("证件摘要：${item.aiSummary.take(120)}")
            if (styleHint.isNotBlank()) {
                appendLine("用户期望风格：${styleHint.trim().take(80)}")
            }
            append("请输出专属卡面皮肤 JSON。")
        }
        return systemPrompt to userPrompt
    }

    private val HEX_COLOR_REGEX = Regex("^#[0-9A-Fa-f]{6}$")
    private val SAFE_SVG_PATH_REGEX = Regex("^[0-9A-Za-z.,\\s+\\-]+$")

    private fun sanitizeHex(raw: String?, fallback: String): String {
        val cleaned = raw?.trim().orEmpty()
        return if (HEX_COLOR_REGEX.matches(cleaned)) cleaned.uppercase() else fallback
    }

    private fun hexLuminance(hex: String): Double {
        val r = hex.substring(1, 3).toInt(16) / 255.0
        val g = hex.substring(3, 5).toInt(16) / 255.0
        val b = hex.substring(5, 7).toInt(16) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /**
     * 解析并校验 AI 返回的定制皮肤 JSON，自动校核前后景对比度与 SVG Path 安全性。
     */
    fun parseCustomSkinResponse(raw: String): VaultCustomSkin? {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val jsonStr = cleaned.substring(start, end + 1)

        val obj = runCatching { Json.parseToJsonElement(jsonStr).jsonObject }.getOrNull() ?: return null
        val bgStart = sanitizeHex(obj["bgStartHex"]?.jsonPrimitive?.contentOrNull, "#27231F")
        val bgEnd = sanitizeHex(obj["bgEndHex"]?.jsonPrimitive?.contentOrNull, bgStart)
        val stripe = sanitizeHex(obj["stripeHex"]?.jsonPrimitive?.contentOrNull, "#D9A773")
        val bgLum = (hexLuminance(bgStart) + hexLuminance(bgEnd)) / 2.0

        val rawFg = sanitizeHex(obj["fgHex"]?.jsonPrimitive?.contentOrNull, if (bgLum < 0.45) "#F4EFE6" else "#191714")
        val fgLum = hexLuminance(rawFg)
        val safeFg = if (kotlin.math.abs(bgLum - fgLum) < 0.35) {
            if (bgLum < 0.45) "#F4EFE6" else "#191714"
        } else {
            rawFg
        }

        val rawBadge = sanitizeHex(obj["badgeHex"]?.jsonPrimitive?.contentOrNull, stripe)
        val safeBadge = if (kotlin.math.abs(bgLum - hexLuminance(rawBadge)) < 0.25) safeFg else rawBadge

        val viewBox = obj["svgViewBoxSize"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()
            ?.coerceIn(24f, 512f) ?: 100f

        val layers = (obj["svgLayers"] as? JsonArray)?.mapNotNull { el ->
            val lo = el as? JsonObject ?: return@mapNotNull null
            val path = lo["pathData"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (path.length !in 4..600 || !SAFE_SVG_PATH_REGEX.matches(path)) return@mapNotNull null
            val style = if (lo["style"]?.jsonPrimitive?.contentOrNull?.lowercase() == "fill") "fill" else "stroke"
            val strokeW = lo["strokeWidth"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.coerceIn(0.8f, 6f) ?: 2.0f
            val alpha = lo["alpha"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.coerceIn(0.08f, 0.30f) ?: 0.18f
            val colorHex = sanitizeHex(lo["colorHex"]?.jsonPrimitive?.contentOrNull, safeBadge)
            VaultSvgPathLayer(
                pathData = path,
                style = style,
                strokeWidth = strokeW,
                alpha = alpha,
                colorHex = colorHex,
            )
        }?.take(5).orEmpty()

        return VaultCustomSkin(
            skinName = obj["skinName"]?.jsonPrimitive?.contentOrNull?.trim()?.take(24)?.ifBlank { "AI 定制皮肤" } ?: "AI 定制皮肤",
            eyebrow = obj["eyebrow"]?.jsonPrimitive?.contentOrNull?.trim()?.take(36).orEmpty(),
            bgStartHex = bgStart,
            bgEndHex = bgEnd,
            stripeHex = stripe,
            fgHex = safeFg,
            badgeHex = safeBadge,
            svgViewBoxSize = viewBox,
            svgLayers = layers,
        )
    }
}
