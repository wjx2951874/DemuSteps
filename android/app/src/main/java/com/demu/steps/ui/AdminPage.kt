package com.demu.steps.ui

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
import com.demu.steps.api.AdminOrder
import com.demu.steps.api.AdminRecord
import com.demu.steps.api.AdminStats
import com.demu.steps.api.AdminUser
import com.demu.steps.api.LegacyAdminRow
import com.demu.steps.api.LegacyPreviewOut
import com.demu.steps.data.AdminCache
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import com.demu.steps.api.unauthorized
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
    // 试用风控观察（新用户政策）：分层统计 + 最近判定记录
    var trialOpen by remember { mutableStateOf(false) }
    var trialText by remember { mutableStateOf("") }

    // 「用户管理」拆成独立二级页：搜索 + 逐个用户操作，不再和积分、执行记录挤在一页
    if (usersPage) {
        AdminUsersScreen(
            token = token,
            onBack = { usersPage = false },
            onError = onError,
        )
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
            // ---------- 概览 ----------
            stats?.let { st ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatBox("注册用户", st.totalUsers.toString(), Modifier.weight(1f))
                    StatBox("今日执行", st.todayExec.toString(), Modifier.weight(1f))
                    StatBox("累计执行", st.totalExec.toString(), Modifier.weight(1f))
                    StatBox("积分余额", st.totalPoints.toString(), Modifier.weight(1f))
                }
                Spacer(Modifier.height(14.dp))
            }

            // ---------- 新用户风控：试用发放观察 ----------
            SectionTitle("新用户风控")
            AdminEntryCard(
                title = "试用发放观察",
                subtitle = "近 30 天：正常 / 延迟补发 / 拒绝 的分布，以及最近判定记录",
                onClick = {
                    scope.launch {
                        try {
                            val obj = Api.adminTrialStats(token)
                            trialText = buildTrialReport(obj)
                            trialOpen = true
                        } catch (e: ApiException) {
                            if (e.unauthorized) onError("登录已过期", "请重新登录")
                            else onError("加载失败", e.message ?: "请稍后重试")
                        } catch (e: Exception) {
                            onError("网络错误", e.message ?: "无法连接服务器，请检查网络后重试")
                        }
                    }
                },
            )
            Spacer(Modifier.height(14.dp))

            // ---------- 用户管理（入口，进二级页） ----------
            SectionTitle("用户管理")
            AdminEntryCard(
                title = "全部用户",
                subtitle = "共 ${users.size} 个账户 · 搜索 · 改邮箱 / 重置密码 / 积分与兑换记录",
                onClick = { usersPage = true },
            )
            Spacer(Modifier.height(14.dp))

            // ---------- 远程规则：不发版改计费/充值数值与开关 ----------
            SectionTitle("远程规则")
            AdminEntryCard(
                title = "规则与开关",
                subtitle = "试用积分 / 绑定费 / 日费 / 免费次数 / 充值价目 / 功能灰度，改完服务端立即生效",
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
                                        text = adminTime(o.createdAt) +
                                            (if (o.status == "pending" && adminExpired(o.createdAt)) " · 已超时" else ""),
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.35f),
                                    )
                                }
                                if (o.status == "pending") {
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
                                    )
                                } else {
                                    Text(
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

            // ---------- 执行记录 ----------
            SectionTitle("执行记录")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                    if (!loaded) {
                        LoadingRow("读取中", compact = true)
                    } else if (records.isEmpty()) {
                        Text(
                            text = "暂无执行记录",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            modifier = Modifier.padding(12.dp),
                        )
                    } else {
                        records.sortedByDescending { it.createdAt.orEmpty() }.forEach { r ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp, horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = r.accountLabel ?: "—",
                                            style = MiuixTheme.textStyles.body1,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (r.success) "成功" else "失败",
                                            style = MiuixTheme.textStyles.body2,
                                            color = if (r.success) MiuixTheme.colorScheme.primary
                                            else MiuixTheme.colorScheme.error,
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "${r.email} · ${r.steps} 步 · ${sourceLabel(r.source)}" +
                                            (r.ruleName?.let { " · $it" } ?: "") +
                                            " · ${adminTime(r.createdAt)}",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                    )
                                    if (!r.success && r.message.isNotBlank()) {
                                        Text(
                                            text = r.message,
                                            style = MiuixTheme.textStyles.body2,
                                            color = MiuixTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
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
        HyperDialog(
        show = trialOpen,
        title = "试用风控观察",
        summary = trialText,
        onDismiss = { trialOpen = false },
    ) {
        DialogActionRow(
            primaryText = "关闭",
            onPrimary = { trialOpen = false },
        )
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

/** pending 单超过 30 分钟就是支付超时了，后台不该继续当「待处理」看 */
internal fun adminExpired(raw: String?): Boolean {
    val v = raw.orEmpty().trim()
    if (v.isBlank()) return false
    return try {
        val t = java.time.OffsetDateTime.parse(v)
        java.time.Duration.between(t, java.time.OffsetDateTime.now()).toMinutes() >= 30
    } catch (_: Exception) {
        try {
            val t = java.time.LocalDateTime.parse(v.replace(" ", "T").take(19))
            java.time.Duration.between(t, java.time.LocalDateTime.now()).toMinutes() >= 30
        } catch (_: Exception) {
            false
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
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


/** 把 /api/admin/trial/stats 的 JSON 拼成一段可读报告 */
private fun buildTrialReport(obj: JsonObject): String {
    val counts = obj["counts"]?.jsonObject
    fun n(k: String): String = counts?.get(k)?.jsonPrimitive?.contentOrNull ?: "0"
    val ratio = obj["blocked_ratio"]?.jsonPrimitive?.contentOrNull ?: "0"
    val sb = StringBuilder()
    sb.append("正常发放：").append(n("full")).append(" 人\n")
    sb.append("延迟补发（先 6 后 4）：").append(n("defer")).append(" 人\n")
    sb.append("拒绝发放：").append(n("denied")).append(" 人\n")
    sb.append("触发风控比例：").append(ratio)
    val items = obj["items"] as? JsonArray
    if (items != null && items.isNotEmpty()) {
        sb.append("\n\n最近判定：")
        items.take(15).forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val email = o["email"]?.jsonPrimitive?.contentOrNull ?: "-"
            val score = o["score"]?.jsonPrimitive?.contentOrNull ?: "0"
            val tier = o["tier"]?.jsonPrimitive?.contentOrNull ?: "-"
            val reasons = o["reasons"]?.jsonPrimitive?.contentOrNull ?: ""
            val time = o["created_at"]?.jsonPrimitive?.contentOrNull ?: ""
            val label = when (tier) {
                "full" -> "放行"
                "defer" -> "延迟"
                else -> "拒绝"
            }
            sb.append("\n· ").append(time.take(16)).append("  ")
            sb.append(email).append("  ").append(label).append("(").append(score).append("分)")
            if (reasons.isNotBlank()) sb.append("\n  ").append(reasons)
        }
    } else {
        sb.append("\n\n暂无判定记录")
    }
    return sb.toString()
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
