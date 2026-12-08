package dev.yorozuya.app.tools.pocket

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.pocketToolsDataStore by preferencesDataStore(name = "pocket_tools_prefs")

/**
 * 便携小工具注册表与配置持久化仓库：
 * - 独立 DataStore，不侵入 Room DB 或 UserPreferences。
 * - 同时维护：7 个离线原生工具 + 4 个快拍/同传直达 + AI 双轨自定义小工具。
 * - 为每个沙箱 HTML 微应用提供隔离的 Key-Value 持久化槽位（micro_app_state_<id>）。
 */
class PocketToolConfigStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val configKey = stringPreferencesKey("pocket_tools_config_v1")

    val configFlow: Flow<PocketToolsConfig> = context.pocketToolsDataStore.data.map { prefs ->
        val raw = prefs[configKey]
        val parsed = if (raw.isNullOrBlank()) {
            PocketToolsConfig()
        } else {
            runCatching { json.decodeFromString<PocketToolsConfig>(raw) }.getOrDefault(PocketToolsConfig())
        }
        withSeededBuiltinCustomTools(parsed)
    }

    suspend fun currentConfig(): PocketToolsConfig = configFlow.first()

    suspend fun update(transform: (PocketToolsConfig) -> PocketToolsConfig) {
        context.pocketToolsDataStore.edit { prefs ->
            val current = prefs[configKey]?.let {
                runCatching { json.decodeFromString<PocketToolsConfig>(it) }.getOrNull()
            } ?: PocketToolsConfig()
            val seeded = withSeededBuiltinCustomTools(current)
            val updated = transform(seeded)
            prefs[configKey] = json.encodeToString(updated)
        }
    }

    suspend fun setShowHomeShelf(show: Boolean) = update { it.copy(showHomeShelf = show) }

    suspend fun setShowScreenLensOnHome(show: Boolean) = update { it.copy(showScreenLensOnHome = show) }

    suspend fun setExchangeRate(rate: Double) = update {
        it.copy(jpyToCnyRate = rate.coerceIn(0.005, 1.0))
    }

    suspend fun setFxManualLock(enabled: Boolean, jpyToCnyRate: Double? = null) = update { cfg ->
        cfg.copy(
            fxManualLockEnabled = enabled,
            fxManualJpyToCnyRate = jpyToCnyRate?.coerceIn(0.005, 1.0) ?: cfg.fxManualJpyToCnyRate,
        )
    }

    suspend fun setFxDataSources(spotSourceId: String, historySourceId: String) = update { cfg ->
        cfg.copy(
            fxSpotSource = FxSpotSourcePreference.fromId(spotSourceId).id,
            fxHistorySource = FxHistorySourcePreference.fromId(historySourceId).id,
        )
    }

    suspend fun setFxAiModelConfig(providerId: String, modelOverride: String) = update { cfg ->
        cfg.copy(
            fxAiProviderId = providerId.trim(),
            fxAiModelOverride = modelOverride.trim(),
        )
    }

    suspend fun setToolAssistModelConfig(
        mode: ToolAssistModelMode,
        localBaseUrl: String,
        localModel: String,
        localVision: Boolean,
        providerId: String,
        modelOverride: String,
    ) = update { cfg ->
        cfg.copy(
            toolAssistMode = mode.name,
            toolAssistLocalBaseUrl = localBaseUrl.trim().ifBlank { "http://127.0.0.1:11434/v1" },
            toolAssistLocalModel = localModel.trim(),
            toolAssistLocalVision = localVision,
            toolAssistProviderId = providerId.trim(),
            toolAssistModelOverride = modelOverride.trim(),
        )
    }

    suspend fun setSidebarLayout(widthDp: Int, collapsedRail: Boolean) = update { cfg ->
        cfg.copy(
            sidebarWidthDp = widthDp.coerceIn(188, 320),
            sidebarCollapsedRail = collapsedRail,
        )
    }

    suspend fun setSavedBirthYear(year: Int) = update {
        it.copy(savedBirthYear = year.coerceIn(1920, 2026))
    }

    suspend fun setShowCardFieldLabels(show: Boolean) = update {
        it.copy(showCardFieldLabels = show)
    }

    suspend fun setShowCardLabelLang(lang: String) = update {
        it.copy(showCardLabelLang = if (lang == "both") "both" else "ja")
    }

    suspend fun setAddressShowCardPurpose(purposeJa: String, purposeZh: String) = update {
        it.copy(
            addressShowCardPurposeJa = purposeJa.trim(),
            addressShowCardPurposeZh = purposeZh.trim(),
        )
    }

    suspend fun savePersonalCard(card: PersonalAddressCard) = update { cfg ->
        val resolved = cfg.resolvedAddressProfiles()
        val updatedProfiles = resolved.map { p ->
            if (p.isSelf || p.id == AddressProfile.SELF_ID) {
                val cleanName = card.nameKanji.substringBefore("（").substringBefore("(").trim().ifBlank { p.name }
                p.copy(name = cleanName, card = card)
            } else {
                p
            }
        }
        cfg.copy(personalCard = card, addressProfiles = updatedProfiles)
    }

    suspend fun upsertAddressProfile(profile: AddressProfile) = update { cfg ->
        val resolved = cfg.resolvedAddressProfiles()
        val isSelf = profile.isSelf || profile.id == AddressProfile.SELF_ID
        val normalized = if (isSelf) {
            profile.copy(id = AddressProfile.SELF_ID, avatarLabel = "我", relation = "本人", isSelf = true)
        } else {
            profile
        }
        val exists = resolved.any { it.id == normalized.id }
        val nextList = if (exists) {
            resolved.map { if (it.id == normalized.id) normalized else it }
        } else {
            resolved + normalized
        }
        cfg.copy(
            personalCard = if (isSelf) normalized.card else cfg.personalCard,
            addressProfiles = nextList,
        )
    }

    suspend fun deleteAddressProfile(profileId: String) = update { cfg ->
        if (profileId == AddressProfile.SELF_ID) return@update cfg
        val nextList = cfg.resolvedAddressProfiles().filterNot { it.id == profileId && !it.isSelf }
        cfg.copy(addressProfiles = nextList)
    }

    suspend fun upsertAddressProfileField(profileId: String, field: AddressProfileField) = update { cfg ->
        val nextList = cfg.resolvedAddressProfiles().map { p ->
            if (p.id == profileId) {
                val others = p.extraFields.filterNot { it.id == field.id }
                p.copy(extraFields = others + field)
            } else {
                p
            }
        }
        cfg.copy(addressProfiles = nextList)
    }

    suspend fun deleteAddressProfileField(profileId: String, fieldId: String) = update { cfg ->
        val nextList = cfg.resolvedAddressProfiles().map { p ->
            if (p.id == profileId) {
                p.copy(extraFields = p.extraFields.filterNot { it.id == fieldId })
            } else {
                p
            }
        }
        cfg.copy(addressProfiles = nextList)
    }

    suspend fun upsertPhraseCard(item: PhraseCardItem) = update { cfg ->
        val others = cfg.customPhraseCards.filterNot { it.id == item.id }
        cfg.copy(customPhraseCards = listOf(item.copy(isCustom = true)) + others)
    }

    suspend fun deletePhraseCard(id: String) = update { cfg ->
        cfg.copy(customPhraseCards = cfg.customPhraseCards.filterNot { it.id == id })
    }

    suspend fun upsertCustomTool(tool: CustomPocketTool, pinToHome: Boolean = false) = update { cfg ->
        val others = cfg.customTools.filterNot { it.id == tool.id }
        val nextEnabled = when {
            pinToHome -> listOf(tool.id) + cfg.enabledToolIds.filterNot { it == tool.id }
            tool.id in cfg.enabledToolIds -> cfg.enabledToolIds
            else -> cfg.enabledToolIds + tool.id
        }
        cfg.copy(
            customTools = listOf(tool) + others,
            enabledToolIds = nextEnabled,
            dismissedBuiltinCustomIds = cfg.dismissedBuiltinCustomIds - tool.id,
        )
    }

    suspend fun deleteCustomTool(toolId: String) {
        update { cfg ->
            val isBuiltin = BuiltinCustomToolTemplates.defaults().any { it.id == toolId }
            cfg.copy(
                customTools = cfg.customTools.filterNot { it.id == toolId },
                enabledToolIds = cfg.enabledToolIds.filterNot { it == toolId },
                dismissedBuiltinCustomIds = if (isBuiltin) {
                    (cfg.dismissedBuiltinCustomIds + toolId).distinct()
                } else {
                    cfg.dismissedBuiltinCustomIds
                },
            )
        }
        clearMicroAppState(toolId)
    }

    suspend fun setToolAllowNetwork(toolId: String, allow: Boolean) = update { cfg ->
        cfg.copy(
            customTools = cfg.customTools.map { t ->
                if (t.id == toolId) t.copy(allowNetwork = allow, updatedAt = System.currentTimeMillis()) else t
            },
        )
    }

    suspend fun toggleToolEnabled(toolId: String, enabled: Boolean) = update { cfg ->
        val next = if (enabled) {
            if (toolId in cfg.enabledToolIds) cfg.enabledToolIds else cfg.enabledToolIds + toolId
        } else {
            cfg.enabledToolIds.filterNot { it == toolId }
        }
        cfg.copy(enabledToolIds = next)
    }

    suspend fun pinToolToTop(toolId: String) = update { cfg ->
        val next = listOf(toolId) + cfg.enabledToolIds.filterNot { it == toolId }
        cfg.copy(enabledToolIds = next)
    }

    suspend fun moveEnabledTool(toolId: String, delta: Int) = update { cfg ->
        val list = cfg.enabledToolIds.toMutableList()
        val idx = list.indexOf(toolId)
        if (idx < 0) return@update cfg
        val target = (idx + delta).coerceIn(0, list.lastIndex)
        if (target == idx) return@update cfg
        val item = list.removeAt(idx)
        list.add(target, item)
        cfg.copy(enabledToolIds = list)
    }

    suspend fun restoreBuiltinCustomTemplates() = update { cfg ->
        val existingIds = cfg.customTools.map { it.id }.toSet()
        val toRestore = BuiltinCustomToolTemplates.defaults().filter { it.id !in existingIds }
        val restoredIds = toRestore.map { it.id }
        cfg.copy(
            customTools = cfg.customTools + toRestore,
            enabledToolIds = (cfg.enabledToolIds + restoredIds).distinct(),
            dismissedBuiltinCustomIds = emptyList(),
        )
    }

    fun exportCustomToolJson(tool: CustomPocketTool): String = json.encodeToString(tool)

    fun importCustomToolJson(raw: String): Result<CustomPocketTool> = runCatching {
        val cleaned = PocketToolAiGenerator.stripCodeFence(raw)
        // 同时支持直接粘贴完整 HTML 源码一键封装为本地沙箱微应用
        if (cleaned.startsWith("<!doctype", ignoreCase = true) || cleaned.startsWith("<html", ignoreCase = true)) {
            val titleMatch = Regex("<title>([^<]{1,24})</title>", RegexOption.IGNORE_CASE).find(cleaned)
            val title = titleMatch?.groupValues?.getOrNull(1)?.trim().orEmpty().ifBlank { "导入的小工具" }
            val now = System.currentTimeMillis()
            return@runCatching CustomPocketTool(
                id = "imported_html_$now",
                title = title,
                subtitle = "手动导入的离线互动小工具",
                kind = CustomToolKind.HTML_MICRO_APP,
                iconKey = "sparkles",
                builtinTemplate = false,
                allowNetwork = false,
                htmlContent = cleaned,
                createdAt = now,
                updatedAt = now,
            )
        }
        val decoded = json.decodeFromString<CustomPocketTool>(cleaned)
        require(decoded.title.isNotBlank()) { "工具名称不能为空" }
        decoded.copy(
            id = "imported_${System.currentTimeMillis()}",
            builtinTemplate = false,
            allowNetwork = false, // 导入时默认关闭联网权限，由用户自行确认开启
            updatedAt = System.currentTimeMillis(),
        )
    }

    /**
     * 按需联网刷新公开 JPY -> CNY 汇率（无需 API Key，失败不影响离线手动汇率）。
     */
    suspend fun fetchLiveJpyToCnyRate(): Result<Double> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val conn = java.net.URL("https://open.er-api.com/v6/latest/JPY").openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.requestMethod = "GET"
            try {
                val code = conn.responseCode
                require(code in 200..299) { "汇率接口 HTTP $code" }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = org.json.JSONObject(body)
                val cny = root.getJSONObject("rates").getDouble("CNY")
                require(cny in 0.005..1.0) { "汇率数值异常：$cny" }
                setExchangeRate(cny)
                cny
            } finally {
                conn.disconnect()
            }
        }
    }

    // ── 沙箱 HTML 微应用隔离持久化槽位 ──

    suspend fun loadMicroAppState(toolId: String): String {
        val key = stringPreferencesKey("micro_app_state_$toolId")
        return context.pocketToolsDataStore.data.first()[key].orEmpty()
    }

    suspend fun saveMicroAppState(toolId: String, value: String) {
        val key = stringPreferencesKey("micro_app_state_$toolId")
        context.pocketToolsDataStore.edit { prefs ->
            prefs[key] = value.take(200_000)
        }
    }

    suspend fun clearMicroAppState(toolId: String) {
        val key = stringPreferencesKey("micro_app_state_$toolId")
        context.pocketToolsDataStore.edit { prefs -> prefs.remove(key) }
    }

    private fun withSeededBuiltinCustomTools(cfg: PocketToolsConfig): PocketToolsConfig {
        val existingIds = cfg.customTools.map { it.id }.toSet()
        val missingTemplates = BuiltinCustomToolTemplates.defaults().filter { tpl ->
            tpl.id !in existingIds && tpl.id !in cfg.dismissedBuiltinCustomIds
        }
        var next = if (missingTemplates.isEmpty()) {
            cfg
        } else {
            cfg.copy(customTools = cfg.customTools + missingTemplates)
        }
        if (!next.seededPlacesToolsV1) {
            val newTools = listOf(PocketToolIds.ASK_YOROZUYA, PocketToolIds.NEARBY_PLACES)
                .filter { it !in next.enabledToolIds }
            val updatedEnabled = if (newTools.isEmpty()) {
                next.enabledToolIds
            } else {
                // 保持前三项首页货架顺序不变，将新工具插入到第四位开始
                val head = next.enabledToolIds.take(3)
                val tail = next.enabledToolIds.drop(3)
                head + newTools + tail
            }
            next = next.copy(enabledToolIds = updatedEnabled, seededPlacesToolsV1 = true)
        }
        if (!next.seededF2fToolV2) {
            val updatedEnabled = if (PocketToolIds.FACE_TO_FACE in next.enabledToolIds) {
                next.enabledToolIds
            } else {
                val head = next.enabledToolIds.take(3)
                val tail = next.enabledToolIds.drop(3)
                head + PocketToolIds.FACE_TO_FACE + tail
            }
            next = next.copy(enabledToolIds = updatedEnabled, seededF2fToolV2 = true)
        }
        return next
    }
}

