package com.demu.steps.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import top.yukonga.miuix.kmp.basic.Button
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

/**
 * 带键盘输入的底部面板：用独立 `Dialog` 窗口承载，而不是 App 内覆盖层（OverlayBottomSheet）。
 *
 * OverlayBottomSheet 是 root scaffold 覆盖层，键盘弹起时窗口被系统 `ADJUST_PAN` 整体平移，
 * 面板会跟着页面一起漂、底部按钮被遮；独立 Dialog 窗口 + `imePadding()` 才是稳定做法：
 *  - `usePlatformDefaultWidth = false` + `decorFitsSystemWindows = false` 让窗口自己吃 inset
 *  - `BoxWithConstraints(imePadding(), BottomCenter)` 由 imePadding 缩约束，读 `maxHeight` 算面板上限
 *  - 不再自己读 `WindowInsets.ime` 二次相减（那样会算成全屏高，面板飞上去）
 * 这套参数来自 HyperRecorder 实机验证 + 同作者 HyperFlow / DemuSteps 的实现。
 */
@Composable
fun MiuixDialogSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (!show) return
    Dialog(
        onDismissRequest = onDismissRequest,
        // 只传 usePlatformDefaultWidth：`decorFitsSystemWindows` 在网页（wasm）侧不存在，
        // 这份源码 APK/Web 共用，照 DemuAccountPage 的做法保持一致。
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().imePadding(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val maxHeightDp = with(LocalDensity.current) { constraints.maxHeight.toDp() } - 12.dp
            // 面板撑满屏宽（Miuix bottom sheet 的 outsideMargin = 0），左右留白交给内容层的
            // insideMargin 24dp；否则按钮会贴到 16dp 处，和之前 sheet 的 24dp 对不上。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // Dialog 窗口本身已避开导航栏，面板底部不再额外留 12dp，
                    // 否则按钮会被「窗口 inset + 12dp」抬高一截，和原来贴底的 sheet 对不上。
                    .heightIn(max = maxHeightDp.coerceAtLeast(220.dp))
                    .clip(RoundedCornerShape(28.dp))
                    .background(MiuixTheme.colorScheme.background),
            ) {
                // 系统同款拖拽条（Miuix DragHandleArea 口径）：24dp 区域居中放 45dp×4dp、圆角 2dp 的条
                Box(
                    modifier = Modifier.fillMaxWidth().height(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(45.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.2f)),
                    )
                }
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) { content() }
            }
        }
    }
}

/**
 * 状态徽标：细圆环 + 环内对号（成功）/ 叉号（失败）。
 * 之前是 76dp 蓝底方块 + 白勾，用户嫌难看；现在只留 2dp 细环 + 2.6dp 线条，
 * 跟加载器（细环 + 环上点）同一套语言：轻、不抢标题。
 */
@Composable
fun MiuixStatusBadge(
    ok: Boolean,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 58.dp,
) {
    val color = if (ok) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.error
    Canvas(modifier = modifier.size(size)) {
        val stroke = 2.dp.toPx()
        drawCircle(
            color = color,
            radius = (this.size.minDimension - stroke) / 2f,
            style = Stroke(width = stroke),
        )
        val w = this.size.width
        val h = this.size.height
        val line = 2.6.dp.toPx()
        if (ok) {
            drawLine(color, Offset(w * 0.30f, h * 0.52f), Offset(w * 0.43f, h * 0.66f), strokeWidth = line, cap = StrokeCap.Round)
            drawLine(color, Offset(w * 0.43f, h * 0.66f), Offset(w * 0.72f, h * 0.35f), strokeWidth = line, cap = StrokeCap.Round)
        } else {
            drawLine(color, Offset(w * 0.35f, h * 0.35f), Offset(w * 0.65f, h * 0.65f), strokeWidth = line, cap = StrokeCap.Round)
            drawLine(color, Offset(w * 0.65f, h * 0.35f), Offset(w * 0.35f, h * 0.65f), strokeWidth = line, cap = StrokeCap.Round)
        }
    }
}

/** 提示卡（InstallerX MiuixInstallerTipCard 复刻）：primaryContainer 25% 底 + 主色 SemiBold 文字。 */
@Composable
fun MiuixTipCard(text: String, modifier: Modifier = Modifier) {
    // 蓝色提示条：浅蓝底 + 1dp 蓝描边 + 主色文字。
    // 之前的淡蓝卡在深色背景上几乎看不出边界，用户要求「用蓝色那种框更明显」。
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
            .border(
                width = 1.dp,
                color = MiuixTheme.colorScheme.primary.copy(alpha = 0.35f),
                shape = RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = MiuixTheme.colorScheme.primary,
            fontWeight = FontWeight.Medium,
        )
    }
}

/**
 * 胶囊切换（弹层里的「固定步数 / 随机步数」用）。
 *
 * 比两个 RadioButtonPreference 更轻：不占两行、没有那根单选圈，
 * 选中态也只是主色填充，符合系统里其它胶囊的气质。
 */
