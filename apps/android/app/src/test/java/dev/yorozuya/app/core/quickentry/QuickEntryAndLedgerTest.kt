package dev.yorozuya.app.core.quickentry

import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiConnectionTestResult
import dev.yorozuya.app.core.ai.AiRequest
import dev.yorozuya.app.core.ai.AiStreamEvent
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.RecordStatus
import dev.yorozuya.app.core.model.RecordToolType
import dev.yorozuya.app.ui.omnibook.OmnibookFeedBuilder
import dev.yorozuya.app.ui.omnibook.OmnibookFeedItem
import dev.yorozuya.app.ui.omnibook.OmnibookFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class QuickEntryAndLedgerTest {

    private val dummyAiClient = object : AiClient {
        override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> = emptyFlow()
        override suspend fun fetchModels(profile: ProviderProfile, apiKey: String): Result<List<String>> = Result.success(emptyList())
        override suspend fun testConnection(profile: ProviderProfile, apiKey: String): AiConnectionTestResult =
            AiConnectionTestResult(ok = true, message = "ok", latencyMs = 1L)
    }

    @Test
    fun offlineHeuristic_splitsMixedLifeFragmentsIntoStructuredCards() {
        val raw = "明天上午10点去渋谷動物病院打疫苗；刚在ローソン买了便当花了¥980；可燃垃圾周一周四8:00前投放；豆花体重4.2kg已驱虫"
        val cards = QuickEntryAiParser.parseOfflineHeuristic(raw)

        assertEquals(4, cards.size)

        val todo = cards[0]
        assertEquals(QuickEntryKind.TODO, todo.kind)
        assertNotNull(todo.dueAt)
        assertTrue(todo.placeQuery?.contains("動物病院") == true)

        val expense = cards[1]
        assertEquals(QuickEntryKind.EXPENSE, expense.kind)
        assertEquals(980.0, expense.amountValue ?: 0.0, 0.01)
        assertEquals("JPY", expense.amountCurrency)
        assertEquals("餐饮", expense.expenseCategory)

        val trash = cards[2]
        assertEquals(QuickEntryKind.FRAGMENT, trash.kind)
        assertEquals("垃圾日", trash.domain)
        assertEquals("8:00 前", trash.attributes["投放"])

        val pet = cards[3]
        assertEquals(QuickEntryKind.FRAGMENT, pet.kind)
        assertEquals("宠物", pet.domain)
        assertEquals("4.2kg", pet.attributes["体重"])
    }

    @Test
    fun parseAiJsonPayload_handlesMarkdownCodeFenceAndEnvelope() {
        val parser = QuickEntryAiParser(aiClient = dummyAiClient, resolveCredentials = { null })
        val payload = """
            ```json
            {
              "items": [
                {
                  "kind": "expense",
                  "domain": "餐饮",
                  "title": "新宿拉面",
                  "amountValue": 1250,
                  "amountCurrency": "JPY",
                  "expenseCategory": "餐饮",
                  "placeQuery": "新宿麺屋"
                },
                {
                  "kind": "todo",
                  "domain": "行政",
                  "title": "去区役所开住民票",
                  "dueAt": "周五 14:00"
                }
              ]
            }
            ```
        """.trimIndent()

        val cards = parser.parseAiJsonPayload(payload)
        assertEquals(2, cards.size)
        assertEquals(QuickEntryKind.EXPENSE, cards[0].kind)
        assertEquals(1250.0, cards[0].amountValue ?: 0.0, 0.01)
        assertEquals("新宿麺屋", cards[0].placeQuery)
        assertEquals(QuickEntryKind.TODO, cards[1].kind)
        assertEquals("周五 14:00", cards[1].dueAt)
    }

    @Test
    fun computeMonthlyLedger_convertsJpyAndCnyAndGroupsByCategory() {
        val rate = 0.05 // 1000 JPY = 50 CNY, 100 CNY = 2000 JPY
        val entries = listOf(
            QuickEntry(
                id = "e1",
                kind = QuickEntryKind.EXPENSE,
                domain = "餐饮",
                title = "咖啡",
                amount = QuickEntryAmount(value = 1000.0, currency = "JPY", category = "餐饮"),
                createdAt = "2026-12-05T03:00:00Z",
                updatedAt = "2026-12-05T03:00:00Z",
            ),
            QuickEntry(
                id = "e2",
                kind = QuickEntryKind.EXPENSE,
                domain = "宠物",
                title = "猫砂网购",
                amount = QuickEntryAmount(value = 100.0, currency = "CNY", category = "宠物"),
                createdAt = "2026-12-06T03:00:00Z",
                updatedAt = "2026-12-06T03:00:00Z",
            ),
            QuickEntry(
                id = "e3",
                kind = QuickEntryKind.EXPENSE,
                domain = "餐饮",
                title = "上月拉面",
                amount = QuickEntryAmount(value = 2000.0, currency = "JPY", category = "餐饮"),
                createdAt = "2026-11-28T03:00:00Z",
                updatedAt = "2026-11-28T03:00:00Z",
            ),
            QuickEntry(
                id = "e4",
                kind = QuickEntryKind.EXPENSE,
                domain = "日用",
                title = "已删除项",
                amount = QuickEntryAmount(value = 5000.0, currency = "JPY", category = "日用"),
                createdAt = "2026-12-07T03:00:00Z",
                updatedAt = "2026-12-07T03:00:00Z",
                deletedAt = "2026-12-07T04:00:00Z",
            ),
        )

        val summary = QuickEntryRepository.computeMonthlyLedger(
            entries = entries,
            year = 2026,
            month = 12,
            jpyToCnyRate = rate,
            zoneId = ZoneOffset.UTC,
        )

        assertEquals(2, summary.entries.size)
        assertEquals(3000.0, summary.totalJpy, 0.01)
        assertEquals(150.0, summary.totalCny, 0.01)
        assertEquals("宠物", summary.categories[0].category)
        assertEquals("餐饮", summary.categories[1].category)
        assertEquals(1.0f, summary.categories.sumOf { it.ratio.toDouble() }.toFloat(), 0.01f)
    }

    @Test
    fun feedBuilder_filtersSixDimensionsAndSortsOpenTodosFirst() {
        val quick = listOf(
            QuickEntry(
                id = "t_done",
                kind = QuickEntryKind.TODO,
                domain = "待办",
                title = "已完成任务",
                completedAt = "2026-12-08T05:00:00Z",
                createdAt = "2026-12-08T05:00:00Z",
                updatedAt = "2026-12-08T09:00:00Z",
            ),
            QuickEntry(
                id = "t_open",
                kind = QuickEntryKind.TODO,
                domain = "行政",
                title = "办理住民票",
                createdAt = "2026-12-08T02:00:00Z",
                updatedAt = "2026-12-08T02:00:00Z",
            ),
            QuickEntry(
                id = "exp_1",
                kind = QuickEntryKind.EXPENSE,
                domain = "餐饮",
                title = "罗森买咖啡",
                amount = QuickEntryAmount(value = 350.0, currency = "JPY", category = "餐饮"),
                createdAt = "2026-12-08T03:00:00Z",
                updatedAt = "2026-12-08T03:00:00Z",
            ),
            QuickEntry(
                id = "frag_1",
                kind = QuickEntryKind.FRAGMENT,
                domain = "探店",
                title = "喫茶鹿鸣",
                attributes = mapOf("定休" to "水曜"),
                createdAt = "2026-12-08T04:00:00Z",
                updatedAt = "2026-12-08T04:00:00Z",
            ),
        )
        val records = listOf(
            CaptureRecord(
                id = "vis_1",
                toolType = RecordToolType.VISION,
                title = "水电费账单",
                status = RecordStatus.READY,
                createdAt = "2026-12-08T01:00:00Z",
                updatedAt = "2026-12-08T01:00:00Z",
            ),
            CaptureRecord(
                id = "aud_1",
                toolType = RecordToolType.AUDIO,
                title = "房东电话录音",
                status = RecordStatus.READY,
                createdAt = "2026-12-08T01:30:00Z",
                updatedAt = "2026-12-08T01:30:00Z",
            ),
        )

        assertEquals(6, OmnibookFeedBuilder.buildFeed(quick, records, OmnibookFilter.ALL, "").size)

        val todos = OmnibookFeedBuilder.buildFeed(quick, records, OmnibookFilter.TODO, "")
        assertEquals(2, todos.size)
        assertEquals("t_open", (todos[0] as OmnibookFeedItem.Quick).entry.id)
        assertEquals("t_done", (todos[1] as OmnibookFeedItem.Quick).entry.id)

        val notes = OmnibookFeedBuilder.buildFeed(quick, records, OmnibookFilter.NOTE, "水曜")
        assertEquals(1, notes.size)
        assertEquals("frag_1", (notes[0] as OmnibookFeedItem.Quick).entry.id)

        assertEquals(1, OmnibookFeedBuilder.buildFeed(quick, records, OmnibookFilter.VISION, "").size)
        assertEquals(1, OmnibookFeedBuilder.buildFeed(quick, records, OmnibookFilter.AUDIO, "").size)
    }

    @Test
    fun lensQuickNoteAmountParser_extractsJpyAndCnyWithCategory() {
        val jpy = dev.yorozuya.app.tools.lens.ScreenTranslationEngine.parseQuickNoteAmount(
            rawAmountHint = "¥1,280円",
            tags = listOf("餐饮", "探店"),
            jpyToCnyRate = 0.05,
        )
        assertNotNull(jpy)
        assertEquals(1280.0, jpy!!.value, 0.01)
        assertEquals("JPY", jpy.currency)
        assertEquals("餐饮", jpy.category)

        val cny = dev.yorozuya.app.tools.lens.ScreenTranslationEngine.parseQuickNoteAmount(
            rawAmountHint = "68.5元",
            tags = listOf("宠物"),
            jpyToCnyRate = 0.05,
        )
        assertNotNull(cny)
        assertEquals(68.5, cny!!.value, 0.01)
        assertEquals("CNY", cny.currency)
        assertEquals("宠物", cny.category)
        assertEquals(1370.0, cny.jpyEquivalent ?: 0.0, 0.1)
    }
}
