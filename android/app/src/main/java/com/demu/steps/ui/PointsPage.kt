package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.heightIn
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Info
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import com.demu.steps.api.LegacyClaimItem
import com.demu.steps.api.MyOrder
import com.demu.steps.api.PointLogItem
import com.demu.steps.api.PointsOut
import com.demu.steps.api.unauthorized
import com.demu.steps.data.Store
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 积分中心（用户侧二级页，2026-11-05 补）：
 * 余额 / 今日已用 / 累计充值 + 规则说明 + 兑换码 + 爱发电订单登记 + 我的订单 + 积分流水。
 * 对接 points.py 五个用户侧接口（balance/logs/redeem/order/orders）。
 */
@Composable
fun PointsPage(
    token: String,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    onError: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val json = remember { Json { ignoreUnknownKeys = true; encodeDefaults = true } }
    // 先展示上次缓存的余额（进页面秒显，不转圈）；网络回来后再静默刷新
    var points by remember {
        mutableStateOf(
            Store.pointsCache?.let { runCatching { json.decodeFromString<PointsOut>(it) }.getOrNull() }
        )
    }
    var logs by remember { mutableStateOf<List<PointLogItem>>(emptyList()) }
    var orders by remember { mutableStateOf<List<MyOrder>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var logsLoading by remember { mutableStateOf(false) }

    var codeInput by remember { mutableStateOf("") }
    var orderInput by remember { mutableStateOf("") }
    // 老用户补发：原微信/支付宝订单号直兑
    var legacyInput by remember { mutableStateOf("") }
    var legacyItems by remember { mutableStateOf<List<LegacyClaimItem>>(emptyList()) }
    var legacyBusy by remember { mutableStateOf(false) }

    var tipTitle by remember { mutableStateOf("") }
    var tipBody by remember { mutableStateOf("") }
    var tipShow by remember { mutableStateOf(false) }
    var showRules by remember { mutableStateOf(false) }
    // 规则文案不写死在客户端：进页面时从后端取（后台随时能改），取不到才回本地兜底
    var rulesText by remember { mutableStateOf(DEFAULT_POINTS_RULES) }
    // 爱发电主页（后端下发，后台可改；空串则按钮不显示）
    var afdianUrl by remember { mutableStateOf("") }

    fun refresh() {
        scope.launch {
            // 有缓存时不再整页遮罩，只有「一张数据都没有」才显示页内轻提示
            val hasCache = points != null
            if (!hasCache) loading = true
            try {
                val fresh = Api.pointsBalance(token)
                points = fresh
                Store.pointsCache = json.encodeToString(PointsOut.serializer(), fresh)
                logs = Api.pointsLogs(token).items
                orders = Api.myPointsOrders(token).items
                legacyItems = runCatching { Api.legacyMine(token).items }.getOrElse { legacyItems }
                runCatching { Api.pointsRules() }.getOrNull()?.let { r ->
                    r.rules.takeIf { it.isNotBlank() }?.let { rulesText = it }
                    afdianUrl = r.afdianUrl
                }
            } catch (e: ApiException) {
                if (e.unauthorized) onSessionExpired()
                else if (!hasCache) onError("加载失败", e.message ?: "无法获取积分数据")
            } catch (e: Exception) {
                if (!hasCache) onError("网络错误", "无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    LaunchedEffect(token) { refresh() }

    fun tip(title: String, body: String) {
        keyboard?.hide()
        tipTitle = title
        tipBody = body
        tipShow = true
    }

    // 标题走 Miuix 大标题：滚动时自动折叠收起（与主界面三 Tab 一致，二级页也不例外）
    val titleScroll = MiuixScrollBehavior()
    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(titleScroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = "积分中心",
                largeTitle = "积分中心",
                scrollBehavior = titleScroll,
                navigationIcon = { MiuixBackButton(onClick = onBack) },
                actions = {
                    // 右上角 i：积分规则全部收进这个弹窗（页面不再裸放规则长文本）
                    IconButton(onClick = { showRules = true }) {
                        Icon(
                            imageVector = MiuixIcons.Info,
                            contentDescription = "积分规则",
                            tint = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                        )
                    }
                },
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(paddingValues)
                .padding(16.dp),
        ) {
            // ---------- 余额大卡 ----------
            val cardColor = if (MiuixTheme.colorScheme.surface.luminance() < 0.5f) {
                Color(0xFF1A3A5C)
            } else {
                Color(0xFFDFF0FF)
            }
            val textColor = if (cardColor.luminance() < 0.5f) Color(0xFFFAFAFA) else Color(0xFF1A1A1A)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = top.yukonga.miuix.kmp.basic.CardDefaults.defaultColors(color = cardColor),
                cornerRadius = 24.dp,
            ) {
                Column(modifier = Modifier.padding(22.dp)) {
                    Text(
                        text = "积分余额",
                        fontSize = 14.sp,
                        color = textColor.copy(alpha = 0.75f),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = points?.points?.toString() ?: "—",
                            fontSize = 40.sp,
                            fontWeight = FontWeight.Bold,
                            color = textColor,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "积分",
                            fontSize = 13.sp,
                            color = textColor.copy(alpha = 0.7f),
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth()) {
                        StatCol("今日合计", points?.let { "${it.usedToday} 次" } ?: "—", textColor, Modifier.weight(1f))
                        StatCol("累计已用", points?.let { "${it.totalUsed} 次" } ?: "—", textColor, Modifier.weight(1f))
                        StatCol("累计充值", points?.let { "${it.totalRecharged} 积分" } ?: "—", textColor, Modifier.weight(1f))
                    }
                    val usageList = points?.accountUsage.orEmpty()
                    if (usageList.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Box(
                            Modifier.fillMaxWidth().height(1.dp)
                                .background(textColor.copy(alpha = 0.10f))
                        )
                        Spacer(Modifier.height(8.dp))
                        usageList.forEach { a ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    a.label.ifBlank { "账号 ${a.id}" },
                                    fontSize = 12.5.sp,
                                    color = textColor.copy(alpha = 0.85f),
                                )
                                Text(
                                    "${a.used} / ${a.freeRequests} 次",
                                    fontSize = 12.5.sp,
                                    color = textColor.copy(alpha = 0.55f),
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "额度按每个 Zepp 号单独算，互不占用",
                            fontSize = 11.sp,
                            color = textColor.copy(alpha = 0.5f),
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            // ---------- 兑换码 ----------
            GroupTitle("兑换码")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    TextField(
                        value = codeInput,
                        onValueChange = { codeInput = it.take(24) },
                        label = "兑换码",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val code = codeInput.trim()
                            // 本地先拦：比等后端 422 再弹英文 JSON 友好得多
                            if (code.length != 16) {
                                keyboard?.hide()
                                tip("兑换失败", "兑换码是 16 位字母数字，请检查是否复制完整")
                                return@Button
                            }
                            keyboard?.hide()
                            busy = true
                            scope.launch {
                                try {
                                    val r = Api.redeemPoints(token, code)
                                    codeInput = ""
                                    tip("兑换成功", r.message.ifBlank { "已到账 ${r.points} 积分" })
                                    refresh()
                                } catch (e: ApiException) {
                                    if (e.unauthorized) onSessionExpired() else tip("兑换失败", e.message ?: "兑换码无效")
                                } catch (_: Exception) {
                                    tip("网络错误", "无法连接服务器，请稍后重试")
                                }
                                busy = false
                            }
                        },
                        enabled = !busy && codeInput.trim().length >= 16,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (busy) "处理中…" else "兑换") }
                }
            }
            Spacer(Modifier.height(16.dp))

            // ---------- 赞助充值（留言只写账户或账号，不再有绑定码/订单号） ----------
            GroupTitle("赞助充值")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "在爱发电赞助时，留言里直接写你的 Demu 注册邮箱或账号即可，系统核对后自动到账，不用绑定码。没写留言、或写错了也没关系——拿到订单号后在下面对认领。",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                    )
                    if (afdianUrl.isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = { PlatformHooks.openUrl(afdianUrl) },
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("去爱发电主页赞助") }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            // ---------- 爱发电订单号认领（只填订单号，金额与积分由后端按真实订单换算） ----------
            GroupTitle("爱发电订单")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "在爱发电付款后，把 33 位订单号填在这里即可认领；金额和积分按真实订单自动换算，不用自己填。",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                    )
                    Spacer(Modifier.height(12.dp))
                    TextField(
                        value = orderInput,
                        onValueChange = { v -> orderInput = v.filter { it.isDigit() }.take(33) },
                        label = "爱发电订单号（33 位数字）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val no = orderInput.trim()
                            if (!Regex("^\\d{33}$").matches(no)) {
                                keyboard?.hide()
                                tip("订单号不对", "爱发电订单号是 33 位数字，请检查是否复制完整")
                                return@Button
                            }
                            keyboard?.hide()
                            busy = true
                            scope.launch {
                                try {
                                    val r = Api.submitPointsOrder(token, no)
                                    orderInput = ""
                                    tip(
                                        if (r.status == "verified") "兑换成功" else "已提交",
                                        r.message.ifBlank { "订单已提交" },
                                    )
                                    refresh()
                                } catch (e: ApiException) {
                                    if (e.unauthorized) onSessionExpired()
                                    else tip("提交失败", e.message ?: "订单号不对或已被使用")
                                } catch (_: Exception) {
                                    tip("网络错误", "无法连接服务器，请稍后重试")
                                }
                                busy = false
                            }
                        },
                        enabled = !busy && orderInput.trim().length >= 33,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (busy) "处理中…" else "认领订单") }
                }
            }
            Spacer(Modifier.height(16.dp))

            // ---------- 我的订单 ----------
            if (orders.isNotEmpty()) {
                GroupTitle("我的订单")
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        orders.take(5).forEach { o ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = o.orderNo, fontSize = 13.sp)
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "${o.createdAt?.replace("T", " ")?.take(16) ?: ""}" +
                                            if (o.amountCny > 0) " · ${o.amountCny}元" else "",
                                        fontSize = 11.sp,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                    )
                                }
                                Text(
                                    text = orderStatusLabel(o),
                                    fontSize = 12.sp,
                                    color = if (o.status == "verified") MiuixTheme.colorScheme.primary
                                    else MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            // ---------- 积分流水 ----------
            GroupTitle("积分流水")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    if (logs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "暂无积分流水",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            )
                        }
                    } else {
                        logs.take(20).forEach { l ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = reasonLabel(l.reason), fontSize = 14.sp)
                                    if (l.ref.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = l.ref,
                                            fontSize = 11.sp,
                                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = if (l.delta >= 0) "+${l.delta}" else "${l.delta}",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (l.delta >= 0) MiuixTheme.colorScheme.primary
                                        else MiuixTheme.colorScheme.error,
                                    )
                                    Text(
                                        text = l.createdAt?.replace("T", " ")?.take(16) ?: "",
                                        fontSize = 10.sp,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(40.dp))
        }
    }


    InfoDialog(
        title = tipTitle,
        message = tipBody,
        show = tipShow,
        onDismiss = { tipShow = false },
    )

    // 积分规则弹窗（右上角 i 打开）：规则文案由后端下发、可随时改；最下方接「老用户补发」。
    // 换成 Dialog 版面板（MiuixDialogSheet）：里面有输入框，键盘弹起时不会再把整块面板顶飞。
    MiuixDialogSheet(show = showRules, onDismissRequest = { keyboard?.hide(); showRules = false }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "积分规则",
                fontSize = 20.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = rulesText,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.78f),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(22.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "老用户补发",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "补发 30 积分",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(10.dp))
            TextField(
                value = legacyInput,
                onValueChange = { legacyInput = it },
                label = "订单编号",
                // 之前的黑框就是 label 浮起后那块底色：当占位符用就不会多出一块
                useLabelAsPlaceholder = true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    val no = legacyInput.trim().replace(" ", "")
                    if (no.isBlank()) {
                        keyboard?.hide()
                        tip("兑换失败", "请先填写原微信/支付宝订单号")
                        return@Button
                    }
                    keyboard?.hide()
                    legacyBusy = true
                    scope.launch {
                        try {
                            val r = Api.legacyClaim(token, no)
                            legacyInput = ""
                            tip("兑换成功", r.message.ifBlank { "30 积分已到账，当前余额 ${r.balance} 积分" })
                            refresh()
                        } catch (e: ApiException) {
                            if (e.unauthorized) onSessionExpired() else tip("兑换失败", e.message ?: "订单号不对")
                        } catch (_: Exception) {
                            tip("网络错误", "无法连接服务器，请稍后重试")
                        }
                        legacyBusy = false
                    }
                },
                enabled = !legacyBusy && legacyInput.trim().isNotBlank(),
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (legacyBusy) "处理中…" else "兑换 30 积分") }
            if (legacyItems.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "已兑换记录",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                legacyItems.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = item.orderNo, fontSize = 13.sp, maxLines = 2)
                            Text(
                                text = "已兑换 ${item.points} 积分 · ${formatLegacyTime(item.claimedAt)}",
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                            )
                        }
                        Text(
                            text = "已兑换",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { keyboard?.hide(); showRules = false },
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("知道了") }
        }
    }
}

