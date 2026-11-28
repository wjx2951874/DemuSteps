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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.layout.DialogDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 过滤技术异常文本。
 * 用户看到「rememberCoroutineScope left the composition」这种话毫无意义（"这种网络提示有啥用"），
 * 凡是框架/语言层异常一律换成一句人话；业务错误（后端 detail）原样保留。
 */
internal fun String.toUserMessage(): String {
    val markers = listOf(
        "Exception", "rememberCoroutineScope", "composition", "IllegalState",
        "StackOverflow", "kotlin.", "java.io", "java.lang", "NullPointer",
        "HTTP 500", "Internal Server Error", "Undefined",
    )
    return if (markers.any { this.contains(it, ignoreCase = true) }) "网络异常，请稍后重试" else this
}

/**
 * 弹窗底部间距。悬浮胶囊场景由 MainScreen 写成 88dp，固定导航栏写 20dp。
 * 官方 OverlayDialog 默认 outsideMargin 是 12dp，这里只覆盖底部，左右仍用官方 12dp。
 */
var smartInset: Dp = 20.dp

/** 覆盖层计数：弹窗显示期间 +1，MainScreen 据此收起悬浮胶囊。 */
object OverlayLayer {
    val active = androidx.compose.runtime.mutableIntStateOf(0)
}

/**
 * 弹窗按钮条（对照系统「删除 1 项内容？」弹窗）：
 * - 两个浅灰胶囊按钮并排，各占一半，中间 10dp
 * - 高度 44dp、全圆角胶囊、底色 secondaryVariant（半透明浅灰）
 * - 文字 16sp Medium：取消用 onSurface，确认用主色，危险操作用 error
 */
@Composable
fun DialogActionRow(
    primaryText: String,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryText: String? = null,
    onSecondary: () -> Unit = {},
    danger: Boolean = false,
) {
    val pill = ButtonDefaults.textButtonColors(
        color = MiuixTheme.colorScheme.secondaryVariant.copy(alpha = 0.8f),
        textColor = if (danger) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (secondaryText != null) {
            TextButton(
                text = secondaryText,
                onClick = onSecondary,
                cornerRadius = 22.dp,
                minHeight = 44.dp,
                colors = ButtonDefaults.textButtonColors(
                    color = MiuixTheme.colorScheme.secondaryVariant.copy(alpha = 0.8f),
                    textColor = MiuixTheme.colorScheme.onSurface,
                ),
                modifier = Modifier.weight(1f),
            )
        }
        TextButton(
            text = primaryText,
            onClick = onPrimary,
            cornerRadius = 22.dp,
            minHeight = 44.dp,
            colors = pill,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 统一弹窗容器：直接使用 Miuix 官方 `OverlayDialog`，不再手写 Popup 近似样式。
 *
 * 参数对齐官方 `DialogDefaults`：
 * - 背景 `DialogDefaults.backgroundColor()`（theme.background，而不是硬编码 #262626）
 * - 标题 `title4` 字号 + Medium，正文 `body1` + `DialogDefaults.summaryColor()`
 * - 左右外距 12dp，内距 24dp，最大宽 420dp
 * - 圆角 32dp（官方居中默认；底部贴边也落在官方 32..48dp 区间）
 * - 遮罩、动画、返回手势、输入法 inset 全部交给官方 OverlayDialog
 *
 * 仍保留 `centered` / `bottomInset` 两个项目内语义参数：
 * - `centered=true` 映射为官方 `largeScreen=true`，走居中缩放淡入
 * - `centered=false` 走官方底部贴边滑入，`bottomInset` 只改底部外距，避开胶囊/导航栏
 */
@Composable
fun HyperDialog(
    show: Boolean,
    title: String? = null,
    summary: String? = null,
    titleAction: (@Composable () -> Unit)? = null,
    onDismiss: () -> Unit,
    bottomInset: Dp = 34.dp,
    centered: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    if (!show) return

    DisposableEffect(Unit) {
        OverlayLayer.active.intValue += 1
        onDispose {
            OverlayLayer.active.intValue = (OverlayLayer.active.intValue - 1).coerceAtLeast(0)
        }
    }

    OverlayDialog(
        show = show,
        title = null,
        summary = null,
        onDismissRequest = onDismiss,
        outsideMargin = DpSize(
            if (centered) DialogDefaults.outsideMargin.width else 16.dp,
            if (centered) DialogDefaults.outsideMargin.height else bottomInset,
        ),
        insideMargin = DpSize(16.dp, 18.dp),
        maxWidth = if (centered) DialogDefaults.MaxWidth else 380.dp,
        backgroundColor = MiuixTheme.colorScheme.surface,
        largeScreen = centered,
        // 居中用官方默认圆角；底部贴边让官方按屏幕圆角推导（32..48dp）
        cornerRadius = if (centered) DialogDefaults.CornerRadius else 24.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            titleAction?.let {
                Box(Modifier.fillMaxWidth()) {
                    Box(Modifier.align(Alignment.CenterEnd)) { it() }
                }
            }
            if (title != null) {
                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 11.dp),
                )
            }
            if (summary != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = summary.toUserMessage(),
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    textAlign = TextAlign.Start,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 11.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            content()
        }
    }
}

/** 单按钮提示弹窗：官方样式，全宽 TextButton。 */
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
        DialogActionRow(
            primaryText = "确定",
            onPrimary = onDismiss,
        )
    }
}

/** 隐私说明：左对齐正文 + 全宽“知道了”，正文用官方 summary 色。 */
@Composable
fun PrivacyDialog(
    show: Boolean,
    text: String,
    onDismiss: () -> Unit,
) {
    if (!show) return
    HyperDialog(
        show = show,
        title = "隐私说明",
        onDismiss = onDismiss,
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.body1,
            color = DialogDefaults.summaryColor(),
            modifier = Modifier.padding(bottom = 16.dp),
        )
        DialogActionRow(
            primaryText = "知道了",
            onPrimary = onDismiss,
        )
    }
}

