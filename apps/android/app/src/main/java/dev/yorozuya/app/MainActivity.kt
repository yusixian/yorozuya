package dev.yorozuya.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.yorozuya.app.core.theme.YorozuyaTheme
import dev.yorozuya.app.core.theme.YorozuyaThemeMode
import dev.yorozuya.app.tools.audio.AudioToolScreen
import dev.yorozuya.app.tools.vision.VisionToolScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            YorozuyaApp()
        }
    }
}

private enum class HomeTab(val label: String) {
    VISION("图文解读"),
    AUDIO("长录音"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun YorozuyaApp() {
    var themeMode by rememberSaveable { mutableStateOf(YorozuyaThemeMode.YORU_KISSA_DARK) }
    var activeTab by rememberSaveable { mutableStateOf(HomeTab.VISION) }

    YorozuyaTheme(mode = themeMode) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("万事屋 Yorozuya") },
                    actions = {
                        IconButton(
                            onClick = {
                                themeMode = if (themeMode == YorozuyaThemeMode.YORU_KISSA_DARK) {
                                    YorozuyaThemeMode.KINARI_WASHI_LIGHT
                                } else {
                                    YorozuyaThemeMode.YORU_KISSA_DARK
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (themeMode == YorozuyaThemeMode.YORU_KISSA_DARK) {
                                    Icons.Outlined.LightMode
                                } else {
                                    Icons.Outlined.DarkMode
                                },
                                contentDescription = "切换夜喫茶/生成和纸主题",
                            )
                        }
                    },
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = activeTab == HomeTab.VISION,
                        onClick = { activeTab = HomeTab.VISION },
                        icon = { Icon(Icons.Outlined.PhotoCamera, contentDescription = HomeTab.VISION.label) },
                        label = { Text(HomeTab.VISION.label) },
                    )
                    NavigationBarItem(
                        selected = activeTab == HomeTab.AUDIO,
                        onClick = { activeTab = HomeTab.AUDIO },
                        icon = { Icon(Icons.Outlined.GraphicEq, contentDescription = HomeTab.AUDIO.label) },
                        label = { Text(HomeTab.AUDIO.label) },
                    )
                }
            },
        ) { innerPadding ->
            when (activeTab) {
                HomeTab.VISION -> VisionToolScreen(modifier = Modifier.padding(innerPadding))
                HomeTab.AUDIO -> AudioToolScreen(modifier = Modifier.padding(innerPadding))
            }
        }
    }
}