@Composable
private fun StatCol(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(text = label, fontSize = 11.sp, color = color.copy(alpha = 0.6f))
        Spacer(Modifier.height(3.dp))
        Text(text = value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

private fun orderStatusLabel(o: MyOrder): String = when (o.status) {
    "pending" -> "待核销"
    "verified" -> "已到账 ${o.points} 积分"
    "void" -> "已驳回"
    else -> o.status
}

private fun reasonLabel(reason: String): String = when (reason) {
    "trial" -> "注册试用赠送"
    "bind" -> "绑定账号"
    "daily" -> "每日额度"
    "overuse" -> "超额请求"
    "redeem" -> "兑换码兑换"
    "order" -> "订单充值"
    "admin" -> "管理员调整"
    else -> reason.ifBlank { "积分变动" }
}

/** 老用户补发改了时间格式：后端给 2026-11-14T04:42:55，只取到分钟 */
private fun formatLegacyTime(raw: String?): String =
    raw.orEmpty().replace("T", " ").take(16).ifBlank { "-" }

/** 后端还没下发（或网络失败）时的兜底规则文案，和后端 DEFAULT_POINT_RULES 保持一致 */
private val DEFAULT_POINTS_RULES = """
· 价目：6 元 = 30 积分（最划算，够两个号长期）；3 元 = 12 积分（一个号 7 天）；
  买过 3 元档的，补 4 元升级包到 30 积分（合计 7 元）；2.5 元 = 10 积分
· 积分归属 Demu 账户（总池），按 Zepp Life 账号独立计次
· 绑定账号：一次性 5 积分
· 日费：每账号每天第一次刷步扣 1 积分，含当日 25 次请求额度（当天无请求不扣）
· 日费 1 积分/天（含当日 25 次额度），超出 25 次按阶梯收费；日费+阶梯累计满 10 积分后免日费
· 超额阶梯（跨档才扣，不重复累积）：
  26~100 次 +2；101~200 次 +3；201~500 次 +5；
  501 起每 500 次 +5
· 「次」= 每小时增量写入请求（渐进式一天最多 24 次）
· 平台保留调整权，规则变更会在应用内公布
""".trimIndent()
