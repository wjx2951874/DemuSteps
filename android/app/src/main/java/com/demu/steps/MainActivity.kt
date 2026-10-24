package com.demu.steps

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.demu.steps.data.Store
import com.demu.steps.ui.LoginScreen
import com.demu.steps.ui.MainScreen
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        enableEdgeToEdge()
        setContent {
            DemuApp()
        }
    }
}

@Composable
fun DemuApp() {
    var token by remember { mutableStateOf(Store.token) }
    var themeMode by remember { mutableIntStateOf(Store.themeMode) }

    // 外观选择：0=跟随系统 1=浅色 2=深色（Miuix 官方 ThemeController 动态切换）
    val controller = remember(themeMode) {
        when (themeMode) {
            1 -> ThemeController(ColorSchemeMode.Light)
            2 -> ThemeController(ColorSchemeMode.Dark)
            else -> ThemeController(ColorSchemeMode.System)
        }
    }

    MiuixTheme(controller = controller) {
        if (token.isNullOrBlank()) {
            LoginScreen(
                onLoggedIn = { newToken ->
                    Store.token = newToken
                    token = newToken
                },
            )
        } else {
            MainScreen(
                token = token!!,
                themeMode = themeMode,
                onThemeModeChange = { mode ->
                    Store.themeMode = mode
                    themeMode = mode
                },
                onLogout = {
                    Store.clear()
                    token = null
                },
            )
        }
    }
}
