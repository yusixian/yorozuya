package dev.yorozuya.app.core.places

import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiRequest
import dev.yorozuya.app.core.ai.AiStreamEvent
import dev.yorozuya.app.core.data.repository.YorozuyaRepository
import dev.yorozuya.app.core.model.AnalysisUsage
import dev.yorozuya.app.core.model.FollowUpMessage
import dev.yorozuya.app.core.model.FollowUpRole
import dev.yorozuya.app.core.quickentry.QuickEntryKind
import dev.yorozuya.app.core.quickentry.QuickEntryRepository
import dev.yorozuya.app.core.search.WebSearchRepository
import dev.yorozuya.app.core.search.WebSearchResult
import dev.yorozuya.app.tools.pocket.AddressProfile
import dev.yorozuya.app.tools.pocket.PocketToolConfigStore
import dev.yorozuya.app.tools.vault.DocumentVaultStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.Locale

enum class LocalContextKind(val tagLabel: String, val badgeTitle: String) {
    OMNIBOOK("@手账待办", "万事记待办与账本"),
    ADDRESS_CARDS("@地址卡", "地址 & 片假名卡"),
    VAULT_DOCS("@证件夹", "重要证件保险箱"),
    RECENT_RECORDS("@历史记录", "识图 & 录音记录"),
    NEARBY_OPEN("@附近营业", "附近实时营业店"),
    WEB_SEARCH("@联网搜索", "Brave 联网搜索"),
}

sealed interface AskStreamEvent {
    data class ToolProgress(val label: String) : AskStreamEvent
    data class ToolEvidence(
        val badges: List<String>,
        val places: List<PlaceSummary> = emptyList(),
        val webResults: List<WebSearchResult> = emptyList(),
    ) : AskStreamEvent
    data class Delta(val text: String) : AskStreamEvent
    data class Completed(val usage: AnalysisUsage? = null) : AskStreamEvent
    data class Error(val message: String) : AskStreamEvent
}

/**
 * 「问问万事屋」流式对话与端侧 Local Tool-Use 编排引擎：
 * - 先在端侧按需检索本地数据（地址卡 / 证件夹 / 历史识图与录音）与 Google Places 实况；
 * - 立即通过 ToolProgress / ToolEvidence 给 UI 透明展示已读取的本地来源与 Place 卡片；
 * - 再将高信噪比 Grounding 上下文送入 AiClient，全程走原生 SSE 逐字流式输出。
 */
