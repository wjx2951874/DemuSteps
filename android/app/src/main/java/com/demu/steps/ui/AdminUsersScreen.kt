package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.KeyboardType
import com.demu.steps.api.AdminUser
import com.demu.steps.api.AdminUserPoints
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import com.demu.steps.api.unauthorized
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 平台管理 →「用户管理」二级页。
 *
 * 管理后台原先是一页堆完（用户、积分、执行记录混在一起），这里把用户拆成独立页：
 * 顶部搜索 → 用户列表 → 点某个用户弹出操作面板（换绑邮箱 / 重置密码 / 看流水与兑换记录 / 充值或撤销积分）。
 */
@Composable
fun AdminUsersScreen(
    token: String,
    onBack: () -> Unit,
    onError: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scroll = MiuixScrollBehavior()
    var query by remember { mutableStateOf("") }
    var users by remember { mutableStateOf<List<AdminUser>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var sheetUser by remember { mutableStateOf<AdminUser?>(null) }

    fun reload(q: String = query) {
        scope.launch {
            loading = true
            try {
                users = Api.adminUsers(token, q = q).items
            } catch (e: ApiException) {
                if (e.unauthorized) onError("登录已过期", "请重新登录")
                else onError("加载失败", e.message ?: "请稍后重试")
            } catch (e: Exception) {
                onError("网络错误", "无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload("") }

    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                largeTitle = "用户管理",
                title = "用户管理",
                scrollBehavior = scroll,
                navigationIcon = { MiuixBackButton(onClick = onBack) },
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
            TextField(
                value = query,
                onValueChange = {
                    query = it
                    reload(it)
                },
                label = "搜索昵称 / 邮箱",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = if (loading) "加载中…" else "共 ${users.size} 个用户",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
            )
            users.forEach { u ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { sheetUser = u },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = u.nickname?.takeIf { it.isNotBlank() } ?: u.email,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                if (u.isAdmin) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "管理员",
                                        fontSize = 11.sp,
                                        color = MiuixTheme.colorScheme.primary,
                                    )
                                }
                                if (u.status != "active") {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "已禁用",
                                        fontSize = 11.sp,
                                        color = MiuixTheme.colorScheme.error,
                                    )
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = u.email,
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${u.points} 积分 · 执行 ${u.execCount} 次",
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                            )
                        }
                        Text(
                            text = "管理",
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(if (users.isEmpty()) 40.dp else 12.dp))
        }
    }

    // 用户操作面板
    val editing = sheetUser
    OverlayBottomSheet(
        show = editing != null,
        onDismissRequest = { sheetUser = null },
    ) {
        if (editing != null) {
            UserActionSheet(
                token = token,
                user = editing,
                onChanged = { reload() },
                onError = onError,
                onClose = { sheetUser = null },
            )
        }
    }
}

