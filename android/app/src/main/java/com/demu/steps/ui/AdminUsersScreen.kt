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
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.KeyboardType
import com.demu.steps.api.AdminUser
import com.demu.steps.api.AdminUserPoints
import com.demu.steps.data.AdminCache
import com.demu.steps.api.Api
import com.demu.steps.data.RemoteConfig
import com.demu.steps.api.ApiException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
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
    // 上次的列表直接用上，进页面先有东西看；后台再静默刷新
    var users by remember { mutableStateOf(AdminCache.users) }
    var loading by remember { mutableStateOf(!AdminCache.usersLoaded) }
    var sheetUser by remember { mutableStateOf<AdminUser?>(null) }
    var overviewUser by remember { mutableStateOf<AdminUser?>(null) }
    var myRole by remember { mutableStateOf("admin") }

    fun reload(q: String = query) {
        scope.launch {
            loading = true
            try {
                val items = Api.adminUsers(token, q = q).items
                users = items
                if (q.isBlank()) {
                    AdminCache.users = items
                    AdminCache.usersLoaded = true
                }
            } catch (e: ApiException) {
                if (e.unauthorized) onError("登录已过期", "请重新登录")
                else onError("加载失败", e.message ?: "请稍后重试")
            } catch (e: Exception) {
                onError("网络错误", "无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        runCatching { myRole = Api.adminWhoami(token) }
        reload("")
    }

    // 系统返回：面板开着先关面板；档案页由它自己的返回处理；否则回管理后台
    DemuBackHandler(enabled = true) {
        when {
            sheetUser != null -> sheetUser = null
            overviewUser == null -> onBack()
        }
    }

    // 用户档案改成二级页（结构化卡片），不再塞进弹窗里的一坨文本
    overviewUser?.let { u ->
        AdminUserOverviewScreen(
            token = token,
            userId = u.id,
            fallbackTitle = u.nickname?.takeIf { it.isNotBlank() } ?: u.email,
            onBack = { overviewUser = null },
            onError = onError,
            prefill = u,
        )
        return
    }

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
            if (loading && users.isEmpty()) {
                LoadingRow("读取用户列表")
            } else {
                Text(
                    text = "共 ${users.size} 个用户" + if (loading) " · 刷新中" else "",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                )
            }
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
                                        text = if (u.role == "super") "超级管理员" else "管理员",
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
                                text = buildString {
                                    val uname = u.username?.takeIf { it.isNotBlank() }
                                    if (uname != null) append("@").append(uname).append(" · ")
                                    append(u.email)
                                },
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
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
                myRole = myRole,
                user = editing,
                onChanged = { reload() },
                onError = onError,
                onOpenOverview = {
                    val target = sheetUser
                    sheetUser = null
                    overviewUser = target
                },
                onClose = { sheetUser = null },
            )
        }
    }
}

/**
 * 单个用户的操作面板。
 *
 * 布局原则（按用户反馈重做）：
 * - 角色/工具用 MIUI 设置项式的「行」，每行左边标题右边状态，不再让三个彩色大按钮互相挤到换行
 * - 输入框独占一行，操作放在右下角以「文字按钮」出现，不再和输入框抢宽度
 * - 配色只分三层：主色（可执行）/ 红（危险）/ 灰（次要），同屏不再一片同色
 */