class AskYorozuyaEngine(
    private val repository: YorozuyaRepository,
    private val aiClient: AiClient,
    private val placeRepository: PlaceRepository,
    private val pocketConfigStore: PocketToolConfigStore,
    private val vaultStore: DocumentVaultStore,
    private val webSearchRepository: WebSearchRepository? = null,
    private val quickEntryRepository: QuickEntryRepository? = null,
) {
    fun askStream(
        question: String,
        selectedContexts: Set<LocalContextKind>,
        history: List<FollowUpMessage>,
        currentFix: DeviceFix? = null,
    ): Flow<AskStreamEvent> = flow {
        val cleanQ = question.trim()
        if (cleanQ.isEmpty()) {
            emit(AskStreamEvent.Error("请输入想咨询的问题"))
            return@flow
        }

        val profile = repository.getDefaultProvider()
        if (profile == null) {
            emit(AskStreamEvent.Error("尚未配置 AI 模型，请先在设置中配置或同步云端 AI"))
            return@flow
        }
        val apiKey = repository.getProviderApiKey(profile).orEmpty()

        val badges = mutableListOf<String>()
        val contextBlocks = mutableListOf<String>()
        val resolvedPlaces = mutableListOf<PlaceSummary>()
        val resolvedWebResults = mutableListOf<WebSearchResult>()

        // 0. 万事记（@手账待办：待办 / 记账 / 笔记 / 任意生活碎片）检索
        val needsOmnibook = LocalContextKind.OMNIBOOK in selectedContexts ||
            OMNIBOOK_HINTS.any { cleanQ.contains(it, ignoreCase = true) }
        var omnibookPlaceHint: String? = null
        if (needsOmnibook && quickEntryRepository != null) {
            emit(AskStreamEvent.ToolProgress("正在翻阅本地万事记（待办 / 账本 / 碎片）…"))
            val allEntries = runCatching { quickEntryRepository.getActiveEntriesOnce() }.getOrDefault(emptyList())
            if (allEntries.isNotEmpty()) {
                val tokens = cleanQ.split(' ', '，', '。', '？', '、').filter { it.length >= 2 }
                val matchedEntries = allEntries.filter { e ->
                    tokens.any { tok ->
                        e.title.contains(tok, true) ||
                            e.body.contains(tok, true) ||
                            e.domain.contains(tok, true) ||
                            e.attributes.entries.any { (k, v) -> k.contains(tok, true) || v.contains(tok, true) } ||
                            (e.placeRef?.name?.contains(tok, true) == true)
                    }
                }.ifEmpty {
                    allEntries.take(8)
                }.take(10)

                val nowDate = LocalDate.now()
                val rate = pocketConfigStore.currentConfig().jpyToCnyRate
                val monthly = QuickEntryRepository.computeMonthlyLedger(
                    entries = allEntries,
                    year = nowDate.year,
                    month = nowDate.monthValue,
                    jpyToCnyRate = rate,
                )
                val openTodos = allEntries.filter { it.kind == QuickEntryKind.TODO && !it.isCompleted }.take(6)

                badges += "手账待办 · ${matchedEntries.size} 条"
                contextBlocks += buildString {
                    appendLine("【本地万事记（待办 / 账本 / 生活碎片）】")
                    if (monthly.entries.isNotEmpty()) {
                        appendLine(
                            "- ${monthly.year}年${monthly.month}月累计支出：¥${String.format(Locale.US, "%,.0f", monthly.totalJpy)}（约 ¥${String.format(Locale.US, "%,.0f", monthly.totalCny)} CNY，共 ${monthly.entries.size} 笔）",
                        )
                        monthly.categories.take(4).forEach { cat ->
                            appendLine("  · ${cat.category}: ¥${String.format(Locale.US, "%,.0f", cat.totalJpy)} (${cat.count}笔)")
                        }
                    }
                    if (openTodos.isNotEmpty()) {
                        appendLine("- 未完成待办 (${openTodos.size} 条)：")
                        openTodos.forEach { t ->
                            val due = t.dueAt?.let { " | 截止: $it" }.orEmpty()
                            appendLine("  · [ ] ${t.title}（${t.domain}）$due")
                        }
                    }
                    appendLine("- 匹配条目：")
                    matchedEntries.forEach { e ->
                        val amt = e.amount?.let { " | 金额: ${it.currency} ${it.value} (${it.category})" }.orEmpty()
                        val attrs = if (e.attributes.isNotEmpty()) {
                            " | 属性: " + e.attributes.entries.joinToString(", ") { "${it.key}=${it.value}" }
                        } else {
                            ""
                        }
                        val status = if (e.kind == QuickEntryKind.TODO) {
                            if (e.isCompleted) "[已完成]" else "[未完成]"
                        } else {
                            "[${e.kind.label}]"
                        }
                        appendLine("  · $status ${e.title}（${e.domain}）$amt$attrs")
                        if (e.body.isNotBlank() && e.body != e.title) {
                            appendLine("    正文: ${e.body.take(120)}")
                        }
                        if (omnibookPlaceHint == null && !e.placeRef?.name.isNullOrBlank()) {
                            omnibookPlaceHint = e.placeRef?.name
                        }
                    }
                }
            }
        }

        // 1. 地址 & 片假名卡检索
        val pocketCfg = pocketConfigStore.currentConfig()
        val profiles = pocketCfg.resolvedAddressProfiles()
        val needsAddress = LocalContextKind.ADDRESS_CARDS in selectedContexts ||
            ADDRESS_HINTS.any { cleanQ.contains(it, ignoreCase = true) }
        var anchorProfile: AddressProfile? = null
        if (needsAddress && profiles.isNotEmpty()) {
            emit(AskStreamEvent.ToolProgress("正在查阅本地地址 & 片假名卡…"))
            val matched = matchAddressProfiles(cleanQ, profiles)
            anchorProfile = matched.firstOrNull() ?: profiles.firstOrNull()
            if (matched.isNotEmpty()) {
                badges += "地址卡 · ${matched.joinToString("/") { it.name }}"
                contextBlocks += buildString {
                    appendLine("【本地地址 & 片假名卡】")
                    matched.forEach { p ->
                        val addr = listOf(p.card.postalCode, p.card.addressJa, p.card.buildingJa)
                            .filter { it.isNotBlank() }.joinToString(" ")
                        appendLine("- ${p.name}（${p.relation.ifBlank { if (p.isSelf) "本人" else "常用" }}）：$addr | 电话：${p.card.phone}")
                        p.extraFields.take(6).forEach { f ->
                            val lbl = f.tag.ifBlank { f.kind.label }
                            appendLine("  · $lbl: ${f.value}")
                        }
                    }
                }
            }
        }

        // 2. 证件夹（Vault）检索
        val needsVault = LocalContextKind.VAULT_DOCS in selectedContexts ||
            VAULT_HINTS.any { cleanQ.contains(it, ignoreCase = true) }
        val vaultItems = vaultStore.stateFlow.value.items.filter { it.deletedAt == null }
        var vaultPlaceHint: String? = null
        if (needsVault && vaultItems.isNotEmpty()) {
            emit(AskStreamEvent.ToolProgress("正在检索证件保险箱字段…"))
            val matchedVault = matchVaultItems(cleanQ, vaultItems)
            if (matchedVault.isNotEmpty()) {
                badges += "证件夹 · ${matchedVault.joinToString("/") { it.title.take(12) }}"
                contextBlocks += buildString {
                    appendLine("【本地证件夹记录】")
                    matchedVault.forEach { item ->
                        val brief = item.aiSummary.ifBlank { item.subtitle }
                        appendLine("- ${item.title}（${item.kind.name}）：$brief")
                        item.extractedFields.take(10).forEach { f ->
                            appendLine("  · ${f.label}: ${f.value}")
                            if (vaultPlaceHint == null && (f.label.contains("地址") || f.label.contains("酒店") || f.label.contains("医院"))) {
                                vaultPlaceHint = f.value
                            }
                        }
                    }
                }
            }
        }

        // 3. 历史识图 / 录音记录检索
        val needsRecords = LocalContextKind.RECENT_RECORDS in selectedContexts ||
            RECORD_HINTS.any { cleanQ.contains(it, ignoreCase = true) }
        var recordPlaceHint: String? = null
        if (needsRecords) {
            emit(AskStreamEvent.ToolProgress("正在翻阅近期识图与录音纪要…"))
            val recent = repository.observeRecords().first().take(15)
            val matchedRecs = recent.filter { rec ->
                val body = rec.analyses.lastOrNull()?.markdown.orEmpty()
                cleanQ.split(' ', '，', '。', '？').any { tok ->
                    tok.length >= 2 && (rec.title.contains(tok, true) || body.contains(tok, true))
                }
            }.ifEmpty {
                if (LocalContextKind.RECENT_RECORDS in selectedContexts) recent.take(3) else emptyList()
            }.take(3)
            if (matchedRecs.isNotEmpty()) {
                badges += "历史记录 · ${matchedRecs.size} 条"
                contextBlocks += buildString {
                    appendLine("【近期识图与录音记录】")
                    matchedRecs.forEach { r ->
                        val body = r.analyses.lastOrNull()?.markdown.orEmpty()
                        appendLine("- [${r.toolType.name}] ${r.title}: ${body.take(240)}")
                        if (recordPlaceHint == null && r.title.isNotBlank()) {
                            recordPlaceHint = r.title
                        }
                    }
                }
            }
        }

        // 4. Google Places 实况检索（按需触发）
        val needsPlaces = LocalContextKind.NEARBY_OPEN in selectedContexts ||
            PLACES_HINTS.any { cleanQ.contains(it, ignoreCase = true) } ||
            vaultPlaceHint != null
        if (needsPlaces) {
            emit(AskStreamEvent.ToolProgress("正在查询 Google Places 实况与营业状态…"))
            val anchorText = anchorProfile?.card?.addressJa?.takeIf { it.isNotBlank() }
                ?: anchorProfile?.card?.buildingJa?.takeIf { it.isNotBlank() }
            val placeQuery = buildPlaceQuery(cleanQ, anchorText, omnibookPlaceHint ?: vaultPlaceHint ?: recordPlaceHint)
            val openNowOnly = cleanQ.contains("开着") || cleanQ.contains("营业中") ||
                cleanQ.contains("开门") || LocalContextKind.NEARBY_OPEN in selectedContexts
            val outcome = placeRepository.searchText(
                query = placeQuery,
                nearLat = currentFix?.latitude,
                nearLng = currentFix?.longitude,
                openNow = if (openNowOnly) true else null,
                scene = "ask_yorozuya",
                forceTier = if (openNowOnly || cleanQ.contains("几点") || cleanQ.contains("电话")) {
                    PlaceFieldTier.ENTERPRISE
                } else {
                    null
                },
            )
            if (outcome.places.isNotEmpty()) {
                resolvedPlaces += outcome.places.take(3)
                val srcTag = if (outcome.usedSource == "google_places_new") "Google Places" else "OSM 免费兜底"
                if (currentFix != null && anchorText == null) {
                    badges += "当前 GPS 定位"
                }
                badges += if (outcome.fromCache) "$srcTag（缓存）" else srcTag
                contextBlocks += buildString {
                    appendLine("【实时地点与营业信息（来源：$srcTag）】")
                    resolvedPlaces.forEachIndexed { idx, p ->
                        val openStr = when (p.openNow) {
                            true -> "营业中"
                            false -> "当前未营业"
                            null -> "营业状态未知"
                        }
                        appendLine("${idx + 1}. ${p.name} | 地址: ${p.address} | 状态: $openStr | 评分: ${p.rating ?: "无"} | 电话: ${p.phoneNumber ?: "无"}")
                        if (p.weekdayDescriptions.isNotEmpty()) {
                            appendLine("   营业时间: ${p.weekdayDescriptions.joinToString(" / ")}")
                        }
                    }
                }
            }
        }

        // 5. Brave 联网搜索（按需或手动勾选 @联网搜索 触发）
        val explicitWebSearch = LocalContextKind.WEB_SEARCH in selectedContexts
        val autoWebSearch = WEB_SEARCH_HINTS.any { cleanQ.contains(it, ignoreCase = true) } &&
            (webSearchRepository?.isConfigured() == true)
        if (explicitWebSearch || autoWebSearch) {
            if (webSearchRepository == null || !webSearchRepository.isConfigured()) {
                if (explicitWebSearch) {
                    badges += "联网搜索未配置"
                    contextBlocks += "【联网搜索提示】用户勾选了 @联网搜索，但当前尚未配置 Brave Search API Key，请在回答中提示用户前往「设置 → 接口与模型 → 联网搜索服务 (Brave)」填写或同步云端密钥。"
                }
            } else {
                emit(AskStreamEvent.ToolProgress("正在通过 Brave 联网检索最新信息…"))
                val searchOut = webSearchRepository.search(cleanQ)
                if (searchOut.results.isNotEmpty()) {
                    resolvedWebResults += searchOut.results
                    badges += if (searchOut.fromCache) "Brave 联网搜索（缓存）" else "Brave 联网搜索"
                    contextBlocks += buildString {
                        appendLine("【联网搜索实况（来源：Brave Search）】")
                        searchOut.results.forEachIndexed { idx, r ->
                            appendLine("${idx + 1}. ${r.title}")
                            appendLine("   URL: ${r.url}")
                            if (r.snippet.isNotBlank()) {
                                appendLine("   摘要: ${r.snippet}")
                            }
                        }
                    }
                } else if (explicitWebSearch && !searchOut.errorMessage.isNullOrBlank()) {
                    badges += "联网搜索失败"
                    contextBlocks += "【联网搜索异常】${searchOut.errorMessage}"
                }
            }
        }

        if (badges.isNotEmpty() || resolvedPlaces.isNotEmpty() || resolvedWebResults.isNotEmpty()) {
            emit(
                AskStreamEvent.ToolEvidence(
                    badges = badges.distinct(),
                    places = resolvedPlaces,
                    webResults = resolvedWebResults,
                ),
            )
        }

        // 6. 组装 Grounding Prompt 并走原生 SSE 流式输出
        val systemPrompt = buildString {
            appendLine("你是「万事屋（Yorozuya）」在日生活 AI 助手。请始终使用简体中文回答，风格干练、精准、实用。")
            appendLine("如果下方提供了【本地数据】、【实时地点与营业信息】或【联网搜索实况】，请优先基于这些真实数据作答，不要编造地址、电话、营业时间或网页事实；若某项字段缺失请如实说明。")
            if (contextBlocks.isNotEmpty()) {
                appendLine()
                contextBlocks.forEach { appendLine(it) }
            }
        }

        aiClient.streamAnalyze(
            request = AiRequest(
                profile = profile,
                systemPrompt = systemPrompt,
                userPrompt = cleanQ,
                history = history,
                scene = "ask_yorozuya",
            ),
            apiKey = apiKey,
        ).collect { ev ->
            when (ev) {
                is AiStreamEvent.Delta -> emit(AskStreamEvent.Delta(ev.text))
                is AiStreamEvent.Completed -> emit(AskStreamEvent.Completed(ev.usage))
                is AiStreamEvent.Error -> emit(AskStreamEvent.Error(ev.message))
            }
        }
    }

    private fun matchAddressProfiles(query: String, profiles: List<AddressProfile>): List<AddressProfile> {
        val hits = profiles.filter { p ->
            query.contains(p.name, true) ||
                (p.relation.isNotBlank() && query.contains(p.relation, true)) ||
                (p.isSelf && (query.contains("我家") || query.contains("我住") || query.contains("我的地址")))
        }
        return hits.ifEmpty { listOf(profiles.first()) }.take(3)
    }

    private fun matchVaultItems(
        query: String,
        items: List<dev.yorozuya.app.tools.vault.VaultDocumentItem>,
    ): List<dev.yorozuya.app.tools.vault.VaultDocumentItem> {
        val hits = items.filter { item ->
            query.contains(item.title, true) ||
                item.extractedFields.any { f -> query.contains(f.label, true) || (f.value.length >= 2 && query.contains(f.value, true)) } ||
                query.split(' ', '，', '？').any { tok ->
                    tok.length >= 2 && (item.title.contains(tok, true) || item.aiSummary.contains(tok, true) || item.subtitle.contains(tok, true))
                }
        }
        return hits.ifEmpty { items.take(2) }.take(3)
    }

    private fun buildPlaceQuery(question: String, anchorArea: String?, hint: String?): String {
        val base = when {
            hint != null && (question.contains("那家") || question.contains("这家") || question.contains("酒店") || question.contains("诊所")) -> hint
            else -> question
                .replace("离我家最近的", "")
                .replace("现在还开着的", "")
                .replace("附近", "")
                .replace("是哪家", "")
                .replace("几点关门", "")
                .replace("营业时间", "")
                .trim()
                .ifBlank { question }
        }
        return if (!anchorArea.isNullOrBlank() && !base.contains(anchorArea)) {
            "$anchorArea $base"
        } else {
            base
        }
    }

    companion object {
        private val OMNIBOOK_HINTS = listOf(
            "待办", "账单", "记账", "花了", "消费", "支出", "本月", "上月", "碎片",
            "手账", "万事记", "猫", "宠物", "驱虫", "定休", "垃圾", "备忘", "日程", "提醒",
        )
        private val ADDRESS_HINTS = listOf("我家", "地址", "住址", "公司", "片假名", "附近", "怎么走")
        private val VAULT_HINTS = listOf("在留卡", "医保", "保险", "护照", "酒店", "预订", "合同", "证件", "入住", "退房")
        private val RECORD_HINTS = listOf("上次", "昨天", "前天", "拍的", "录音", "纪要", "预约单", "菜单")
        private val PLACES_HINTS = listOf(
            "药局", "药店", "诊所", "医院", "居酒屋", "餐厅", "咖啡", "区役所", "邮局", "便利店",
            "超市", "酒店", "开门", "关门", "营业", "几点", "电话", "地址", "哪家", "附近", "导航",
        )
        private val WEB_SEARCH_HINTS = listOf(
            "最新", "官网", "怎么办理", "流程", "签证", "更新", "政策", "规定",
            "价格", "多少钱", "新闻", "攻略", "什么时候", "网上", "搜一下",
        )
    }
}
