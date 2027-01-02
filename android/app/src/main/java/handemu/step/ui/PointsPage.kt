package com.handemu.step.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.heightIn
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Info
import com.handemu.step.api.Api
import com.handemu.step.api.ApiException
import com.handemu.step.api.DemuPaySku
import kotlinx.coroutines.delay
import com.handemu.step.api.LegacyClaimItem
import com.handemu.step.api.MyOrder
import com.handemu.step.api.PointLogItem
import com.handemu.step.api.PointsOut
import com.handemu.step.api.unauthorized
import com.handemu.step.data.Store
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import androidx.compose.ui.state.ToggleableState
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 积分中心（用户侧二级页，2026-11-05 补）：
 * 余额 / 今日已用 / 累计充值 + 分段获取积分（支付宝/爱发电/兑换码）+ 合并积分记录。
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
    var legacyItems by remember { mutableStateOf<List<LegacyClaimItem>>(emptyList()) }

    var tipTitle by remember { mutableStateOf("") }
    var tipBody by remember { mutableStateOf("") }
    var tipShow by remember { mutableStateOf(false) }
    var showRules by remember { mutableStateOf(false) }
    // 规则文案不写死在客户端：进页面时从后端取（后台随时能改），取不到才回本地兜底
    var rulesText by remember { mutableStateOf(DEFAULT_POINTS_RULES) }
    var rulesCustom by remember { mutableStateOf(false) }
    var showMoreRules by remember { mutableStateOf(false) }
    // 爱发电主页（后端下发，后台可改；空串则按钮不显示）
    var afdianUrl by remember { mutableStateOf("") }

    // C 版布局：获取积分三段切换 / 记录筛选
    var payTab by remember { mutableStateOf(0) }
    var recordFilter by remember { mutableStateOf(0) }
    val pageScroll = rememberScrollState()

    // 支付宝直购（DemuPay）：套餐从后端拉，价格以服务端为准
    var skus by remember { mutableStateOf<List<DemuPaySku>>(emptyList()) }
    var selectedSkuId by remember { mutableStateOf(0) }
    var buying by remember { mutableStateOf(false) }
    // 补差升级包资格：买过 3 元档且没用过，才把这个档位显示出来
    var upgradeEligible by remember { mutableStateOf(false) }
    // waiting：已经拉起支付宝、正在等结果；这期间再点一次按钮 = 取消等待
    var waiting by remember { mutableStateOf(false) }
    var cancelWait by remember { mutableStateOf(false) }
    val openUrl = com.handemu.step.platform.rememberUrlOpener()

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
                val eligible = runCatching { Api.demupayUpgradeEligible(token) }
                    .getOrNull()?.eligible == true
                upgradeEligible = eligible
                runCatching { Api.demupaySkus() }.getOrNull()?.let { out ->
                    if (out.enabled && out.items.isNotEmpty()) {
                        // 补差升级包只给「买过 3 元档且没用过」的账户看；后端下单还会再校验一次
                        val visible = out.items.filter { !it.upgradeOnly || eligible }
                        // 积分多的排前面；升级包 18 积分自然落在 30 之后、12 之前
                        skus = visible.sortedByDescending { it.points }
                        if (skus.none { it.id == selectedSkuId }) selectedSkuId = skus.firstOrNull()?.id ?: 0
                    } else {
                        skus = emptyList()
                    }
                }
                runCatching { Api.pointsRules() }.getOrNull()?.let { r ->
                    r.rules.takeIf { it.isNotBlank() }?.let { rulesText = it; rulesCustom = true }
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

    fun tip(title: String, body: String) {
        keyboard?.hide()
        tipTitle = title
        tipBody = body
        tipShow = true
    }

    /** 对未超时的原单重新拉起支付宝收银台继续付款，不新建订单；付款后轮询到账 */
    fun repayOrder(orderNo: String) {
        if (buying) return
        buying = true
        waiting = true
        cancelWait = false
        scope.launch {
            try {
                val st = Api.demupayQueryOrder(token, orderNo)
                if (st.alipays.isBlank()) {
                    tip("下单失败", "没有拿到支付链接，请稍后再试")
                    buying = false; waiting = false; return@launch
                }
                val opened = runCatching { openUrl(st.alipays) }.isSuccess
                if (!opened) {
                    tip(
                        "没找到支付宝",
                        if (st.qrUrl.isNotBlank()) "订单已创建，可复制链接用浏览器扫码支付：\n${st.qrUrl}"
                        else "手机上没装支付宝，装好后再试一次"
                    )
                    waiting = false; buying = false; return@launch
                }
                var finished = false
                var tries = 0
                while (!finished && tries < 150 && !cancelWait) {
                    tries++
                    delay(if (tries == 1) 800 else 2000)
                    val q = runCatching { Api.demupayQueryOrder(token, orderNo) }.getOrNull() ?: continue
                    when (q.status) {
                        "delivered" -> {
                            finished = true
                            tip("充值成功", "+${q.points} 积分已到账，当前余额 ${q.balance} 积分")
                            refresh()
                        }
                        "closed" -> {
                            finished = true
                            tip("订单已关闭", "超过 30 分钟未支付，订单已自动关闭，可重新下单")
                        }
                        "canceled", "timeout", "expired" -> {
                            finished = true
                            tip("订单已超时", "订单已超时，请重新下单")
                        }
                    }
                }
                waiting = false
                val cancelled = cancelWait
                cancelWait = false
                buying = false
                if (!finished) {
                    if (cancelled) tip("已停止等待", "如果已经付款，积分仍会自动到账，可在下方「积分记录」查看")
                    else tip("等待超时", "付完款积分会自动到账，可在下方「积分记录」里查看")
                }
            } catch (e: ApiException) {
                if (e.unauthorized) onSessionExpired() else tip("下单失败", e.message ?: "请稍后重试")
            } catch (_: Exception) {
                tip("网络错误", "无法连接服务器，请稍后重试")
            }
            waiting = false
            cancelWait = false
            buying = false
        }
    }

    LaunchedEffect(token) { refresh() }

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
                            imageVector = rememberMiuixIcon(MiuixIcons.Symbol.Info),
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
                .verticalScroll(pageScroll)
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
                        StatCol("今日消耗", points?.let { if (it.todayPoints == 0) "0" else "−${it.todayPoints}" } ?: "—", textColor, Modifier.weight(1f))
                        StatCol("今日合计", points?.let { "${it.usedToday} 次" } ?: "—", textColor, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth()) {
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

            // ---------- 获取积分：支付宝 / 爱发电 / 兑换码（分段切换，一次只显示一张） ----------
            GroupTitle("获取积分")
            // 容器背景透明：只留「选中=主色胶囊」一层，避免灰条带 + 三个灰胶囊叠在一起
            val segColors = TabRowDefaults.tabRowColors(
                backgroundColor = Color.Transparent,
                contentColor = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                selectedBackgroundColor = MiuixTheme.colorScheme.primary,
                selectedContentColor = Color.White,
            )
            TabRow(
                tabs = listOf("支付宝", "爱发电", "兑换码"),
                selectedTabIndex = payTab,
                onTabSelected = { payTab = it },
                colors = segColors,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))

            if (payTab == 0) {
                if (skus.isNotEmpty()) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            val topPoints = skus.firstOrNull()?.points ?: 0
                            skus.forEach { sku ->
                                val selected = selectedSkuId == sku.id
                                val recommend = sku.points == topPoints
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable(enabled = !buying) { selectedSkuId = sku.id }
                                        .padding(vertical = 10.dp, horizontal = 10.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    sku.name,
                                                    fontSize = 15.sp,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                )
                                                if (recommend) {
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(
                                                        "推荐",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MiuixTheme.colorScheme.primary,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.14f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                            val desc = sku.description.ifBlank { "${sku.points} 积分" }
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                desc,
                                                fontSize = 12.sp,
                                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                            )
                                        }
                                        Text(
                                            "¥" + yuan(sku.priceCents),
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Checkbox(
                                            state = ToggleableState(selected),
                                            onClick = { if (!buying) selectedSkuId = sku.id },
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            val current = skus.firstOrNull { it.id == selectedSkuId }
                            Button(
                                onClick = {
                                    if (waiting) {
                                        // 再点一下就不等了；付款若已成功，积分照样会到账
                                        cancelWait = true
                                        return@Button
                                    }
                                    val sku = current ?: return@Button
                                    keyboard?.hide()
                                    buying = true
                                    waiting = true
                                    cancelWait = false
                                    scope.launch {
                                        try {
                                            val created = Api.demupayCreateOrder(token, sku.id, 1)
                                            if (created.alipays.isBlank()) {
                                                tip("下单失败", "没有拿到支付链接，请稍后再试")
                                                buying = false
                                                waiting = false
                                                return@launch
                                            }
                                            // 拉支付宝 App 收银台；没装支付宝就提示用二维码
                                            val opened = runCatching { openUrl(created.alipays) }.isSuccess
                                            if (!opened) {
                                                // 没拉起支付宝就别傻等，直接结束并给出二维码兜底
                                                tip(
                                                    "没找到支付宝",
                                                    if (created.qrUrl.isNotBlank())
                                                        "订单已创建，可复制链接用浏览器扫码支付：\n${created.qrUrl}"
                                                    else "手机上没装支付宝，装好后再试一次"
                                                )
                                                waiting = false
                                                buying = false
                                                return@launch
                                            }
                                            // 回前台轮询到账：付款成功后后端会自动加分，这里只负责把结果告诉用户
                                            var finished = false
                                            var tries = 0
                                            while (!finished && tries < 150 && !cancelWait) {
                                                tries++
                                                delay(if (tries == 1) 800 else 2000)
                                                val st = runCatching { Api.demupayQueryOrder(token, created.orderNo) }
                                                    .getOrNull() ?: continue
                                                when (st.status) {
                                                    "delivered" -> {
                                                        finished = true
                                                        tip("充值成功", "+${st.points} 积分已到账，当前余额 ${st.balance} 积分")
                                                        refresh()
                                                    }
                                                    "closed" -> {
                                                        finished = true
                                                        tip("订单已关闭", "超过 30 分钟未支付，订单已自动关闭，可重新下单")
                                                    }
                                                    "canceled", "timeout", "expired" -> {
                                                        finished = true
                                                        tip("订单已超时", "订单已超时，请重新下单")
                                                    }
                                                }
                                            }
                                            waiting = false
                                            val cancelled = cancelWait
                                            cancelWait = false
                                            if (!finished) {
                                                if (cancelled) {
                                                    tip("已停止等待", "如果已经付款，积分仍会自动到账，可在下方「积分记录」查看")
                                                } else {
                                                    tip("等待超时", "付完款积分会自动到账，可在下方「积分记录」里查看")
                                                }
                                            }
                                        } catch (e: ApiException) {
                                            if (e.unauthorized) onSessionExpired()
                                            else tip("下单失败", e.message ?: "请稍后重试")
                                        } catch (_: Exception) {
                                            tip("网络错误", "无法连接服务器，请稍后重试")
                                        }
                                        waiting = false
                                        cancelWait = false
                                        buying = false
                                    }
                                },
                                enabled = !buying && current != null,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    when {
                                        waiting -> "等待支付结果…（点此取消）"
                                        buying -> "正在拉起支付宝…"
                                        else -> "支付宝充值 " + (current?.let { "¥" + yuan(it.priceCents) } ?: "")
                                    }
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "支付宝支付后积分自动到账，无需填单号；微信可通过下方爱发电支付；订单 30 分钟内有效",
                                fontSize = 11.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
            if (payTab == 1) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "爱发电支持微信支付和支付宝，但需要注册爱发电账号才能完成下单。爱发电订单留言里写 Demu 账户绑定的邮箱或用户名，系统核对后自动到账对应积分；若未填写留言则需要复制爱发电订单号（不是微信/支付宝订单号）至输入框中领取。",
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "历史订单认领：曾通过微信 / 支付宝支付过的老用户订单，在输入框中填写此前的交易单号可领取 30 积分至当前 Demu 账户。（微信在账单详情里找「交易单号」，支付宝找「订单号」）。",
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "请勿泄露爱发电订单号以防止被误领；若留言区填写了一个存在的非你本人的 Demu 账户会导致积分到账至该 Demu 账户，请及时联系 Demu 客服处理。",
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                        )
                        if (afdianUrl.isNotBlank()) {
                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = { PlatformHooks.openUrl(afdianUrl) },
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("去爱发电主页") }
                        }
                        Spacer(Modifier.height(14.dp))
                        TextField(
                            value = orderInput,
                            onValueChange = { v -> orderInput = v.trim().take(64) },
                            label = "订单号（爱发电 / 旧订单微信/支付宝）",
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                val no = orderInput.trim().replace(" ", "")
                                if (no.length < 8) {
                                    keyboard?.hide()
                                    tip("订单号不对", "请把完整订单号填进来：爱发电订单号，微信用「交易单号」，支付宝用「订单号」")
                                    return@Button
                                }
                                keyboard?.hide()
                                busy = true
                                scope.launch {
                                    try {
                                        val r = Api.claimPoints(token, no)
                                        orderInput = ""
                                        val done = r.points > 0 || r.status == "verified"
                                        tip(
                                            if (done) "领取成功" else "已提交",
                                            r.message.ifBlank {
                                                if (done) "已到账 ${r.points} 积分" else "订单已提交，核对后到账"
                                            },
                                        )
                                        refresh()
                                    } catch (e: ApiException) {
                                        if (e.unauthorized) onSessionExpired()
                                        else tip("领取失败", e.message ?: "订单号不对或已被使用")
                                    } catch (_: Exception) {
                                        tip("网络错误", "无法连接服务器，请稍后重试")
                                    }
                                    busy = false
                                }
                            },
                            enabled = !busy && orderInput.trim().length >= 8,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (busy) "处理中…" else "领取积分") }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            if (payTab == 2) {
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
            }


            // ---------- 积分记录：一条时间线（流水为干，未付款的单插在同一条线上） ----------
            GroupTitle("积分记录")
            val timeline = buildList {
                logs.forEach { l ->
                    add(
                        RecordRow(
                            title = reasonLabel(l.reason),
                            sub = when (l.reason) {
                                // 只有 DemuPay 单才换成「支付宝充值」，爱发电/老订单的备注后端已经是人话
                                "order" -> if (l.ref.startsWith("DemuPay ")) {
                                    "支付宝充值 · " + l.ref.removePrefix("DemuPay ").trim()
                                } else l.ref
                                "refund" -> if (l.ref.startsWith("DemuPay-revoke ")) {
                                    "退款冲正 · " + l.ref.removePrefix("DemuPay-revoke ").trim()
                                } else l.ref
                                else -> l.ref
                            },
                            right = if (l.delta >= 0) "+${l.delta}" else "${l.delta}",
                            positive = l.delta >= 0,
                            neutral = l.delta == 0,
                            time = fmtTime(l.createdAt),
                            kind = if (l.delta >= 0) 1 else 2,
                            ts = l.createdAt.orEmpty(),
                        )
                    )
                }
                orders.filter { it.status == "pending" }.forEach { o ->
                    add(
                        RecordRow(
                            title = "${orderPlatformLabel(o)} · ${yuan((o.amountCny * 100).toInt())} 元",
                            sub = o.orderNo,
                            right = when {
                                o.expired -> "已超时"
                                o.platform == "demupay" -> "待付款"
                                else -> "待核销"
                            },
                            positive = false,
                            neutral = true,
                            time = fmtTime(o.createdAt),
                            kind = 1,
                            ts = o.createdAt.orEmpty(),
                            expired = o.expired,
                            canRepay = !o.expired && o.platform == "demupay",
                            orderNo = o.orderNo,
                        )
                    )
                }
            }.sortedByDescending { it.ts }
            val shownRecords = when (recordFilter) {
                1 -> timeline.filter { it.kind == 1 }
                2 -> timeline.filter { it.kind == 2 }
                else -> timeline
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    TabRow(
                        tabs = listOf("全部", "充值", "消费"),
                        selectedTabIndex = recordFilter,
                        onTabSelected = { recordFilter = it },
                        colors = segColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    if (shownRecords.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (logsLoading) "加载中…" else "暂无记录",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            )
                        }
                    } else {
                        shownRecords.take(30).forEach { r ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = r.title, fontSize = 14.sp)
                                    if (r.sub.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = r.sub,
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = r.right,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = when {
                                            r.expired -> MiuixTheme.colorScheme.onBackground.copy(alpha = 0.4f)
                                            r.neutral -> MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                                            r.positive -> MiuixTheme.colorScheme.primary
                                            else -> MiuixTheme.colorScheme.error
                                        },
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = r.time,
                                        fontSize = 10.sp,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                                    )
                                    if (r.canRepay) {
                                        Spacer(Modifier.height(4.dp))
                                        TextButton(
                                            text = "重新付款",
                                            onClick = { repayOrder(r.orderNo) },
                                        )
                                    }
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
                .heightIn(max = 560.dp)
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

            RuleCard(title = "获取积分") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RuleMini(Modifier.weight(1f), "支付宝直购", "自动到账")
                    RuleMini(Modifier.weight(1f), "爱发电下单", "微信 / 支付宝")
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "除固定特惠档外，其余金额按 1 元 = 3 积分零买；爱发电需注册账号，留言写绑定邮箱或用户名。",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
            }

            RuleCard(title = "账号与计费") {
                RuleRow("绑定账号", "一次性，每账号仅一次", "5 积分")
                RuleRow("当日首刷", "当天第一次刷步，含 25 次额度，不刷不扣", "1 积分")
                RuleRow("免日费门槛", "首刷 + 超额累计满 10 积分后永久免收", "满 10 积分", neutral = true)
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth().clickable { showMoreRules = !showMoreRules },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (showMoreRules) "收起次要规则 ▲" else "更多计费规则 ▼",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    )
                }
                if (showMoreRules) {
                    RuleRow("强制换绑", "账号被他人绑走时使用", "10 积分")
                }
            }

            RuleCard(title = "超额阶梯（跨档才扣，不重复累积）") {
                TierRow("26 – 100 次", "+2")
                TierRow("101 – 200 次", "+3")
                TierRow("201 – 500 次", "+5")
                TierRow("501 起（每满 500 次）", "+5")
            }

            Text(
                "· 「次」= 每小时增量写入请求，渐进式一天最多 24 次\n" +
                    "· 积分归属 Demu 账户总池，按 Zepp Life 账号独立计次\n" +
                    "· 平台保留调整权，规则变更会在应用内公布",
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            )

            if (rulesCustom) {
                RuleCard(title = "完整规则") {
                    Text(
                        rulesText,
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                        color = MiuixTheme.colorScheme.onBackground,
                    )
                }
            }

            Button(
                onClick = { keyboard?.hide(); showRules = false },
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("知道了") }
        }
    }
}