@Composable
private fun UserActionSheet(
    token: String,
    myRole: String,
    user: AdminUser,
    onChanged: () -> Unit,
    onError: (String, String) -> Unit,
    onOpenOverview: () -> Unit,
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
    var currentRole by remember(user.id) { mutableStateOf(user.role) }
    var confirmDemote by remember { mutableStateOf<String?>(null) }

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

    fun applyRole(newRole: String) {
        currentRole = newRole
        hint = "角色已改为 " + when (newRole) {
            "super" -> "超级管理员"
            "admin" -> "管理员"
            else -> "普通用户"
        }
        onChanged()
    }

    /** 改角色；降级自己是最后一个超管时，服务端返回 last_super，这里弹二次确认 */
    fun changeRole(role: String, force: Boolean = false) {
        if (busy) return
        scope.launch {
            busy = true
            hint = null
            try {
                val updated = Api.adminSetUserRole(token, user.id, role, force)
                applyRole(updated.role)
            } catch (e: ApiException) {
                if (e.code == "last_super" && !force) {
                    confirmDemote = role
                } else if (e.unauthorized) {
                    onError("登录已过期", "请重新登录")
                } else {
                    hint = e.message ?: "操作失败"
                }
            } catch (e: Exception) {
                hint = "网络异常，请稍后重试"
            }
            busy = false
        }
    }

    val roleLabel = when (currentRole) {
        "super" -> "超级管理员"
        "admin" -> "管理员"
        else -> "普通用户"
    }
    val roleColor = when (currentRole) {
        "super" -> Color(0xFFFF6B00)
        "admin" -> MiuixTheme.colorScheme.primary
        else -> MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f)
    }
    val displayName = user.nickname?.takeIf { it.isNotBlank() }
        ?: user.username?.takeIf { it.isNotBlank() }
        ?: user.email

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        // ---------- 头部 ----------
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = buildString {
                        val uname = user.username?.takeIf { it.isNotBlank() }
                        if (uname != null) append("@").append(uname).append(" · ")
                        append(user.email)
                    },
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(roleColor.copy(alpha = 0.13f))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Text(text = roleLabel, fontSize = 11.sp, color = roleColor, maxLines = 1)
            }
        }
        Spacer(Modifier.height(14.dp))

        // ---------- 角色权限（行式，仅超级管理员可点） ----------
        AdminGroupTitle("角色权限")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column {
                ActionRow(
                    title = "普通管理员",
                    summary = "能看用户与记录、处理订单，不能改别人的角色",
                    checked = currentRole == "admin",
                    enabled = myRole == "super" && !busy && currentRole != "admin" && user.id != 0,
                    onClick = { changeRole("admin") },
                )
                RowDivider()
                ActionRow(
                    title = "超级管理员",
                    summary = "可任命 / 撤销管理员；至少保留一个",
                    checked = currentRole == "super",
                    enabled = myRole == "super" && !busy && currentRole != "super" && user.id != 0,
                    onClick = { changeRole("super") },
                )
                RowDivider()
                ActionRow(
                    title = "取消管理身份",
                    summary = "恢复为普通用户，失去后台入口",
                    checked = currentRole == "user",
                    danger = true,
                    enabled = myRole == "super" && !busy && currentRole != "user" && user.id != 0,
                    onClick = { changeRole("user") },
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        // ---------- 工具 ----------
        AdminGroupTitle("工具")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column {
                if (RemoteConfig.flag("admin_archive")) {
                    ActionRow(
                        title = "查看用户档案",
                        summary = "身份 / 积分 / 绑定账号 / 自动化 / 执行 / 流水 / 订单",
                        enabled = !busy,
                        onClick = onOpenOverview,
                    )
                    RowDivider()
                }
                ActionRow(
                    title = "重置试用",
                    summary = "清空试用台账，可重新发放试用积分",
                    enabled = !busy,
                    onClick = {
                        if (busy) return@ActionRow
                        run {
                            Api.adminResetTrial(token, user.id)
                            hint = "已重置试用标记"
                            onChanged()
                        }
                    },
                )
            }
        }

        hint?.let {
            Text(
                text = it,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.error,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp),
            )
        }

        // ---------- 登录账号 ----------
        Spacer(Modifier.height(14.dp))
        AdminGroupTitle("登录账号")
        TextField(
            value = email,
            onValueChange = { email = it },
            label = "邮箱",
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(
                text = "换绑邮箱",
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
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        TextField(
            value = password,
            onValueChange = { password = it },
            label = "新密码（至少 6 位）",
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(
                text = "重置密码",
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
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        // ---------- 积分 ----------
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "积分 ${detail?.points ?: user.points}",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "累计充值 ${detail?.totalRecharged ?: 0}",
                fontSize = 12.sp,
                maxLines = 1,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
            )
        }
        Spacer(Modifier.height(8.dp))
        TextField(
            value = adjust,
            onValueChange = { adjust = it },
            label = "正数入账，负数扣减",
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        TextField(
            value = adjustNote,
            onValueChange = { adjustNote = it },
            label = "备注（可选，记进流水）",
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(
                text = "调整积分",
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
                        adjustNote = ""
                        detail = Api.adminUserPoints(token, user.id)
                        hint = "已调整，余额 $left"
                        onChanged()
                    }
                },
                enabled = !busy && adjust.isNotBlank(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            )
        }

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
                            "${o.points} 积分 · ${o.status}",
                            "${o.createdAt} · ${o.orderNo.take(12)}…",
                        )
                    }
                    d.logs.take(12).forEach { l ->
                        InfoLine(
                            if (l.delta > 0) "+${l.delta}" else "${l.delta}",
                            "${l.reason.ifBlank { "积分" }} · ${l.createdAt}",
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

    HyperDialog(
        show = confirmDemote != null,
        title = "取消超级管理员？",
        summary = "你是当前唯一的超级管理员。降级后 App 里将没有人能修改角色，需要直接改数据库才能恢复。",
        onDismiss = { confirmDemote = null },
    ) {
        DialogActionRow(
            primaryText = "取消",
            onPrimary = { confirmDemote = null },
            secondaryText = "仍要降级",
            onSecondary = {
                val target = confirmDemote
                confirmDemote = null
                if (target != null) changeRole(target, force = true)
            },
            danger = true,
        )
    }
}

/** MIUI 设置项式操作行：左标题+说明，右侧状态（当前）/ 无 */
@Composable
private fun ActionRow(
    title: String,
    summary: String? = null,
    checked: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                maxLines = 1,
                color = when {
                    !enabled -> MiuixTheme.colorScheme.onBackground.copy(alpha = 0.32f)
                    danger -> MiuixTheme.colorScheme.error
                    else -> MiuixTheme.colorScheme.onBackground
                },
            )
            if (!summary.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = if (enabled) 0.45f else 0.28f),
                )
            }
        }
        if (checked) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = "当前",
                fontSize = 12.sp,
                maxLines = 1,
                color = MiuixTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun RowDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp)
            .height(0.6.dp)
            .background(MiuixTheme.colorScheme.onBackground.copy(alpha = 0.08f)),
    )
}