/**
 * 所有内置与自定义便携小工具的统一元数据目录。
 */
object PocketToolRegistry {

    val builtinDescriptors: List<PocketToolDescriptor> = listOf(
        PocketToolDescriptor(
            id = PocketToolIds.FACE_TO_FACE,
            title = "面对面双语同传",
            shortTitle = "面对面同传",
            subtitle = "中 ⇄ 日自动识别、180° 分屏与 AI 丝滑语音播报",
            badge = "中⇄日 · 播报",
            iconKey = "translate",
            group = BuiltinToolGroup.OFFLINE_NATIVE,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.ASK_YOROZUYA,
            title = "问问万事屋",
            shortTitle = "问问万事屋",
            subtitle = "流式 AI 对话 · 自动翻阅地址卡/证件夹/历史记录与 Places 实况",
            badge = "流式 · 本地联动",
            iconKey = "auto_awesome",
            group = BuiltinToolGroup.OFFLINE_NATIVE,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.NEARBY_PLACES,
            title = "在日急用寻店",
            shortTitle = "急用寻店",
            subtitle = "Google Places 实时检索「现在还开着」的药局 / 诊所 / 邮局",
            badge = "Google Places",
            iconKey = "location",
            group = BuiltinToolGroup.OFFLINE_NATIVE,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.PHRASE_CARD,
            title = "日文出示卡片",
            shortTitle = "日文出示卡",
            subtitle = "高对比和纸全屏亮屏 + 慢速朗读 + AI 临时造敬语",
            badge = "离线 + AI",
            iconKey = "phrase",
            group = BuiltinToolGroup.OFFLINE_NATIVE,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.ADDRESS_CARD,
            title = "地址 & 片假名卡",
            shortTitle = "地址片假名",
            subtitle = "保存住址、邮编与片假名，按需勾选字段全屏出示",
            badge = "离线秒开",
            iconKey = "id_card",
            group = BuiltinToolGroup.OFFLINE_NATIVE,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.DOCUMENT_VAULT,
            title = "证件夹",
            shortTitle = "证件夹",
            subtitle = "收纳在留卡、合同与 PDF，支持下载与 AI 识别",
            badge = "离线 + AI",
            iconKey = "vault",
            group = BuiltinToolGroup.OFFLINE_NATIVE,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.TAX_FX,
            title = "汇率 & 走势",
            shortTitle = "汇率走势",
            subtitle = "三币种直算 · 多年周期 & 历史回溯 · 可选数据源 · AI 顾问",
            badge = "自动同步 · AI",
            iconKey = "calculator",
            group = BuiltinToolGroup.OFFLINE_NATIVE,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.ERA_CONVERTER,
            title = "和历 · 西历换算",
            shortTitle = "和历换算",
            subtitle = "令和/平成/昭和年份与周岁对照，记住出生和历填表直接抄",
            badge = "离线秒开",
            iconKey = "calendar",
            group = BuiltinToolGroup.OFFLINE_NATIVE,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.GOJUON,
            title = "五十音速查",
            shortTitle = "五十音",
            subtitle = "清/浊/拗音平片假名对照、易混字对比与点击发声",
            badge = "离线秒开",
            iconKey = "translate",
            group = BuiltinToolGroup.OFFLINE_NATIVE,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.UNIT_SIZE,
            title = "坪畳与尺码换算",
            shortTitle = "坪畳尺码",
            subtitle = "看房必备 坪/畳 ↔ ㎡ 实时算 + 日本鞋服尺码对照表",
            badge = "离线秒开",
            iconKey = "ruler",
            group = BuiltinToolGroup.OFFLINE_NATIVE,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.EMERGENCY,
            title = "应急求助卡",
            shortTitle = "应急求助",
            subtitle = "110 / 119 / #7119 夜间医疗一键拨号 + 断网求助大字卡",
            badge = "断网救命",
            iconKey = "emergency",
            group = BuiltinToolGroup.OFFLINE_NATIVE,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.QUICK_AUDIO,
            title = "实时双语同传",
            shortTitle = "实时同传",
            subtitle = "直达离线日语听写 + 中文字幕录音界面",
            badge = "实时同传",
            iconKey = "mic",
            group = BuiltinToolGroup.QUICK_PRESET,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.QUICK_DOC,
            title = "公文账单快拍",
            shortTitle = "公文账单",
            subtitle = "预选「公文/账单划重点」进入拍照解读",
            badge = "快拍预设",
            iconKey = "doc",
            group = BuiltinToolGroup.QUICK_PRESET,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.QUICK_MED,
            title = "医嘱药品快拍",
            shortTitle = "医嘱药品",
            subtitle = "预选「医嘱/药品说明」进入拍照解读",
            badge = "快拍预设",
            iconKey = "med",
            group = BuiltinToolGroup.QUICK_PRESET,
        ),
        PocketToolDescriptor(
            id = PocketToolIds.QUICK_RENT,
            title = "租房合同快拍",
            shortTitle = "租房合同",
            subtitle = "预选「租房/合同避坑」进入拍照解读",
            badge = "快拍预设",
            iconKey = "home",
            group = BuiltinToolGroup.QUICK_PRESET,
        ),
    )

