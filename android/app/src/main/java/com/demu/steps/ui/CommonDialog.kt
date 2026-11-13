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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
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
 * 弹窗智能底部间距（对齐 HyperFlow `HyperDialog.kt:211` 的 `var smartInset`）。
 *
 * HyperFlow 在 `MainActivity` 每次重组时按底栏形态赋值：
 * `if (bottomBarStyle != "standard") 88.dp else 20.dp`
 * —— 悬浮/液态玻璃胶囊浮在内容之上，弹窗必须上移越过它；固定导航栏时贴底只留安全边距。
 * 本项目由 `MainScreen` 在每次重组时写入同款判定（见 MainScreen.kt 的 smartInset 赋值处）。
 */
var smartInset: Dp = 20.dp

/**
 * 覆盖层计数：任何 HyperDialog 显示期间 +1。
 * MainScreen 据此把悬浮胶囊/底部导航收起来——否则胶囊会盖在弹窗下缘（用户实测截图）。
 */
object OverlayLayer {
    /** 当前显示的弹窗数量（Compose 状态，读写都走 intValue） */
    val active = androidx.compose.runtime.mutableIntStateOf(0)
}

/**
 * HyperFlow 通用弹窗容器（MIUI/HyperOS 风格卡片，Popup 覆盖层实现）。
 *
 * **逐行对齐 HyperFlow `ui/HyperDialog.kt`**，此前本项目版本有 4 处偏差，
 * 正是「隐私弹窗位置不合理」的成因：
 *
 * | | 之前（错） | 现在（HyperFlow 同款） |
 * |---|---|---|
 * | 遮罩尺寸 | `fillMaxWidth()` 只横向铺满 → 只盖住一条，四周页面可点 | `fillMaxSize()` 全屏遮罩 |
 * | 卡片距底 | 硬编码 `bottom = 16.dp` | `bottom = smartInset`（固定栏 20dp / 悬浮胶囊 88dp） |
 * | 正文样式 | 硬编码 `fontSize = 14.sp` | `MiuixTheme.textStyles.body2` + 0.8 alpha（跟随主题字号） |
 * | 标题角标 | 无 | `titleAction` 槽（弹窗右上角小按钮，不参与居中） |
 *
 * 不依赖系统 Dialog / Miuix OverlayDialog，用 Compose Popup 全屏覆盖层。
 * Root 设备（KernelSU/LSPosed）上系统 Dialog 会闪退，App 内覆盖层稳定。
 * 视觉：遮罩黑 0.35、圆角 28dp、深色模式浅黑卡片 #262626。
 * 交互：点遮罩 = onDismiss；卡片内点击被空 clickable 消费，不冒泡误关。
 */
