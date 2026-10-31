package com.demu.steps.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.demu.steps.data.Store

/**
 * 主题与显示（独立二级页）—— 与 HyperFlow beta `ThemeSettingsScreen`(Route.Theme) 逐项对齐：
 * - 顶部返回栏：裸 Row(56.dp) + 文字「←」可点 + 标题「主题与显示」
 * - 内容：SmallTitle("外观") + Card 内三个条目
 * - 深色模式：ArrowPreference 循环切换，summary 只显示当前值
 * - 悬浮导航栏：SwitchPreference
 * - 液态玻璃：SwitchPreference，仅悬浮开启时显示
 *
 * 本页在 SettingsTab 内部以状态切换渲染（不覆盖 Scaffold），因此悬浮底栏仍然保留，
 * 与 HyperFlow 的「二级页走返回栈、主底栏正常保留」行为一致。
 */
@Composable
fun AppearanceScreen(
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    barStyle: Int,
    onBarStyleChange: (Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sScroll = rememberScrollState()
    // 滚动 tick：驱动液态玻璃 backdrop 重录（滚动不黑块），与 HyperFlow 同款
    LaunchedEffect(sScroll) {
        androidx.compose.runtime.snapshotFlow { sScroll.value }.collect { ScrollTick.value++ }
    }

    // 深色模式 summary：0=跟随系统 1=浅色 2=深色（只显示当前值，不写「当前：…（点击切换）」）
    val themeSummary = when (themeMode) {
        1 -> "浅色"
        2 -> "深色"
        else -> "跟随系统"
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 顶部返回栏（HyperFlow 原样：不套 TopAppBar，用裸 Row + 「←」文字按钮）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "←",
                fontSize = 24.sp,
                color = MiuixTheme.colorScheme.onBackground,
                modifier = Modifier
                    .clickable { onBack() }
                    .padding(12.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "主题与显示",
                fontSize = 20.sp,
                color = MiuixTheme.colorScheme.onBackground,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(sScroll)
                .padding(horizontal = 12.dp),
        ) {
            Spacer(Modifier.height(8.dp))

            // ===== 外观 =====
            SmallTitle(text = "外观")

            Card(modifier = Modifier.fillMaxWidth()) {
                Column {
                    ArrowPreference(
                        title = "深色模式",
                        summary = themeSummary,
                        onClick = { onThemeModeChange((themeMode + 1) % 3) },
                    )
                    SwitchPreference(
                        title = "悬浮导航栏",
                        summary = if (barStyle != 0) "已开启悬浮导航栏" else "关闭后使用系统导航栏",
                        checked = barStyle != 0,
                        // 重新开启时恢复上一次的液态玻璃开关状态（HyperFlow nav_float/glass_effect 同构）
                        onCheckedChange = {
                            onBarStyleChange(if (it && Store.glassOn) 2 else if (it) 1 else 0)
                        },
                    )
                    // 液态玻璃（仅悬浮开启时显示）
                    if (barStyle != 0) {
                        SwitchPreference(
                            title = "液态玻璃",
                            summary = if (barStyle == 2) "已开启系统级液态玻璃" else "关闭后使用系统默认外观",
                            checked = barStyle == 2,
                            onCheckedChange = { onBarStyleChange(if (it) 2 else 1) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            // 悬浮底栏避让（对应 HyperFlow MainHolder.bottomPad）
            Spacer(Modifier.height(if (barStyle != 0) 96.dp else 0.dp))
        }
    }
}
