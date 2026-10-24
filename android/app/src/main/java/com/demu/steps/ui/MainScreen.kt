package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.highlight.Highlight
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Alarm
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Timer
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 主界面三 Tab：刷步 / 自动化 / 设置。
 * 游客（token = null）也可进入本界面，各 Tab 自行决定登录拦截与空态展示。
 * 底栏形态：0=默认固定导航栏 1=悬浮胶囊 2=液态玻璃悬浮（Store.barStyle）。
 */
@Composable
fun MainScreen(
    token: String?,
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    barStyle: Int,
    onBarStyleChange: (Int) -> Unit,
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
    val items = remember {
        listOf(
            NavigationItem("刷步", MiuixIcons.Alarm),
            NavigationItem("自动化", MiuixIcons.Timer),
            NavigationItem("设置", MiuixIcons.Settings),
        )
    }

    val surfaceColor = MiuixTheme.colorScheme.surface
    val backdrop = rememberLayerBackdrop {
        drawRect(surfaceColor)
        drawContent()
    }

    Scaffold(
        bottomBar = {
            when (barStyle) {
                0 -> NavigationBar {
                    items.forEachIndexed { index, item ->
                        NavigationBarItem(
                            selected = selected == index,
                            onClick = { selected = index },
                            icon = item.icon,
                            label = item.label,
                        )
                    }
                }

                1 -> Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    FloatingNavigationBar(
                        color = MiuixTheme.colorScheme.surface,
                    ) {
                        items.forEachIndexed { index, item ->
                            FloatingNavigationBarItem(
                                selected = selected == index,
                                onClick = { selected = index },
                                icon = item.icon,
                                label = item.label,
                            )
                        }
                    }
                }

                else -> {
                    val dark = when (themeMode) {
                        1 -> false
                        2 -> true
                        else -> isSystemInDarkTheme()
                    }
                    val highlight = remember(dark) {
                        if (dark) Highlight.GlassStrokeMiddleDark else Highlight.GlassStrokeMiddleLight
                    }
                    Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        FloatingNavigationBar(
                            modifier = Modifier.textureBlur(
                                backdrop = backdrop,
                                shape = RoundedCornerShape(FloatingToolbarDefaults.CornerRadius),
                                blurRadius = 25f,
                                colors = BlurDefaults.blurColors(
                                    blendColors = listOf(
                                        BlendColorEntry(color = MiuixTheme.colorScheme.surfaceContainer.copy(0.6f)),
                                    ),
                                ),
                                highlight = highlight,
                            ),
                            color = Color.Transparent,
                        ) {
                            items.forEachIndexed { index, item ->
                                FloatingNavigationBarItem(
                                    selected = selected == index,
                                    onClick = { selected = index },
                                    icon = item.icon,
                                    label = item.label,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = if (barStyle == 2) {
                Modifier.fillMaxSize().layerBackdrop(backdrop)
            } else {
                Modifier.fillMaxSize()
            },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                when (selected) {
                    0 -> StepTab(
                        token = token,
                        onNeedLogin = onNeedLogin,
                        onSessionExpired = onSessionExpired,
                        onError = onError,
                    )

                    1 -> AutomationTab(
                        token = token,
                        onNeedLogin = onNeedLogin,
                        onSessionExpired = onSessionExpired,
                        onError = onError,
                    )

                    else -> SettingsTab(
                        token = token,
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                        barStyle = barStyle,
                        onBarStyleChange = onBarStyleChange,
                        onLoginRequested = onLoginRequested,
                        onLogout = onLogout,
                        onSessionExpired = onSessionExpired,
                        onError = onError,
                    )
                }
            }

            // 登录/注册全屏覆盖层（覆盖底部导航，游客主动或被拦截时弹出）
            if (authVisible) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MiuixTheme.colorScheme.surface),
                ) {
                    LoginScreen(
                        onClose = onAuthDismiss,
                        onLoggedIn = onLoggedIn,
                    )
                }
            }

            // 全局错误弹窗宿主（OverlayDialog 依赖本 Scaffold 的弹窗宿主）
            InfoDialog(
                title = errorTitle,
                message = errorMessage,
                show = errorVisible,
                onDismiss = onErrorDismiss,
            )
        }
    }
}
