package dev.yorozuya.app.tools.lens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.YorozuyaApplication
import dev.yorozuya.app.core.data.prefs.UserPreferences
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.theme.YorozuyaTheme
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 零权限系统选中文本翻译弹窗（ACTION_PROCESS_TEXT）：
 * 在任意浏览器、备忘录或社交应用长按选中外语文本，点「万事屋翻译」即可弹出深夜咖啡译文卡。
 */
class ProcessTextTranslateActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val selectedText = intent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim().orEmpty()
        if (selectedText.isEmpty()) {
            finish()
            return
        }

        val container = (application as YorozuyaApplication).container

        setContent {
            val prefs by container.userPreferences.preferencesFlow.collectAsState(initial = UserPreferences())
            val scope = rememberCoroutineScope()

            var translated by remember { mutableStateOf("") }
            var furigana by remember { mutableStateOf<String?>(null) }
            var loading by remember { mutableStateOf(true) }
            var error by remember { mutableStateOf<String?>(null) }
            var saved by remember { mutableStateOf(false) }

            LaunchedEffect(selectedText) {
                val lensCfg = container.screenLensPreferences.configFlow.first()
                val res = container.screenTranslationEngine.translateTextStream(
                    sourceText = selectedText,
                    targetLanguage = lensCfg.targetLanguage,
                    showFuriganaHint = lensCfg.showFuriganaHint,
                    modelOverride = lensCfg.fastModelOverride,
                ) { delta, furi ->
                    translated = delta
                    furigana = furi
                }
                loading = false
                if (res.isSuccess) {
                    translated = res.getOrThrow().translation
                    furigana = res.getOrThrow().furiganaLine
                } else {
                    error = res.exceptionOrNull()?.message ?: "翻译失败"
                }
            }

            YorozuyaTheme(
                darkTheme = prefs.darkTheme,
                uiDensity = prefs.density,
                fontScaleMultiplier = prefs.fontScale,
            ) {
                val extColors = LocalYorozuyaColors.current
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { finish() },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .widthIn(max = 420.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            ),
                        shape = RoundedCornerShape(18.dp),
                        color = extColors.cardSurface,
                        border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.36f)),
                        shadowElevation = 18.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Text(
                                        text = "万事屋 · 选中即译",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = extColors.brandWarm,
                                    )
                                    if (loading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(12.dp),
                                            strokeWidth = 1.6.dp,
                                            color = extColors.brandWarm,
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(extColors.recessedSurface)
                                        .clickable { finish() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "关闭",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .heightIn(max = 320.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                when {
                                    error != null && translated.isBlank() -> {
                                        Text(
                                            text = error.orEmpty(),
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                    translated.isBlank() && loading -> {
                                        Text(
                                            text = "正在翻译...",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                    else -> {
                                        Text(
                                            text = translated,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 14.5.sp,
                                            lineHeight = 22.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }

                                if (!furigana.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(9.dp))
                                            .background(extColors.recessedSurface)
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                    ) {
                                        Text(
                                            text = furigana.orEmpty(),
                                            color = extColors.brandWarm,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(extColors.inputSurface)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    Text(
                                        text = selectedText,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                YorozuyaGhostButton(
                                    text = "复制译文",
                                    icon = Icons.Outlined.ContentCopy,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("yorozuya_tr", translated.ifBlank { selectedText }))
                                        Toast.makeText(this@ProcessTextTranslateActivity, "已复制译文", Toast.LENGTH_SHORT).show()
                                    },
                                )
                                YorozuyaIvoryButton(
                                    text = if (saved) "已存入记录本" else "存入万事屋",
                                    icon = Icons.Outlined.BookmarkBorder,
                                    enabled = !loading && translated.isNotBlank() && !saved,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        scope.launch {
                                            val res = container.screenTranslationEngine.saveToRecords(
                                                sourceText = selectedText,
                                                translatedText = translated,
                                                croppedBitmap = null,
                                            )
                                            if (res.isSuccess) {
                                                saved = true
                                                Toast.makeText(this@ProcessTextTranslateActivity, "已存入万事屋", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
