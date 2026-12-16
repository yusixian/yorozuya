package dev.yorozuya.app.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.cloud.CloudSessionManager
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.update.AppUpdater
import dev.yorozuya.app.core.util.CrashDiagnostics
import kotlinx.coroutines.launch

private enum class CloudAuthMode(val label: String) {
    PAIR("6 位配对码"),
    LOGIN("账号登录"),
    REGISTER("邀请码注册"),
}

private data class BugCategoryOption(val id: String, val label: String)

private val BUG_CATEGORIES = listOf(
    BugCategoryOption("ai_error", "AI 报错"),
    BugCategoryOption("crash", "闪退卡死"),
    BugCategoryOption("screen_lens", "屏幕翻译"),
    BugCategoryOption("audio_vision", "录音拍照"),
    BugCategoryOption("ui_issue", "界面显示"),
    BugCategoryOption("suggestion", "功能建议"),
)

@Composable
fun CloudAccountAndFeedbackSection(
    cloudSessionManager: CloudSessionManager,
    onOpenBugReport: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val state by cloudSessionManager.state.collectAsState()

    var authMode by remember { mutableStateOf(CloudAuthMode.PAIR) }
    var serverUrl by remember(state.baseUrl) { mutableStateOf(state.baseUrl) }
    var pairCode by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }
    var importRecoveryInput by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 账号与云端配置同步卡片
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, extColors.hairline),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (state.loggedIn) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                        contentDescription = null,
                        tint = if (state.loggedIn) extColors.success else extColors.brandWarm,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.loggedIn) "${state.userName}（已连接云端）" else "账号与云端 AI 配置",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (state.loggedIn) {
                                "${state.userEmail} · 已同步 ${state.syncedProviderCount} 个云端 AI 配置"
                            } else {
                                "可选登录：登录后自动同步管理员分配的 AI 配置与新版本更新；不登录也可纯本地离线使用。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (state.loggedIn) {
                    val ratio = if (state.quotaStorageBytes > 0L) {
                        (state.usedStorageBytes.toFloat() / state.quotaStorageBytes.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "云端按需存储（默认存本地）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "${AppUpdater.formatBytes(state.usedStorageBytes)} / ${AppUpdater.formatBytes(state.quotaStorageBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.brandWarm,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = extColors.brandWarm,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { scope.launch { cloudSessionManager.syncNow(silent = false) } },
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        ) {
                            if (state.busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("立即同步配置", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = { scope.launch { cloudSessionManager.signOut() } },
                            enabled = !state.busy,
                        ) {
                            Icon(Icons.Outlined.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("退出", fontSize = 13.sp)
                        }
                    }

                    // 端到端加密跨端同步（Web / Apple 互通）
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Key,
                                contentDescription = null,
                                tint = extColors.brandWarm,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "端到端加密同步（Web / Apple 互通）",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = "记录、问答、证件夹与日本地址夹均在本地 AES-256-GCM 加密后上传，服务端仅存密文。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        val recoveryKey = state.e2eeRecoveryKey
                        if (!recoveryKey.isNullOrBlank()) {
                            Text(
                                text = recoveryKey,
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.brandWarm,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { clipboard.setText(AnnotatedString(recoveryKey)) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("复制 Recovery Key", fontSize = 12.sp)
                                }
                                Button(
                                    onClick = { scope.launch { cloudSessionManager.pushAllDataWithE2ee() } },
                                    enabled = !state.e2eeSyncBusy,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        if (state.e2eeSyncBusy) "加密推送中..." else "立即加密同步",
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        } else {
                            Button(
                                onClick = { cloudSessionManager.generateE2eeRecoveryKey() },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("开启 E2EE 同步（生成主密钥）", fontSize = 13.sp)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = importRecoveryInput,
                                onValueChange = { importRecoveryInput = it },
                                label = { Text("导入已有 Recovery Key", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = {
                                    if (importRecoveryInput.isNotBlank()) {
                                        val r = cloudSessionManager.importE2eeRecoveryKey(importRecoveryInput)
                                        if (r.isSuccess) importRecoveryInput = ""
                                    }
                                },
                            ) {
                                Text("导入", fontSize = 12.sp)
                            }
                        }

                        state.e2eeSyncMessage?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.brandWarm,
                            )
                        }
                    }
                } else {
                    // 服务器地址（未打包内置时可手填）
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text("云端服务地址") },
                        placeholder = { Text("https://yorozuya.example.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // 三模式切换条
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CloudAuthMode.entries.forEach { mode ->
                            FilterChip(
                                selected = authMode == mode,
                                onClick = { authMode = mode },
                                label = { Text(mode.label, fontSize = 12.sp) },
                            )
                        }
                    }

                    when (authMode) {
                        CloudAuthMode.PAIR -> {
                            OutlinedTextField(
                                value = pairCode,
                                onValueChange = { pairCode = it.filter { ch -> ch.isLetterOrDigit() }.take(8) },
                                label = { Text("6 位一次性配对码") },
                                placeholder = { Text("管理员在后台生成的 6 位数字") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        cloudSessionManager.pairWithCode(serverUrl, pairCode)
                                    }
                                },
                                enabled = !state.busy && serverUrl.isNotBlank() && pairCode.length >= 4,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (state.busy) "配对并同步中..." else "一键配对登录")
                            }
                        }

                        CloudAuthMode.LOGIN -> {
                            OutlinedTextField(
                                value = email,
                                onValueChange = { email = it },
                                label = { Text("邮箱") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("密码") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        cloudSessionManager.signInWithEmail(serverUrl, email, password)
                                    }
                                },
                                enabled = !state.busy && serverUrl.isNotBlank() && email.isNotBlank() && password.length >= 6,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (state.busy) "登录中..." else "登录并同步配置")
                            }
                        }

                        CloudAuthMode.REGISTER -> {
                            OutlinedTextField(
                                value = nickname,
                                onValueChange = { nickname = it },
                                label = { Text("昵称") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = inviteCode,
                                onValueChange = { inviteCode = it.uppercase() },
                                label = { Text("邀请码") },
                                placeholder = { Text("YRZ-XXXX-XXXX") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = email,
                                onValueChange = { email = it },
                                label = { Text("邮箱") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("设置密码（至少 6 位）") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        cloudSessionManager.registerWithInvite(
                                            baseUrl = serverUrl,
                                            name = nickname,
                                            email = email,
                                            password = password,
                                            inviteCode = inviteCode,
                                        )
                                    }
                                },
                                enabled = !state.busy &&
                                    serverUrl.isNotBlank() &&
                                    nickname.isNotBlank() &&
                                    inviteCode.length >= 4 &&
                                    email.isNotBlank() &&
                                    password.length >= 6,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (state.busy) "注册中..." else "完成注册并登录")
                            }
                        }
                    }
                }

                if (!state.statusMessage.isNullOrBlank()) {
                    Text(
                        text = state.statusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.isError) MaterialTheme.colorScheme.error else extColors.success,
                    )
                }
            }
        }

        // 一键报 Bug 卡片
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, extColors.hairline),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BugReport,
                        contentDescription = null,
                        tint = extColors.brandWarm,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "遇到问题 / 一键报 Bug",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "自动附带脱敏设备信息、最近请求错误和崩溃日志，绝不上传录音原文、照片或 API Key。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                OutlinedButton(
                    onClick = onOpenBugReport,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("填写并发送反馈")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BugReportDialog(
    cloudSessionManager: CloudSessionManager,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()
    val state by cloudSessionManager.state.collectAsState()

    var serverUrl by remember(state.baseUrl) { mutableStateOf(state.baseUrl) }
    var selectedCategory by remember { mutableStateOf("ai_error") }
    var description by remember { mutableStateOf("") }
    var includeDiagnostics by remember { mutableStateOf(true) }
    var selectedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var showPreviewDiag by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var resultIsError by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 3),
    ) { uris ->
        selectedUris = uris.take(3)
    }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text("反馈 Bug / 提建议") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (serverUrl.isBlank()) {
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text("反馈接收服务地址") },
                        placeholder = { Text("https://yorozuya.example.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Text(
                    text = "问题分类",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BUG_CATEGORIES.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat.id,
                            onClick = { selectedCategory = cat.id },
                            label = { Text(cat.label, fontSize = 12.sp) },
                        )
                    }
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("发生了什么（一句话即可）") },
                    placeholder = { Text("例如：拍照识别菜单时一直转圈...") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    OutlinedButton(
                        onClick = {
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                    ) {
                        Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (selectedUris.isEmpty()) "附带截图（最多 3 张）"
                            else "已选 ${selectedUris.size} 张截图",
                            fontSize = 12.sp,
                        )
                    }
                    if (selectedUris.isNotEmpty()) {
                        TextButton(onClick = { selectedUris = emptyList() }) {
                            Text("清空", fontSize = 12.sp)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { includeDiagnostics = !includeDiagnostics },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = includeDiagnostics,
                        onCheckedChange = { includeDiagnostics = it },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "附带脱敏崩溃堆栈与最近 10 条请求摘要",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "点击预览将上传的诊断内容",
                            style = MaterialTheme.typography.labelSmall,
                            color = extColors.brandWarm,
                            modifier = Modifier.clickable { showPreviewDiag = !showPreviewDiag },
                        )
                    }
                }

                if (showPreviewDiag) {
                    val previewText = remember(context) {
                        CloudSessionManager.sanitizeLocalDiagnostic(CrashDiagnostics.buildReport(context)).take(800)
                    }
                    Text(
                        text = previewText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(8.dp),
                    )
                }

                if (!resultText.isNullOrBlank()) {
                    Text(
                        text = resultText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (resultIsError) MaterialTheme.colorScheme.error else extColors.success,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    scope.launch {
                        submitting = true
                        resultText = null
                        val res = cloudSessionManager.submitBugReport(
                            baseUrlOverride = serverUrl,
                            category = selectedCategory,
                            description = description,
                            includeDiagnostics = includeDiagnostics,
                            screenshotUris = selectedUris,
                        )
                        submitting = false
                        res.fold(
                            onSuccess = {
                                resultIsError = false
                                resultText = "已收到反馈（单号 ${it.id.take(8)}），感谢反馈！"
                                description = ""
                                selectedUris = emptyList()
                            },
                            onFailure = { e ->
                                resultIsError = true
                                resultText = "提交失败：${e.message ?: "请检查网络与服务地址"}"
                            },
                        )
                    }
                },
                enabled = !submitting && description.isNotBlank() && serverUrl.isNotBlank(),
            ) {
                Text(if (submitting) "提交中..." else "发送反馈")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !submitting) {
                Text("关闭")
            }
        },
    )
}
