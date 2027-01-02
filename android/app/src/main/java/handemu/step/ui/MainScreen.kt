package com.handemu.step.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Timer
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.handemu.step.data.Store
import com.handemu.step.ui.hyperbar.LiquidNavBar

/**
 * 主界面三 Tab：刷步 / 自动化 / 设置。
 * 游客（token = null）也可进入本界面，各 Tab 自行决定登录拦截与空态展示。
 * 底栏形态（HyperFlow beta 同款 LiquidNavBar）：
 *   0=默认固定导航栏（bottomBar 槽） 1=悬浮胶囊（overlay） 2=液态玻璃悬浮（overlay+backdrop，默认）
 * 结构对齐 HyperFlow：悬浮胶囊放录制容器之外（不污染 backdrop 录制层），不黑、不递归、不闪退。
 */
@Composable
fun MainScreen(
    token: String?,
    onTokenUpdate: (String) -> Unit = {},
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    barStyle: Int,
    onBarStyleChange: (Int) -> Unit,
    onLogout: () -> Unit,
    authVisible: Boolean,
    onAuthDismiss: () -> Unit,
    onNeedLogin: (() -> Unit) -> Unit,
    onLoginRequested: () -> Unit,
    onLoggedIn: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onError: (String, String) -> Unit,
    errorVisible: Boolean,
    errorTitle: String,
    errorMessage: String,
    onErrorDismiss: () -> Unit,
) {
    var selected by remember { mutableIntStateOf(0) }
    // 二级页打开时（编辑账户/编辑规则/账户信息等）：隐藏 MainScreen 顶栏与底部 Tab，
    // 页面由各 Tab 自己的 Scaffold 顶栏接管（用户要求：打开二级页后底部 Tab 应取消）
    var subPageVisible by remember { mutableStateOf(false) }
    // 刷步记录二级页：首页卡片与自动化页右上角「i」都进这一个页面
    var recordOpen by remember { mutableStateOf(false) }
    // 从自动化页进入默认筛「自动化执行」，从首页进入默认「全部」
    var recordInitialSource by remember { mutableStateOf("all") }
    // 从账户卡片长按菜单进来时按账户预筛选；从首页 i 进来则为 null（全部账户）
    var recordAccountId by remember { mutableStateOf<Int?>(null) }
    // 从某条自动化规则长按「执行记录」进入：按 rule_id 过滤，并在顶部显示规则名
    var recordRuleId by remember { mutableStateOf<Int?>(null) }
    var recordRuleName by remember { mutableStateOf("") }
    // 使用教程二级页：首页引导条 / 设置页教程入口共用
    var guideOpen by remember { mutableStateOf(false) }
    // 任何二级页（含刷步记录、教程）打开时，主页顶栏/底栏整体让位：记录页自己就是大标题页面，
    // 不能再出现上面压着一个「刷步」小标题
    val anySubPage = subPageVisible || recordOpen || guideOpen
    // 顶层承载的记录页 / 教程页：系统返回键要先关掉二级页，不能穿透直接退出 App。
    // Tab 内部的编辑/账户等二级页由各自的 DemuBackHandler 处理，这里只兜底记录与教程。
    DemuBackHandler(enabled = recordOpen || guideOpen) {
        when {
            guideOpen -> guideOpen = false
            recordOpen -> recordOpen = false
        }
    }
    // 一级/二级页切换、切 Tab 后让玻璃 backdrop 重录一次。
    // 对照课程表发现：它是 onTabSelected 里同步 DemuScroll.tick++，没有任何等待帧。
    // 原来这里盖遮罩 3 帧 + 推两次 tick；等帧期间胶囊还在采样旧 content，就会闪一帧旧画面。
    // 现在照课程表：同步推一次 tick，立即按新内容重录。
    LaunchedEffect(subPageVisible, recordOpen, guideOpen, selected) {
        ScrollTick.value++
    }
    // 自动化执行记录二级页开关（自动化 Tab 右上角「i」圆圈进入）
    val items = remember {
        listOf(
            // 跑步图标：Miuix icons 0.9.4 extended 无步数/跑步类图标，改用 material 扩展图标
            NavigationItem("刷步", DemuIcons.Run),
            NavigationItem("自动化", MiuixIcons.Symbol.Timer.toImageVector()),
            NavigationItem("设置", MiuixIcons.Symbol.Settings.toImageVector()),
        )
    }
    val navItems: List<Pair<ImageVector, String>> = remember { items.map { it.icon to it.label } }

    val surface = MiuixTheme.colorScheme.surface
    // 液态玻璃 backdrop：捕获页面内容供悬浮胶囊折射。
    // 与 HyperFlow beta 一致【无条件创建】——条件内 remember 会在底栏形态切换时错乱 slot table，
    // 且必须先铺 surface 底色再录内容，否则页面内容下方空白区采样为透明 → 玻璃变黑。
    // rc08 起 rememberLayerBackdrop 移除了 onDraw 参数，底色改由 backgroundColor 铺；
    // 页面内容由下方 Modifier.layerBackdrop(glassBackdrop) 自动捕获。
    val glassBackdrop = rememberLayerBackdrop(backgroundColor = surface)

    // Miuix 大标题 TopAppBar（HyperFlow beta66 MainActivity v0.6.8 同款，学自 KSU/HyperModifier）：
    // largeTitle 随内容滚动折叠收起，收起后回到顶栏居中显示 title。
    // ⚠️ 大标题必须走 TopAppBar 的 largeTitle 槽，不能在各 Tab 的滚动区里手搓 Text——
    //    那样既没有折叠效果，也不是 Miuix 的标题（用户实测反馈"标题不是 miuix 里面的"）。
    val topBarScroll = MiuixScrollBehavior()
    val title = items[selected].label

    // 弹窗智能移位（HyperFlow MainActivity.kt:292 同款）：
    // 悬浮/液态玻璃胶囊浮在内容之上，弹窗必须上移越过它（88dp = 胶囊 64dp + 底距 + 间距）；
    // 固定导航栏时贴底，仅留 20dp 安全边距。
    smartInset = if (barStyle != 0) 88.dp else 20.dp

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = surface,
        // 不显式传 popupHost：回落 Scaffold 默认 popup/overlay 宿主（HyperFlow/InstallerX 同款），
        // 空 { } 会顶掉默认宿主导致 Overlay 菜单找不到宿主而崩
        modifier = Modifier.nestedScroll(topBarScroll.nestedScrollConnection),
        // 二级页打开时 content 不再叠状态栏 inset——否则二级页自己的 TopAppBar
        // （自带 statusBars padding）会双重叠加，顶栏被推下 100px+、上方留白（用户实测打回）。
        // 二级页从屏幕顶开始，由各 Tab 自己的 TopAppBar 吃状态栏 → 返回/对勾贴顶。
        // 课程表对照结论：它的 Outer Scaffold 内容 inset 从头到尾不变，
        // 进/出二级页只换内容，不重排整个 Scaffold。
        // 我们原来(二级页 ? 0 : statusBars) 每进出一次二级页，内容区高度就变一次、整页重排一次，
        // 这就是「从二级页退回一级页」那一下闪/顿的来源。现在恒定，二级页自己在内部做负偏移抵消。
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            if (!anySubPage) {
                TopAppBar(
                    title = title,
                    largeTitle = title,
                    color = MiuixTheme.colorScheme.surface,
                    titleColor = MiuixTheme.colorScheme.onSurface,
                    largeTitleColor = MiuixTheme.colorScheme.onSurface,
                    scrollBehavior = topBarScroll,
                    actions = {
                        // 首页右上角「i」圆圈：进刷步记录（未登录隐藏，登录后才显示）
                        if (token != null && selected == 0) {
                            IconButton(onClick = { recordInitialSource = "all"; recordAccountId = null; recordRuleId = null; recordRuleName = ""; recordOpen = true }) {
                                Icon(
                                    imageVector = rememberMiuixIcon(MiuixIcons.Symbol.Info),
                                    contentDescription = "刷步记录",
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        // 自动化页右上角「i」圆圈：进入自动化执行记录二级页（未登录隐藏）
                        if (token != null && selected == 1) {
                            IconButton(onClick = { recordInitialSource = "rule"; recordAccountId = null; recordRuleId = null; recordRuleName = ""; recordOpen = true }) {
                                Icon(
                                    imageVector = rememberMiuixIcon(MiuixIcons.Symbol.Info),
                                    contentDescription = "执行记录",
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            // 普通模式：固定导航栏走槽（内容自动避让）；二级页打开时不显示
            // 切 Tab 的过渡帧里不再隐藏底栏：原来带 !transitionMask，等于每次切页底栏消失 3 帧再弹回来，
            // 视觉上就是「闪一下 + 顿一下」，跟内容区掉帧叠在一起就成了明显卡顿。
            if (!anySubPage && barStyle == 0 &&
                OverlayLayer.active.intValue == 0
            ) {
                LiquidNavBar(
                    selectedTabIndex = selected,
                    onTabSelected = { selected = it },
                    items = navItems,
                    floatEnabled = false,
                    glassEnabled = false,
                    backdrop = null,
                )
            }
        },
    ) { padding ->
        // 二级页/记录页整天往屏幕顶推一个状态栏高度：外层 inset 已恒定保留状态栏，
        // 二级页自己的 TopAppBar 又自带状态栏 padding，这里用位移抵消外层那一份，
        // 免得进出二级页时整个 Scaffold 重新布局（那一下闪就是这么来的）。
        val sbTopDp = with(LocalDensity.current) {
            WindowInsets.statusBars.getTop(LocalDensity.current).toDp()
        }
        // 外层整屏 Box（不吃 Scaffold 的 padding）：二级页就画在这一层，
        // 与主页面同根 → Miuix 弹层（下拉 / 确认框）的锚点、dim 遮罩全部走同一套坐标系。
        Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .then(
                    if (anySubPage) Modifier.offset(y = -sbTopDp) else Modifier
                ),
        ) {            // 录制容器：液态玻璃开启时把页面内容录进 backdrop（胶囊在容器外，不递归）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(surface)
                    // 滚动即重录（HyperFlow v0.5.12 同款机制，本轮补齐）：
                    // 滚动容器只 invalidate 自身（graphicsLayer 平移），父节点不重绘 →
                    // recordLayer 不重录 → 胶囊采到滚动前的旧帧 → 折射错位/黑块。
                    // 在 DrawScope 建立对全局滚动 tick 的读取依赖，滚动即本节点重绘 → backdrop 重录。
                    //
                    // ⚠️ graphicsLayer 必须是「按需挂」而不是「始终挂 + 内部读条件」：
                    //    只要挂了这个独立层，Compose 就会为它建 RenderNode；一级↔二级切换时
                    //    Scaffold padding（状态栏 inset / 底栏）变化会让该层尺寸跟着变，
                    //    RenderNode 会拿旧尺寸的纹理先合成一帧 —— 这就是「整页重影」。
                    //    二级页/记录页不需要这个层（胶囊此时不显示），直接不带。
                    .then(
                        // 只有液态玻璃模式才需要这层：它的唯一作用是「滚动即重绘 → backdrop 重录」。
                        // 固定/悬浮模式下挂它等于白建一个全屏独立层、每次 tick 整屏重绘，
                        // 而没有任何玻璃去采样它——纯掉帧开销，所以按底栏形态挂。
                        if (barStyle == 2 && !anySubPage) Modifier.graphicsLayer { ScrollTick.value } else Modifier,
                    )
                    .then(
                        // 二级页/记录页不录制 backdrop：胶囊此时不显示，留着旧纹理就是重影来源
                        if (barStyle == 2 && !anySubPage) Modifier.layerBackdrop(glassBackdrop) else Modifier,
                    ),
            ) {
                // 每个 Tab 用独立的 saveable 作用域：切走时保存滚动位置等可保存状态，
                // 切回时恢复。原来越切越跳回顶部，大标题也跟着重新展开——这也是「闪」的一部分。
                val tabStates = rememberSaveableStateHolder()
                when (selected) {
                    0 -> tabStates.SaveableStateProvider("tab-0") {
                        StepTab(
                            token = token,
                            barStyle = barStyle,
                            onNeedLogin = onNeedLogin,
                            onSessionExpired = onSessionExpired,
                            onError = onError,
                            onSubPageChange = { subPageVisible = it },
                            onOpenGuide = { guideOpen = true },
                            onOpenRecord = { recordInitialSource = "all"; recordAccountId = null; recordRuleId = null; recordRuleName = ""; recordOpen = true },
                            onOpenRecordForAccount = { id ->
                                recordInitialSource = "all"
                                recordAccountId = id
                                recordRuleId = null
                                recordRuleName = ""
                                recordOpen = true
                            },
                        )
                    }

                    1 -> tabStates.SaveableStateProvider("tab-1") {
                        AutomationTab(
                            token = token,
                            barStyle = barStyle,
                            onOpenRecordForRule = { id, name ->
                                recordInitialSource = "all"
                                recordAccountId = null
                                recordRuleId = id
                                recordRuleName = name
                                recordOpen = true
                            },
                            onNeedLogin = onNeedLogin,
                            onSessionExpired = onSessionExpired,
                            onError = onError,
                            onSubPageChange = { subPageVisible = it },
                        )
                    }

                    else -> tabStates.SaveableStateProvider("tab-2") {
                        SettingsTab(
                            token = token,
                            onTokenUpdate = onTokenUpdate,
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            barStyle = barStyle,
                            onBarStyleChange = onBarStyleChange,
                            onLoginRequested = onLoginRequested,
                            onLogout = onLogout,
                            onSessionExpired = onSessionExpired,
                            onError = onError,
                            onOpenGuide = { guideOpen = true },
                            onSubPageChange = { subPageVisible = it },
                        )
                    }
                }

                // 刷步记录二级页（首页卡片 / 自动化页「i」共用）：同样走独立窗口，
                // 主界面不隐藏顶栏/底栏，退出时零重排
                if (recordOpen) {
                    SubPageWindow(show = true, onDismiss = { recordOpen = false }) {
                        StepsRecordScreen(
                            token = token,
                            onBack = { recordOpen = false },
                            onSessionExpired = onSessionExpired,
                            onError = onError,
                            initialSource = recordInitialSource,
                            initialAccountId = recordAccountId,
                            initialRuleId = recordRuleId,
                            initialRuleName = recordRuleName,
                        )
                    }
                }

                // 使用教程二级页：首页引导条 / 设置页教程入口共用；打开即标记已读，首页引导条随之消失
                if (guideOpen) {
                    SubPageWindow(show = true, onDismiss = { guideOpen = false }) {
                        Store.guideRead = true
                        GuideScreen(onBack = { guideOpen = false })
                    }
                }
            }

            // 不再盖同色过渡遮罩：那块全屏纯色遮罩本身就是要闪的那一下。
            // 残影改由「切页时胶囊保持不隐藏 + 内容层重新录制」处理。

            // 悬浮胶囊 overlay：录制容器之外（不污染录制层）、内容 Box 之内（采样坐标同根可换算）
            // 二级页打开时不显示（用户要求：二级页底部 Tab 取消）
            // 过渡帧里同样保持显示，避免胶囊每切一次页都消失-重录-复现（重录本身很贵）
            if (!anySubPage && barStyle != 0 &&
                OverlayLayer.active.intValue == 0
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    LiquidNavBar(
                        selectedTabIndex = selected,
                        onTabSelected = { selected = it },
                        items = navItems,
                        floatEnabled = true,
                        glassEnabled = barStyle == 2,
                        // 与 HyperFlow 一致：非液态（仅悬浮）时传 null，胶囊内部自建空 backdrop 走普通绘制
                        backdrop = if (barStyle == 2) glassBackdrop else null,
                    )
                }
            }

            // 全局错误弹窗宿主（OverlayDialog 依赖本 Scaffold 的弹窗宿主）
            InfoDialog(
                title = errorTitle,
                message = errorMessage,
                show = errorVisible,
                onDismiss = onErrorDismiss,
            )
        }

        // 二级页覆盖层：整屏（含顶栏/状态栏），与主页面同根。
        // 承在 Scaffold content 里而不是外面，Miuix 弹层的锚点/遮罩坐标系才对得上。
        SubPageHost.content?.let { sub ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(surface),
            ) { sub() }
        }
        }
    }
    }

    // 登录/注册全屏覆盖层：盖在 Scaffold 之上（含顶栏/底栏），真·全屏
    if (authVisible) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.surface),
        ) {
            LoginScreen(
                onClose = onAuthDismiss,
                onLoggedIn = onLoggedIn,
            )
        }
    }
}
