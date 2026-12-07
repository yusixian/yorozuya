package dev.yorozuya.app.tools.ask

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.LocationOn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yorozuya.app.core.places.DeviceFix
import dev.yorozuya.app.core.places.DeviceLocationHelper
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
    val includedTypes: List<String>,
    val openNowDefault: Boolean = true,
)

/**
 * 在日急用寻店面板：
 * - 支持「按当前 GPS 位置（places:searchNearby）」与「按地址卡 / 手输区域（places:searchText）」双模式
 * - 支持 Google Places (New) 实时筛选「现在还开着」的药局 / 夜间诊所 / 邮局 / 24h 洗衣
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NearbyPlacesToolPane(
    placeRepository: PlaceRepository,
    addressProfiles: List<AddressProfile>,
    modifier: Modifier = Modifier,
) {
    val palette = LocalYorozuyaColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val categories = remember {
        listOf(
            QuickCategory("药局 / 药品", "薬局 ドラッグストア", listOf("pharmacy", "drugstore"), true),
            QuickCategory("夜间诊所 / 医院", "クリニック 病院", listOf("hospital", "doctor"), true),
            QuickCategory("邮局窗口", "郵便局", listOf("post_office"), true),
            QuickCategory("24h 投币洗衣", "コインランドリー", listOf("laundry"), true),
            QuickCategory("区役所 / 行政", "区役所 市役所", listOf("local_government_office"), false),
            QuickCategory("深夜食堂 / 拉面", "ラーメン 居酒屋", listOf("restaurant"), true),
        )
    }

    val anchorArea = remember(addressProfiles) {
        val self = addressProfiles.firstOrNull { it.isSelf } ?: addressProfiles.firstOrNull()
        listOf(self?.card?.addressJa, self?.card?.buildingJa)
            .firstOrNull { !it.isNullOrBlank() }
            .orEmpty()
    }

    var useCurrentLocation by remember { mutableStateOf(DeviceLocationHelper.hasLocationPermission(context)) }
    var currentFix by remember { mutableStateOf<DeviceFix?>(null) }
    var selectedCategory by remember { mutableStateOf<QuickCategory?>(categories.first()) }
    var queryText by remember { mutableStateOf(if (anchorArea.isNotBlank()) "$anchorArea 薬局" else "東京駅 薬局") }
    var openNowOnly by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<PlaceSummary>>(emptyList()) }
    var inspectingPlace by remember { mutableStateOf<PlaceSummary?>(null) }

    fun executeSearch(
        category: QuickCategory? = selectedCategory,
        customQuery: String? = null,
        customOpenNow: Boolean = openNowOnly,
        preferGps: Boolean = useCurrentLocation,
    ) {
        if (loading) return
        scope.launch {
            loading = true
            statusText = null

            var activeFix = currentFix
            if (preferGps) {
                statusText = "正在获取当前定位…"
                activeFix = DeviceLocationHelper.getCurrentFix(context)
                currentFix = activeFix
            }

            val outcome = if (preferGps && activeFix != null && category != null && customQuery == null) {
                placeRepository.searchNearby(
                    lat = activeFix.latitude,
                    lng = activeFix.longitude,
                    includedTypes = category.includedTypes,
                    openNow = customOpenNow,
                    radiusMeters = 1800.0,
                    scene = "pocket_nearby_gps",
                )
            } else {
                val q = (customQuery ?: queryText).trim()
                if (q.isEmpty()) {
                    loading = false
                    return@launch
                }
                placeRepository.searchText(
                    query = q,
                    nearLat = if (preferGps) activeFix?.latitude else null,
                    nearLng = if (preferGps) activeFix?.longitude else null,
                    openNow = if (customOpenNow) true else null,
                    scene = "pocket_nearby",
                    forceTier = if (customOpenNow) PlaceFieldTier.ENTERPRISE else null,
                )
            }

            results = outcome.places
            val modeTag = if (preferGps && activeFix != null) "当前位置周边 1.8km" else "区域关键词"
            statusText = when {
                preferGps && activeFix == null -> "未能获取手机定位，已改用区域检索 · 共 ${outcome.places.size} 处"
                outcome.places.isEmpty() -> outcome.fallbackReason ?: "[$modeTag] 未找到符合条件的门店，可关闭「仅看营业中」再试"
                outcome.fromCache -> "[$modeTag] 命中本地缓存 · 共 ${outcome.places.size} 处（0 API 消耗）"
                outcome.usedSource == "google_places_new" -> "[$modeTag] Google Places 实况 · 共 ${outcome.places.size} 处"
                else -> outcome.fallbackReason ?: "[$modeTag] OSM 免费底座 · 共 ${outcome.places.size} 处"
            }
            loading = false
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        val ok = granted[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            granted[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (ok) {
            useCurrentLocation = true
            executeSearch(preferGps = true)
        } else {
            useCurrentLocation = false
            Toast.makeText(context, "未授予位置权限，将按地址卡或手输区域检索", Toast.LENGTH_SHORT).show()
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

                // 定位来源切换
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    YorozuyaChoiceChip(
                        label = if (currentFix != null) "📍 当前位置 (${String.format("%.3f, %.3f", currentFix!!.latitude, currentFix!!.longitude)})" else "📍 按当前位置寻店",
                        selected = useCurrentLocation,
                        onClick = {
                            if (DeviceLocationHelper.hasLocationPermission(context)) {
                                useCurrentLocation = true
                                executeSearch(preferGps = true)
                            } else {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                    ),
                                )
                            }
                        },
                    )
                    YorozuyaChoiceChip(
                        label = if (anchorArea.isNotBlank()) "🏠 按地址卡 (${anchorArea.take(10)})" else "🔤 按手输区域",
                        selected = !useCurrentLocation,
                        onClick = {
                            useCurrentLocation = false
                            executeSearch(preferGps = false)
                        },
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    categories.forEach { cat ->
                        val fullQ = if (anchorArea.isNotBlank()) "$anchorArea ${cat.queryKeyword}" else cat.queryKeyword
                        YorozuyaChoiceChip(
                            label = cat.label,
                            selected = selectedCategory == cat,
                            onClick = {
                                selectedCategory = cat
                                queryText = fullQ
                                openNowOnly = cat.openNowDefault
                                executeSearch(category = cat, customQuery = null, customOpenNow = cat.openNowDefault)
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
                        onValueChange = {
                            queryText = it
                            selectedCategory = null
                        },
                        placeholder = if (useCurrentLocation) "输入想在当前位置附近找的店名或类目…" else "输入区域 + 店名/类目，如：池袋 药局",
                        modifier = Modifier.weight(1f),
                    )
                    YorozuyaIvoryButton(
                        text = if (loading) "检索中" else "检索",
                        onClick = { executeSearch(category = selectedCategory, customQuery = queryText.takeIf { selectedCategory == null }) },
                        enabled = !loading && (useCurrentLocation || queryText.isNotBlank()),
                        icon = if (useCurrentLocation) Icons.Outlined.LocationOn else Icons.Outlined.Search,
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
