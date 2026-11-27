package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 全屏二级页宿主（独立窗口）。
 *
 * 为什么不用「隐藏 MainScreen 顶栏/底栏 + 在原地换内容」那套：
 * 那样每进出一次二级页，Scaffold 的 topBar 就被移除/重建一次，
 * 内容区高度、大标题层、底栏都跟着重排一遍 —— 用户看到的「闪一下」就是它。
 * 二级页放进独立 Dialog 窗口后，主界面从头到尾一帧都不变，二级页只是盖在上面。
 *
 * ⚠️ 但窗口本身还有第二处闪：系统给 Dialog 默认叠一层 dim（背后变暗），
 * 开关窗口时明暗突变一次，观感同样是一下闪。所以这里强制：
 *   - dimAmount = 0（二级页自己是全屏不透明底，不需要背景变暗）
 *   - windowAnimations = 0（关掉系统窗口淡入淡出，避免和内容首帧打架）
 *
 * ⚠️ 第三个坑：弹窗宿主。Miuix 的 OverlayDialog 要找一个 Scaffold 作为宿主，
 * 不包 Scaffold 的话，二级页里触发的确认框/提示框会被解析到【主窗口】的宿主上，
 * 于是被二级页窗口整个盖住 —— 表现就是「在账户页点退出，什么都不弹，退回设置页才看到」。
 * 所以这里自己包一层 Scaffold 提供宿主，调用方把要在这个窗口里弹的对话框放进 overlay。
 */
@Composable
fun SubPageWindow(
    show: Boolean,
    onDismiss: () -> Unit,
    overlay: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    if (!show) return
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        DisposableEffect(Unit) {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                w.setDimAmount(0f)
                w.setWindowAnimations(0)
            }
            onDispose { }
        }
        // 只提供弹窗宿主，不占任何 inset/边距（二级页自己有自己的顶栏）
        Scaffold(
            containerColor = MiuixTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets(0),
        ) { _ ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MiuixTheme.colorScheme.surface),
            ) {
                content()
                overlay()
            }
        }
    }
}