/** 单个用户的操作面板：邮箱 / 密码 / 积分 / 记录，全部原地提交 */
@Composable
private fun UserActionSheet(
    token: String,
    user: AdminUser,
    onChanged: () -> Unit,
    onError: (String, String) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var email by remember(user.id) { mutableStateOf(user.email) }
    var password by remember(user.id) { mutableStateOf("") }
    var adjust by remember(user.id) { mutableStateOf("") }
    var adjustNote by remember(user.id) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<AdminUserPoints?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(user.id) {
        runCatching { detail = Api.adminUserPoints(token, user.id) }
    }

    fun run(action: suspend () -> Unit) {
        scope.launch {
            busy = true
            hint = null
            try {
                action()
            } catch (e: ApiException) {
                if (e.unauthorized) onError("登录已过期", "请重新登录")
                else hint = e.message ?: "操作失败"
            } catch (e: Exception) {
                hint = "网络异常，请稍后重试"
            }
            busy = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(
            text = user.nickname?.takeIf { it.isNotBlank() } ?: user.email,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "ID ${user.id} · ${user.email}",
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )

        hint?.let {
            Text(
                text = it,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.error,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        // ---------- 换绑邮箱 ----------
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextField(
                value = email,
                onValueChange = { email = it },
                label = "登录邮箱",
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "换绑",
                onClick = {
                    if (busy) return@TextButton
                    val target = email.trim()
                    if (target.isEmpty()) {
                        hint = "请填写新邮箱"
                        return@TextButton
                    }
                    run {
                        Api.adminUserEmail(token, user.id, target)
                        hint = "邮箱已换绑"
                        onChanged()
                    }
                },
                enabled = !busy && email.trim() != user.email,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(12.dp))

        // ---------- 重置密码 ----------
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextField(
                value = password,
                onValueChange = { password = it },
                label = "新密码（至少 6 位）",
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "重置",
                onClick = {
                    if (busy) return@TextButton
                    if (password.length < 6) {
                        hint = "新密码至少 6 位"
                        return@TextButton
                    }
                    run {
                        Api.adminUserPassword(token, user.id, password)
                        password = ""
                        hint = "密码已重置，可直接用新密码登录"
                    }
                },
                enabled = !busy && password.isNotBlank(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(16.dp))

        // ---------- 积分 ----------
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "积分 ${detail?.points ?: user.points}",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "累计充值 ${detail?.totalRecharged ?: 0}",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextField(
                value = adjust,
                onValueChange = { adjust = it },
                label = "充值 / 撤销（正数入账，负数扣减）",
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "调整",
                onClick = {
                    if (busy) return@TextButton
                    val delta = adjust.trim().toIntOrNull()
                    if (delta == null || delta == 0) {
                        hint = "请填写不等于 0 的积分数量"
                        return@TextButton
                    }
                    run {
                        val left = Api.adminAdjustPoints(token, user.id, delta, adjustNote.trim())
                        adjust = ""
                        detail = Api.adminUserPoints(token, user.id)
                        hint = "已调整，余额 $left"
                        onChanged()
                    }
                },
                enabled = !busy && adjust.isNotBlank(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        TextField(
            value = adjustNote,
            onValueChange = { adjustNote = it },
            label = "备注（可选，记进流水）",
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        // ---------- 兑换码 / 充值订单 / 流水 ----------
        val d = detail
        if (d != null && (d.codes.isNotEmpty() || d.orders.isNotEmpty() || d.logs.isNotEmpty())) {
            Spacer(Modifier.height(16.dp))
            AdminGroupTitle("积分记录")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    d.codes.forEach { c ->
                        InfoLine("兑换码 ${c.code}", "+${c.points} · ${c.usedAt}")
                    }
                    d.orders.forEach { o ->
                        InfoLine(
                            "订单 ${o.orderNo.take(18)}",
                            "${o.points} 积分 · ${o.status} · ${o.createdAt}",
                        )
                    }
                    d.logs.take(12).forEach { l ->
                        InfoLine(
                            if (l.delta > 0) "+${l.delta}" else "${l.delta}",
                            "${l.reason.ifBlank { "积分" }} · ${l.ref.take(18)} · ${l.createdAt}",
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onClose,
            colors = ButtonDefaults.buttonColors(),
            minWidth = 0.dp,
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("关闭", fontSize = 15.sp, lineHeight = 22.sp)
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun InfoLine(left: String, right: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = left,
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.75f),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = right,
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
        )
    }
}

/** 小圆角分组底：与账户页 GroupTitle 同款观感 */
@Composable
private fun AdminGroupTitle(title: String) {
    Text(
        text = title,
        fontSize = 12.sp,
        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 8.dp),
    )
}

/** 入口卡：管理首页用它跳二级页 */
@Composable
fun AdminEntryCard(title: String, subtitle: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                )
            }
            Text(text = "进入", fontSize = 13.sp, color = MiuixTheme.colorScheme.primary)
        }
    }
}