@Composable
fun HyperDialog(
    show: Boolean,
    title: String? = null,
    summary: String? = null,
    /** 标题行右侧动作位（不参与居中布局），HyperFlow v0.5.15 同款 */
    titleAction: (@Composable () -> Unit)? = null,
    onDismiss: () -> Unit,
    bottomInset: Dp = smartInset,
    /** true=屏幕正中央对齐（输入类弹窗）；false=底部弹出（默认） */
    centered: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    if (!show) return
    // 弹窗存在期间隐藏底部导航（胶囊层级在弹窗下方，会压住弹窗）
    androidx.compose.runtime.DisposableEffect(Unit) {
        OverlayLayer.active.intValue += 1
        onDispose {
            OverlayLayer.active.intValue = (OverlayLayer.active.intValue - 1).coerceAtLeast(0)
        }
    }
    Popup(
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        // 必须显式占满屏幕：Popup 内容默认按内容尺寸测量，fillMaxSize 在 wrap 约束下不生效，
        // 导致遮罩/卡片只在锚点附近小范围显示（用户实测弹窗跑到屏幕中间、位置不对）。
        // 用窗口尺寸 requiredSize 撑满 → 遮罩全屏、卡片按 contentAlignment 贴底/居中。
        val windowInfo = LocalWindowInfo.current
        val density = LocalDensity.current
        val screenW = with(density) { windowInfo.containerSize.width.toDp() }
        val screenH = with(density) { windowInfo.containerSize.height.toDp() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .requiredSize(screenW, screenH)
                // 遮罩用 0.2：0.35 太重，用户实测「一弹窗背景就灰成灰的」（其他 App 弹窗更淡）
                .background(Color.Black.copy(alpha = 0.2f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { onDismiss() },
            contentAlignment = if (centered) Alignment.Center else Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // 输入法弹出时整体上移避让（昵称编辑等输入类弹窗不被键盘挡住）
                    .imePadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = if (centered) 0.dp else bottomInset)
                    // 居中弹窗四角圆角；底部弹层只圆上角（InstallerX 贴底样式）
                    // 四角统一 28dp 圆角（此前底部直角，用户反馈"下方很生硬"）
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
                    Box(Modifier.fillMaxWidth()) {
                        Text(
                            text = title,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        titleAction?.let {
                            Box(Modifier.align(Alignment.CenterEnd)) { it() }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                if (summary != null) {
                    // 超长文案（服务器错误、规则说明）限高可滚，不再被卡片裁掉半截
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState()),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Text(
                            text = summary.toUserMessage(),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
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

/**
 * 隐私说明弹窗 —— **逐行照抄 HyperFlow `SettingsScreen.kt:290-312`**。
 *
 * 与 `InfoDialog` 的差别（HyperFlow 正是用这两个细节把它和普通提示区分开的）：
 * 1. 正文不塞 `summary`（会强制居中 + 20dp 间距），而是放进 `content` 左对齐自然排版，
 *    `padding(bottom = 20.dp)` 自带与按钮的间距；
 * 2. 正文用 `onBackground @ 70%`（比普通 summary 的 80% 更淡，长文字不刺眼）；
 * 3. 按钮文案是「知道了」而非「确定」，铺满整宽。
 */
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
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            modifier = Modifier.padding(bottom = 20.dp),
        )
        Button(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("知道了")
        }
    }
}

/** 双按钮确认弹窗：左白取消 + 右蓝确认（删除类 confirmDanger=true 时红色）。 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "确定",
    cancelText: String = "取消",
    confirmDanger: Boolean = false,
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit = onDismiss,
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
                onClick = onCancel,
                colors = ButtonDefaults.buttonColors(),
                modifier = Modifier.weight(1f),
            ) { Text(cancelText) }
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

/**
 * 全屏加载遮罩（MIUI/InstallerX 加载对话框观感：遮罩 + 居中圆角卡片 + 原生转圈 + 「加载中」文字）。
 *
 * - 半透明遮罩盖满整页（下层可见但不可点）；
 * - 居中圆角卡（浅色白 / 深色深灰），内放 Miuix CircularProgressIndicator（蓝弧 + 淡 track 双色圈）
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
                InfiniteProgressIndicator(size = indicatorSize, color = if (MiuixTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFFBFBFBF) else Color(0xFF8A8A8A))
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
 * InstallerX Revi 安装弹窗同款居中对话框（位置/尺寸/按钮/圆角逐项对齐）：
 *
 * - **底部弹出**：与 InstallerX 安装确认页一致（贴底弹层 + 上圆角），不再居中（用户：执行详情等弹窗应「在下边、内容对齐」）
 * - **遮罩 0.16**：淡，弹窗不再把背景压成一片灰
 * - **上圆角 28dp、宽撑满（≤屏幕）、高 ≤620dp**：舒适宽度，不再窄长挤压
 * - **内容区可滚动**：超高内容（如添加账户表单）内部滚动，按钮永远固定可见
 * - **底部双按钮**：取消（次要灰）+ 确认（主蓝），权重均分 —— InstallerX「取消/重新安装」同款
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
    Popup(
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        val windowInfo = LocalWindowInfo.current
        val density = LocalDensity.current
        val screenW = with(density) { windowInfo.containerSize.width.toDp() }
        val screenH = with(density) { windowInfo.containerSize.height.toDp() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .requiredSize(screenW, screenH)
                // 遮罩 0.16：InstallerX 同款淡遮罩，避免「一弹窗背景就灰成灰的」
                .background(Color.Black.copy(alpha = 0.16f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { onDismiss() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // 输入法弹出时整体上移避让，防止弹窗被键盘挡住（昵称编辑/密码输入等场景）
                    .imePadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = smartInset)
                    .heightIn(max = 620.dp)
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
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 圆形图标区（InstallerX 弹窗 centerIcon 同款：primaryContainer 圆角底 + 图标居中）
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
                    // Miuix 原生标题样式（不手搓字号字重）
                    style = MiuixTheme.textStyles.title3,
                    color = MiuixTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(18.dp))

                // 内容区：超高内部滚动，按钮固定可见
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    content()
                }

                Spacer(Modifier.height(20.dp))

                // 底部按钮：默认取消（次要灰）+ 确认（主蓝）均分权重（InstallerX 同款）；
                // singleButton=true 时只渲染一个全宽主按钮（结果弹窗「完成」同款）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (singleButton) {
                        if (onConfirm != null) {
                            Button(
                                onClick = onConfirm,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                enabled = enabled,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                            ) { Text(confirmText) }
                        }
                    } else {
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                        ) { Text(cancelText) }
                        if (onConfirm != null) {
                            Button(
                                onClick = onConfirm,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                enabled = enabled,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                            ) { Text(confirmText) }
                        }
                    }
                }
            }
        }
    }
}
