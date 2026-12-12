package com.handemu.step.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * 二级页宿主（主窗口内绘制，不是独立窗口）。
 *
 * 为什么不能再用独立 Dialog 窗口：
 *   Miuix 的弹层（OverlayDialog / OverlaySpinnerPreference 展开的下拉 / ConfirmDialog）
 *   不创建任何窗口——反编译 MiuixPopupUtils 里没有一处 androidx.compose.ui.window.Popup，
 *   它们全部画在【根 Scaffold 的 MiuixPopupHost】里，全局只有这一个宿主。
 *   二级页一旦放进独立 Dialog 窗口，弹层仍旧被送去主窗口的宿主，
 *   于是被二级页盖住 —— 表现就是「点下拉/点退出，什么都不弹」。
 *   这是「独立窗口」和「二级页里用 Miuix 原生弹层」两个需求的硬冲突，只能二选一。
 *
 * 现在选的是：二级页回到主窗口，做成盖在 Scaffold 之上的一层。
 *   - 同一个窗口 → Miuix 弹层照常显示，样式就是设置页那套
 *   - 主界面不改 inset、不重建（Tab 内容始终在组合中），退出时不会整页重排
 *   - 覆盖层满屏不透明、含状态栏区域，底下偶尔的重排用户看不见
 *
 * 用法保持不变：`SubPageWindow(show, onDismiss) { 内容 }`，
 * 内容通过 [SubPageHost] 注册到 MainScreen 顶层渲染。
 */
object SubPageHost {
    /** 当前二级页内容；null 表示没有二级页。读取它会建立快照依赖，宿主据此重组。 */
    var content by mutableStateOf<(@Composable () -> Unit)?>(null)
        private set
    var onDismiss by mutableStateOf<(() -> Unit)?>(null)
        private set

    val visible: Boolean
        get() = content != null

    fun show(content: @Composable () -> Unit, dismiss: () -> Unit) {
        this.content = content
        this.onDismiss = dismiss
    }

    fun clear() {
        content = null
        onDismiss = null
    }
}

/**
 * 注册一个二级页。本身不绘制任何东西，绘制在 MainScreen 顶层。
 *
 * 内容用 rememberUpdatedState 包一层：内容 lambda 随调用方状态更新，
 * 注册只在进出时做一次（DisposableEffect），避免每帧写入状态造成重组死循环。
 */
@Composable
fun SubPageWindow(
    show: Boolean,
    onDismiss: () -> Unit,
    overlay: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val latestContent = rememberUpdatedState(content)
    val latestOverlay = rememberUpdatedState(overlay)
    val latestDismiss = rememberUpdatedState(onDismiss)
    DisposableEffect(show) {
        if (show) {
            SubPageHost.show(
                content = {
                    Box(modifier = Modifier.fillMaxSize()) {
                        latestContent.value()
                        latestOverlay.value()
                    }
                },
                dismiss = { latestDismiss.value() },
            )
        }
        onDispose {
            if (show) SubPageHost.clear()
        }
    }
}