    fun allDescriptors(config: PocketToolsConfig): List<PocketToolDescriptor> {
        val custom = config.customTools.map { t ->
            PocketToolDescriptor(
                id = t.id,
                title = t.title,
                shortTitle = t.title.take(6),
                subtitle = t.subtitle,
                badge = t.kind.badge,
                iconKey = t.iconKey,
                group = BuiltinToolGroup.CUSTOM_AI,
                isCustom = true,
                customKind = t.kind,
            )
        }
        return builtinDescriptors + custom
    }

    fun enabledDescriptorsInOrder(config: PocketToolsConfig): List<PocketToolDescriptor> {
        val byId = allDescriptors(config).associateBy { it.id }
        return config.enabledToolIds.mapNotNull { byId[it] }
    }

    /**
     * 首页 2×2 快捷位展示规则：
     * - 开启 0 项 → 空
     * - 开启 1~4 项 → 全部直出
     * - 开启 ≥5 项 → 前 3 项直出（第 4 格固定为「全部工具 · N」）
     */
    fun homeShelfItems(config: PocketToolsConfig): Pair<List<PocketToolDescriptor>, Boolean> {
        val enabled = enabledDescriptorsInOrder(config)
        return if (enabled.size <= 4) {
            enabled to false
        } else {
            enabled.take(3) to true
        }
    }
}
