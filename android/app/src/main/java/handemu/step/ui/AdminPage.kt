package com.handemu.step.ui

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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.handemu.step.api.AdminOrder
import com.handemu.step.api.AdminRecord
import com.handemu.step.api.AdminStats
import com.handemu.step.api.AdminUser
import com.handemu.step.api.LegacyAdminRow
import com.handemu.step.api.LegacyPreviewOut
import com.handemu.step.data.AdminCache
import com.handemu.step.api.Api
import com.handemu.step.api.ApiException
import com.handemu.step.api.unauthorized
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 平台管理（管理员，与网页端管理后台同功能）：
 * 概览统计 / 用户管理（设管理员、禁用）/ 执行记录 / 积分管理（兑换码生成 + 订单核销）。
 */
@Composable
fun AdminPage(
    token: String,
    onBack: () -> Unit,
    onError: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val adminScroll = MiuixScrollBehavior()
    // 进程内缓存：第二次进后台不用再等一圈
    var stats by remember { mutableStateOf(AdminCache.stats) }
    var users by remember { mutableStateOf(AdminCache.users) }
    var records by remember { mutableStateOf(AdminCache.records) }
    var orders by remember { mutableStateOf(AdminCache.orders) }
    var busy by remember { mutableStateOf(false) }
    var genPoints by remember { mutableStateOf("10") }
    var genCount by remember { mutableStateOf("1") }
    var genNote by remember { mutableStateOf("") }
    var genResult by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(AdminCache.usersLoaded) }
    var usersPage by remember { mutableStateOf(false) }
    var remotePage by remember { mutableStateOf(false) }
    // 概览数字点进去：今日执行 / 累计执行
    var execTodayPage by remember { mutableStateOf(false) }
    var execAllPage by remember { mutableStateOf(false) }
    var trialPage by remember { mutableStateOf(false) }
    // 老用户补发名单（全量单号需邮箱验证码）
    var legacyPreview by remember { mutableStateOf<LegacyPreviewOut?>(null) }
    var legacyCode by remember { mutableStateOf("") }
    var legacyRows by remember { mutableStateOf<List<LegacyAdminRow>>(emptyList()) }
    var legacyMsg by remember { mutableStateOf("") }
    var legacySending by remember { mutableStateOf(false) }
    var legacyExporting by remember { mutableStateOf(false) }
    // 积分规则文案：用户在「i」里看到的那段，改完立即对全站生效
    var rulesOpen by remember { mutableStateOf(false) }
    var rulesDraft by remember { mutableStateOf("") }
    var rulesSaving by remember { mutableStateOf(false) }
    var afdianDraft by remember { mutableStateOf("") }

    // 二级页系统返回：先退回到平台管理列表，不直接退出后台；子页全关后才由外层返回退出
    val subPageOpen = usersPage || remotePage || execTodayPage || execAllPage || trialPage
    DemuBackHandler(enabled = subPageOpen) {
        when {
            usersPage -> usersPage = false
            remotePage -> remotePage = false
            execTodayPage -> execTodayPage = false
            execAllPage -> execAllPage = false
            trialPage -> trialPage = false
        }
    }

    // 「用户管理」拆成独立二级页：搜索 + 逐个用户操作，不再和积分、执行记录挤在一页
    if (usersPage) {
        AdminUsersScreen(
            token = token,
            onBack = { usersPage = false },
            onError = onError,
        )
        return
    }

    // 「今日执行 / 累计执行」二级页：从概览数字直接进
    if (execTodayPage) {
        AdminExecScreen(token = token, todayOnly = true, onBack = { execTodayPage = false }, onError = onError)
        return
    }
    if (execAllPage) {
        AdminExecScreen(token = token, todayOnly = false, onBack = { execAllPage = false }, onError = onError)
        return
    }

    // 「新用户风控」二级页：结构化判定记录，不再拼一段文字塞弹窗
    if (trialPage) {
        AdminTrialScreen(token = token, onBack = { trialPage = false }, onError = onError)
        return
    }

    // 「远程规则」二级页：不发版改规则数值与开关
    if (remotePage) {
        AdminRemoteRulesScreen(
            token = token,
            onBack = { remotePage = false },
            onError = onError,
        )
        return
    }

    fun runCatch(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            try {
                block()
            } catch (e: ApiException) {
                if (e.unauthorized) onError("登录已过期", "请重新登录")
                else onError("操作失败", e.message ?: "请稍后重试")
            } catch (e: Exception) {
                onError("网络错误", e.message ?: "无法连接服务器，请检查网络后重试")
            }
            busy = false
        }
    }

    fun loadUsers() = runCatch {
        users = Api.adminUsers(token).items
        loaded = true
    }
    fun loadRecords() = runCatch {
        records = Api.adminRecords(token).items
        loaded = true
    }
    fun loadOrders() = runCatch {
        orders = Api.adminOrders(token).items
        loaded = true
    }

    fun sendLegacyCode() {
        if (legacySending) return
        scope.launch {
            legacySending = true
            try {
                val d = Api.legacyAdminOtp(token)
                legacyMsg = "验证码已发到 ${d.sentTo}（10 分钟有效，用一次即作废）"
            } catch (e: ApiException) {
                if (e.unauthorized) onError("登录已过期", "请重新登录")
                else onError("发码失败", e.message ?: "请稍后重试（10 分钟内最多 3 次）")
            } catch (e: Exception) {
                onError("网络错误", e.message ?: "无法连接服务器，请检查网络后重试")
            }
            legacySending = false
        }
    }

    fun exportLegacy() {
        val code = legacyCode.trim()
        if (code.length < 4) { legacyMsg = "请先填入邮箱收到的验证码"; return }
        if (legacyExporting) return
        scope.launch {
            legacyExporting = true
            try {
                val d = Api.legacyAdminExport(token, code)
                legacyRows = d.items
                legacyCode = ""
                legacyMsg = "已导出 ${d.count} 条（含未兑与已兑），导出动作已写审计"
            } catch (e: ApiException) {
                if (e.unauthorized) onError("登录已过期", "请重新登录")
                else onError("导出失败", e.message ?: "验证码错误或已过期，请重新发码")
            } catch (e: Exception) {
                onError("网络错误", e.message ?: "无法连接服务器，请检查网络后重试")
            }
            legacyExporting = false
        }
    }

    LaunchedEffect(token) {
        runCatch {
            stats = Api.adminStats(token).also { AdminCache.stats = it }
            users = Api.adminUsers(token).items.also { AdminCache.users = it; AdminCache.usersLoaded = true }
            records = Api.adminRecords(token).items.also { AdminCache.records = it; AdminCache.recordsLoaded = true }
            orders = Api.adminOrders(token).items.also { AdminCache.orders = it; AdminCache.ordersLoaded = true }
            legacyPreview = Api.legacyAdminPreview(token)
            loaded = true
        }
    }

    val vScroll = rememberScrollState()
    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize().nestedScroll(adminScroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                largeTitle = "平台管理",
                scrollBehavior = adminScroll,
                title = "平台管理",
                navigationIcon = { MiuixBackButton(onClick = onBack) },
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(vScroll)
                .padding(paddingValues)
                .padding(16.dp),
        ) {
            // ---------- 概览：数字本身就是入口，不另设「全部用户」卡 ----------
            stats?.let { st ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatBox("注册用户", st.totalUsers.toString(), Modifier.weight(1f), onClick = { usersPage = true })
                    StatBox("今日执行", st.todayExec.toString(), Modifier.weight(1f), onClick = { execTodayPage = true })
                    StatBox("累计执行", st.totalExec.toString(), Modifier.weight(1f), onClick = { execAllPage = true })
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "点数字看明细",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                    modifier = Modifier.padding(start = 4.dp),
                )
                Spacer(Modifier.height(14.dp))
            }

            // ---------- 新用户风控：独立页 ----------
            AdminEntryCard(
                title = "新用户风控",
                subtitle = "",
                onClick = { trialPage = true },
            )
            Spacer(Modifier.height(14.dp))

            // ---------- 远程规则：不发版改计费/充值数值与开关 ----------
            SectionTitle("远程规则")
            AdminEntryCard(
                title = "规则与开关",
                subtitle = "试用积分 / 绑定费 / 当日首刷费 / 免费次数 / 充值价目 / 功能灰度，改完服务端立即生效",
                onClick = { remotePage = true },
            )
            Spacer(Modifier.height(14.dp))

            // ---------- 积分管理：积分规则文案（用户在积分页「i」里看到的内容） ----------
            SectionTitle("积分管理")
            AdminEntryCard(
                title = "积分规则文案",
                subtitle = "用户点积分页右上角 i 看到的就是这段，改完保存立即生效",
                onClick = {
                    rulesOpen = true
                    scope.launch {
                        runCatching { Api.adminPointRules(token) }.getOrNull()?.let { r ->
                            rulesDraft = r.rules
                            afdianDraft = r.afdianUrl
                        }
                    }
                },
            )
            Spacer(Modifier.height(14.dp))
            SectionTitle("生成兑换码")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextField(
                            value = genPoints,
                            onValueChange = { genPoints = it.filter { c -> c.isDigit() }.take(6) },
                            label = "面额积分",
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TextField(
                            value = genCount,
                            onValueChange = { genCount = it.filter { c -> c.isDigit() }.take(3) },
                            label = "数量",
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    TextField(
                        value = genNote,
                        onValueChange = { genNote = it },
                        label = "备注（选填）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val pts = genPoints.toIntOrNull()
                            val cnt = genCount.toIntOrNull()
                            if (pts == null || pts < 1) return@Button
                            if (cnt == null || cnt < 1 || cnt > 100) return@Button
                            runCatch {
                                val d = Api.adminGenCodes(token, pts, cnt, genNote)
                                genResult = d.codes.joinToString("\n")
                            }
                        },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (busy) "处理中…" else "生成兑换码") }
                    if (genResult.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = genResult,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.primary,
                            textAlign = TextAlign.Start,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            // ---------- 积分管理：订单核销 ----------
            SectionTitle("订单核销")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                    if (!loaded) {
                        LoadingRow("读取中", compact = true)
                    } else if (orders.isEmpty()) {
                        Text(
                            text = "暂无待核销订单",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            modifier = Modifier.padding(12.dp),
                        )
                    } else {
                        orders.forEach { o ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp, horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = o.orderNo,
                                        style = MiuixTheme.textStyles.body2,
                                        maxLines = 2,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = buildString {
                                            append(o.email.ifBlank { "未知用户" })
                                            append(" · ")
                                            append(adminPlatformLabel(o.platform))
                                            append(" · ")
                                            append("${o.amountCny} 元 / ${o.points} 积分")
                                        },
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                    )
                                    Text(
                                        text = adminTime(o.createdAt) + (if (o.expired) " · 已超时" else ""),
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.35f),
                                    )
                                }
                                when {
                                    // 超时死单：不再给管理员操作，直接标已超时
                                    o.expired -> Text(
                                        text = "已超时",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                                    )
                                    o.status == "pending" -> {
                                        TextButton(
                                            text = "核销",
                                            onClick = {
                                                runCatch {
                                                    Api.adminVerifyOrder(token, o.id, true, o.points.takeIf { it > 0 } ?: 10)
                                                    orders = Api.adminOrders(token).items
                                                }
                                            },
                                        )
                                        TextButton(
                                            text = "驳回",
                                            onClick = {
                                                runCatch {
                                                    Api.adminVerifyOrder(token, o.id, false, null)
                                                    orders = Api.adminOrders(token).items
                                                }
                                            },
                                            colors = ButtonDefaults.textButtonColors(
                                                color = MiuixTheme.colorScheme.error.copy(alpha = 0.12f),
                                                textColor = MiuixTheme.colorScheme.error,
                                            ),
                                        )
                                    }
                                    else -> Text(
                                        text = if (o.status == "verified") "已核销" else "已驳回",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            // ---------- 老用户补发名单 ----------
            SectionTitle("老用户补发名单")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    legacyPreview?.let { lp ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StatBox("总单数", lp.total.toString(), Modifier.weight(1f))
                            StatBox("已兑", lp.claimed.toString(), Modifier.weight(1f))
                            StatBox("待兑", lp.unclaimed.toString(), Modifier.weight(1f))
                            StatBox("待发积分", lp.pointsPending.toString(), Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "2 元旧单按 6 元档补发 30 积分，一单一次，兑后锁死。看全量单号需邮箱验证码。",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        )
                    } ?: Text(
                        text = "点下方按钮加载统计",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { sendLegacyCode() },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (legacySending) "发送中…" else "发送验证码到管理员邮箱") }
                    Spacer(Modifier.height(8.dp))
                    TextField(
                        value = legacyCode,
                        onValueChange = { legacyCode = it.filter { c -> c.isDigit() }.take(6) },
                        label = "6 位验证码",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { exportLegacy() },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (legacyExporting) "导出中…" else "验证并导出全量单号") }
                    if (legacyMsg.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = legacyMsg,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.primary,
                            textAlign = TextAlign.Start,
                        )
                    }
                }
            }
            if (legacyRows.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(
                            text = "已导出 ${legacyRows.size} 条（仅显示前 20 条）",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                        legacyRows.take(20).forEach { r ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = r.orderNo, style = MiuixTheme.textStyles.body2)
                                    Text(
                                        text = "${r.amountCny} 元 · ${r.points} 积分",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                    )
                                }
                                Text(
                                    text = if (r.claimed) "已兑换" else "未兑换",
                                    style = MiuixTheme.textStyles.body2,
                                    color = if (r.claimed) MiuixTheme.colorScheme.primary
                                            else MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            Spacer(Modifier.height(8.dp))
        }
    }

    // ---------- 积分规则编辑弹窗 ----------
    MiuixDialogSheet(show = rulesOpen, onDismissRequest = { rulesOpen = false }) {
        Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 20.dp)) {
            Text(
                text = "积分规则文案",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "留空保存 = 恢复默认文案",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            TextField(
                value = rulesDraft,
                onValueChange = { rulesDraft = it },
                label = "规则内容",
                useLabelAsPlaceholder = true,
                maxLines = 14,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            TextField(
                value = afdianDraft,
                onValueChange = { afdianDraft = it },
                label = "爱发电主页地址（如 https://afdian.com/a/xxx）",
                useLabelAsPlaceholder = true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    text = "取消",
                    onClick = { rulesOpen = false },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = if (rulesSaving) "保存中…" else "保存",
                    onClick = {
                        if (rulesSaving) return@TextButton
                        scope.launch {
                            rulesSaving = true
                            runCatching {
                                Api.adminSavePointRules(token, rulesDraft.trim(), afdianDraft.trim())
                            }.onSuccess {
                                rulesOpen = false
                            }.onFailure { e ->
                                onError("保存失败", (e as? ApiException)?.message ?: "无法连接服务器，请稍后重试")
                            }
                            rulesSaving = false
                        }
                    },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 后台列表的时间统一成「MM-dd HH:mm」——只显示日期看不出先后，用户会以为顺序是乱的 */
internal fun adminTime(raw: String?): String {
    val v = raw.orEmpty().trim()
    if (v.isBlank()) return "-"
    val core = v.replace("T", " ")
    return if (core.length >= 16) core.substring(5, 16) else core
}

/** 平台来源写成中文，别直接甩 demupay / afdian */
internal fun adminPlatformLabel(platform: String): String = when (platform.lowercase()) {
    "demupay" -> "支付宝"
    "afdian" -> "爱发电"
    "manual" -> "手动登记"
    "legacy" -> "老订单"
    else -> platform.ifBlank { "未知来源" }
}

@Composable
private fun StatBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Card(
        modifier = modifier.then(
            if (onClick == null) Modifier else Modifier.clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
            )
        }
    }
}


@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
    )
}