/** 积分记录一条：流水与未付款订单共用同一套渲染 */
private data class RecordRow(
    val title: String,
    val sub: String,
    val right: String,
    val positive: Boolean,
    val neutral: Boolean,
    val time: String,
    val kind: Int, // 1 = 充值（进项），2 = 消费（出项）
    val ts: String,
    val expired: Boolean = false,
    val canRepay: Boolean = false,
    val orderNo: String = "",
)

@Composable
private fun StatCol(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(text = label, fontSize = 11.sp, color = color.copy(alpha = 0.6f))
        Spacer(Modifier.height(3.dp))
        Text(text = value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun RuleCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun RuleMini(modifier: Modifier, t: String, n: String) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.onBackground.copy(alpha = 0.05f)).padding(12.dp),
    ) {
        Text(t, fontSize = 12.sp, color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f))
        Text(n, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onBackground)
    }
}

@Composable
private fun RuleRow(k: String, sub: String, v: String, neutral: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(k, fontSize = 13.sp, color = MiuixTheme.colorScheme.onBackground)
            Text(sub, fontSize = 11.5.sp, color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f))
        }
        Text(
            v, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            color = if (neutral) MiuixTheme.colorScheme.onBackground else MiuixTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun TierRow(range: String, v: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(range, fontSize = 13.sp, color = MiuixTheme.colorScheme.onBackground)
        Text(v, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.primary)
    }
}

