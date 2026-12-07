package dev.yorozuya.app.tools.pocket

import android.annotation.SuppressLint
import android.net.Uri
import android.view.HapticFeedbackConstants
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.yorozuya.app.core.ai.AiMediaAttachment
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.tools.vision.ImagePreprocessor
import dev.yorozuya.app.ui.components.YorozuyaCard
import dev.yorozuya.app.ui.components.YorozuyaChoiceChip
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaLabeledField
import dev.yorozuya.app.ui.components.YorozuyaMarkdown
import dev.yorozuya.app.ui.components.YorozuyaSectionLabel
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import dev.yorozuya.app.ui.components.YorozuyaSwitch
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

/**
 * 轨道 1：声明式原生表单小工具渲染器（Compose 原生静奢组件 + BYOK 流式输出 + 可选拍照识图）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeclarativeFormToolPane(
    tool: CustomPocketTool,
    configStore: PocketToolConfigStore,
    imagePreprocessor: ImagePreprocessor,
    onStreamAi: suspend (
        systemPrompt: String,
        userPrompt: String,
        attachments: List<AiMediaAttachment>,
        onDelta: (String) -> Unit,
    ) -> Result<String>,
    onSaveToRecords: suspend (title: String, markdown: String) -> Result<String>,
    onShowFullScreen: (FullScreenCardPayload) -> Unit,
    onExportJson: (CustomPocketTool) -> Unit,
    onRequestIterate: (CustomPocketTool, String?) -> Unit,
    onDeleteTool: (String) -> Unit,
    assistRuntime: ToolAssistRuntime? = null,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()
    val spec = tool.formSpec ?: DeclarativeFormSpec(systemPrompt = "你是万事屋生活助手。")

    val values = remember(tool.id, tool.updatedAt) {
        mutableStateMapOf<String, String>().apply {
            spec.fields.forEach { put(it.key, it.defaultValue) }
        }
    }
    // 自动恢复上次填写的表单字段（如常住市区等），避免每次重复输入
    LaunchedEffect(tool.id, tool.updatedAt) {
        val raw = withContext(Dispatchers.IO) { configStore.loadMicroAppState("form_${tool.id}") }
        if (raw.isNotBlank()) {
            runCatching {
                val obj = JSONObject(raw)
                spec.fields.forEach { f ->
                    if (obj.has(f.key)) {
                        val v = obj.optString(f.key, "")
                        if (v.isNotBlank()) values[f.key] = v
                    }
                }
            }
        }
    }
    var pickedImageUri by remember(tool.id) { mutableStateOf<Uri?>(null) }
    var running by remember(tool.id) { mutableStateOf(false) }
    var outputText by remember(tool.id) { mutableStateOf("") }
    var errorMsg by remember(tool.id) { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pickedImageUri = uri
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 工具元信息与操作条
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            YorozuyaGhostButton(
                text = "让 AI 改一版",
                icon = Icons.Outlined.AutoAwesome,
                height = 32.dp,
                onClick = { onRequestIterate(tool, null) },
            )
            YorozuyaGhostButton(
                text = "导出 JSON",
                icon = Icons.Outlined.Code,
                height = 32.dp,
                onClick = { onExportJson(tool) },
            )
            YorozuyaGhostButton(
                text = "删除",
                icon = Icons.Outlined.DeleteOutline,
                height = 32.dp,
                onClick = { confirmDelete = true },
            )
        }

        if (assistRuntime != null && spec.fields.isNotEmpty()) {
            val formFields = spec.fields.map { f ->
                AssistFieldSchema(
                    key = f.key,
                    label = f.label,
                    currentValue = values[f.key].orEmpty(),
                    hint = f.placeholder,
                    options = if (f.type == FormFieldType.SWITCH) listOf("是", "否") else f.options,
                )
            }
            PocketToolAiAssistCard(
                toolTitle = tool.title,
                fields = formFields,
                runtime = assistRuntime,
                placeholder = "一句话描述需求或选一张照片，AI 自动帮你填满下方表单并检查漏项…",
                onApplyPatches = { patches ->
                    patches.forEach { (k, v) -> values[k] = v }
                },
            )
        }

        // 表单字段卡片
        YorozuyaCard(padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                spec.fields.forEach { field ->
                    val current = values[field.key].orEmpty()
                    when (field.type) {
                        FormFieldType.TEXT, FormFieldType.NUMBER -> {
                            YorozuyaLabeledField(
                                label = field.label,
                                value = current,
                                onValueChange = { v ->
                                    values[field.key] = if (field.type == FormFieldType.NUMBER) {
                                        v.filter { it.isDigit() || it == '.' || it == '-' }
                                    } else {
                                        v
                                    }
                                },
                                placeholder = field.placeholder,
                                singleLine = true,
                            )
                        }

                        FormFieldType.MULTILINE -> {
                            YorozuyaLabeledField(
                                label = field.label,
                                value = current,
                                onValueChange = { values[field.key] = it },
                                placeholder = field.placeholder,
                                singleLine = false,
                                minHeight = 82.dp,
                            )
                        }

                        FormFieldType.CHOICE -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = field.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    field.options.forEach { opt ->
                                        YorozuyaChoiceChip(
                                            label = opt,
                                            selected = current == opt,
                                            onClick = { values[field.key] = opt },
                                        )
                                    }
                                }
                            }
                        }

                        FormFieldType.SWITCH -> {
                            val checked = current.equals("true", ignoreCase = true) || current == "是"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(field.label, style = MaterialTheme.typography.bodyMedium)
                                YorozuyaSwitch(
                                    checked = checked,
                                    onCheckedChange = { values[field.key] = if (it) "是" else "否" },
                                )
                            }
                        }
                    }
                }

                if (spec.allowImage) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (pickedImageUri != null) "已附带 1 张图片" else "附带图片（可选）",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (pickedImageUri != null) extColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (pickedImageUri != null) {
                                YorozuyaGhostButton("清除", height = 32.dp, onClick = { pickedImageUri = null })
                            }
                            YorozuyaGhostButton(
                                text = "选图",
                                icon = Icons.Outlined.PhotoLibrary,
                                height = 32.dp,
                                onClick = {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                            )
                        }
                    }
                }

                YorozuyaIvoryButton(
                    text = if (running) "小海獭处理中..." else spec.submitLabel,
                    icon = Icons.Outlined.AutoAwesome,
                    enabled = !running,
                    height = 42.dp,
                    onClick = {
                        running = true
                        errorMsg = null
                        outputText = ""
                        val promptLines = spec.fields.mapNotNull { f ->
                            val v = values[f.key]?.trim().orEmpty()
                            if (v.isBlank()) null else "- ${f.label}：$v"
                        }.joinToString("\n").ifBlank { "请直接给出简明实用说明。" }

                        scope.launch {
                            // 持久化用户本次输入，下次打开自动记住常住区/常用选项
                            withContext(Dispatchers.IO) {
                                val obj = JSONObject()
                                values.forEach { (k, v) -> obj.put(k, v) }
                                configStore.saveMicroAppState("form_${tool.id}", obj.toString())
                            }
                            val attachments = pickedImageUri?.let { uri ->
                                withContext(Dispatchers.IO) {
                                    readCompressedJpegBytes(context, uri)?.let { bytes ->
                                        listOf(AiMediaAttachment("image/jpeg", bytes, "pocket_form.jpg"))
                                    }.orEmpty()
                                }
                            }.orEmpty()

                            val res = onStreamAi(spec.systemPrompt, promptLines, attachments) { delta ->
                                outputText = delta
                            }
                            running = false
                            res.onSuccess { final -> outputText = final }
                                .onFailure { err -> errorMsg = err.message ?: "请求失败" }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 输出区
        if (errorMsg != null) {
            YorozuyaCard(padding = 12.dp) {
                Text(errorMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = extColors.recording)
            }
        }
        if (outputText.isNotBlank() || running) {
            YorozuyaSectionLabel("生成结果")
            YorozuyaCard(padding = 14.dp) {
                if (running && outputText.isBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = extColors.brandWarm)
                        Text("正在调用你配置的 AI 接口...", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    YorozuyaMarkdown(markdown = outputText, compact = true)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        YorozuyaGhostButton(
                            text = "复制",
                            icon = Icons.Outlined.ContentCopy,
                            height = 34.dp,
                            onClick = { copyPocketText(context, outputText) },
                            modifier = Modifier.weight(1f),
                        )
                        if (spec.outputMode == FormOutputMode.SHOW_CARD) {
                            YorozuyaGhostButton(
                                text = "全屏出示",
                                icon = Icons.Outlined.Fullscreen,
                                height = 34.dp,
                                onClick = {
                                    val filledItems = spec.fields.mapNotNull { f ->
                                        val v = values[f.key]?.trim().orEmpty()
                                        if (v.isBlank()) null
                                        else FullScreenCardItem(labelJa = f.label, value = v)
                                    }
                                    onShowFullScreen(
                                        FullScreenCardPayload(
                                            eyebrow = tool.title,
                                            badge = "AI 生成出示卡",
                                            primaryJa = outputText,
                                            extraItems = filledItems,
                                            speakText = outputText,
                                            purposeJa = "確認・受付用の内容です。",
                                            purposeZh = "表单信息确认",
                                            showFieldLabels = true,
                                        ),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        YorozuyaIvoryButton(
                            text = "存记录本",
                            icon = Icons.Outlined.BookmarkBorder,
                            height = 34.dp,
                            onClick = {
                                scope.launch {
                                    val r = onSaveToRecords(tool.title, outputText)
                                    Toast.makeText(
                                        context,
                                        if (r.isSuccess) "已存入万事屋记录本" else "保存失败：${r.exceptionOrNull()?.message}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        YorozuyaDialog(
            title = "删除自定义工具「${tool.title}」？",
            onDismissRequest = { confirmDelete = false },
            actions = {
                YorozuyaGhostButton("取消", height = 36.dp, onClick = { confirmDelete = false })
                YorozuyaIvoryButton("确认删除", height = 36.dp, onClick = {
                    confirmDelete = false
                    onDeleteTool(tool.id)
                })
            },
        ) {
            Text("将从工具箱与首页快捷位移除。", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * 轨道 2：本地沙箱 HTML/JS 微应用运行容器：
 * - 自动注入万事屋深浅主题 CSS 变量。
 * - 默认严格拦截全部外网请求与 CDN（单工具可手动开启 allowNetwork）。
 * - 注入 Promise 版 window.Yorozuya 安全原生桥（askAi / pickImage / speakJa / copyText / loadState / saveState / saveRecord / showFullScreenCard / haptic / showToast）。
 * - 捕获 JS 运行报错并浮出「一键让 AI 修复」闭环。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun SandboxedMicroAppPane(
    tool: CustomPocketTool,
    configStore: PocketToolConfigStore,
    imagePreprocessor: ImagePreprocessor,
    onAskAiSimple: suspend (systemPrompt: String, userPrompt: String, attachments: List<AiMediaAttachment>) -> Result<String>,
    onSpeak: (String, Boolean) -> Unit,
    onSaveToRecords: suspend (title: String, markdown: String) -> Result<String>,
    onShowFullScreen: (FullScreenCardPayload) -> Unit,
    onToggleAllowNetwork: (Boolean) -> Unit,
    onExportJson: (CustomPocketTool) -> Unit,
    onRequestIterate: (CustomPocketTool, String?) -> Unit,
    onDeleteTool: (String) -> Unit,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var jsErrorBanner by remember(tool.id, tool.updatedAt) { mutableStateOf<String?>(null) }
    var showSourceDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pendingImageDeferred by remember { mutableStateOf<CompletableDeferred<String>?>(null) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val deferred = pendingImageDeferred
        pendingImageDeferred = null
        if (deferred == null) return@rememberLauncherForActivityResult
        if (uri == null) {
            deferred.complete("")
        } else {
            scope.launch(Dispatchers.IO) {
                val base64 = readCompressedJpegBytes(context, uri)?.let { bytes ->
                    android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                }.orEmpty()
                deferred.complete(base64)
            }
        }
    }

    val isDarkTheme = cs.background.luminance() < 0.5f
    val cssThemeBlock = remember(cs.background, extColors.cardSurface, extColors.brandWarm, isDarkTheme) {
        fun Color.toCssHex(): String = String.format("#%06X", 0xFFFFFF and this.toArgb())
        val hairlineCss = if (isDarkTheme) "rgba(244,239,230,0.10)" else "rgba(30,26,22,0.12)"
        val btnPrimaryBg = if (isDarkTheme) "#EFE9DE" else "#1E1A16"
        val btnPrimaryFg = if (isDarkTheme) "#161412" else "#FAF7F2"
        """
        <style id="yorozuya-theme-vars">
          :root {
            --bg: ${cs.background.toCssHex()};
            --surface: ${cs.surface.toCssHex()};
            --card: ${extColors.cardSurface.toCssHex()};
            --recessed: ${extColors.recessedSurface.toCssHex()};
            --text: ${cs.onBackground.toCssHex()};
            --muted: ${cs.onSurfaceVariant.toCssHex()};
            --accent: ${extColors.brandWarm.toCssHex()};
            --ivory: $btnPrimaryBg;
            --btn-primary-bg: $btnPrimaryBg;
            --btn-primary-fg: $btnPrimaryFg;
            --hairline: $hairlineCss;
          }
        </style>
        """.trimIndent()
    }

    val wrappedHtml = remember(tool.id, tool.htmlContent, tool.updatedAt, cssThemeBlock, isDarkTheme) {
        injectBridgeAndTheme(tool.htmlContent.orEmpty(), cssThemeBlock, isDarkTheme)
    }

    fun deliverBridgeResult(callId: String, ok: Boolean, payload: String) {
        val wv = webViewRef ?: return
        val quoted = JSONObject.quote(payload)
        val js = "window.__yorozuyaResolve && window.__yorozuyaResolve(${JSONObject.quote(callId)}, $ok, $quoted);"
        wv.post { wv.evaluateJavascript(js, null) }
    }

    val nativeBridge = remember(tool.id) {
        object {
            @JavascriptInterface
            fun reportError(msg: String) {
                scope.launch(Dispatchers.Main) {
                    jsErrorBanner = msg.take(280)
                }
            }

            @JavascriptInterface
            fun showToast(msg: String) {
                scope.launch(Dispatchers.Main) {
                    Toast.makeText(context, msg.take(120), Toast.LENGTH_SHORT).show()
                }
            }

            @JavascriptInterface
            fun haptic() {
                scope.launch(Dispatchers.Main) {
                    webViewRef?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }

            @JavascriptInterface
            fun copyText(text: String) {
                scope.launch(Dispatchers.Main) {
                    copyPocketText(context, text)
                }
            }

            @JavascriptInterface
            fun speakJa(text: String, slow: Boolean) {
                scope.launch(Dispatchers.Main) {
                    onSpeak(text, slow)
                }
            }

            @JavascriptInterface
            fun showFullScreenCard(ja: String, zh: String, furigana: String, optionsJson: String = "") {
                scope.launch(Dispatchers.Main) {
                    val opts = runCatching {
                        if (optionsJson.isBlank()) null else org.json.JSONObject(optionsJson)
                    }.getOrNull()
                    val parsedItems = buildList {
                        val arr = opts?.optJSONArray("items")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                val valStr = obj.optString("value").trim()
                                if (valStr.isNotEmpty()) {
                                    add(
                                        FullScreenCardItem(
                                            labelJa = obj.optString("labelJa").trim(),
                                            labelZh = obj.optString("labelZh").trim(),
                                            value = valStr,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    onShowFullScreen(
                        FullScreenCardPayload(
                            eyebrow = tool.title,
                            badge = "出示卡",
                            primaryJa = ja,
                            furigana = furigana,
                            secondaryZh = zh,
                            items = parsedItems,
                            speakText = ja.ifBlank { parsedItems.joinToString("\n") { it.value } },
                            purposeJa = opts?.optString("purposeJa").orEmpty().trim(),
                            purposeZh = opts?.optString("purposeZh").orEmpty().trim(),
                            showFieldLabels = opts?.optBoolean("showFieldLabels", true) ?: true,
                        ),
                    )
                }
            }

            @JavascriptInterface
            fun saveState(jsonStr: String) {
                scope.launch(Dispatchers.IO) {
                    configStore.saveMicroAppState(tool.id, jsonStr)
                }
            }

            @JavascriptInterface
            fun loadStateAsync(callId: String) {
                scope.launch(Dispatchers.IO) {
                    val data = configStore.loadMicroAppState(tool.id)
                    deliverBridgeResult(callId, true, data)
                }
            }

            @JavascriptInterface
            fun saveRecordAsync(callId: String, title: String, markdown: String) {
                scope.launch {
                    val res = onSaveToRecords(title.ifBlank { tool.title }, markdown)
                    res.onSuccess {
                        Toast.makeText(context, "已存入万事屋记录本", Toast.LENGTH_SHORT).show()
                        deliverBridgeResult(callId, true, "ok")
                    }.onFailure { err ->
                        deliverBridgeResult(callId, false, err.message ?: "保存失败")
                    }
                }
            }

            @JavascriptInterface
            fun pickImageAsync(callId: String) {
                scope.launch(Dispatchers.Main) {
                    val deferred = CompletableDeferred<String>()
                    pendingImageDeferred = deferred
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    val b64 = deferred.await()
                    deliverBridgeResult(callId, true, b64)
                }
            }

            @JavascriptInterface
            fun askAiAsync(callId: String, prompt: String, systemPrompt: String, imageBase64: String) {
                scope.launch {
                    val attachments = if (imageBase64.isNotBlank()) {
                        runCatching {
                            val bytes = android.util.Base64.decode(imageBase64, android.util.Base64.DEFAULT)
                            listOf(AiMediaAttachment("image/jpeg", bytes, "micro_app.jpg"))
                        }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                    val sys = systemPrompt.ifBlank { "你是万事屋「${tool.title}」的本地微应用后端助手，请给出清晰简洁的回答。" }
                    val res = onAskAiSimple(sys, prompt, attachments)
                    res.onSuccess { deliverBridgeResult(callId, true, it) }
                        .onFailure { deliverBridgeResult(callId, false, it.message ?: "AI 调用失败") }
                }
            }
        }
    }

    DisposableEffect(tool.id) {
        onDispose {
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 沙箱控制顶条
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (tool.allowNetwork) extColors.warning.copy(alpha = 0.14f) else extColors.success.copy(alpha = 0.14f))
                    .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                        onToggleAllowNetwork(!tool.allowNetwork)
                        Toast.makeText(
                            context,
                            if (!tool.allowNetwork) "已允许此工具联网（请谨慎确认来源）" else "已切回严格本地断网沙箱",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (tool.allowNetwork) Icons.Outlined.Public else Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = if (tool.allowNetwork) extColors.warning else extColors.success,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = if (tool.allowNetwork) "允许联网" else "断网沙箱",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (tool.allowNetwork) extColors.warning else extColors.success,
                )
            }
            YorozuyaGhostButton(
                text = "让 AI 改一版",
                icon = Icons.Outlined.AutoAwesome,
                height = 30.dp,
                onClick = { onRequestIterate(tool, null) },
            )
            YorozuyaGhostButton(
                text = "源码",
                icon = Icons.Outlined.Code,
                height = 30.dp,
                onClick = { showSourceDialog = true },
            )
            YorozuyaGhostButton(
                text = "导出",
                icon = Icons.Outlined.ContentCopy,
                height = 30.dp,
                onClick = { onExportJson(tool) },
            )
            YorozuyaGhostButton(
                text = "删除",
                icon = Icons.Outlined.DeleteOutline,
                height = 30.dp,
                onClick = { confirmDelete = true },
            )
        }

        // JS 报错自愈提示条
        jsErrorBanner?.let { err ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(extColors.recording.copy(alpha = 0.14f))
                    .border(1.dp, extColors.recording.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 11.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.ErrorOutline, null, tint = extColors.recording, modifier = Modifier.size(16.dp))
                Text(
                    text = "脚本报错：$err",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
                YorozuyaIvoryButton(
                    text = "AI 修复",
                    height = 30.dp,
                    onClick = { onRequestIterate(tool, "运行时遇到以下 JS 报错，请修复并返回完整可用 HTML：\n$err") },
                )
            }
        }

        HorizontalDivider(color = extColors.hairline)

        // 沙箱 WebView 本体
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(cs.background.toArgb())
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        javaScriptCanOpenWindowsAutomatically = false
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        builtInZoomControls = false
                        displayZoomControls = false
                    }
                    @android.annotation.SuppressLint("JavascriptInterface")
                    addJavascriptInterface(nativeBridge, "__YorozuyaNative")
                    webViewRef = this
                }
            },
            update = { wv ->
                wv.setBackgroundColor(cs.background.toArgb())
                wv.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        val url = request?.url?.toString().orEmpty()
                        val isLocal = url.startsWith("https://yorozuya.local/") || url.startsWith("about:") || url.startsWith("data:")
                        if (!isLocal && !tool.allowNetwork) {
                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        return !tool.allowNetwork
                    }
                }
                val tagKey = "${tool.id}:${tool.updatedAt}:${tool.allowNetwork}:${wrappedHtml.hashCode()}"
                if (wv.tag != tagKey) {
                    wv.tag = tagKey
                    jsErrorBanner = null
                    wv.loadDataWithBaseURL("https://yorozuya.local/", wrappedHtml, "text/html", "utf-8", null)
                }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
    }

    if (showSourceDialog) {
        YorozuyaDialog(
            title = "查看工具源码",
            subtitle = "${tool.title}（${tool.htmlContent.orEmpty().length} 字符）",
            onDismissRequest = { showSourceDialog = false },
            actions = {
                YorozuyaGhostButton("复制源码", height = 36.dp, onClick = {
                    copyPocketText(context, tool.htmlContent.orEmpty(), "已复制 HTML 源码")
                })
                YorozuyaIvoryButton("关闭", height = 36.dp, onClick = { showSourceDialog = false })
            },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(extColors.recessedSurface)
                    .verticalScroll(rememberScrollState())
                    .padding(10.dp),
            ) {
                Text(
                    text = tool.htmlContent.orEmpty(),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (confirmDelete) {
        YorozuyaDialog(
            title = "删除小工具「${tool.title}」？",
            onDismissRequest = { confirmDelete = false },
            actions = {
                YorozuyaGhostButton("取消", height = 36.dp, onClick = { confirmDelete = false })
                YorozuyaIvoryButton("确认删除", height = 36.dp, onClick = {
                    confirmDelete = false
                    onDeleteTool(tool.id)
                })
            },
        ) {
            Text("删除后将同时清空该工具的本地沙箱存档。", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun injectBridgeAndTheme(rawHtml: String, cssThemeBlock: String, isDarkTheme: Boolean): String {
    val themeName = if (isDarkTheme) "dark" else "light"
    val bridgeScript = """
        <script id="yorozuya-bridge">
        (function(){
          const pending = {};
          let seq = 0;
          window.__yorozuyaResolve = function(id, ok, payload) {
            const p = pending[id];
            if (!p) return;
            delete pending[id];
            if (ok) p.resolve(payload); else p.reject(new Error(payload || '调用失败'));
          };
          function makeCall(fn) {
            return new Promise((resolve, reject) => {
              const id = 'c_' + (++seq);
              pending[id] = { resolve, reject };
              try { fn(id); } catch(e) { delete pending[id]; reject(e); }
            });
          }
          window.Yorozuya = {
            getTheme: () => '$themeName',
            askAi: (prompt, systemPrompt = '', imageBase64 = '') =>
              makeCall(id => window.__YorozuyaNative.askAiAsync(id, String(prompt || ''), String(systemPrompt || ''), String(imageBase64 || ''))),
            pickImage: () => makeCall(id => window.__YorozuyaNative.pickImageAsync(id)),
            loadState: () => makeCall(id => window.__YorozuyaNative.loadStateAsync(id)),
            saveState: (s) => { try { window.__YorozuyaNative.saveState(typeof s === 'string' ? s : JSON.stringify(s)); } catch(e){} },
            saveRecord: (title, markdown) => makeCall(id => window.__YorozuyaNative.saveRecordAsync(id, String(title || ''), String(markdown || ''))),
            speakJa: (text, slow = false) => { try { window.__YorozuyaNative.speakJa(String(text || ''), !!slow); } catch(e){} },
            copyText: (text) => { try { window.__YorozuyaNative.copyText(String(text || '')); } catch(e){} },
            showFullScreenCard: (jaOrOpts, zh = '', furigana = '') => {
              try {
                if (jaOrOpts && typeof jaOrOpts === 'object') {
                  window.__YorozuyaNative.showFullScreenCard(
                    String(jaOrOpts.ja || ''),
                    String(jaOrOpts.zh || ''),
                    String(jaOrOpts.furigana || ''),
                    JSON.stringify(jaOrOpts)
                  );
                } else {
                  window.__YorozuyaNative.showFullScreenCard(String(jaOrOpts || ''), String(zh || ''), String(furigana || ''), '');
                }
              } catch(e){}
            },
            haptic: () => { try { window.__YorozuyaNative.haptic(); } catch(e){} },
            showToast: (msg) => { try { window.__YorozuyaNative.showToast(String(msg || '')); } catch(e){} },
          };
          window.addEventListener('error', function(ev) {
            try { window.__YorozuyaNative.reportError(ev.message || 'Unknown script error'); } catch(e){}
          });
          window.addEventListener('unhandledrejection', function(ev) {
            try { window.__YorozuyaNative.reportError(String(ev.reason || 'Unhandled Promise rejection')); } catch(e){}
          });
        })();
        </script>
    """.trimIndent()

    val injection = "$cssThemeBlock\n$bridgeScript\n"
    val headIdx = rawHtml.indexOf("<head>", ignoreCase = true)
    return if (headIdx >= 0) {
        val pos = headIdx + "<head>".length
        rawHtml.substring(0, pos) + "\n" + injection + rawHtml.substring(pos)
    } else {
        "<!doctype html><html><head><meta charset=\"utf-8\"/><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/>$injection</head><body>$rawHtml</body></html>"
    }
}

/**
 * 「+ AI 一键自制小工具」弹窗（支持自然语言双轨生成 & 导入他人分享的 JSON 工具）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PocketToolAiCreatorDialog(
    hasAiProvider: Boolean,
    onDismiss: () -> Unit,
    onGenerateViaAi: suspend (systemPrompt: String, userPrompt: String) -> Result<String>,
    onImportJson: (String) -> Result<CustomPocketTool>,
    onCreated: (CustomPocketTool) -> Unit,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(0) } // 0: AI 造工具, 1: 导入 JSON
    var track by remember { mutableStateOf(AiCreatorTrackChoice.AUTO) }
    var ideaText by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }
    var generating by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val quickIdeas = listOf(
        "敬语邮件润色器：选对象(教授/房东/客服)+输中文大意，输出地道日文邮件并支持一键复制",
        "日语量词速查与小测验：离线互动工具，可查个/本/枚/台/匹规则并随机出题练习",
        "居酒屋 AA 分账计算器：输入人数、总账单、喝酒与不喝酒差价，实时算清每人应付日元与人民币",
    )

    YorozuyaDialog(
        title = "AI 自制小工具",
        onDismissRequest = { if (!generating) onDismiss() },
        actions = {
            YorozuyaGhostButton("取消", height = 36.dp, enabled = !generating, onClick = onDismiss)
            if (tab == 0) {
                YorozuyaIvoryButton(
                    text = if (generating) "生成中..." else "生成",
                    icon = Icons.Outlined.AutoAwesome,
                    height = 36.dp,
                    enabled = !generating && ideaText.isNotBlank(),
                    onClick = {
                        generating = true
                        errorMsg = null
                        val req = ideaText.trim()
                        scope.launch {
                            val sys = PocketToolAiGenerator.buildCreateSystemPrompt(track)
                            val rawRes = onGenerateViaAi(sys, req)
                            if (rawRes.isFailure) {
                                generating = false
                                errorMsg = rawRes.exceptionOrNull()?.message ?: "AI 生成失败，请确认已配置接口"
                                return@launch
                            }
                            val fallback = if (track == AiCreatorTrackChoice.HTML_MICRO_APP) {
                                CustomToolKind.HTML_MICRO_APP
                            } else {
                                CustomToolKind.DECLARATIVE_FORM
                            }
                            val parsed = PocketToolAiGenerator.parseGeneratedTool(
                                rawOutput = rawRes.getOrThrow(),
                                toolId = "custom_tool_${System.currentTimeMillis()}",
                                nowMs = System.currentTimeMillis(),
                                fallbackKind = fallback,
                            )
                            generating = false
                            parsed.onSuccess { tool ->
                                Toast.makeText(context, "已创建「${tool.title}」(${tool.kind.badge})", Toast.LENGTH_SHORT).show()
                                onCreated(tool)
                            }.onFailure { err ->
                                errorMsg = err.message ?: "解析失败，请重试"
                            }
                        }
                    },
                )
            } else {
                YorozuyaIvoryButton(
                    text = "导入工具",
                    height = 36.dp,
                    enabled = importText.isNotBlank(),
                    onClick = {
                        val res = onImportJson(importText)
                        res.onSuccess { tool ->
                            Toast.makeText(context, "已导入「${tool.title}」", Toast.LENGTH_SHORT).show()
                            onCreated(tool)
                        }.onFailure { err ->
                            errorMsg = err.message ?: "JSON 格式无效"
                        }
                    },
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            YorozuyaSegmentedBar(
                options = listOf("AI 生成", "导入 JSON / HTML"),
                selectedIndex = tab,
                onSelect = {
                    tab = it
                    errorMsg = null
                },
                modifier = Modifier.fillMaxWidth(),
            )

            if (tab == 0) {
                if (!hasAiProvider) {
                    Text(
                        text = "尚未配置 AI 接口，可前往设置添加，或切到右侧导入 HTML。",
                        style = MaterialTheme.typography.labelSmall,
                        color = extColors.warning,
                    )
                }
                YorozuyaSegmentedBar(
                    options = AiCreatorTrackChoice.entries.map { it.label },
                    selectedIndex = AiCreatorTrackChoice.entries.indexOf(track),
                    onSelect = { idx -> track = AiCreatorTrackChoice.entries[idx] },
                    modifier = Modifier.fillMaxWidth(),
                )
                YorozuyaLabeledField(
                    label = "需求描述",
                    value = ideaText,
                    onValueChange = { ideaText = it },
                    placeholder = "例如：电车延误请假的日文话术生成器",
                    singleLine = false,
                    minHeight = 84.dp,
                )
                Text("示例（点击填入）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    quickIdeas.forEach { idea ->
                        YorozuyaChoiceChip(
                            label = idea.substringBefore("："),
                            selected = ideaText == idea,
                            onClick = { ideaText = idea },
                        )
                    }
                }
            } else {
                YorozuyaLabeledField(
                    label = "粘贴工具 JSON 或单文件 HTML 源码",
                    value = importText,
                    onValueChange = { importText = it },
                    placeholder = "支持粘贴导出的 JSON，或任意 <!doctype html>... 单页 HTML 工具",
                    singleLine = false,
                    minHeight = 110.dp,
                )
            }

            if (errorMsg != null) {
                Text(errorMsg.orEmpty(), style = MaterialTheme.typography.labelSmall, color = extColors.recording)
            }
        }
    }
}

/**
 * 「让 AI 改一版 / 一键修复报错」迭代弹窗。
 */
