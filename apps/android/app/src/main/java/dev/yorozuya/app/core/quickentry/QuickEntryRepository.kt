package dev.yorozuya.app.core.quickentry

import dev.yorozuya.app.core.data.db.QuickEntryDao
import dev.yorozuya.app.core.data.db.QuickEntryEntity
import dev.yorozuya.app.core.places.PlaceSummary
import dev.yorozuya.app.core.spec.SpecAssetLoader
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 全量 AI 万事记本地仓储（Room Local-First + 软删除 + 月度账本汇总 + 外部 API 扩展槽分发）。
 */
class QuickEntryRepository(
    private val dao: QuickEntryDao,
    private val json: Json = SpecAssetLoader.DefaultSpecJson,
) {
    private val externalExtensions = CopyOnWriteArrayList<QuickEntryExternalExtension>()

    fun registerExternalExtension(extension: QuickEntryExternalExtension) {
        externalExtensions.removeAll { it.slot == extension.slot }
        externalExtensions.add(extension)
    }

    fun registeredExternalSlots(): List<QuickEntryExternalSlot> =
        externalExtensions.map { it.slot }

    fun observeActiveEntries(): Flow<List<QuickEntry>> =
        dao.observeAllActive().map { list -> list.map(::toDomain) }

    fun observeDeletedEntries(): Flow<List<QuickEntry>> =
        dao.observeAllDeleted().map { list -> list.map(::toDomain) }

    suspend fun getActiveEntriesOnce(): List<QuickEntry> =
        dao.getAllActive().map(::toDomain)

    suspend fun getById(id: String): QuickEntry? =
        dao.getById(id)?.let(::toDomain)

    suspend fun saveEntry(entry: QuickEntry): QuickEntry {
        val now = TimeUtil.nowIsoUtc()
        val normalized = entry.copy(
            id = entry.id.ifBlank { UuidV7.generate() },
            createdAt = entry.createdAt.ifBlank { now },
            updatedAt = now,
        )
        dao.upsert(toEntity(normalized))
        externalExtensions.forEach { ext ->
            runCatching { ext.onEntriesSaved(listOf(normalized)) }
        }
        return normalized
    }

    suspend fun saveEntries(entries: List<QuickEntry>): List<QuickEntry> {
        if (entries.isEmpty()) return emptyList()
        val now = TimeUtil.nowIsoUtc()
        val normalized = entries.map { entry ->
            entry.copy(
                id = entry.id.ifBlank { UuidV7.generate() },
                createdAt = entry.createdAt.ifBlank { now },
                updatedAt = now,
            )
        }
        dao.upsertAll(normalized.map(::toEntity))
        externalExtensions.forEach { ext ->
            runCatching { ext.onEntriesSaved(normalized) }
        }
        return normalized
    }

    suspend fun saveDrafts(
        drafts: List<QuickEntryDraftCard>,
        jpyToCnyRate: Double,
        sourceRef: QuickEntrySourceRef = QuickEntrySourceRef(QuickEntrySourceType.QUICK),
    ): List<QuickEntry> {
        val now = TimeUtil.nowIsoUtc()
        val selected = drafts.filter { it.selected && it.title.isNotBlank() }
        if (selected.isEmpty()) return emptyList()
        val safeRate = jpyToCnyRate.coerceIn(0.005, 1.0)
        val entries = selected.map { draft ->
            val amount = draft.amountValue?.takeIf { it > 0.0 }?.let { v ->
                val cur = if (draft.amountCurrency.equals("CNY", ignoreCase = true)) "CNY" else "JPY"
                val jpyEq = if (cur == "CNY") v / safeRate else v
                QuickEntryAmount(
                    value = v,
                    currency = cur,
                    category = draft.expenseCategory.ifBlank { "其他" },
                    jpyEquivalent = jpyEq,
                )
            }
            val placeRef = draft.placeQuery?.trim()?.takeIf { it.isNotEmpty() }?.let { q ->
                QuickEntryPlaceRef(name = q)
            }
            QuickEntry(
                id = UuidV7.generate(),
                kind = draft.kind,
                domain = draft.domain.ifBlank { "日常" },
                title = draft.title.trim(),
                body = draft.body.trim(),
                attributes = draft.attributes,
                amount = amount,
                dueAt = draft.dueAt?.trim()?.takeIf { it.isNotEmpty() },
                completedAt = null,
                placeRef = placeRef,
                sourceRef = sourceRef,
                checklist = emptyList(),
                externalLinks = emptyMap(),
                createdAt = now,
                updatedAt = now,
            )
        }
        return saveEntries(entries)
    }

    suspend fun toggleTodoCompleted(entryId: String): QuickEntry? {
        val existing = getById(entryId) ?: return null
        val now = TimeUtil.nowIsoUtc()
        val nextCompleted = if (existing.isCompleted) null else now
        dao.updateCompletedAt(entryId, nextCompleted, now)
        val updated = existing.copy(completedAt = nextCompleted, updatedAt = now)
        externalExtensions.forEach { ext ->
            runCatching { ext.onEntryCompletedChanged(updated) }
        }
        return updated
    }

    suspend fun toggleChecklistItem(entryId: String, itemId: String): QuickEntry? {
        val existing = getById(entryId) ?: return null
        val nextList = existing.checklist.map { item ->
            if (item.id == itemId) item.copy(done = !item.done) else item
        }
        return saveEntry(existing.copy(checklist = nextList))
    }

    suspend fun attachPlace(entryId: String, place: PlaceSummary): QuickEntry? {
        val existing = getById(entryId) ?: return null
        return saveEntry(existing.copy(placeRef = QuickEntryPlaceRef.fromPlaceSummary(place)))
    }

    suspend fun softDelete(entryId: String) {
        dao.softDelete(entryId, TimeUtil.nowIsoUtc())
    }

    suspend fun restore(entryId: String) {
        dao.restore(entryId, TimeUtil.nowIsoUtc())
    }

    private fun toEntity(entry: QuickEntry): QuickEntryEntity = QuickEntryEntity(
        id = entry.id,
        kind = kindToDb(entry.kind),
        domain = entry.domain,
        title = entry.title,
        body = entry.body,
        attributesJson = json.encodeToString(entry.attributes),
        amountValue = entry.amount?.value,
        amountCurrency = entry.amount?.currency,
        amountCategory = entry.amount?.category,
        amountJpyEquivalent = entry.amount?.jpyEquivalent,
        dueAt = entry.dueAt,
        completedAt = entry.completedAt,
        placeRefJson = entry.placeRef?.let { json.encodeToString(it) },
        sourceType = entry.sourceRef?.sourceType?.let(::sourceTypeToDb),
        sourceRecordId = entry.sourceRef?.recordId,
        sourceMediaPath = entry.sourceRef?.mediaRelativePath,
        sourceSha256 = entry.sourceRef?.sha256,
        checklistJson = json.encodeToString(entry.checklist),
        externalLinksJson = json.encodeToString(entry.externalLinks),
        createdAt = entry.createdAt,
        updatedAt = entry.updatedAt,
        deletedAt = entry.deletedAt,
    )

    private fun toDomain(entity: QuickEntryEntity): QuickEntry {
        val attrs = runCatching {
            json.decodeFromString<Map<String, String>>(entity.attributesJson)
        }.getOrDefault(emptyMap())
        val checklist = runCatching {
            json.decodeFromString<List<QuickEntryChecklistItem>>(entity.checklistJson)
        }.getOrDefault(emptyList())
        val extLinks = runCatching {
            json.decodeFromString<Map<String, String>>(entity.externalLinksJson)
        }.getOrDefault(emptyMap())
        val placeRef = entity.placeRefJson?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { json.decodeFromString<QuickEntryPlaceRef>(raw) }.getOrNull()
        }
        val amount = entity.amountValue?.let { v ->
            QuickEntryAmount(
                value = v,
                currency = entity.amountCurrency?.ifBlank { "JPY" } ?: "JPY",
                category = entity.amountCategory?.ifBlank { "其他" } ?: "其他",
                jpyEquivalent = entity.amountJpyEquivalent,
            )
        }
        val sourceRef = entity.sourceType?.let { st ->
            QuickEntrySourceRef(
                sourceType = sourceTypeFromDb(st),
                recordId = entity.sourceRecordId,
                mediaRelativePath = entity.sourceMediaPath,
                sha256 = entity.sourceSha256,
            )
        }
        return QuickEntry(
            id = entity.id,
            kind = kindFromDb(entity.kind),
            domain = entity.domain,
            title = entity.title,
            body = entity.body,
            attributes = attrs,
            amount = amount,
            dueAt = entity.dueAt,
            completedAt = entity.completedAt,
            placeRef = placeRef,
            sourceRef = sourceRef,
            checklist = checklist,
            externalLinks = extLinks,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
            deletedAt = entity.deletedAt,
        )
    }

    companion object {
        private fun kindToDb(kind: QuickEntryKind): String = when (kind) {
            QuickEntryKind.TODO -> "todo"
            QuickEntryKind.EXPENSE -> "expense"
            QuickEntryKind.NOTE -> "note"
            QuickEntryKind.FRAGMENT -> "fragment"
        }

        private fun kindFromDb(raw: String): QuickEntryKind = when (raw.lowercase()) {
            "todo" -> QuickEntryKind.TODO
            "expense" -> QuickEntryKind.EXPENSE
            "note" -> QuickEntryKind.NOTE
            else -> QuickEntryKind.FRAGMENT
        }

        private fun sourceTypeToDb(type: QuickEntrySourceType): String = when (type) {
            QuickEntrySourceType.QUICK -> "quick"
            QuickEntrySourceType.VISION -> "vision"
            QuickEntrySourceType.AUDIO -> "audio"
            QuickEntrySourceType.LENS -> "lens"
            QuickEntrySourceType.F2F -> "f2f"
        }

        private fun sourceTypeFromDb(raw: String): QuickEntrySourceType = when (raw.lowercase()) {
            "vision" -> QuickEntrySourceType.VISION
            "audio" -> QuickEntrySourceType.AUDIO
            "lens" -> QuickEntrySourceType.LENS
            "f2f" -> QuickEntrySourceType.F2F
            else -> QuickEntrySourceType.QUICK
        }

        /**
         * 纯函数：计算指定年月的轻量生活账本统计（支持 JPY / CNY 自动换算）。
         */
        fun computeMonthlyLedger(
            entries: List<QuickEntry>,
            year: Int,
            month: Int,
            jpyToCnyRate: Double,
            zoneId: ZoneId = ZoneId.systemDefault(),
        ): MonthlyLedgerSummary {
            val safeRate = jpyToCnyRate.coerceIn(0.005, 1.0)
            val monthExpenses = entries.filter { entry ->
                entry.deletedAt == null &&
                    entry.kind == QuickEntryKind.EXPENSE &&
                    entry.amount != null &&
                    matchesYearMonth(entry.createdAt, year, month, zoneId)
            }
            val totalJpy = monthExpenses.sumOf { it.amount!!.resolvedJpy(safeRate) }
            val totalCny = totalJpy * safeRate

            val grouped = monthExpenses
                .groupBy { it.amount?.category?.ifBlank { "其他" } ?: "其他" }
                .map { (cat, list) ->
                    val catJpy = list.sumOf { it.amount!!.resolvedJpy(safeRate) }
                    CategoryLedgerBreakdown(
                        category = cat,
                        totalJpy = catJpy,
                        totalCny = catJpy * safeRate,
                        count = list.size,
                        ratio = if (totalJpy > 0.0) (catJpy / totalJpy).toFloat() else 0f,
                    )
                }
                .sortedByDescending { it.totalJpy }

            return MonthlyLedgerSummary(
                year = year,
                month = month,
                totalJpy = totalJpy,
                totalCny = totalCny,
                jpyToCnyRate = safeRate,
                categories = grouped,
                entries = monthExpenses,
            )
        }

        private fun matchesYearMonth(iso: String, year: Int, month: Int, zoneId: ZoneId): Boolean {
            val instant = runCatching { Instant.parse(iso) }.getOrNull() ?: return true
            val zdt = ZonedDateTime.ofInstant(instant, zoneId)
            return zdt.year == year && zdt.monthValue == month
        }
    }
}