/** 订单来源：DemuPay 是 App 内支付宝直购，afdian 是爱发电 */
private fun orderPlatformLabel(o: MyOrder): String = when (o.platform) {
    "demupay" -> "支付宝充值"
    "afdian", "" -> "爱发电"
    else -> o.platform
}

private fun orderStatusLabel(o: MyOrder): String = when (o.status) {
    "pending" -> if (o.platform == "demupay") "待付款" else "待核销"
    "verified" -> "已到账 ${o.points} 积分"
    // 在线支付单的 void 是退款冲正，不是审核驳回
    "void" -> if (o.platform == "demupay") "已退款" else "已驳回"
    else -> o.status
}

private fun reasonLabel(reason: String): String {
    if (reason.startsWith("老用户补发")) return "老用户补发"
    return when (reason) {
    "trial" -> "注册试用赠送"
    "bind" -> "绑定账号"
    "daily" -> "当日首刷"
    "overuse" -> "超额档位"
    "redeem" -> "兑换码兑换"
    "order" -> "充值到账"
    "admin" -> "管理员调整"
    "refund" -> "退款扣回"
    else -> reason.ifBlank { "积分变动" }
    }
}

/** 流水备注（订单号之类）太长会把行撑开，超过 30 字截断 */
private fun shortRef(ref: String): String {
    val v = ref.trim()
    return if (v.length > 30) v.take(30) + "…" else v
}

