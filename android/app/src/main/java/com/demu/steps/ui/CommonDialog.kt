package com.demu.steps.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog

/**
 * 通用 Miuix 提示弹窗：标题 + 正文 + 单个蓝色「确定」按钮。
 * 必须位于 Miuix Scaffold 组合树内（OverlayDialog 依赖 Scaffold 提供的弹窗宿主）。
 */
@Composable
fun InfoDialog(
    title: String,
    message: String,
    show: Boolean,
    onDismiss: () -> Unit,
) {
    OverlayDialog(
        title = title,
        summary = message,
        show = show,
        onDismissRequest = onDismiss,
    ) {
        TextButton(
            text = "确定",
            onClick = onDismiss,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 双按钮确认弹窗：取消 + 确认（主色蓝），用于删除、退出登录等需要二次确认的动作。 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "确定",
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    OverlayDialog(
        title = title,
        summary = message,
        show = show,
        onDismissRequest = onDismiss,
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            TextButton(
                text = confirmText,
                onClick = {
                    onConfirm()
                    onDismiss()
                },
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.weight(1f),
            )
        }
    }
}
