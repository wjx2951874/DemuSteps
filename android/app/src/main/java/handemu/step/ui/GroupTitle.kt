package com.handemu.step.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 分组小标题（HyperFlow `CommonUi.kt` 的 `GroupTitle` 原样搬运）。
 *
 * ⚠️ 与 Miuix 自带的 `SmallTitle` **不是一回事**，不要互相替换：
 * | | HyperFlow GroupTitle | Miuix SmallTitle |
 * |---|---|---|
 * | 字阶 | `textStyles.body2` | `textStyles.subtitle`（14.sp，自带 Bold） |
 * | 颜色 | `onBackground.copy(alpha = 0.5f)` | `colorScheme.onBackgroundVariant` |
 * | 内边距 | start 16.dp / top 16.dp / bottom 8.dp | `PaddingValues(28.dp, 8.dp)` |
 *
 * 用户实测反馈"分组小字不对"就是之前误用了 `SmallTitle`（字更粗、左边距 28dp 明显偏右）。
 */
@Composable
fun GroupTitle(text: String) {
    Text(
        text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}