@Composable
internal fun PocketToolIterateDialog(
    tool: CustomPocketTool,
    initialInstruction: String?,
    onDismiss: () -> Unit,
    onGenerateViaAi: suspend (systemPrompt: String, userPrompt: String) -> Result<String>,
    onUpdated: (CustomPocketTool) -> Unit,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    var instruction by remember(tool.id, initialInstruction) { mutableStateOf(initialInstruction.orEmpty()) }
    var running by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    YorozuyaDialog(
        title = "优化「${tool.title}」",
        subtitle = "原地更新，保留本地存档",
        scrollableBody = true,
        onDismissRequest = { if (!running) onDismiss() },
        actions = {
            YorozuyaGhostButton("取消", height = 36.dp, enabled = !running, onClick = onDismiss)
            YorozuyaIvoryButton(
                text = if (running) "修改中..." else "应用修改",
                icon = Icons.Outlined.AutoAwesome,
                height = 36.dp,
                enabled = !running && instruction.isNotBlank(),
                onClick = {
                    running = true
                    errorMsg = null
                    scope.launch {
                        val sys = PocketToolAiGenerator.buildIterateSystemPrompt(tool)
                        val existingPayload = if (tool.kind == CustomToolKind.HTML_MICRO_APP) {
                            "当前 HTML 源码：\n${tool.htmlContent.orEmpty()}\n\n用户修改要求：\n$instruction"
                        } else {
                            "当前工具定义：title=${tool.title}, subtitle=${tool.subtitle}, fields=${tool.formSpec?.fields}\nsystemPrompt=${tool.formSpec?.systemPrompt}\n\n用户修改要求：\n$instruction"
                        }
                        val res = onGenerateViaAi(sys, existingPayload)
                        running = false
                        res.onSuccess { raw ->
                            val now = System.currentTimeMillis()
                            if (tool.kind == CustomToolKind.HTML_MICRO_APP) {
                                val nextHtml = PocketToolAiGenerator.extractUpdatedHtml(raw)
                                if (nextHtml.isBlank()) {
                                    errorMsg = "AI 返回的 HTML 为空，请重试"
                                } else {
                                    Toast.makeText(context, "已更新小工具", Toast.LENGTH_SHORT).show()
                                    onUpdated(tool.copy(htmlContent = nextHtml, updatedAt = now))
                                }
                            } else {
                                PocketToolAiGenerator.parseGeneratedTool(raw, tool.id, now, CustomToolKind.DECLARATIVE_FORM)
                                    .onSuccess { parsed ->
                                        Toast.makeText(context, "已更新表单小工具", Toast.LENGTH_SHORT).show()
                                        onUpdated(parsed.copy(createdAt = tool.createdAt))
                                    }
                                    .onFailure { err -> errorMsg = err.message ?: "解析修改结果失败" }
                            }
                        }.onFailure { err ->
                            errorMsg = err.message ?: "AI 修改失败"
                        }
                    }
                },
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            YorozuyaLabeledField(
                label = "修改要求 / 报错信息",
                value = instruction,
                onValueChange = { instruction = it },
                placeholder = "例如：增加一个导出对比表格的按钮 / 把字号放大一点...",
                singleLine = false,
                minHeight = 96.dp,
            )
            if (errorMsg != null) {
                Text(errorMsg.orEmpty(), style = MaterialTheme.typography.labelSmall, color = extColors.recording)
            }
        }
    }
}
