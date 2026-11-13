package com.demu.steps.web

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.demu.steps.data.Store
import com.demu.steps.ui.AutomationTab
import com.demu.steps.ui.InfoDialog
import com.demu.steps.ui.LoginScreen
import com.demu.steps.ui.SettingsTab
import com.demu.steps.ui.StepTab
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Timer
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import com.demu.steps.ui.DemuIcons
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 网页主界面：与 APK 的 MainScreen 同构（同一份 Tab 内容、同一套 Miuix 组件、同样的大标题折叠）。
 * 差异只在底栏：浏览器没有 AGSL 液态玻璃，改用 Miuix 原生 NavigationBar。
 * 页面整体按手机宽度（≤520dp）居中，桌面上看到的也是手机版式。
 */
@Composable
fun WebMainScreen(
    token: String?,
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    onLogout: () -> Unit,
    authVisible: Boolean,
    onAuthDismiss: () -> Unit,
    onNeedLogin: (() -> Unit) -> Unit,
    onLoginRequested: () -> Unit,
    onLoggedIn: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onError: (String, String) -> Unit,
    errorVisible: Boolean,
    errorTitle: String,
    errorMessage: String,
    onErrorDismiss: () -> Unit,
) {
    var selected by remember { mutableIntStateOf(0) }
    var subPageVisible by remember { mutableStateOf(false) }
    var autoRecordOpen by remember { mutableStateOf(false) }

    val items: List<Pair<ImageVector, String>> = remember {
        listOf(
            DemuIcons.Run to "刷步",
            MiuixIcons.Timer to "自动化",
            MiuixIcons.Settings to "设置",
        )
    }
    val topBarScroll = MiuixScrollBehavior()

    Box(
        modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxHeight()
                .fillMaxWidth(),
        ) {
            Scaffold(
                modifier = Modifier.nestedScroll(topBarScroll.nestedScrollConnection),
                contentWindowInsets = if (subPageVisible) WindowInsets(0) else WindowInsets.statusBars,
                topBar = {
                    if (!subPageVisible) {
                        TopAppBar(
                            title = items[selected].second,
                            largeTitle = items[selected].second,
                            color = MiuixTheme.colorScheme.surface,
                            titleColor = MiuixTheme.colorScheme.onSurface,
                            largeTitleColor = MiuixTheme.colorScheme.onSurface,
                            scrollBehavior = topBarScroll,
                            actions = {
                                if (selected == 1) {
                                    IconButton(onClick = { autoRecordOpen = true }) {
                                        Icon(
                                            imageVector = MiuixIcons.Info,
                                            contentDescription = "执行记录",
                                            tint = MiuixTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            },
                        )
                    }
                },
                bottomBar = {
                    if (!subPageVisible) {
                        NavigationBar {
                            items.forEachIndexed { i, (icon, label) ->
                                NavigationBarItem(
                                    selected = selected == i,
                                    onClick = { selected = i },
                                    icon = icon,
                                    label = label,
                                    badge = null,
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    when (selected) {
                        0 -> StepTab(
                            token = token,
                            barStyle = 0,
                            onNeedLogin = onNeedLogin,
                            onSessionExpired = onSessionExpired,
                            onError = onError,
                            onSubPageChange = { subPageVisible = it },
                        )
                        1 -> AutomationTab(
                            token = token,
                            barStyle = 0,
                            onNeedLogin = onNeedLogin,
                            onSessionExpired = onSessionExpired,
                            onError = onError,
                            onSubPageChange = { subPageVisible = it },
                            recordOpen = autoRecordOpen,
                            onRecordOpenChange = { autoRecordOpen = it },
                        )
                        else -> SettingsTab(
                            token = token,
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            barStyle = 0,
                            onBarStyleChange = {},
                            onLoginRequested = onLoginRequested,
                            onLogout = onLogout,
                            onSessionExpired = onSessionExpired,
                            onError = onError,
                            onSubPageChange = { subPageVisible = it },
                        )
                    }
                }

                InfoDialog(
                    title = errorTitle,
                    message = errorMessage,
                    show = errorVisible,
                    onDismiss = onErrorDismiss,
                )
            }
        }
    }

    if (authVisible) {
        Box(
            modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface),
        ) {
            LoginScreen(onClose = onAuthDismiss, onLoggedIn = onLoggedIn)
        }
    }
}

/** 网页应用入口：装配逻辑与 APK 的 DemuApp 完全一致（同一份状态机） */
@Composable
fun WebApp() {
    var token by remember { mutableStateOf(Store.token) }
    var themeMode by remember { mutableIntStateOf(Store.themeMode) }
    var authVisible by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    var errorVisible by remember { mutableStateOf(false) }
    var errorTitle by remember { mutableStateOf("提示") }
    var errorMessage by remember { mutableStateOf("") }

    val showError: (String, String) -> Unit = { title, message ->
        errorTitle = title
        errorMessage = message
        errorVisible = true
    }
    val onNeedLogin: (() -> Unit) -> Unit = { action ->
        pendingAction = action
        authVisible = true
    }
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
    val controller = remember(themeMode) {
        when (themeMode) {
            1 -> ThemeController(ColorSchemeMode.Light)
            2 -> ThemeController(ColorSchemeMode.Dark)
            else -> ThemeController(ColorSchemeMode.System)
        }
    }

    MiuixTheme(controller = controller) {
        WebMainScreen(
            token = token,
            themeMode = themeMode,
            onThemeModeChange = { mode ->
                Store.themeMode = mode
                themeMode = mode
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
