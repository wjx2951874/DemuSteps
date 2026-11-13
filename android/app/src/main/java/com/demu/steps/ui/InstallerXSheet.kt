package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * InstallerX Miuix 分支弹窗范式复刻（wxxsfxyzm/InstallerX-Revived，GPL-3.0）。
 *
 * 用户点名要的「MIUI X 安装确认弹窗」= Miuix 底部弹层 + InstallConfirmContent 内容结构：
 *   - 86dp 大圆角图标 → title3 Bold 标题 → 主色提示卡 → 底部双 TextButton（取消/主操作，各 weight(1f)）
 * 这里提供内容区组件；弹层容器（OverlayBottomSheet / WindowBottomSheet）由调用方选择。
 */

/** 主色圆角图标块（KSU/MIUI 应用图标同款观感）。 */
@Composable
fun MiuixIconBlock(
    imageVector: ImageVector,
    modifier: Modifier = Modifier,
    background: Color = MiuixTheme.colorScheme.primary,
    tint: Color = Color.White,
    iconSize: Int = 40,
) {
    Box(
        modifier = modifier.clip(RoundedCornerShape(20.dp)).background(background),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize.dp),
        )
    }
}

/** 信息行头部：图标块 + 主标题 + 副标题（添加账号 / 刷步弹窗顶部用）。 */
@Composable
fun MiuixSheetHeader(
    imageVector: ImageVector,
    title: String,
    subtitle: String? = null,
    iconSize: Int = 56,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiuixIconBlock(
            imageVector = imageVector,
            modifier = Modifier.size(iconSize.dp),
            iconSize = if (iconSize >= 56) 28 else 20,
        )
        Spacer(Modifier.width(16.dp))
        Column {
            Text(
                text = title,
                style = MiuixTheme.textStyles.title3,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onSurface,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                )
            }
        }
    }
}

/** 提示卡（InstallerX MiuixInstallerTipCard 复刻）：primaryContainer 25% 底 + 主色 SemiBold 文字。 */
@Composable
fun MiuixTipCard(text: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(
            color = MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
            contentColor = MiuixTheme.colorScheme.onSurface,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * InstallerX InstallConfirmContent 复刻：贴底弹层内的确认内容区。
 *
 * @param icon 86dp 大圆角图标（传 MiuixIconBlock 等）
 * @param title 居中粗体标题（title3）
 * @param tip 主色提示（TipCard）
 * @param confirmText 主操作按钮文案（蓝色）
 * @param onCancel 取消（secondaryContainer 底色按钮）
 * @param onConfirm 主操作
 * @param confirmEnabled 主操作是否可用（如验证中/输入未完成）
 * @param content 可选内容区：插在提示卡与底部按钮之间（单选/输入等业务表单）
 */
@Composable
fun MiuixConfirmContent(
    icon: @Composable (() -> Unit)?,
    title: String,
    tip: String,
    confirmText: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    confirmEnabled: Boolean = true,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    LazyColumn(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth(),
    ) {
        item {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(top = 16.dp, bottom = 24.dp),
            ) {
                if (icon != null) {
                    Box(modifier = Modifier.size(86.dp)) { icon() }
                } else {
                    Spacer(modifier = Modifier.size(86.dp))
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.title3,
                    color = MiuixTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        }

        item {
            MiuixTipCard(text = tip)
        }

        if (content != null) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                ) { content() }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(top = 24.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onCancel,
                    text = "取消",
                    colors = ButtonDefaults.textButtonColors(
                        color = MiuixTheme.colorScheme.secondaryContainer,
                        textColor = MiuixTheme.colorScheme.onSecondaryContainer,
                    ),
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onConfirm,
                    enabled = confirmEnabled,
                    text = confirmText,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 结果/详情弹层内容：图标块 + 标题 + 副标题 + 内容 + 单个「完成」按钮（InstallerX 安装完成同款）。 */
@Composable
fun MiuixResultContent(
    icon: ImageVector?,
    title: String,
    subtitle: String? = null,
    confirmText: String = "完成",
    onConfirm: () -> Unit,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    LazyColumn(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth(),
    ) {
        item {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 12.dp, bottom = 20.dp),
            ) {
                if (icon != null) {
                    MiuixIconBlock(
                        imageVector = icon,
                        modifier = Modifier.size(76.dp),
                        iconSize = 34,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.title3,
                    color = MiuixTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = subtitle,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            }
        }
        if (content != null) {
            item {
                Column(modifier = Modifier.fillMaxWidth()) { content() }
            }
        }
        item {
            TextButton(
                onClick = onConfirm,
                text = confirmText,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(top = 24.dp, bottom = 24.dp),
            )
        }
    }
}
