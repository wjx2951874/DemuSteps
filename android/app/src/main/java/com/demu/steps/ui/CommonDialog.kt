package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * HyperFlow 通用弹窗容器（MIUI/HyperOS 风格卡片，Popup 覆盖层实现）。
 *
 * 移植自 HyperFlow beta（v1.1.0-beta50）：不依赖系统 Dialog / Miuix OverlayDialog，
 * 用 Compose Popup 全屏覆盖层。Root 设备（KernelSU/LSPosed）上系统 Dialog 会闪退，
 * App 内覆盖层稳定。视觉：遮罩黑 0.35、圆角 28dp、深色模式浅黑卡片 #262626。
 */
@Composable
fun HyperDialog(
    show: Boolean,
    title: String? = null,
    summary: String? = null,
    onDismiss: () -> Unit,
    centered: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    if (!show) return
    Popup(
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true, excludeFromSystemGesture = true),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { onDismiss() },
            contentAlignment = if (centered) Alignment.Center else Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        if (MiuixTheme.colorScheme.background.luminance() < 0.5f)
                            Color(0xFF262626)
                        else MiuixTheme.colorScheme.surface,
                    )
                    // 消费卡片内点击，防止冒泡到遮罩误关
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {}
                    .padding(horizontal = 26.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (title != null) {
                    Text(
                        text = title,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                }
                if (summary != null) {
                    Text(
                        text = summary,
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(20.dp))
                }
                content()
            }
        }
    }
}

/** 单按钮提示弹窗（HyperFlow 同款：居中卡片 + 底部蓝色主按钮）。 */
@Composable
fun InfoDialog(
    title: String,
    message: String,
    show: Boolean,
    onDismiss: () -> Unit,
) {
    HyperDialog(
        title = title,
        summary = message,
        show = show,
        onDismiss = onDismiss,
    ) {
        Row(Modifier.fillMaxWidth()) {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.weight(1f),
            ) { Text("确定") }
        }
    }
}

/** 双按钮确认弹窗：左白取消 + 右蓝确认（删除类 confirmDanger=true 时红色）。 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "确定",
    confirmDanger: Boolean = false,
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val confirmColors = if (confirmDanger) {
        ButtonDefaults.buttonColors(
            color = MiuixTheme.colorScheme.error,
            contentColor = MiuixTheme.colorScheme.onError,
        )
    } else {
        ButtonDefaults.buttonColorsPrimary()
    }
    HyperDialog(
        title = title,
        summary = message,
        show = show,
        onDismiss = onDismiss,
    ) {
        Row(Modifier.fillMaxWidth()) {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(),
                modifier = Modifier.weight(1f),
            ) { Text("取消") }
            Spacer(Modifier.width(20.dp))
            Button(
                onClick = {
                    onConfirm()
                    onDismiss()
                },
                colors = confirmColors,
                modifier = Modifier.weight(1f),
            ) { Text(confirmText) }
        }
    }
}
