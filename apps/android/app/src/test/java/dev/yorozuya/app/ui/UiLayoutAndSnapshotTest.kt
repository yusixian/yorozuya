package dev.yorozuya.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import dev.yorozuya.app.core.data.db.RequestLogEntity
import dev.yorozuya.app.core.theme.YorozuyaTheme
import dev.yorozuya.app.core.translate.OfflinePackStatus
import dev.yorozuya.app.tools.lens.LensOcrEngineType
import dev.yorozuya.app.tools.lens.LensSettingsBlocks
import dev.yorozuya.app.tools.lens.OcrModelInstallState
import dev.yorozuya.app.tools.lens.QuickSettingsOverlay
import dev.yorozuya.app.tools.lens.ScreenLensConfig
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.settings.AiUsagePanel
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 多视口 UI 布局防炸断言与 Roborazzi 像素级截图回归测试：
 * - 无需真机/模拟器，纯 JVM 运行；
 * - 覆盖折叠屏窄分栏（防徽章竖排折断）、横屏矮屏弹窗（防底部按钮裁切）与暗/亮双主题。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class UiLayoutAndSnapshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    // 允许 macOS（本地录制）与 Ubuntu Linux（CI 校验）间 <= 2.5% 的字体亚像素抗锯齿微差，
    // 同时对任何真实布局错位、裁切、颜色/组件回归保持强拦截。
    private val crossPlatformOptions = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.025f),
    )

    @Test
    @Config(qualifiers = "w340dp-h780dp-xhdpi")
    fun foldableNarrowPane_ocrEngineCard_badgesStaySingleLine_dark() {
        composeRule.setContent {
            YorozuyaTheme(darkTheme = true) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                ) {
                    LensSettingsBlocks(
                        config = ScreenLensConfig(ocrEngineType = LensOcrEngineType.PADDLE_PP_OCR_V5),
                        packStatus = OfflinePackStatus(),
                        providers = emptyList(),
                        editingModel = "",
                        cacheCount = 12,
                        onEditingModelChange = {},
                        onSaveModel = {},
                        onOpenModelPicker = {},
                        onUpdateConfig = {},
                        onDownloadPack = {},
                        onDeletePack = {},
                        onClearCache = {},
                        ocrModelState = OcrModelInstallState.NotInstalled,
                    )
                }
            }
        }

        val recommendNode = composeRule.onNodeWithText("推荐", useUnmergedTree = true).assertIsDisplayed()
        val freeNode = composeRule.onNodeWithText("免下载", useUnmergedTree = true).assertIsDisplayed()

        // 强制断言徽章文本自身为单行，杜绝窄栏下被挤成竖排多行
        val recHeight = recommendNode.getUnclippedBoundsInRoot().height
        val freeHeight = freeNode.getUnclippedBoundsInRoot().height
        assertTrue("「推荐」徽章高度异常($recHeight)，疑似发生竖排折行", recHeight <= 28.dp)
        assertTrue("「免下载」徽章高度异常($freeHeight)，疑似发生竖排折行", freeHeight <= 28.dp)

        composeRule.onRoot().captureRoboImage(roborazziOptions = crossPlatformOptions)
    }

    @Test
    @Config(qualifiers = "w340dp-h780dp-xhdpi")
    fun foldableNarrowPane_ocrEngineCard_lightTheme() {
        composeRule.setContent {
            YorozuyaTheme(darkTheme = false) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                ) {
                    LensSettingsBlocks(
                        config = ScreenLensConfig(ocrEngineType = LensOcrEngineType.PADDLE_PP_OCR_V5),
                        packStatus = OfflinePackStatus(),
                        providers = emptyList(),
                        editingModel = "",
                        cacheCount = 4,
                        onEditingModelChange = {},
                        onSaveModel = {},
                        onOpenModelPicker = {},
                        onUpdateConfig = {},
                        onDownloadPack = {},
                        onDeletePack = {},
                        onClearCache = {},
                        ocrModelState = OcrModelInstallState.Downloading(
                            progress = 0.62f,
                            downloadedBytes = 11_400_000L,
                            totalBytes = 18_400_000L,
                            stepLabel = "2/3 多语种识别模型",
                        ),
                    )
                }
            }
        }

        composeRule.onNodeWithText("取消").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage(roborazziOptions = crossPlatformOptions)
    }

    @Test
    @Config(qualifiers = "w760dp-h360dp-xhdpi")
    fun landscapeCompactHeight_dialogActionButtonsStayVisibleAndClickable() {
        var confirmed = false
        composeRule.setContent {
            YorozuyaTheme(darkTheme = true) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    YorozuyaDialog(
                        title = "横屏矮屏弹窗验收",
                        subtitle = "确保内容很长时底部操作按钮始终可见且可点击",
                        onDismissRequest = {},
                        actions = {
                            YorozuyaGhostButton(text = "取消", onClick = {})
                            YorozuyaIvoryButton(text = "确认保存", onClick = { confirmed = true })
                        },
                    ) {
                        repeat(12) { idx ->
                            Text(
                                text = "模拟长表单说明行 ${idx + 1}：检验滚动区与固定底栏在 360dp 矮屏下的表现。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithText("取消").assertIsDisplayed()
        composeRule.onNodeWithText("确认保存").assertIsDisplayed().performClick()
        assertTrue("横屏矮屏下弹窗确认按钮未能响应点击", confirmed)

        composeRule.onRoot().captureRoboImage(roborazziOptions = crossPlatformOptions)
    }

    @Test
    @Config(qualifiers = "w390dp-h844dp-xhdpi")
    fun phonePortrait_quickSettingsOverlay_engineSwitchAndDownloadInteraction() {
        var downloadTriggered = false
        composeRule.setContent {
            YorozuyaTheme(darkTheme = true) {
                var cfg by remember { mutableStateOf(ScreenLensConfig()) }
                QuickSettingsOverlay(
                    config = cfg,
                    packStatus = OfflinePackStatus(),
                    ocrModelState = OcrModelInstallState.NotInstalled,
                    cacheCount = 8,
                    onUpdateConfig = { transform -> cfg = transform(cfg) },
                    onDownloadPaddleOcr = { downloadTriggered = true },
                    onDownloadOfflinePacks = {},
                    onClearCache = {},
                    onOpenFullHub = {},
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("高精度 (PP-OCRv5)").assertIsDisplayed()
        composeRule.onNodeWithText("内置轻量 (ML Kit)").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("下载").assertIsDisplayed().performClick()
        assertTrue("快捷设置中点击 PP-OCRv5 下载未触发回调", downloadTriggered)

        composeRule.onRoot().captureRoboImage(roborazziOptions = crossPlatformOptions)
    }

    @Test
    @Config(qualifiers = "w390dp-h844dp-xhdpi")
    fun phonePortrait_aiUsagePanel_calendarAndKpiLayout_dark() {
        val sampleLogs = listOf(
            RequestLogEntity(
                id = "u1",
                providerName = "家庭共享 Gemini",
                protocol = "gemini_native",
                operation = "chat_stream",
                endpoint = "https://example.invalid/v1beta/models/gemini-2.5-flash:streamGenerateContent",
                model = "gemini-2.5-flash",
                httpStatus = 200,
                success = true,
                latencyMs = 1600L,
                inputTokens = 160_000,
                outputTokens = 24_000,
                requestSummary = "promptChars=240",
                responseSummary = "ok",
                createdAt = "2026-12-06T08:30:00Z",
                source = "cloud",
                cloudProfileId = "cloud-1",
                scene = "vision",
                estimatedCostMicroUsd = 108_000L,
            ),
            RequestLogEntity(
                id = "u2",
                providerName = "自配 OpenAI",
                protocol = "openai_compatible",
                operation = "chat_stream",
                endpoint = "https://example.invalid/v1/chat/completions",
                model = "gpt-4o-mini",
                httpStatus = 200,
                success = true,
                latencyMs = 1100L,
                inputTokens = 52_000,
                outputTokens = 8_000,
                requestSummary = "promptChars=180",
                responseSummary = "ok",
                createdAt = "2026-12-04T04:10:00Z",
                source = "local",
                cloudProfileId = null,
                scene = "pocket_fill",
                estimatedCostMicroUsd = 12_600L,
            ),
        )

        composeRule.setContent {
            YorozuyaTheme(darkTheme = true) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                ) {
                    AiUsagePanel(
                        requestLogs = sampleLogs,
                        onInspectLog = {},
                        onClearLogs = {},
                        today = LocalDate.of(2026, 12, 6),
                        initialMonth = YearMonth.of(2026, 12),
                    )
                }
            }
        }

        composeRule.onNodeWithText("估算花费").assertIsDisplayed()
        composeRule.onNodeWithText("2026 年 12 月").assertIsDisplayed()
        val cloudBadgeHeight = composeRule.onNodeWithText("云端", useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot().height
        assertTrue("「云端」标签高度异常($cloudBadgeHeight)，疑似发生折行", cloudBadgeHeight <= 24.dp)

        composeRule.onRoot().captureRoboImage(roborazziOptions = crossPlatformOptions)
    }
}
