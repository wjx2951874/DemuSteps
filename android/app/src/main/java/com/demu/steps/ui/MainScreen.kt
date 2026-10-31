package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsRun
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Timer
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.demu.steps.ui.hyperbar.LiquidNavBar

/**
 * 全局滚动 tick：页面滚动时 +1，内容容器 graphicsLayer 读它建立依赖
 * → 滚动即重绘 → glassBackdrop 每帧重录（液态玻璃滚动不黑块，HyperFlow 同款机制）。
 */
object ScrollTick {
    var value by mutableLongStateOf(0L)
}

/**
 * 主界面三 Tab：刷步 / 自动化 / 设置。
 * 游客（token = null）也可进入本界面，各 Tab 自行决定登录拦截与空态展示。
 * 底栏形态（HyperFlow beta 同款 LiquidNavBar）：
 *   0=默认固定导航栏（bottomBar 槽） 1=悬浮胶囊（overlay） 2=液态玻璃悬浮（overlay+backdrop，默认）
 * 结构对齐 HyperFlow：悬浮胶囊放录制容器之外（不污染 backdrop 录制层），不黑、不递归、不闪退。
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
            // 跑步图标：Miuix icons 0.9.4 extended 无步数/跑步类图标，改用 material 扩展图标
            NavigationItem("刷步", Icons.Rounded.DirectionsRun),
            NavigationItem("自动化", MiuixIcons.Timer),
            NavigationItem("设置", MiuixIcons.Settings),
        )
    }
    val navItems: List<Pair<ImageVector, String>> = remember { items.map { it.icon to it.label } }

    val surface = MiuixTheme.colorScheme.surface
    // 液态玻璃 backdrop：捕获页面内容供悬浮胶囊折射（仅液态模式创建；普通/悬浮走空 backdrop）
    val glassBackdrop = if (barStyle == 2) {
        rememberLayerBackdrop {
            drawRect(surface)
            drawContent()
        }
    } else {
        null
    }

    Scaffold(
        bottomBar = {
            // 普通模式：固定导航栏走槽（内容自动避让）
            if (barStyle == 0) {
                LiquidNavBar(
                    selectedTabIndex = selected,
                    onTabSelected = { selected = it },
                    items = navItems,
                    floatEnabled = false,
                    glassEnabled = false,
                    backdrop = null,
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // 录制容器：液态玻璃开启时把页面内容录进 backdrop（胶囊在容器外，不递归）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(surface)
                    .then(
                        if (barStyle == 2) Modifier.layerBackdrop(glassBackdrop!!) else Modifier,
                    ),
            ) {
                when (selected) {
                    0 -> StepTab(
                        token = token,
                        barStyle = barStyle,
                        onNeedLogin = onNeedLogin,
                        onSessionExpired = onSessionExpired,
                        onError = onError,
                    )

                    1 -> AutomationTab(
                        token = token,
                        barStyle = barStyle,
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

            // 悬浮胶囊 overlay：录制容器之外（不污染录制层）、内容 Box 之内（采样坐标同根可换算）
            if (barStyle != 0) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    LiquidNavBar(
                        selectedTabIndex = selected,
                        onTabSelected = { selected = it },
                        items = navItems,
                        floatEnabled = true,
                        glassEnabled = barStyle == 2,
                        backdrop = glassBackdrop,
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
