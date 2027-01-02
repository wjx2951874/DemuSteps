package com.handemu.step.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Miuix 原生返回按钮（照抄 InstallerX MiuixButtons.kt：IconButton + Back 图标，零自绘）。
 * 用于二级页 TopAppBar.navigationIcon，与 MIUIX 系统返回手势观感一致。
 */
@Composable
fun MiuixBackButton(
    modifier: Modifier = Modifier,
    iconTint: Color = MiuixTheme.colorScheme.onSurface,
    contentDescription: String = "返回",
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier,
    ) {
        Icon(
            imageVector = rememberMiuixIcon(MiuixIcons.Symbol.Back),
            contentDescription = contentDescription,
            tint = iconTint,
        )
    }
}
