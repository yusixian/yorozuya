package dev.yorozuya.app.tools.ask

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yorozuya.app.core.places.PlaceFieldTier
import dev.yorozuya.app.core.places.PlaceRepository
import dev.yorozuya.app.core.places.PlaceSummary
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.tools.pocket.AddressProfile
import dev.yorozuya.app.ui.components.PlaceDetailDialog
import dev.yorozuya.app.ui.components.PlaceSummaryCard
import dev.yorozuya.app.ui.components.YorozuyaChoiceChip
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaSwitch
import dev.yorozuya.app.ui.components.YorozuyaTextField
import kotlinx.coroutines.launch

private data class QuickCategory(
    val label: String,
    val queryKeyword: String,
    val openNowDefault: Boolean = true,
)

/**
 * 在日急用寻店面板：
 * - 基于 Google Places (New) 实时筛选「现在还开着」的药局 / 夜间诊所 / 邮局 / 便利店 / 24h 洗衣
 * - 默认优先结合地址卡里的「家 / 当前城市」区域关键词
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NearbyPlacesToolPane(
    placeRepository: PlaceRepository,
    addressProfiles: List<AddressProfile>,
    modifier: Modifier = Modifier,
) {
    val palette = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    val categories = remember {
        listOf(
            QuickCategory("药局 / 药品", "薬局 ドラッグストア", true),
            QuickCategory("夜间诊所 / 医院", "クリニック 病院", true),
            QuickCategory("邮局窗口", "郵便局", true),
            QuickCategory("24h 投币洗衣", "コインランドリー", true),
            QuickCategory("区役所 / 行政窗口", "区役所 市役所", false),
            QuickCategory("深夜食堂 / 拉面", "ラーメン 居酒屋", true),
        )
    }

    val anchorArea = remember(addressProfiles) {
        val self = addressProfiles.firstOrNull { it.isSelf } ?: addressProfiles.firstOrNull()
        listOf(self?.card?.addressJa, self?.card?.buildingJa)
            .firstOrNull { !it.isNullOrBlank() }
            .orEmpty()
    }

    var queryText by remember { mutableStateOf(if (anchorArea.isNotBlank()) "$anchorArea 薬局" else "東京駅 薬局") }
    var openNowOnly by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<PlaceSummary>>(emptyList()) }
    var inspectingPlace by remember { mutableStateOf<PlaceSummary?>(null) }

    fun runSearch(customQuery: String? = null, customOpenNow: Boolean = openNowOnly) {
        val q = (customQuery ?: queryText).trim()
        if (q.isEmpty() || loading) return
        scope.launch {
            loading = true
            statusText = null
            val outcome = placeRepository.searchText(
                query = q,
                openNow = if (customOpenNow) true else null,
                scene = "pocket_nearby",
                forceTier = if (customOpenNow) PlaceFieldTier.ENTERPRISE else null,
            )
            results = outcome.places
            statusText = when {
                outcome.places.isEmpty() -> outcome.fallbackReason ?: "未找到符合条件的门店，可尝试关闭「仅看营业中」或扩大范围"
                outcome.fromCache -> "命中本地缓存 · 共 ${outcome.places.size} 处（0 API 消耗）"
                outcome.usedSource == "google_places_new" -> "Google Places 实况 · 共 ${outcome.places.size} 处"
                else -> outcome.fallbackReason ?: "OSM 免费底座 · 共 ${outcome.places.size} 处"
            }
            loading = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.detailCanvas)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.cardSurface,
            border = BorderStroke(1.dp, palette.hairline),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "在日急用寻店（Google Places 实况）",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "仅看营业中",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        YorozuyaSwitch(
                            checked = openNowOnly,
                            onCheckedChange = { openNowOnly = it },
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    categories.forEach { cat ->
                        val fullQ = if (anchorArea.isNotBlank()) "$anchorArea ${cat.queryKeyword}" else cat.queryKeyword
                        YorozuyaChoiceChip(
                            label = cat.label,
                            selected = queryText == fullQ,
                            onClick = {
                                queryText = fullQ
                                openNowOnly = cat.openNowDefault
                                runSearch(fullQ, cat.openNowDefault)
                            },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    YorozuyaTextField(
                        value = queryText,
                        onValueChange = { queryText = it },
                        placeholder = "输入区域 + 店名/类目，如：池袋 药局",
                        modifier = Modifier.weight(1f),
                    )
                    YorozuyaIvoryButton(
                        text = if (loading) "检索中" else "检索",
                        onClick = { runSearch() },
                        enabled = !loading && queryText.isNotBlank(),
                        icon = Icons.Outlined.Search,
                        height = 40.dp,
                    )
                }

                statusText?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(results, key = { it.placeId }) { place ->
                PlaceSummaryCard(
                    place = place,
                    onOpenDetails = { inspectingPlace = it },
                )
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }

    inspectingPlace?.let { p ->
        PlaceDetailDialog(
            initialPlace = p,
            placeRepository = placeRepository,
            onDismiss = { inspectingPlace = null },
        )
    }
}
