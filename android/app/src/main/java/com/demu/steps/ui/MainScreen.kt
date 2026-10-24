package com.demu.steps.ui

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
import top.yukonga.miuix.kmp.icon.extended.ListView
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Timer
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 主界面：悬浮液态玻璃导航栏（Miuix 官方 FloatingNavigationBar + textureBlur，
 * 结构遵循 HyperFlow 约束：Scaffold bottomBar 槽 + 胶囊内部 rememberLayerBackdrop 自捕获）
 */
@Composable
fun MainScreen(
    token: String,
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    onLogout: () -> Unit,
) {
    var selected by remember { mutableIntStateOf(0) }
    val items = remember {
        listOf(
            NavigationItem("刷步", MiuixIcons.Alarm),
            NavigationItem("定时", MiuixIcons.Timer),
            NavigationItem("记录", MiuixIcons.ListView),
            NavigationItem("我的", MiuixIcons.Settings),
        )
    }

    val surfaceColor = MiuixTheme.colorScheme.surface
    val backdrop = rememberLayerBackdrop {
        drawRect(surfaceColor)
        drawContent()
    }

    Scaffold(
        bottomBar = {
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
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .padding(padding),
        ) {
            when (selected) {
                0 -> StepTab(token = token)
                1 -> CronTab(token = token)
                2 -> LogTab(token = token)
                else -> MineTab(token = token, themeMode = themeMode, onThemeModeChange = onThemeModeChange, onLogout = onLogout)
            }
        }
    }
}