/**
 * 双按钮确认弹窗：官方 `TextButton` 样式，取消在左、确认在右。
 *
 * `cancelText` 默认 null —— 不再给所有调用方自动塞一个“取消”，
 * 从 API 上杜绝把“忘记密码”之类的次要动作误复用到无关弹窗。
 * 需要取消按钮的调用方显式传 `cancelText = "取消"`。
 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "确定",
    cancelText: String? = null,
    confirmDanger: Boolean = false,
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit = onDismiss,
) {
    HyperDialog(
        title = title,
        summary = message,
        show = show,
        onDismiss = onDismiss,
    ) {
        DialogActionRow(
            primaryText = confirmText,
            onPrimary = {
                onConfirm()
                onDismiss()
            },
            secondaryText = cancelText,
            onSecondary = onCancel,
            danger = confirmDanger,
        )
    }
}

/**
 * 独立窗口确认框：不依赖 Scaffold 的 overlay 宿主，自己开一个系统窗口，
 * 因此能盖在任何二级页（本身也是 Dialog 窗口）之上。
 * 用于「二级页里点退出，确认框必须当场弹出来」这种场景。
 */
@Composable
fun WindowConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "确定",
    cancelText: String? = null,
    confirmDanger: Boolean = false,
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit = onDismiss,
) {
    if (!show) return
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(),
    ) {
        val view = androidx.compose.ui.platform.LocalView.current
        DisposableEffect(Unit) {
            (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.setDimAmount(0.3f)
            onDispose { }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(MiuixTheme.colorScheme.surface),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = message,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                }
                Spacer(Modifier.height(20.dp))
                DialogActionRow(
                    primaryText = confirmText,
                    onPrimary = {
                        onConfirm()
                        onDismiss()
                    },
                    secondaryText = cancelText,
                    onSecondary = onCancel,
                    danger = confirmDanger,
                )
            }
        }
    }
}

/**
 * 全屏加载遮罩（MIUI/InstallerX 加载对话框观感：遮罩 + 居中圆角卡片 + 原生转圈 + 「加载中」文字）。
 *
 * - 半透明遮罩盖满整页（下层可见但不可点）；
 * - 居中圆角卡（浅色白 / 深色深灰），内放 Miuix InfiniteProgressIndicator（圆环 + 轨道旋转点）
 *   + 下方「加载中…」文字 —— MIUI ProgressDialog 同款；
 * - 复用 HyperDialog 的全屏定位修法：Popup 内容 requiredSize(窗口尺寸) 撑满，
 *   否则 Popup 只在锚点附近小范围显示，转圈不会盖住整个屏幕。
 */
@Composable
fun FullScreenLoading(
    show: Boolean,
    /** 圆环尺寸：默认 38dp；登录页等轻量场景传 20dp（InstallerX 原尺寸） */
    indicatorSize: Dp = 38.dp,
    /** 是否带居中卡片底 + 遮罩；false 时只有圆环和文字浮在页面上 */
    boxed: Boolean = true,
) {
    if (!show) return
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val screenW = with(density) { windowInfo.containerSize.width.toDp() }
    val screenH = with(density) { windowInfo.containerSize.height.toDp() }
    Popup(
        onDismissRequest = {},
        properties = PopupProperties(focusable = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .requiredSize(screenW, screenH)
                // 半透明遮罩：加载时能看到下层，但不可点（boxed=false 时只留很淡的一层）
                .background(Color.Black.copy(alpha = if (boxed) 0.35f else 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .then(
                        if (!boxed) Modifier else Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                if (MiuixTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF2A2A2A)
                                else Color.White
                            )
                            .padding(horizontal = 30.dp, vertical = 26.dp)
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                InfiniteProgressIndicator(
                    size = indicatorSize,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(if (boxed) 14.dp else 10.dp))
                Text(
                    text = "加载中…",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
        }
    }
}

/**
 * InstallerX Revi 风格的底部操作弹窗。
 *
 * 容器直接复用上面的官方 `OverlayDialog`，不再自己画 Popup / 遮罩 / 圆角。
 * 按钮改用官方 `TextButton`：取消在左、确认在右，8dp 间距，权重均分；
 * 单按钮场景只画一个全宽主按钮。这样和 InstallerX Revived 的
 * `MiuixUninstallConfirmationDialog` / `MiuixUnsavedChangesDialog` 一致。
 */
@Composable
fun InstallXStyleDialog(
    show: Boolean,
    title: String,
    icon: ImageVector? = null,
    onDismiss: () -> Unit,
    onConfirm: (() -> Unit)? = null,
    confirmText: String = "确定",
    cancelText: String = "取消",
    enabled: Boolean = true,
    singleButton: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    if (!show) return
    HyperDialog(
        show = show,
        onDismiss = onDismiss,
        // 弹窗出现时底栏已收起，不再需要为胶囊留 88dp；34dp 比 20dp 略抬，贴近 HyperOS 观感
        bottomInset = 34.dp,
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MiuixTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(28.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
        }
        Text(
            text = title,
            fontSize = MiuixTheme.textStyles.title4.fontSize,
            fontWeight = FontWeight.Medium,
            color = DialogDefaults.titleColor(),
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
        ) {
            content()
        }
        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (singleButton) {
                if (onConfirm != null) {
                    TextButton(
                        text = confirmText,
                        onClick = onConfirm,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                TextButton(
                    text = cancelText,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                if (onConfirm != null) {
                    TextButton(
                        text = confirmText,
                        onClick = onConfirm,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