@Composable
fun MiuixModeChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (selected) MiuixTheme.colorScheme.primary
                else MiuixTheme.colorScheme.onBackground.copy(alpha = 0.06f),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) MiuixTheme.colorScheme.onPrimary
            else MiuixTheme.colorScheme.onBackground.copy(alpha = 0.75f),
        )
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
    icon: @Composable (() -> Unit)? = null,
    /** 非空时在标题上方画一枚细环状态徽标（true=对号 / false=叉号），比之前的 76dp 蓝底方块干净得多 */
    status: Boolean? = null,
    title: String,
    /** 标题下的第二行小字（如「小太阳 · 134****8658」：账户名 + 脱敏账号） */
    subtitle: String? = null,
    tip: String,
    /** 提示走「轻提示」（12sp 灰字居中）而不是主色提示卡——日常操作别做得像警告 */
    tipPlain: Boolean = false,
    confirmText: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    confirmEnabled: Boolean = true,
    /** 确认按钮里放一个小转圈（执行中），文案由调用方给「刷步中…」 */
    confirmIndicator: Boolean = false,
    /** 执行中/出结果时把「取消」收掉，只留一个主按钮 */
    cancelVisible: Boolean = true,
    /** 非空时底部主按钮换成进度按钮（InstallerX 安装过程同款：底色当轨道、进度从左往右填） */
    progress: Float? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    // 标题 + 提示卡固定在弹层顶部，只有表单区滚动：
    // 之前整块塞进 LazyColumn，输入框一聚焦系统就会把它滚进视口，
    // 标题和提示卡被挤出屏幕（只剩一截提示卡边，顶部像被裁掉）。按钮也固定底部，永远可点。
    // 高度不再写死 560dp：键盘弹出时 560 + 键盘高度会顶出屏幕（弹层整体上移、标题被裁）。
    // 把 imePadding 放在最外层，再读 BoxWithConstraints 的剩余高度算上限，键盘多高都自动让位。
    Column(modifier = Modifier.fillMaxWidth()) {
      Column(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 14.dp),
        ) {
            if (status != null) {
                MiuixStatusBadge(ok = status, size = 58.dp)
                Spacer(Modifier.height(14.dp))
            } else if (icon != null) {
                Box(modifier = Modifier.size(86.dp)) { icon() }
                Spacer(Modifier.height(16.dp))
            }
            Text(
                text = title,
                fontSize = 20.sp,
                lineHeight = 28.sp,
                color = MiuixTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            if (subtitle != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = subtitle,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        }
        if (tip.isNotBlank()) {
            if (tipPlain) {
                Text(
                    text = tip,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp, vertical = 4.dp),
                )
            } else {
                Box(modifier = Modifier.fillMaxWidth()) { MiuixTipCard(text = tip) }
            }
        }
        // 表单区独立滚动：标题、提示卡和底部按钮固定，不参与 IME 的 bringIntoView。
        // 这样既不会因为聚焦输入框把标题顶飞，也不会让弹层在首次测量时被撑到接近整屏。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(top = 12.dp),
        ) {
            if (content != null) content()
        }

        Row(
            // 底部留白按 InstallerX 的安装弹层（InstallPrepareContent / InstallingContent）：
            // navigationBarsPadding + 上下各 24dp。手势导航时系统 inset 是 0，这 24dp 就是按钮
            // 与屏幕底的那段空隙；没有它按钮会紧贴屏幕下沿，整块面板看着「压到底」。
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 24.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (cancelVisible) {
                // 尺寸全部交给 Miuix 默认值：InstallerX-Revived 的 InstallPrepareContent 只给 weight(1f)，
                // 不传 insideMargin / minHeight / 字号。左右两个用同一组件，高度天然一致、文字不会被裁。
                Button(
                    onClick = onCancel,
                    colors = ButtonDefaults.buttonColors(
                        color = MiuixTheme.colorScheme.secondaryContainer,
                        contentColor = MiuixTheme.colorScheme.onSecondaryContainer,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = "取消", color = MiuixTheme.colorScheme.onSecondaryContainer)
                }
            }
            if (progress != null) {
                ProgressButton(
                    progress = progress,
                    onClick = {},
                    enabled = false,
                    colors = ProgressButtonDefaults.progressButtonColors(
                        trackColor = MiuixTheme.colorScheme.secondaryContainer,
                        progressColor = MiuixTheme.colorScheme.primary,
                        contentColor = MiuixTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        InfiniteProgressIndicator(
                            color = MiuixTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(16.dp))
                        Text(
                            text = "${confirmText} ${(progress * 100).toInt()}%",
                            color = MiuixTheme.colorScheme.onPrimary,
                        )
                    }
                }
            } else Button(
                onClick = onConfirm,
                enabled = confirmEnabled,
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.weight(1f),
            ) {
                if (confirmIndicator) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        InfiniteProgressIndicator(
                            size = 18.dp,
                            color = MiuixTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(text = confirmText, color = MiuixTheme.colorScheme.onPrimary)
                    }
                } else {
                    Text(text = confirmText, textAlign = TextAlign.Center)
                }
            }
        }
        } // end 面板高度约束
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