private fun _p(o: JsonObject?, k: String): String =
    (o?.get(k) as? JsonPrimitive)?.contentOrNull ?: ""

private fun _obj(o: JsonObject?, k: String): JsonObject? = o?.get(k) as? JsonObject
private fun _arr(o: JsonObject?, k: String): JsonArray? = o?.get(k) as? JsonArray

/** 把 overview JSON 拼成一段可读档案（纯文本，方便管理员一眼看全） */
private fun buildUserReport(root: JsonObject): String {
    val sb = StringBuilder()
    val u = _obj(root, "user")
    sb.append("【身份】\n")
    sb.append("@").append(_p(u, "username").ifBlank { "-" }).append(" · ").append(_p(u, "email")).append("\n")
    sb.append("昵称 ").append(_p(u, "nickname").ifBlank { "-" }).append("\n")
    sb.append("角色 ").append(when (_p(u, "role")) {
        "super" -> "超级管理员"; "admin" -> "管理员"; else -> "普通用户"
    }).append(" · 状态 ").append(_p(u, "status"))
        .append(" · 注册 ").append(_p(u, "created_at")).append("\n")

    val pt = _obj(root, "points")
    sb.append("\n【积分】\n余额 ").append(_p(pt, "balance"))
        .append(" · 累计充值 ").append(_p(pt, "total_recharged"))
        .append(" · 试用已发 ").append(if (_p(pt, "trial_granted") == "true") "是" else "否").append("\n")

    _obj(root, "trial")?.let { t ->
        sb.append("\n【风控试用】\n")
        sb.append("评分 ").append(_p(t, "score")).append(" · 处置 ").append(_p(t, "tier"))
            .append(" · 邮箱 ").append(_p(t, "email")).append("\n")
        sb.append("设备 ").append(_p(t, "device").ifBlank { "-" })
            .append(" · IP段 ").append(_p(t, "ip").ifBlank { "-" })
            .append(" · Zepp指纹 ").append(_p(t, "zepp_fp").ifBlank { "-" }).append("\n")
        sb.append("原因 ").append(_p(t, "reasons").ifBlank { "-" }).append("\n")
        sb.append("待补发 ").append(_p(t, "deferred_points"))
            .append(" · 已补 ").append(if (_p(t, "deferred_granted") == "true") "是" else "否")
            .append(" · 判定时间 ").append(_p(t, "created_at")).append("\n")
    }

    sb.append("\n【绑定账号】\n")
    val accs = _arr(root, "accounts")
    if (accs == null || accs.isEmpty()) sb.append("无\n")
    else accs.forEach { e ->
        val a = e as? JsonObject ?: return@forEach
        sb.append("#").append(_p(a, "id")).append(" ").append(_p(a, "note").ifBlank { "未命名" })
            .append(" · ").append(_p(a, "zepp")).append(" · 指纹 ").append(_p(a, "fp").ifBlank { "-" }).append("\n")
        sb.append("   范围 ").append(_p(a, "rand")).append(" · 已付日费 ").append(_p(a, "paid_days")).append(" 天")
            .append(" · 今日 ").append(_p(a, "today_count")).append(" 次")
            .append(if (_p(a, "today_charged") == "true") "（已扣日费）" else "").append("\n")
        sb.append("   累计成功 ").append(_p(a, "total_success")).append(" 次 · 绑定 ").append(_p(a, "created_at")).append("\n")
    }

    sb.append("\n【自动化】\n")
    val rules = _arr(root, "rules")
    if (rules == null || rules.isEmpty()) sb.append("无\n")
    else rules.forEach { e ->
        val r = e as? JsonObject ?: return@forEach
        sb.append(_p(r, "name")).append(" · ").append(if (_p(r, "enabled") == "true") "启用" else "停用")
            .append(" · ").append(_p(r, "at")).append(" · ").append(_p(r, "frequency"))
            .append(" · 账号 ").append(_p(r, "accounts"))
            .append(" · 上次 ").append(_p(r, "last_run").ifBlank { "-" }).append("\n")
    }

    sb.append("\n【最近执行】\n")
    val steps = _arr(root, "steps")
    if (steps == null || steps.isEmpty()) sb.append("无\n")
    else steps.forEach { e ->
        val l = e as? JsonObject ?: return@forEach
        sb.append(_p(l, "at").takeLast(8)).append(" ").append(_p(l, "account"))
            .append(" ").append(_p(l, "steps")).append(" 步 ")
            .append(if (_p(l, "ok") == "true") "成功" else "失败")
            .append(" · ").append(_p(l, "source"))
            .append(" ").append(_p(l, "msg")).append("\n")
    }

    sb.append("\n【积分流水】\n")
    val logs = _arr(root, "point_logs")
    if (logs == null || logs.isEmpty()) sb.append("无\n")
    else logs.forEach { e ->
        val l = e as? JsonObject ?: return@forEach
        val d = _p(l, "delta")
        sb.append(if (d.startsWith("-")) d else "+$d").append(" ").append(_p(l, "reason"))
            .append(" · ").append(_p(l, "ref")).append(" · ").append(_p(l, "at").takeLast(8)).append("\n")
    }

    sb.append("\n【充值订单】\n")
    val orders = _arr(root, "orders")
    if (orders == null || orders.isEmpty()) sb.append("无\n")
    else orders.forEach { e ->
        val o = e as? JsonObject ?: return@forEach
        sb.append(_p(o, "amount")).append(" 元 → ").append(_p(o, "points")).append(" 分 · ")
            .append(_p(o, "status")).append(" · ").append(_p(o, "order_no").take(12)).append("…\n")
    }

    sb.append("\n【快捷指令令牌】\n")
    val tokens = _arr(root, "tokens")
    if (tokens == null || tokens.isEmpty()) sb.append("无\n")
    else tokens.forEach { e ->
        val t = e as? JsonObject ?: return@forEach
        sb.append(_p(t, "label")).append(if (_p(t, "revoked") == "true") "（已吊销）" else "")
            .append(" · 最近使用 ").append(_p(t, "last_used").ifBlank { "-" }).append("\n")
    }

    _p(root, "d1_note").takeIf { it.isNotBlank() }?.let { sb.append("\n⚠ ").append(it).append("\n") }
    return sb.toString().trim()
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
