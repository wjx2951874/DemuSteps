package com.demu.steps.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon

/**
 * 页面加号（FAB）——右下角，但不贴边、不压悬浮底栏。
 *
 * 位置口径（对齐 InstallerX / KernelSU Manager 的右下角 FAB）：
 * - 固定底栏（barStyle 0）：内容区已被 Scaffold 让位，离底 16dp 即可
 * - 悬浮胶囊 / 液态玻璃（barStyle 1/2）：胶囊离底 28dp（有导航条时 8dp+inset）、胶囊高 64dp，
 *   加号必须抬到胶囊之上再加 12dp 间距，否则会和胶囊同高、贴在右边很难看
 * 右侧统一留 20dp，与页面内容边距视觉对齐而不贴屏幕边。
 */
@Composable
fun BoxScope.DemuFab(
    barStyle: Int,
    imageVector: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val capsuleBottom = if (navBottom != 0.dp) 8.dp + navBottom else 28.dp
    val bottomPadding = if (barStyle == 0) 16.dp else capsuleBottom + 64.dp + 12.dp

    FloatingActionButton(
        onClick = onClick,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 20.dp, bottom = bottomPadding),
    ) {
        Icon(imageVector = imageVector, contentDescription = contentDescription)
    }
}
