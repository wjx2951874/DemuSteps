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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.demu.steps.api.AdminOrder
import com.demu.steps.api.AdminRecord
import com.demu.steps.api.AdminStats
import com.demu.steps.api.AdminUser
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import com.demu.steps.api.unauthorized
import kotlinx.coroutines.launch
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
    var stats by remember { mutableStateOf<AdminStats?>(null) }
    var users by remember { mutableStateOf<List<AdminUser>>(emptyList()) }
    var records by remember { mutableStateOf<List<AdminRecord>>(emptyList()) }
    var orders by remember { mutableStateOf<List<AdminOrder>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var genPoints by remember { mutableStateOf("10") }
    var genCount by remember { mutableStateOf("1") }
    var genNote by remember { mutableStateOf("") }
    var genResult by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }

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

    LaunchedEffect(token) {
        runCatch {
            stats = Api.adminStats(token)
            users = Api.adminUsers(token).items
            records = Api.adminRecords(token).items
            orders = Api.adminOrders(token).items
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
                    StatBox("用户", st.totalUsers.toString(), Modifier.weight(1f))
                    StatBox("今日执行", st.todayExec.toString(), Modifier.weight(1f))
                    StatBox("累计执行", st.totalExec.toString(), Modifier.weight(1f))
                    StatBox("平台积分", st.totalPoints.toString(), Modifier.weight(1f))
                }
                Spacer(Modifier.height(14.dp))
            }

            // ---------- 用户管理 ----------
            SectionTitle("用户管理")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                    if (!loaded) {
                        Text(
                            text = "加载中…",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            modifier = Modifier.padding(12.dp),
                        )
                    } else if (users.isEmpty()) {
                        Text(
                            text = "暂无用户",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            modifier = Modifier.padding(12.dp),
                        )
                    } else {
                        users.forEach { u ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp, horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = u.nickname?.takeIf { it.isNotBlank() } ?: u.email,
                                            style = MiuixTheme.textStyles.body1,
                                        )
                                        if (u.isAdmin) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "管理员",
                                                style = MiuixTheme.textStyles.body2,
                                                color = MiuixTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "${u.email} · ${u.points}积分 · ${u.execCount}次",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                    )
                                }
                                TextButton(
                                    text = if (u.isAdmin) "取消管理员" else "设管理员",
                                    onClick = {
                                        runCatch {
                                            Api.adminSetRole(token, u.id, !u.isAdmin)
                                            users = Api.adminUsers(token).items
                                        }
                                    },
                                )
                                TextButton(
                                    text = if (u.status == "active") "禁用" else "启用",
                                    onClick = {
                                        runCatch {
                                            val next = if (u.status == "active") "disabled" else "active"
                                            Api.adminSetStatus(token, u.id, next)
                                            users = Api.adminUsers(token).items
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            // ---------- 积分管理：兑换码 ----------
            SectionTitle("积分管理")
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
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                    if (!loaded) {
                        Text(
                            text = "加载中…",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            modifier = Modifier.padding(12.dp),
                        )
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
                                        text = "用户 #${o.userId} · ${o.amountCny} 元 · 应得 ${o.points} 积分 · ${o.createdAt?.take(10) ?: ""}",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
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

            // ---------- 执行记录 ----------
            SectionTitle("执行记录")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                    if (!loaded) {
                        Text(
                            text = "加载中…",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            modifier = Modifier.padding(12.dp),
                        )
                    } else if (records.isEmpty()) {
                        Text(
                            text = "暂无执行记录",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            modifier = Modifier.padding(12.dp),
                        )
                    } else {
                        records.forEach { r ->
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
                                        text = "${r.email} · ${r.steps}步 · ${r.source}" +
                                            (r.ruleName?.let { " · $it" } ?: "") +
                                            " · ${r.createdAt?.take(10) ?: ""}",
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

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
    )
}
