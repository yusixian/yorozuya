package dev.yorozuya.app.core.quickentry

import androidx.compose.runtime.Immutable
import dev.yorozuya.app.core.places.PlaceSummary
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 对应 packages/spec/schemas/quick-entry.schema.json 的客户端 SSOT 数据模型。
 */
@Serializable
enum class QuickEntryKind(val label: String) {
    @SerialName("todo")
    TODO("待办"),

    @SerialName("expense")
    EXPENSE("记账"),

    @SerialName("note")
    NOTE("笔记"),

    @SerialName("fragment")
    FRAGMENT("碎片"),
}

@Serializable
enum class QuickEntrySourceType {
    @SerialName("quick")
    QUICK,

    @SerialName("vision")
    VISION,

    @SerialName("audio")
    AUDIO,

    @SerialName("lens")
    LENS,

    @SerialName("f2f")
    F2F,
}

@Immutable
@Serializable
data class QuickEntryAmount(
    val value: Double,
    val currency: String = "JPY",
    val category: String = "其他",
    val jpyEquivalent: Double? = null,
) {
    fun resolvedJpy(jpyToCnyRate: Double): Double {
        val safeRate = jpyToCnyRate.coerceIn(0.005, 1.0)
        return jpyEquivalent ?: if (currency.equals("CNY", ignoreCase = true)) {
            value / safeRate
        } else {
            value
        }
    }

    fun resolvedCny(jpyToCnyRate: Double): Double {
        val safeRate = jpyToCnyRate.coerceIn(0.005, 1.0)
        return if (currency.equals("CNY", ignoreCase = true)) {
            value
        } else {
            resolvedJpy(safeRate) * safeRate
        }
    }
}

@Immutable
@Serializable
data class QuickEntryPlaceRef(
    val placeId: String? = null,
    val name: String,
    val address: String = "",
    val phoneNumber: String? = null,
    val rating: Double? = null,
    val userRatingCount: Int? = null,
    val openNow: Boolean? = null,
    val weekdayDescriptions: List<String> = emptyList(),
    val latitude: Double? = null,
    val longitude: Double? = null,
    val googleMapsUri: String? = null,
) {
    fun toPlaceSummary(): PlaceSummary = PlaceSummary(
        placeId = placeId ?: "quick_${name.hashCode()}",
        name = name,
        address = address,
        latitude = latitude,
        longitude = longitude,
        rating = rating,
        userRatingCount = userRatingCount,
        openNow = openNow,
        phoneNumber = phoneNumber,
        weekdayDescriptions = weekdayDescriptions,
    )

    companion object {
        fun fromPlaceSummary(place: PlaceSummary): QuickEntryPlaceRef = QuickEntryPlaceRef(
            placeId = place.placeId,
            name = place.name,
            address = place.address,
            phoneNumber = place.phoneNumber,
            rating = place.rating,
            userRatingCount = place.userRatingCount,
            openNow = place.openNow,
            weekdayDescriptions = place.weekdayDescriptions,
            latitude = place.latitude,
            longitude = place.longitude,
        )
    }
}

@Immutable
@Serializable
data class QuickEntrySourceRef(
    val sourceType: QuickEntrySourceType = QuickEntrySourceType.QUICK,
    val recordId: String? = null,
    val mediaRelativePath: String? = null,
    val sha256: String? = null,
)

@Immutable
@Serializable
data class QuickEntryChecklistItem(
    val id: String,
    val text: String,
    val done: Boolean = false,
)

@Immutable
@Serializable
data class QuickEntry(
    val id: String,
    val kind: QuickEntryKind,
    val domain: String = "日常",
    val title: String,
    val body: String = "",
    val attributes: Map<String, String> = emptyMap(),
    val amount: QuickEntryAmount? = null,
    val dueAt: String? = null,
    val completedAt: String? = null,
    val placeRef: QuickEntryPlaceRef? = null,
    val sourceRef: QuickEntrySourceRef? = null,
    val checklist: List<QuickEntryChecklistItem> = emptyList(),
    val externalLinks: Map<String, String> = emptyMap(),
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
) {
    val isCompleted: Boolean get() = !completedAt.isNullOrBlank()
}

/**
 * AI 速记流式拆解预览卡（用户勾选、微调后确认写入本地 Room）。
 */
@Immutable
data class QuickEntryDraftCard(
    val id: String,
    val selected: Boolean = true,
    val kind: QuickEntryKind,
    val domain: String = "日常",
    val title: String,
    val body: String = "",
    val attributes: Map<String, String> = emptyMap(),
    val amountValue: Double? = null,
    val amountCurrency: String = "JPY",
    val expenseCategory: String = "其他",
    val dueAt: String? = null,
    val placeQuery: String? = null,
)

@Immutable
data class CategoryLedgerBreakdown(
    val category: String,
    val totalJpy: Double,
    val totalCny: Double,
    val count: Int,
    val ratio: Float,
)

@Immutable
data class MonthlyLedgerSummary(
    val year: Int,
    val month: Int,
    val totalJpy: Double,
    val totalCny: Double,
    val jpyToCnyRate: Double,
    val categories: List<CategoryLedgerBreakdown>,
    val entries: List<QuickEntry>,
)

/**
 * 未来外部 API 扩展槽约定（系统日历、桌面小组件/提醒、Portal/外部笔记同步）。
 */
enum class QuickEntryExternalSlot(val key: String, val label: String) {
    SYSTEM_CALENDAR("system_calendar", "系统日历"),
    WIDGET_REMINDER("widget_reminder", "小组件 / 提醒"),
    PORTAL_SYNC("portal_sync", "Portal 同步"),
}

interface QuickEntryExternalExtension {
    val slot: QuickEntryExternalSlot
    suspend fun onEntriesSaved(entries: List<QuickEntry>): Result<Unit> = Result.success(Unit)
    suspend fun onEntryCompletedChanged(entry: QuickEntry): Result<Unit> = Result.success(Unit)
}
