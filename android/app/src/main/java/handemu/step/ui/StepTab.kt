package com.handemu.step.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.handemu.step.api.AccountOut
import com.handemu.step.api.AccountUsageOut
import com.handemu.step.api.Api
import com.handemu.step.api.ApiException
import com.handemu.step.api.unauthorized
import com.handemu.step.data.Store
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.menu.OverlayIconDropdownMenu
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Timer
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Community
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Contacts
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Close
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.IntOffset
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions

/** 本地缓存 JSON：与 Api 同容错（忽略未知字段），兼容前后端字段演进 */
private val cacheJson = Json { ignoreUnknownKeys = true }


/** 刷步弹窗顶部徽标：用大号步数代替人形图标（用户反馈原图标难看且没信息量） */
@Composable
private fun StepsBadge(value: String, caption: String = "步") {
    Box(
        modifier = Modifier
            .size(86.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MiuixTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = value,
                fontSize = if (value.length > 5) 24.sp else 30.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                text = caption,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.85f),
            )
        }
    }
}

/** 概览卡单元格：大号数值 + 小字说明（三列等分，中间竖线分隔） */
/** 概览卡内竖分隔线 */
/** 账号脱敏：13468328658 → 134****8658（进度框文案用，不暴露完整手机号） */
private fun maskAccount(raw: String): String {
    if (raw.length < 7) return raw
    val prefix = raw.take(3)
    val suffix = raw.takeLast(4)
    return "$prefix****$suffix"
}

/** 刷步结果弹窗条目（复刻 InstallerX 安装完成弹窗的结果卡：成功/失败） */
data class RunResultItem(val label: String, val ok: Boolean, val detail: String = "")

/** 刷步结果弹窗状态：标题 + 可选副标题（成功 X 失败 Y）+ 每账号结果卡 */
data class RunResultState(val title: String, val subtitle: String?, val items: List<RunResultItem>)

/** 失败原因精简（用户要求：别废话，直接「账号或密码错误，刷步失败」级别） */
private fun shortFailReason(msg: String?): String {
    val m = msg ?: return "刷步失败，请稍后重试"
    return when {
        m.contains("401") || m.contains("accessToken") || m.contains("token") ->
            "账号或密码错误，刷步失败"
        m.isBlank() -> "刷步失败，请稍后重试"
        else -> m
    }
}

/**
 * 刷步进行中弹层 —— 对齐 InstallerX Revived 的 `InstallingContent`（用户点名要的形态）：
 *   标题「刷步中…」→ 64dp 圆角图标块 → 账号/目标说明 → ProgressButton 胶囊，
 *   胶囊里是「圆环 + 绕轨旋转点」的 InfiniteProgressIndicator + 文字。
 * 刷步是单次请求，没有真实百分比，用一条缓慢推进的伪进度让胶囊有填充感（最多到 0.92，不假装完成）。
 */
