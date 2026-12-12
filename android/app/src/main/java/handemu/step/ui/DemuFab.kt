package com.handemu.step.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 页面加号（FAB）——**逐项照抄 KernelSU Manager 的 Miuix 版实现**
 * （`manager/.../ui/screen/module/ModuleMiuix.kt`，tiann/KernelSU main 分支）：
 *
 * ```kotlin
 * FloatingActionButton(
 *     modifier = Modifier
 *         .padding(bottom = bottomInnerPadding + 20.dp, end = 20.dp)
 *         .border(0.05.dp, colorScheme.outline.copy(alpha = 0.5f), CircleShape),
 *     shadowElevation = 0.dp,
 *     onClick = { ... },
 *     content = { Icon(Add, ..., modifier = Modifier.size(40.dp), tint = colorScheme.onPrimary) },
 * )
 * ```
 *
 * 与 Miuix 默认值的三处差异（这些正是「原生观感」的关键）：
 * 1. `shadowElevation = 0.dp` —— **无阴影**（Miuix 默认 4dp，HyperOS 风格不堆重阴影）
 * 2. 一圈 `0.05.dp` 极细描边 `outline @ 50%` —— 靠描边描出轮廓而非投影
 * 3. 图标 40dp（FAB 本体 60dp），配色 `onPrimary`
 *
 * 位置：`end = 20.dp`；`bottom` 在有悬浮胶囊时抬到胶囊之上（胶囊离底 28dp / 有导航条时
 * 8dp+inset，胶囊高 64dp，再加 12dp 间距），固定底栏时 16.dp。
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
        shadowElevation = 0.dp,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 20.dp, bottom = bottomPadding)
            .border(
                width = 0.05.dp,
                color = MiuixTheme.colorScheme.outline.copy(alpha = 0.5f),
                shape = CircleShape,
            ),
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            modifier = Modifier.size(40.dp),
            tint = MiuixTheme.colorScheme.onPrimary,
        )
    }
}
