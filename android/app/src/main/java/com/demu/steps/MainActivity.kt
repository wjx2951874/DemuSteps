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
import com.demu.steps.data.CrashLog
import com.demu.steps.data.Store
import com.demu.steps.ui.MainScreen
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        CrashLog.install(this)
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
    var barStyle by remember { mutableIntStateOf(Store.barStyle) }

    // 登录覆盖层：游客可直接进主界面，仅在需要资格的操作触发时弹出
    var authVisible by remember { mutableStateOf(false) }
    // 登录成功后需要自动重试的原动作（如游客点「立即刷步」后完成登录）
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    // 全局错误弹窗（业务接口失败、网络错误、会话过期等统一走 Miuix 弹窗）
    var errorVisible by remember { mutableStateOf(false) }
    var errorTitle by remember { mutableStateOf("提示") }
    var errorMessage by remember { mutableStateOf("") }

    val showError: (String, String) -> Unit = { title, message ->
        errorTitle = title
        errorMessage = message
        errorVisible = true
    }

    // 游客触发需要登录的动作：挂起动作并打开登录覆盖层
    val onNeedLogin: (() -> Unit) -> Unit = { action ->
        pendingAction = action
        authVisible = true
    }

    // 设置页主动点登录：无待重试动作
    val onLoginRequested: () -> Unit = {
        pendingAction = null
        authVisible = true
    }

    val onLoggedIn: (String) -> Unit = { newToken ->
        Store.token = newToken
        token = newToken
        authVisible = false
        val action = pendingAction
        pendingAction = null
        action?.invoke()
    }

    val onSessionExpired: () -> Unit = {
        Store.clear()
        token = null
        pendingAction = null
        authVisible = true
        showError("登录已过期", "登录已过期，请重新登录")
    }

    val onLogout: () -> Unit = {
        Store.clear()
        token = null
    }

    // 外观选择：0=跟随系统 1=浅色 2=深色（Miuix 官方 ThemeController 动态切换）
    val controller = remember(themeMode) {
        when (themeMode) {
            1 -> ThemeController(ColorSchemeMode.Light)
            2 -> ThemeController(ColorSchemeMode.Dark)
            else -> ThemeController(ColorSchemeMode.System)
        }
    }

    MiuixTheme(controller = controller) {
        MainScreen(
            token = token,
            themeMode = themeMode,
            onThemeModeChange = { mode ->
                Store.themeMode = mode
                themeMode = mode
            },
            barStyle = barStyle,
            onBarStyleChange = { style ->
                // 与 HyperFlow 一致：液态玻璃意图独立于悬浮开关保存。
                // style=0（关悬浮）时不清意图，重新开悬浮时恢复上一次的液态玻璃状态
                if (style != 0) Store.glassOn = (style == 2)
                Store.barStyle = style
                barStyle = style
            },
            onLogout = onLogout,
            authVisible = authVisible,
            onAuthDismiss = {
                authVisible = false
                pendingAction = null
            },
            onNeedLogin = onNeedLogin,
            onLoginRequested = onLoginRequested,
            onLoggedIn = onLoggedIn,
            onSessionExpired = onSessionExpired,
            onError = showError,
            errorVisible = errorVisible,
            errorTitle = errorTitle,
            errorMessage = errorMessage,
            onErrorDismiss = { errorVisible = false },
        )
    }
}