@Composable
fun ProgressSheet(show: Boolean, title: String, message: String, icon: ImageVector? = null) {
    if (!show) return
    var progress by remember { mutableStateOf(0f) }
    LaunchedEffect(show) {
        progress = 0f
        while (progress < 0.92f) {
            delay(80)
            progress = (progress + 0.03f).coerceAtMost(0.92f)
        }
    }
    OverlayBottomSheet(
        show = show,
        onDismissRequest = {},
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(top = 28.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(24.dp))

            // 图标块（InstallerX 的 AppInfoSlot 同款：圆角方底 + 居中图标）
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MiuixTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon ?: DemuIcons.Run,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(38.dp),
                )
            }
            Spacer(Modifier.height(16.dp))

            Text(
                text = message,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(28.dp))

            ProgressButton(
                progress = progress,
                onClick = {},
                modifier = Modifier.fillMaxWidth(),
                colors = ProgressButtonDefaults.progressButtonColors(
                    trackColor = MiuixTheme.colorScheme.secondaryContainer,
                    progressColor = MiuixTheme.colorScheme.primary,
                    contentColor = if (progress < 0.45f) MiuixTheme.colorScheme.onSurface
                    else MiuixTheme.colorScheme.onPrimary,
                ),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InfiniteProgressIndicator(
                        color = if (progress < 0.45f) MiuixTheme.colorScheme.onSurface
                        else MiuixTheme.colorScheme.onPrimary,
                        size = 18.dp,
                    )
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = "刷步中",
                        color = if (progress < 0.45f) MiuixTheme.colorScheme.onSurface
                        else MiuixTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

/**
 * 刷步 Tab：多 Zepp Life 账号卡片管理（InstallerX Miuix 弹窗范式）。
 * - 点击卡片主体 → 账户编辑页（备注/密码可改，密码更新需验证；账号不可改）
 * - 卡片右侧蓝色「刷步」按钮 → 贴底弹窗：账户名（脱敏）刷步，自定义步数/随机规则二选一
 * - 右下角 FAB → 添加账号（先验证 Zepp Life 凭据，通过才入库）
 * - 顶部「统一刷步」卡片 → 全部账号刷相同步数
 */
@Composable
fun StepTab(
    token: String?,
    barStyle: Int,
    onNeedLogin: (() -> Unit) -> Unit,
    onSessionExpired: () -> Unit,
    onError: (String, String) -> Unit,
    onSubPageChange: (Boolean) -> Unit,
    /** 打开使用教程二级页（首页引导条点击进入） */
    onOpenGuide: () -> Unit = {},
    /** 打开「刷步记录」二级页（与自动化页右上角 i 同一个页面） */
    onOpenRecord: () -> Unit = {},
    /** 打开「刷步记录」并按该账户预筛选（账户卡片长按菜单第二项） */
    onOpenRecordForAccount: (Int) -> Unit = {},
) {
    // 直接从本地缓存起渲染：切 Tab 重建时不会先空一帧再填（省掉一次可见的「闪空」）
    var accounts by remember {
        mutableStateOf(
            Store.accountsCache?.let { c ->
                runCatching { cacheJson.decodeFromString(ListSerializer(AccountOut.serializer()), c) }.getOrNull()
            } ?: emptyList()
        )
    }
    var loading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // 首页教程引导条：看过教程 / 手动叉掉后不再显示（持久化在 Store）
    var guideBannerDismissed by remember { mutableStateOf(Store.guideBannerDismissed) }
    val showGuideBanner = !Store.guideRead && !guideBannerDismissed
    // 刷步进行中的进度框（用户要求：带进度条的持续框，不盖全屏）
    var progressVisible by remember { mutableStateOf(false) }
    var progressTitle by remember { mutableStateOf("正在刷步") }
    var progressMessage by remember { mutableStateOf("") }
    // 刷步完成后的结果弹窗（InstallerX 安装完成弹窗同款：账号结果卡 + 完成按钮）
    var resultState by remember { mutableStateOf<RunResultState?>(null) }
    val currentToken by rememberUpdatedState(token)
    val scope = rememberCoroutineScope()
    val editScroll = MiuixScrollBehavior()

    // 本地结果弹窗
    var infoVisible by remember { mutableStateOf(false) }
    var infoTitle by remember { mutableStateOf("提示") }
    var infoMessage by remember { mutableStateOf("") }
    var confirmVisible by remember { mutableStateOf(false) }
    var confirmTitle by remember { mutableStateOf("确认") }
    var confirmMessage by remember { mutableStateOf("") }
    var confirmAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    // 添加账号弹窗（InstallerX 范式）
    var showAdd by remember { mutableStateOf(false) }
    var addNote by remember { mutableStateOf("") }
    var addUser by remember { mutableStateOf("") }
    var addPass by remember { mutableStateOf("") }
    var addMin by remember { mutableFloatStateOf(12000f) }
    var addMax by remember { mutableFloatStateOf(20000f) }
    var adding by remember { mutableStateOf(false) }

    // 编辑页（点击卡片主体进入）
    var editingPage by remember { mutableStateOf<AccountOut?>(null) }
    var editPageNote by remember { mutableStateOf("") }
    var editPagePass by remember { mutableStateOf("") }
    var editPagePassVisible by remember { mutableStateOf(false) }
    var editRandom by remember { mutableStateOf(true) }
    var editPageMin by remember { mutableFloatStateOf(12000f) }
    var editPageMax by remember { mutableFloatStateOf(20000f) }
    var editSaving by remember { mutableStateOf(false) }

    // 单账号刷步弹窗（InstallerX 范式）
    var showRun by remember { mutableStateOf(false) }
    // 刷步弹层的积分小字：今日已用次数够了就说免单，超了就说会扣，并带上当前余额
    // 弹层内执行：点「确认刷步」就地变「刷步中…」，做完就在同一层显示结果，不再叠第二层
    var runInSheet by remember { mutableStateOf(false) }
    var runProgress by remember { mutableStateOf(0f) }
    var runDoneText by remember { mutableStateOf<String?>(null) }
    // 结果徽标：null=未出结果（不画），true=对号，false=叉号
    var runOk by remember { mutableStateOf<Boolean?>(null) }
    var batchInSheet by remember { mutableStateOf(false) }
    var batchProgress by remember { mutableStateOf(0f) }
    var batchDoneText by remember { mutableStateOf<String?>(null) }

    // 刷步是单次 HTTP 请求、拿不到真实进度，就按「爬坡到 90%，完成瞬间 100%」的观感走
    LaunchedEffect(runInSheet) {
        if (runInSheet) {
            runProgress = 0f
            while (runProgress < 0.9f) {
                kotlinx.coroutines.delay(70)
                runProgress = (runProgress + 0.035f).coerceAtMost(0.9f)
            }
        }
    }
    LaunchedEffect(batchInSheet) {
        if (batchInSheet) {
            batchProgress = 0f
            while (batchProgress < 0.9f) {
                kotlinx.coroutines.delay(70)
                batchProgress = (batchProgress + 0.035f).coerceAtMost(0.9f)
            }
        }
    }
    var pointsUsedToday by remember { mutableStateOf<Int?>(null) }
    var pointsBalanceNow by remember { mutableStateOf<Int?>(null) }
    var pointsUsage by remember { mutableStateOf<List<AccountUsageOut>>(emptyList()) }
    var pointsDailyFee by remember { mutableStateOf(1) }
    LaunchedEffect(token, showRun) {
        val t = token ?: return@LaunchedEffect
        runCatching { Api.pointsBalance(t) }.onSuccess {
            pointsUsedToday = it.usedToday
            pointsBalanceNow = it.points
            pointsUsage = it.accountUsage
            pointsDailyFee = it.dailyFee
        }
    }
    // 标题已经写明是哪个账户，这里只说「今日第几次、这次扣多少」，不再重复账户名
    val balanceSuffix: String = pointsBalanceNow?.let { " · 余额 $it" } ?: ""

    fun usageOf(acct: AccountOut?): AccountUsageOut? =
        acct?.let { a -> pointsUsage.firstOrNull { it.id == a.id } }

    // 单账号：本次是今天第 N 次（25 次内免费则明说不扣）
    fun pointHintFor(acct: AccountOut?): String {
        val u = usageOf(acct)
        if (u == null) {
            val used = pointsUsedToday ?: return "每日 25 次免费，超出按积分规则计"
            return "今日第 ${used + 1} 次" + balanceSuffix
        }
        val dueText = when {
            // 日费未满额：当日首刷 1 积分，累计已付满 10 积分（日费+阶梯）后免
            u.withinFreeDays -> "本次扣 ${u.nextDue} 积分（累计已付 ${u.dailyFeePaid}/10 积分，满 10 分后免首刷费）"
            u.nextNo <= u.freeRequests -> "25 次内免费，本次不扣积分"
            u.nextDue <= 0 -> "本档费用已扣过，本次不扣积分"
            else -> "本次扣 ${u.nextDue} 积分"
        }
        return "今日第 ${u.nextNo} 次 · $dueText$balanceSuffix"
    }

    // 批量：各账号各自计次，只给合计，不逐个点名
    fun batchPointHint(): String {
        if (pointsUsage.isEmpty()) {
            val used = pointsUsedToday ?: return "每日 25 次免费，超出按积分规则计"
            return "今日第 ${used + 1} 次" + balanceSuffix
        }
        val total = pointsUsage.sumOf { it.nextDue }
        val range = "${pointsUsage.minOf { it.nextNo }}~${pointsUsage.maxOf { it.nextNo }}"
        val dueText = if (total > 0) "合计扣 $total 积分" else "本次不扣积分"
        return "共 ${pointsUsage.size} 个账号，今日第 $range 次 · $dueText$balanceSuffix"
    }

    var runningAccount by remember { mutableStateOf<AccountOut?>(null) }
    // 真正在跑的那个账号 id。runningAccount 只是「弹层当前针对谁」，
    // 之前拿 runningAccount 当执行中标志，导致一打开弹层（还没点开始）按钮就变「刷步中…」，
    // 取消弹层后又不复位——这是「刷步中状态不对」的根因。
    var runningId by remember { mutableStateOf<Int?>(null) }
    var runMode by remember { mutableStateOf("fixed") }
    var runStepsText by remember { mutableStateOf("15000") }

    // 统一刷步面板
    var showBatch by remember { mutableStateOf(false) }
    LaunchedEffect(token, showBatch) {
        val t = token ?: return@LaunchedEffect
        runCatching { Api.pointsBalance(t) }.onSuccess {
            pointsUsedToday = it.usedToday
            pointsBalanceNow = it.points
            pointsUsage = it.accountUsage
            pointsDailyFee = it.dailyFee
        }
    }
    var batchSteps by remember { mutableFloatStateOf(15000f) }
    var batchMode by remember { mutableStateOf("fixed") }

    // 滚动 tick：只服务液态玻璃 backdrop 重录。
    // 非液态模式（固定/悬浮）不需要重录，原来无条件收集滚动、每帧把整屏内容层重绘一次，
    // 是切换/滑动掉帧的一大来源——这里按底栏形态短路。
    val sScroll = rememberScrollState()
    LaunchedEffect(sScroll, barStyle) {
        if (barStyle != 2) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { sScroll.value }.collect { ScrollTick.value++ }
    }

    fun showInfo(title: String, message: String) {
        infoTitle = title
        infoMessage = message
        infoVisible = true
    }

    fun loadAccounts() {
        val t = currentToken ?: return
        // 本地缓存兜底：跨境链路慢/断网时先渲染上次数据，不白屏（用户要求数据落本地）
        if (accounts.isEmpty()) {
            Store.accountsCache?.let { cached ->
                runCatching {
                    accounts = cacheJson.decodeFromString(ListSerializer(AccountOut.serializer()), cached)
                }
            }
        }
        // 无缓存才全屏转圈；有缓存时静默后台刷新
        loading = accounts.isEmpty()
        scope.launch {
            try {
                val items = Api.listAccounts(t).items
                accounts = items
                runCatching {
                    Store.accountsCache = cacheJson.encodeToString(ListSerializer(AccountOut.serializer()), items)
                }
            } catch (e: ApiException) {
                if (e.unauthorized) onSessionExpired()
                else if (accounts.isEmpty()) onError("加载失败", e.message ?: "无法获取账号列表")
                // 有缓存：静默保持展示，不弹错误打扰
            } catch (e: Exception) {
                if (accounts.isEmpty()) onError("网络错误", "网络异常，请检查网络")
            }
            loading = false
        }
    }

    LaunchedEffect(token) {
        if (token == null) {
            accounts = emptyList()
            return@LaunchedEffect
        }
        loadAccounts()
    }

    /** 非空时弹「账号已被其他账户绑定」确认框：取消 / 花 10 积分强制换绑 */
    var rebindMessage by remember { mutableStateOf<String?>(null) }

    fun openAdd() {
        addNote = ""
        addUser = ""
        addPass = ""
        addMin = 12000f
        addMax = 20000f
        showAdd = true
    }

    fun saveAdd(forceRebind: Boolean = false) {
        val t = currentToken
        if (t == null) {
            onNeedLogin { openAdd() }
            return
        }
        if (addUser.trim().length < 3) {
            showInfo("提示", "请填写正确的 Zepp Life 账号（至少 3 位）")
            return
        }
        if (addPass.isBlank()) {
            showInfo("提示", "请填写 Zepp Life 密码")
            return
        }
        if (addMin > addMax) {
            showInfo("提示", "随机步数下限不能大于上限")
            return
        }
        adding = true
        scope.launch {
            try {
                Api.createAccount(
                    t, addUser.trim(), addPass,
                    note = addNote, randomMin = addMin.toInt(), randomMax = addMax.toInt(),
                    forceRebind = forceRebind,
                )
                adding = false
                showAdd = false
                val okText = when {
                    forceRebind -> "已强制换绑，扣除 10 积分"
                    addNote.isBlank() -> "账号已添加并验证通过"
                    else -> "「${addNote.trim()}」已添加并验证通过"
                }
                PlatformHooks.toast(okText)
                loadAccounts()
            } catch (e: ApiException) {
                adding = false
                when {
                    e.unauthorized -> onSessionExpired()
                    // 该 Zepp 账号已绑在别的 Demu 账户下：给「登录原账户」或「花 10 积分强制换绑」两条路
                    e.status == 409 && e.code == "zepp_bound" -> rebindMessage = e.message
                        ?: "该 Zepp Life 账号已绑定在其他 Demu 账户下，可登录原账户继续刷步，或消耗 10 积分强制换绑"
                    else -> showInfo("添加失败", e.message ?: "添加失败，请稍后重试")
                }
            } catch (e: Exception) {
                adding = false
                showInfo("网络错误", "无法连接服务器，请检查网络后重试")
            }
        }
    }

    // 账户卡片长按菜单（Miuix OverlayListPopup，锚在长按位置）
    var menuAcc by remember { mutableStateOf<AccountOut?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var menuPos by remember { mutableStateOf(Offset.Zero) }

    fun openEditPage(account: AccountOut) {
        editingPage = account
        editPageNote = account.note ?: ""
        editPagePass = ""
        editPageMin = account.randomMin.toFloat()
        editPageMax = account.randomMax.toFloat()
        editRandom = account.randomMin != account.randomMax
    }

    fun saveEditPage() {
        val t = currentToken ?: return
        val account = editingPage ?: return
        if (editPageMin > editPageMax) {
            showInfo("提示", "随机步数下限不能大于上限")
            return
        }
        editSaving = true
        scope.launch {
            try {
                Api.updateAccount(
                    t, account.id,
                    note = editPageNote,
                    zeppPassword = editPagePass.ifBlank { null },
                    randomMin = editPageMin.toInt(),
                    randomMax = editPageMax.toInt(),
                )
                editSaving = false
                editingPage = null
                // 保存结果用系统 Toast，不再弹居中的对话框（位置难看、还要点确定）
                if (editPagePass.isNotBlank()) {
                    PlatformHooks.toast("备注与密码已更新")
                } else {
                    PlatformHooks.toast("账户信息已更新")
                }
                loadAccounts()
            } catch (e: ApiException) {
                editSaving = false
                if (e.unauthorized) {
                    onSessionExpired()
                } else if (editPagePass.isNotBlank()) {
                    // 填了新密码才会触发 Zepp 登录验证：失败时给出面向用户的固定文案，不甩 401 原始串
                    showInfo(
                        "密码不正确",
                        "无法更换：当前 Zepp Life 密码验证未通过。请先确认/修改密码后再保存。",
                    )
                } else {
                    showInfo("保存失败", e.message ?: "保存失败，请稍后重试")
                }
            } catch (e: Exception) {
                editSaving = false
                showInfo("网络错误", "无法连接服务器，请检查网络后重试")
            }
        }
    }

    fun confirmDelete() {
        val t = currentToken ?: return
        val account = editingPage ?: return
        scope.launch {
            try {
                Api.deleteAccount(t, account.id)
                editingPage = null
                PlatformHooks.toast("账号已删除")
                loadAccounts()
            } catch (e: ApiException) {
                if (e.unauthorized) onSessionExpired() else showInfo("删除失败", e.message ?: "删除失败，请稍后重试")
            } catch (e: Exception) {
                showInfo("网络错误", "无法连接服务器，请检查网络后重试")
            }
        }
    }

    fun openRun(account: AccountOut) {
        runningAccount = account
        runMode = "fixed"
        runStepsText = account.randomMin.toString().coerceAtMost("98800")
        runInSheet = false
        runDoneText = null
        runOk = null
        showRun = true
    }

    fun doRunSingle() {
        val t = currentToken ?: return
        val account = runningAccount ?: return
        val steps = runStepsText.toIntOrNull()
        if (runMode == "fixed" && (steps == null || steps < 1000 || steps > 98800)) {
            showInfo("提示", "请输入 1000 ~ 98800 之间的步数")
            return
        }
        scope.launch {
            val label = maskAccount(account.account)
            runDoneText = null
            runOk = null
            runInSheet = true
            runningId = account.id
            busy = true
            try {
                val res = Api.runSingle(
                    t, account.id,
                    mode = runMode,
                    steps = if (runMode == "fixed") steps else null,
                )
                runProgress = 1f
                runOk = res.ok
                runDoneText = if (res.ok) {
                    // 账号已在标题下单独成行，这里只留步数，别再重复账号
                    "已同步 ${if (runMode == "fixed") steps else "随机"} 步到 Zepp Life"
                } else {
                    "$label 刷步失败：${shortFailReason(res.message)}"
                }
            } catch (e: ApiException) {
                if (e.unauthorized) {
                    showRun = false
                    runningId = null
                    onSessionExpired()
                } else {
                    runOk = false
                    runDoneText = "$label 刷步失败：${e.message ?: "操作失败，请稍后重试"}"
                }
            } catch (e: Exception) {
                runOk = false
                runDoneText = "$label 刷步失败：网络异常，请检查网络"
            }
            kotlinx.coroutines.delay(220)
            runInSheet = false
            runningId = null
            busy = false
        }
    }

    fun doBatch() {
        val t = currentToken ?: return
        scope.launch {
            batchDoneText = null
            batchInSheet = true
            busy = true
            try {
                val fixedSteps = batchSteps.toInt()
                val res = Api.runBatch(t, batchMode, if (batchMode == "fixed") fixedSteps else null)
                batchDoneText = if (batchMode == "random") {
                    if (res.failCount == 0) "${res.okCount} 个账号 · 各按自身范围随机"
                    else "成功 ${res.okCount} · 失败 ${res.failCount} · 各按自身范围随机"
                } else if (res.failCount == 0) {
                    "${res.okCount} 个账号 · 各 $fixedSteps 步"
                } else {
                    "成功 ${res.okCount} · 失败 ${res.failCount} · 各 $fixedSteps 步"
                }
            } catch (e: ApiException) {
                if (e.unauthorized) {
                    showBatch = false
                    onSessionExpired()
                } else {
                    batchDoneText = "统一刷步失败：${e.message ?: "操作失败，请稍后重试"}"
                }
            } catch (e: Exception) {
                batchDoneText = "统一刷步失败：网络异常，请检查网络"
            }
            batchInSheet = false
            busy = false
        }
    }

    // ============ 账户编辑页（点击卡片主体进入，独立窗口承载，主界面不重排） ============
    val editing = editingPage
    // 二级页现在走独立窗口：主界面顶栏/底栏不再需要隐藏（隐藏即重排，就是「退出来闪一下」的来源）
    LaunchedEffect(editing != null) {
        onSubPageChange(editing != null)
    }
    // 系统返回：编辑账户页返回列表，不直接退出应用
    DemuBackHandler(enabled = editing != null) { editingPage = null }
    if (editing != null) {
        SubPageWindow(
            show = true,
            onDismiss = { if (!editSaving) editingPage = null },
        ) {
        Scaffold(
            containerColor = MiuixTheme.colorScheme.surface,
            modifier = Modifier.fillMaxSize().nestedScroll(editScroll.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    largeTitle = "编辑账户",
                    scrollBehavior = editScroll,
                    title = "编辑账户",
                    navigationIcon = { MiuixBackButton(onClick = { editingPage = null }) },
                    actions = {
                        // 删除收进右上角三点：用 Miuix 原生 OverlayIconDropdownMenu（贴着按钮落下的系统下拉菜单）
                        OverlayIconDropdownMenu(
                            entry = DropdownEntry(
                                items = listOf(
                                    DropdownItem(
                                        text = "删除账号",
                                        onClick = {
                                            val target = editingPage
                                            if (target != null) {
                                                confirmTitle = "删除账号"
                                                confirmMessage = "确定删除 ${target.note?.takeIf { it.isNotBlank() } ?: target.account} 吗？关联的自动化规则也会移除引用。"
                                                confirmAction = { confirmDelete() }
                                                confirmVisible = true
                                            }
                                        },
                                    ),
                                ),
                            ),
                            dropdownColors = DropdownDefaults.dropdownColors(
                                contentColor = MiuixTheme.colorScheme.error,
                                summaryColor = MiuixTheme.colorScheme.error,
                                selectedContentColor = MiuixTheme.colorScheme.error,
                                selectedSummaryColor = MiuixTheme.colorScheme.error,
                                selectedIndicatorColor = MiuixTheme.colorScheme.error,
                            ),
                        ) {
                            Icon(
                                imageVector = rememberMiuixIcon(MiuixIcons.Symbol.More),
                                contentDescription = "更多",
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    },
                )
            },
        ) { paddingValues ->
        // 编辑页独立滚动状态：不能和主页共用 sScroll，否则编辑页滚动会把主页位置改掉，
        // 关掉二级页那一下主页就跳一下。
        val editPageScroll = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(editPageScroll)
                .padding(paddingValues)
                .padding(16.dp),
        ) {
            Spacer(Modifier.height(8.dp))

            // 账号只读卡
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(MiuixTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = rememberMiuixIcon(MiuixIcons.Symbol.Contacts),
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = editing.account, fontSize = 16.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Zepp Life 账号，不可修改",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            // 账户信息：标题提到输入框上方，框里不再留一行灰 label
            GroupTitle("账户信息")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    TextField(
                        value = editPageNote,
                        onValueChange = { editPageNote = it },
                        label = "账户名（备注，可不填）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    TextField(
                        label = "新密码（留空不改）",
                        value = editPagePass,
                        onValueChange = { editPagePass = it },
                        singleLine = true,
                        visualTransformation = if (editPagePassVisible) VisualTransformation.None
                        else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { editPagePassVisible = !editPagePassVisible }) {
                                Icon(
                                    imageVector = if (editPagePassVisible) rememberMiuixIcon(MiuixIcons.Symbol.Hide) else rememberMiuixIcon(MiuixIcons.Symbol.Show),
                                    contentDescription = if (editPagePassVisible) "隐藏密码" else "显示密码",
                                    tint = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Text(
                text = "留空保持原密码；填了会先登录 Zepp Life 验证，验证不过不保存。",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                modifier = Modifier.padding(start = 4.dp, top = 6.dp),
            )
            Spacer(Modifier.height(16.dp))

            // 步数：随机可整体关掉 → 关掉就是固定步数（下限=上限）
            GroupTitle("步数")
            Card(modifier = Modifier.fillMaxWidth()) {
                SwitchPreference(
                    checked = editRandom,
                    onCheckedChange = { editRandom = it },
                    title = "随机步数",
                    summary = if (editRandom) "每次在上下限之间随机" else "每次刷固定的步数",
                )
                if (editRandom) {
                    StepNumberField("下限", editPageMin.toInt()) { editPageMin = it.toFloat() }
                    StepNumberField("上限", editPageMax.toInt()) { editPageMax = it.toFloat() }
                } else {
                    StepNumberField("固定步数", editPageMin.toInt()) {
                        editPageMin = it.toFloat()
                        editPageMax = it.toFloat()
                    }
                }
            }
            Spacer(Modifier.height(24.dp))

            Button(
                onClick = { saveEditPage() },
                enabled = !editSaving,
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (editSaving) {
                    InfiniteProgressIndicator(size = 18.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("验证并保存…")
                } else {
                    Text("保存")
                }
            }
            Spacer(Modifier.height(40.dp))
        }
        }
        }
        // 编辑页不渲染主列表与弹层
    } else {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(sScroll)
                    .padding(16.dp),
            ) {
                // 页面大标题已移到 MainScreen 的 Miuix TopAppBar（largeTitle）——
                // Miuix 的大标题是 TopAppBar 的一部分，会随内容滚动折叠，不能手搓 Text 放滚动区里。

                // 首页教程引导条：点击卡片进教程；右侧叉号关闭，看过教程后自动不再显示
                if (showGuideBanner) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .clickable { onOpenGuide() },
                        colors = CardColors(
                            color = MiuixTheme.colorScheme.primary.copy(alpha = 0.10f),
                            contentColor = MiuixTheme.colorScheme.onBackground,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = rememberMiuixIcon(MiuixIcons.Symbol.Info),
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "新手指引",
                                    style = MiuixTheme.textStyles.body1,
                                    fontWeight = FontWeight.Bold,
                                    color = MiuixTheme.colorScheme.onBackground,
                                )
                                Text(
                                    "查看使用教程，完成 Zepp 绑定与刷步",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                )
                            }
                            Icon(
                                imageVector = rememberMiuixIcon(MiuixIcons.Symbol.Close),
                                contentDescription = "关闭引导",
                                tint = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                modifier = Modifier
                                    .size(22.dp)
                                    .clickable {
                                        guideBannerDismissed = true
                                        Store.guideBannerDismissed = true
                                    },
                            )
                        }
                    }
                }

                // 账户分组标题 + 右侧一个紧凑「全部刷步」胶囊（替代原来独占一整块的大卡）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GroupTitle("Zepp Life 账户")
                    Spacer(Modifier.weight(1f))
                    if (accounts.size > 1) {
                        TextButton(
                            text = "全部刷步",
                            onClick = { showBatch = true },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            minWidth = 0.dp,
                            minHeight = 30.dp,
                            insideMargin = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            textStyle = MiuixTheme.textStyles.body2,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                    }
                }
                if (accounts.isEmpty()) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (token == null) {
                                // 未登录：这里不放「暂无账户」的空壳，直接给登录入口
                                Text(
                                    text = "登录 Demu 账户后即可添加 Zepp 账号并刷步",
                                    fontSize = 14.sp,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = { onNeedLogin { } },
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                    minWidth = 0.dp,
                                    insideMargin = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                                ) {
                                    Text("登录 / 注册", fontSize = 14.sp, lineHeight = 18.sp)
                                }
                            } else {
                                Text(text = "暂无登录账户，请点击右下角加号添加", fontSize = 14.sp)
                            }
                        }
                    }
                } else {
                    accounts.forEach { account ->
                        val displayName = account.note?.takeIf { it.isNotBlank() } ?: account.account
                        Box {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(account.id) {
                                    // 只记录按下坐标（长按菜单要锚在这个位置），不消费事件
                                    awaitPointerEventScope {
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            if (ev.type == PointerEventType.Press) {
                                                menuPos = ev.changes.first().position
                                            }
                                        }
                                    }
                                }
                                .combinedClickable(
                                    // 点击直接刷这个号；长按弹「编辑账户 / 刷步记录」菜单
                                    onClick = { openRun(account) },
                                    onLongClick = {
                                        menuAcc = account
                                        menuOpen = true
                                    },
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // 文字头像：备注首字（没备注用账号末位），替代原来那个通用人形图标
                                // —— 人形图标跟谁都不像、还占 48dp；文字头像零网络、零后端改动
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(MiuixTheme.colorScheme.onBackground.copy(alpha = 0.07f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = displayName.take(1).ifBlank { maskAccount(account.account).takeLast(1) },
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = displayName,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    // 第一页只展示：备注 + 脱敏账号 + 文字提示（随机步数不直接展示，编辑页/刷步弹窗内设置）
                                    Text(
                                        text = maskAccount(account.account),
                                        fontSize = 13.sp,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    // 第三行小字：步数区间 + 今日次数，弱化处理不抢主体
                                    Text(
                                        text = "${account.randomMin}~${account.randomMax} 步" +
                                            (usageOf(account)?.let { u -> if (u.used > 0) " · 今日 ${u.used} 次" else "" } ?: ""),
                                        fontSize = 12.sp,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.42f),
                                    )

                                }
                                Spacer(Modifier.width(8.dp))
                                // 紧凑「刷步」按钮：小尺寸，不占满卡片
                                // ⚠️ 不再混用 textStyles.button + fontSize（字号打架，用户多次打回）；
                                // 只给显式 13.sp + Medium，与 34dp 按钮比例协调
                                Button(
                                    onClick = { openRun(account) },
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                    enabled = runningId == null,
                                    // 不再用固定 height 硬压：Miuix Button 默认 insideMargin + 继承来的大行高
                                    // 叠起来比 38dp 还高，13sp 的「刷步」会被垂直裁掉一截。
                                    // 改成给 minHeight / insideMargin，高度由内容自己算，文字永远完整。
                                    minWidth = 76.dp,
                                    minHeight = 36.dp,
                                    cornerRadius = 18.dp,
                                    insideMargin = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    // 刷步进行中：按钮变「刷步中…」提示，其他账号按钮禁用防连点
                                    Text(
                                        text = if (runningId == account.id) "刷步中…" else "刷步",
                                        fontSize = 13.sp,
                                        lineHeight = 16.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                        if (menuAcc?.id == account.id) {
                            // 锚点放在长按点，菜单就从那一处展开
                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(menuPos.x.toInt(), menuPos.y.toInt()) }
                                    .size(1.dp),
                            ) {
                                OverlayListPopup(
                                    show = menuOpen,
                                    alignment = PopupPositionProvider.Align.BottomStart,
                                    minWidth = 152.dp,
                                    onDismissRequest = { menuOpen = false },
                                ) {
                                    ListPopupColumn {
                                        StepMenuRow("编辑账户") {
                                            menuOpen = false
                                            openEditPage(account)
                                        }
                                        StepMenuRow("刷步记录") {
                                            menuOpen = false
                                            onOpenRecordForAccount(account.id)
                                        }
                                    }
                                }
                            }
                        }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
                // v0.5.12 同款：悬浮/液态时尾部留 96dp 让最后一行可滚到胶囊上沿；标准导航栏贴底不留白
                Spacer(Modifier.height(if (barStyle != 0) 96.dp else 0.dp))
            }

            // 右下角加号：抬到悬浮底栏之上，不贴边（未登录时先弹登录，登录后自动继续添加）
            DemuFab(
                barStyle = barStyle,
                imageVector = rememberMiuixIcon(MiuixIcons.Symbol.Add),
                contentDescription = "添加账号",
                onClick = {
                    if (token == null) onNeedLogin { openAdd() } else openAdd()
                },
            )

            // ---------- 添加账号（InstallerX 同款底部弹层：顶部拖拽横杠 + 贴底 + 下滑可关闭） ----------
            OverlayBottomSheet(
                show = showAdd,
                onDismissRequest = { if (!adding) showAdd = false },
                allowDismiss = !adding,
            ) {
                MiuixConfirmContent(
                    icon = null,
                    title = "添加 Zepp Life 账户",
                    tip = "添加前将验证 Zepp Life 账号与密码，验证通过才会保存",
                    confirmText = if (adding) "验证中…" else "验证并添加",
                    confirmEnabled = !adding,
                    onCancel = { if (!adding) showAdd = false },
                    onConfirm = { saveAdd() },
                ) {
                    Spacer(Modifier.height(20.dp))
                    TextField(
                        value = addNote,
                        onValueChange = { addNote = it },
                        label = "账户名（备注，可不填）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    TextField(
                        value = addUser,
                        onValueChange = { addUser = it },
                        label = "Zepp Life 账号（手机号 / 邮箱）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    TextField(
                        value = addPass,
                        onValueChange = { addPass = it },
                        label = "Zepp Life 密码",
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    SliderPreference(
                        value = addMin,
                        onValueChange = { addMin = it },
                        title = "随机步数下限",
                        valueText = addMin.toInt().toString(),
                        valueRange = 1000f..98800f,
                        steps = 977,
                    )
                    SliderPreference(
                        value = addMax,
                        onValueChange = { addMax = it },
                        title = "随机步数上限",
                        valueText = addMax.toInt().toString(),
                        valueRange = 1000f..98800f,
                        steps = 977,
                    )
                }
            }

            // ---------- 单账号刷步（InstallerX 安装确认页完全复刻：86dp 居中图标 + 粗体标题 + 主色提示卡 + 底部双按钮） ----------
            // 步数输入框会在键盘弹起时把 OverlayBottomSheet 整体平移（ADJUST_PAN），
            // 换成独立 Dialog 窗口承载：面板贴键盘上沿、不漂、按钮不被遮。
            MiuixDialogSheet(
                show = showRun,
                onDismissRequest = {
                    // 执行中不允许下滑关闭，避免线程还在跑但界面已经关了
                    if (runningId == null) {
                        showRun = false
                        runningAccount = null
                    }
                },
            ) {
                val accountLabel = runningAccount?.note?.takeIf { it.isNotBlank() }
                    ?: maskAccount(runningAccount?.account ?: "")
                MiuixConfirmContent(
                    icon = null,
                    // 完成态才画徽标：成功=细环对号，失败=细环叉号
                    status = if (runDoneText != null) (runOk ?: true) else null,
                    // 完成态不再在标题下重复账户信息：账户名/脱敏账号/步数统一在内容区做成结果块
                    subtitle = null,
                    title = when {
                        runInSheet -> "正在为 $accountLabel 刷步"
                        runDoneText != null -> if (runOk == false) "刷步失败" else "刷步完成"
                        else -> "为 $accountLabel 刷步"
                    },
                    titleSize = 23.sp,
                    titleWeight = FontWeight.Bold,
                    // 执行中小字说明进度，完成后就是结果；未执行时是积分说明
                    tip = when {
                        runInSheet -> "正在同步步数，请稍候…"
                        // 结果数字放到内容区，这里不再重复一句「已同步 X 步到 Zepp Life」
                        runDoneText != null -> ""
                        else -> pointHintFor(runningAccount)
                    },
                    // 未执行时的积分说明用蓝色提示框（与其它确认页一致），执行中/完成仍用灰字
                    tipPlain = runInSheet || runDoneText != null,
                    confirmText = when {
                        runInSheet -> "正在刷步"
                        runDoneText != null -> "完成"
                        else -> "确认刷步"
                    },
                    confirmEnabled = !runInSheet,
                    confirmIndicator = false,
                    progress = if (runInSheet) runProgress else null,
                    // 点了确认就把「取消」收掉，只留一个按钮（刷步中 / 完成）
                    cancelVisible = !runInSheet && runDoneText == null,
                    onCancel = {
                        if (runningId == null) {
                            showRun = false
                            runningAccount = null
                        }
                    },
                    onConfirm = {
                        if (runDoneText != null) {
                            showRun = false
                            runningAccount = null
                        } else {
                            doRunSingle()
                        }
                    },
                ) {
                    if (runDoneText != null) {
                        RunDoneBlock(
                            name = runningAccount?.note?.takeIf { it.isNotBlank() } ?: "Zepp Life 账号",
                            masked = maskAccount(runningAccount?.account ?: ""),
                            steps = if (runMode == "fixed") runStepsText.toIntOrNull() else null,
                            randomRange = runningAccount?.let { "${it.randomMin} ~ ${it.randomMax}" },
                            ok = runOk ?: true,
                            reason = if (runOk == false) runDoneText else null,
                        )
                    } else if (!runInSheet) {
                        Spacer(Modifier.height(18.dp))
                        // 两个胶囊切换，不再用两行单选圈——那样太像设置项，跟「点一下就刷」的语境不搭
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MiuixModeChip("固定步数", runMode == "fixed") { runMode = "fixed" }
                            MiuixModeChip("随机步数", runMode == "random") { runMode = "random" }
                        }
                        Spacer(Modifier.height(14.dp))
                        if (runMode == "fixed") {
                            TextField(
                                value = runStepsText,
                                onValueChange = { runStepsText = it.filter { c -> c.isDigit() }.take(5) },
                                label = "目标步数（1000 ~ 98800）",
                                useLabelAsPlaceholder = true,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            )
                        } else {
                            val rMin = runningAccount?.randomMin ?: 1000
                            val rMax = runningAccount?.randomMax ?: 98800
                            Text(
                                text = "每次在 $rMin ~ $rMax 之间取一个步数",
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            )
                        }
                    }
                }
            }

            // ---------- 统一刷步（InstallerX 安装确认页同款：86dp 图标 + 标题 + 提示卡 + 滑块 + 双按钮） ----------
            OverlayBottomSheet(
                show = showBatch,
                onDismissRequest = { showBatch = false },
            ) {
                MiuixConfirmContent(
                    icon = null,
                    title = when {
                        batchInSheet -> "正在为 ${accounts.size} 个账号刷步"
                        batchDoneText != null -> "统一刷步完成"
                        else -> "为全部 ${accounts.size} 个账号刷步"
                    },
                    titleSize = 23.sp,
                    titleWeight = FontWeight.Bold,
                    tip = when {
                        batchInSheet -> "共 ${accounts.size} 个账号，正在逐账号同步步数，请稍候…"
                        batchDoneText != null -> batchDoneText!!
                        else -> batchPointHint()
                    },
                    tipPlain = batchInSheet || batchDoneText != null,
                    confirmText = when {
                        batchInSheet -> "正在刷步"
                        batchDoneText != null -> "完成"
                        else -> "开始刷步"
                    },
                    confirmEnabled = !batchInSheet,
                    confirmIndicator = false,
                    progress = if (batchInSheet) batchProgress else null,
                    cancelVisible = !batchInSheet && batchDoneText == null,
                    onCancel = { showBatch = false },
                    onConfirm = {
                        if (batchDoneText != null) {
                            showBatch = false
                        } else {
                            doBatch()
                        }
                    },
                ) {
                    if (!batchInSheet && batchDoneText == null) {
                    // 账号头像群：首字头像，与主列表卡片一致
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        accounts.take(5).forEach { acc ->
                            val displayName = acc.note?.takeIf { it.isNotBlank() } ?: acc.account
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MiuixTheme.colorScheme.onBackground.copy(alpha = 0.07f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = displayName.take(1).ifBlank { maskAccount(acc.account).takeLast(1) },
                                    style = MiuixTheme.textStyles.body2,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                        }
                        if (accounts.size > 5) {
                            Text(
                                text = "+${accounts.size - 5}",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = "${accounts.size} 个账号",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    // 固定 / 随机步数切换
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MiuixModeChip("固定步数", batchMode == "fixed") { batchMode = "fixed" }
                        MiuixModeChip("随机步数", batchMode == "random") { batchMode = "random" }
                    }
                    Spacer(Modifier.height(14.dp))
                    if (batchMode == "fixed") {
                        SliderPreference(
                            value = batchSteps,
                            onValueChange = { batchSteps = it },
                            title = "目标步数",
                            valueText = batchSteps.toInt().toString(),
                            valueRange = 1000f..98800f,
                            steps = 977,
                        )
                    } else {
                        Text(
                            text = "每个账号在自身步数范围内随机取一个",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        )
                    }
                    }
                }
            }
        }
    }

    // 添加账户验证：全屏加载（盖住输入弹窗）；刷步不盖全屏，走进度框 + 卡片「刷步中…」局部提示
    FullScreenLoading(show = adding)

    // 刷步进行中：贴底进度框（线性进度条 + 提示语，用户要求不盖全屏）
    ProgressSheet(show = progressVisible, title = progressTitle, message = progressMessage)

    // 刷步完成结果弹窗（InstallerX 安装完成弹窗同款：标题 + 计数副标题 + 成功/失败账号卡 + 完成按钮）
    resultState?.let { st ->
        OverlayBottomSheet(
            show = true,
            onDismissRequest = { resultState = null },
        ) {
            MiuixResultContent(
                // 顶部 76dp 蓝底大对勾太抢眼（用户多次打回）：去掉图标，
                // 成败由标题 + 每个账号卡片自己的配色/图标表达
                icon = null,
                title = st.title,
                subtitle = st.subtitle,
                confirmText = "完成",
                onConfirm = { resultState = null },
            ) {
            st.items.forEach { item ->
                // 成功卡：primaryContainer 底 + 对勾；失败卡：errorContainer 底 + 错误图标（InstallerX 同款分色）
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    colors = CardColors(
                        color = if (item.ok) MiuixTheme.colorScheme.primaryContainer
                        else MiuixTheme.colorScheme.errorContainer,
                        contentColor = if (item.ok) MiuixTheme.colorScheme.onPrimaryContainer
                        else MiuixTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = rememberMiuixIcon(MiuixIcons.Symbol.Ok),
                            contentDescription = null,
                            tint = if (item.ok) MiuixTheme.colorScheme.primary
                            else MiuixTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                        Column {
                            Text(
                                text = item.label,
                                style = MiuixTheme.textStyles.body2,
                                color = if (item.ok) MiuixTheme.colorScheme.onPrimaryContainer
                                else MiuixTheme.colorScheme.onErrorContainer,
                            )
                            Text(
                                text = if (item.ok) "刷步成功" else "刷步失败",
                                style = MiuixTheme.textStyles.body2,
                                color = if (item.ok) MiuixTheme.colorScheme.onPrimaryContainer
                                else MiuixTheme.colorScheme.onErrorContainer,
                            )
                            if (!item.ok && item.detail.isNotBlank()) {
                                Text(
                                    text = item.detail,
                                    style = MiuixTheme.textStyles.body2,
                                    color = if (item.ok) MiuixTheme.colorScheme.onPrimaryContainer
                                    else MiuixTheme.colorScheme.onErrorContainer.copy(alpha = 0.7f),
                                )
                            }
                        }
                    }
                }
            }
                    }
        }
    }

    ConfirmDialog(
        title = "该 Zepp 账号已被绑定",
        message = rebindMessage ?: "",
        confirmText = "花 10 积分换绑",
        cancelText = "取消",
        show = rebindMessage != null,
        onDismiss = { rebindMessage = null },
        onConfirm = {
            rebindMessage = null
            saveAdd(forceRebind = true)
        },
    )
    InfoDialog(
        title = infoTitle,
        message = infoMessage,
        show = infoVisible,
        onDismiss = { infoVisible = false },
    )
    ConfirmDialog(
        title = confirmTitle,
        message = confirmMessage,
        confirmText = "删除",
        cancelText = "取消",
        show = confirmVisible,
        onDismiss = { confirmVisible = false },
        onConfirm = { confirmAction?.invoke() },
    )
}

/** 步数输入行：直接填数字（1000..98800 自动夹），替代拖不准的滑块 */
@Composable
private fun StepNumberField(title: String, value: Int, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, fontSize = 16.sp, modifier = Modifier.weight(1f))
        TextField(
            value = text,
            onValueChange = { s ->
                val digits = s.filter { it.isDigit() }.take(6)
                text = digits
                digits.toIntOrNull()?.let { onChange(it.coerceIn(1000, 98800)) }
            },
            singleLine = true,
            textStyle = MiuixTheme.textStyles.body2,
            modifier = Modifier.width(92.dp),
        )
    }
}

/** 账户长按菜单的一行（Miuix 列表弹层内的选项） */
@Composable
private fun StepMenuRow(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            color = MiuixTheme.colorScheme.onSurface,
        )
    }
}

/**
 * 刷步结果块：账户名 → 脱敏账号 → 大号步数（成功主色 / 失败红色）。
 * 之前这些都塞在标题 + 副标题 + 提示三行里，同一句账号和步数被写了两遍。
 */
@Composable
private fun RunDoneBlock(
    name: String,
    masked: String,
    steps: Int?,
    randomRange: String?,
    ok: Boolean,
    reason: String?,
) {
    val accent = if (ok) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.error
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = name,
            fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = masked,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = steps?.toString() ?: "随机",
                fontSize = if (steps != null) 34.sp else 24.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                lineHeight = 38.sp,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (steps != null) "步" else (randomRange ?: ""),
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        if (!ok && !reason.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = reason,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = MiuixTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            )
        }
    }
}