/** 订单/流水时间：后端给 2026-12-11T12:49:48，只取到分钟 */
private fun fmtTime(raw: String?): String = raw.orEmpty().replace("T", " ").take(16)

/** 老用户补发改了时间格式：后端给 2026-11-14T04:42:55，只取到分钟 */
private fun formatLegacyTime(raw: String?): String =
    raw.orEmpty().replace("T", " ").take(16).ifBlank { "-" }

/** 后端还没下发（或网络失败）时的兜底规则文案，和后端 DEFAULT_POINT_RULES 保持一致 */
private val DEFAULT_POINTS_RULES = """
· 获取积分：支付宝直购支付后自动到账；爱发电支持微信、支付宝下单（需注册爱发电账号），
  订单留言写 Demu 账户绑定的邮箱或用户名；除固定特惠档外，其余金额按 1 元 = 3 积分零买
· 积分归属 Demu 账户（总池），按 Zepp Life 账号独立计次
· 绑定账号：一次性 5 积分；一个 Zepp Life 账号只能绑在一个 Demu 账户下，
  已被别人绑走时，登录原账户可继续刷步，或花 10 积分强制换绑
· 当日首刷：每账号当天第一次刷步扣 1 积分，买断当日 25 次请求额度（当天不刷不扣）
· 同一账号「首刷 + 超额档位」累计付满 10 积分后，这两项对这号永久免收
· 超额档位（跨档才扣，不重复累积）：
  26~100 次 +2；101~200 次 +3；201~500 次 +5；
  501 起每 500 次 +5
· 「次」= 每小时增量写入请求（渐进式一天最多 24 次）
· 平台保留调整权，规则变更会在应用内公布
""".trimIndent()

/** 分转元，固定两位小数（6.00 / 2.50） */
private fun yuan(cents: Int): String {
    // 手写两位小数：String.format 是 JVM 专有扩展，网页端编译不过
    val fen = (cents % 100 + 100) % 100
    return "${cents / 100}.${if (fen < 10) "0$fen" else "$fen"}"
}
