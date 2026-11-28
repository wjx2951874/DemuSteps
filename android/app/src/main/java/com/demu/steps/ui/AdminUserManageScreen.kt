package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.demu.steps.data.AdminCache
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import com.demu.steps.api.unauthorized

private fun jstr(o: JsonObject?, k: String): String =
    (o?.get(k) as? JsonPrimitive)?.contentOrNull ?: ""

/**
 * 超级管理员代管某个用户的 Zepp Life 账号。
 *
 * 与用户自己绑定不同的是：这里不计积分、不做试用风控（管理员操作）；
 * 但 Zepp 登录验证仍然必须真实通过，否则不落库。
 */
@Composable
fun AdminUserAccountsScreen(
    token: String,
    userId: Int,
    title: String,
    onBack: () -> Unit,
    onError: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scroll = MiuixScrollBehavior()
    var accounts by remember { mutableStateOf(AdminCache.accountsByUser[userId]) }
    var loading by remember { mutableStateOf(AdminCache.accountsByUser[userId] == null) }
    var showAdd by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }

    // 新增表单
    var zeppUser by remember { mutableStateOf("") }
    var zeppPass by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var randMin by remember { mutableStateOf("18000") }
    var randMax by remember { mutableStateOf("25000") }
    var force by remember { mutableStateOf(false) }
    var formHint by remember { mutableStateOf<String?>(null) }

    fun reload() {
        scope.launch {
            try {
                val ov = Api.adminUserOverview(token, userId)
                val arr = (ov["accounts"] as? JsonArray) ?: JsonArray(emptyList())
                accounts = arr
                AdminCache.accountsByUser[userId] = arr
            } catch (e: ApiException) {
                if (e.unauthorized) onError("登录已过期", "请重新登录")
                else onError("加载失败", e.message ?: "请稍后重试")
            } catch (e: Exception) {
                onError("网络错误", "无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    LaunchedEffect(userId) { reload() }
    DemuBackHandler(enabled = true) {
        if (showAdd) showAdd = false else onBack()
    }

    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                largeTitle = "Zepp 账号",
                title = "Zepp 账号",
                scrollBehavior = scroll,
                navigationIcon = { MiuixBackButton(onClick = onBack) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(16.dp),
        ) {
            Text(
                text = "为 $title 代管",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
            )
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        formHint = null
                        showAdd = true
                    },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("添加 Zepp Life 账号", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "代用户绑定，不计积分；需真实登录验证",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                        )
                    }
                    Text("添加", fontSize = 13.sp, color = MiuixTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(14.dp))

            val list = accounts
            if (loading && list == null) {
                LoadingRow("读取绑定账号")
            } else if (list.isNullOrEmpty()) {
                Text(
                    "这个用户还没有绑定 Zepp 账号",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            } else {
                list.forEachIndexed { index, e ->
                    val a = e as? JsonObject ?: return@forEachIndexed
                    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = jstr(a, "note").ifBlank { "未命名账号" },
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = jstr(a, "zepp"),
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "步数 ${jstr(a, "rand")} · 已付 ${jstr(a, "paid_days")} 天 · 成功 ${jstr(a, "total_success")} 次",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            TextButton(
                                text = "删除",
                                onClick = {
                                    if (busy) return@TextButton
                                    busy = true
                                    scope.launch {
                                        try {
                                            Api.adminDeleteZepp(token, userId, jstr(a, "id").toIntOrNull() ?: 0)
                                            hint = "已删除该账号（相关规则里也已摘除）"
                                            reload()
                                        } catch (e: ApiException) {
                                            hint = e.message ?: "删除失败"
                                        } catch (e: Exception) {
                                            hint = "网络异常，请稍后重试"
                                        }
                                        busy = false
                                    }
                                },
                                enabled = !busy,
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                insideMargin = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
            hint?.let { LocalHint(it) }
            Spacer(Modifier.height(24.dp))
        }
    }

    HyperDialog(
        show = showAdd,
        title = "添加 Zepp 账号",
        summary = "账号密码会用服务端密钥加密保存，只用于刷步登录。",
        onDismiss = { showAdd = false },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TextField(
                value = zeppUser,
                onValueChange = { zeppUser = it; formHint = null },
                label = "Zepp 账号（手机号 / 邮箱）",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            TextField(
                value = zeppPass,
                onValueChange = { zeppPass = it; formHint = null },
                label = "密码",
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            TextField(
                value = note,
                onValueChange = { note = it },
                label = "备注（可选）",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                TextField(
                    value = randMin,
                    onValueChange = { randMin = it },
                    label = "步数下限",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                TextField(
                    value = randMax,
                    onValueChange = { randMax = it },
                    label = "上限",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(4.dp))
            MiniCheckRow(
                title = "强制迁移",
                summary = "该号若已在别人名下，迁到当前用户",
                checked = force,
                onClick = { force = !force },
            )
            formHint?.let { LocalHint(it) }
            Spacer(Modifier.height(6.dp))
        }
        DialogActionRow(
            primaryText = if (busy) "添加中…" else "添加",
            onPrimary = {
                if (busy) return@DialogActionRow
                val u = zeppUser.trim()
                val p = zeppPass
                val min = randMin.trim().toIntOrNull()
                val max = randMax.trim().toIntOrNull()
                when {
                    u.isEmpty() -> { formHint = "请填写 Zepp 账号"; return@DialogActionRow }
                    p.isEmpty() -> { formHint = "请填写密码"; return@DialogActionRow }
                    min == null || max == null -> { formHint = "步数范围请填数字"; return@DialogActionRow }
                    min > max -> { formHint = "下限不能大于上限"; return@DialogActionRow }
                }
                busy = true
                formHint = null
                scope.launch {
                    try {
                        Api.adminAddZepp(token, userId, u, p, note.trim(), min!!, max!!, force)
                        hint = "已添加，可在「自动化规则」里给它配任务"
                        showAdd = false
                        zeppUser = ""; zeppPass = ""; note = ""; force = false
                        reload()
                    } catch (e: ApiException) {
                        formHint = e.message ?: "添加失败"
                    } catch (e: Exception) {
                        formHint = "网络异常，请稍后重试"
                    }
                    busy = false
                }
            },
            secondaryText = "关闭",
            onSecondary = { showAdd = false },
        )
    }
}

/**
 * 超级管理员代管规则：列表 + 新建 + 启停 + 删除。
 * 只做「日常档」这一种（每天固定时间、固定步数），复杂规则引导用户自己进自动化页改。
 */
@Composable
fun AdminUserRulesScreen(
    token: String,
    userId: Int,
    title: String,
    onBack: () -> Unit,
    onError: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scroll = MiuixScrollBehavior()
    var rules by remember { mutableStateOf(AdminCache.rulesByUser[userId]) }
    var accounts by remember { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var loading by remember { mutableStateOf(AdminCache.rulesByUser[userId] == null) }
    var busy by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }

    var showNew by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var time by remember { mutableStateOf("22:00") }
    var steps by remember { mutableStateOf("15000") }
    var picked by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var formHint by remember { mutableStateOf<String?>(null) }

    fun reload() {
        scope.launch {
            try {
                val rs = Api.adminUserRules(token, userId)
                rules = rs
                AdminCache.rulesByUser[userId] = rs
                val ov = Api.adminUserOverview(token, userId)
                accounts = ((ov["accounts"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { e ->
                    val a = e as? JsonObject ?: return@mapNotNull null
                    val id = jstr(a, "id").toIntOrNull() ?: return@mapNotNull null
                    id to jstr(a, "note").ifBlank { jstr(a, "zepp") }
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

    LaunchedEffect(userId) { reload() }
    DemuBackHandler(enabled = true) {
        if (showNew) showNew = false else onBack()
    }

    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                largeTitle = "自动化规则",
                title = "自动化规则",
                scrollBehavior = scroll,
                navigationIcon = { MiuixBackButton(onClick = onBack) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(16.dp),
        ) {
            Text(
                text = "为 $title 代管",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
            )
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        formHint = null
                        picked = accounts.map { it.first }.toSet()
                        showNew = true
                    },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("新建规则", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "每天固定时间、固定步数；更复杂的调度让用户自己在自动化页改",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                        )
                    }
                    Text("新建", fontSize = 13.sp, color = MiuixTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(14.dp))

            val list = rules
            if (loading && list == null) {
                LoadingRow("读取规则")
            } else if (list.isNullOrEmpty()) {
                Text(
                    "还没有规则",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            } else {
                list.forEachIndexed { index, e ->
                    val r = e as? JsonObject ?: return@forEachIndexed
                    val id = jstr(r, "id").toIntOrNull() ?: 0
                    val enabled = jstr(r, "enabled") == "true"
                    val h = jstr(r, "hour").padStart(2, '0')
                    val m = jstr(r, "minute").padStart(2, '0')
                    val cnt = (r["account_ids"] as? JsonArray)?.size ?: 0
                    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = jstr(r, "name").ifBlank { "规则 $id" },
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = "每天 $h:$m · ${jstr(r, "fixed_steps")} 步 · $cnt 个账号",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (jstr(r, "last_run").isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "上次执行 ${jstr(r, "last_run")}",
                                        fontSize = 12.sp,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                                    )
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                            TextButton(
                                text = if (enabled) "停用" else "启用",
                                onClick = {
                                    if (busy) return@TextButton
                                    busy = true
                                    scope.launch {
                                        try {
                                            val now = Api.adminToggleRule(token, userId, id)
                                            hint = if (now) "已启用" else "已停用"
                                            reload()
                                        } catch (e: ApiException) {
                                            hint = e.message ?: "操作失败"
                                        } catch (e: Exception) {
                                            hint = "网络异常，请稍后重试"
                                        }
                                        busy = false
                                    }
                                },
                                enabled = !busy,
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
                            )
                            TextButton(
                                text = "删除",
                                onClick = {
                                    if (busy) return@TextButton
                                    busy = true
                                    scope.launch {
                                        try {
                                            Api.adminDeleteRule(token, userId, id)
                                            hint = "已删除规则"
                                            reload()
                                        } catch (e: ApiException) {
                                            hint = e.message ?: "删除失败"
                                        } catch (e: Exception) {
                                            hint = "网络异常，请稍后重试"
                                        }
                                        busy = false
                                    }
                                },
                                enabled = !busy,
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
            hint?.let { LocalHint(it) }
            Spacer(Modifier.height(24.dp))
        }
    }

    HyperDialog(
        show = showNew,
        title = "新建自动化规则",
        summary = "账号不选就默认覆盖全部已绑定账号。",
        onDismiss = { showNew = false },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TextField(
                value = name,
                onValueChange = { name = it },
                label = "规则名（可选）",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                TextField(
                    value = time,
                    onValueChange = { time = it; formHint = null },
                    label = "时间 HH:MM",
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                TextField(
                    value = steps,
                    onValueChange = { steps = it; formHint = null },
                    label = "步数",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            if (accounts.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "执行账号",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp),
                )
                accounts.forEach { (id, label) ->
                    MiniCheckRow(
                        title = label,
                        summary = null,
                        checked = picked.contains(id),
                        onClick = {
                            picked = if (picked.contains(id)) picked - id else picked + id
                        },
                    )
                }
            }
            formHint?.let { LocalHint(it) }
            Spacer(Modifier.height(6.dp))
        }
        DialogActionRow(
            primaryText = if (busy) "保存中…" else "保存",
            onPrimary = {
                if (busy) return@DialogActionRow
                val hm = Regex("(\\d{1,2})[:：](\\d{2})").find(time.trim())
                val hour = hm?.groupValues?.get(1)?.toIntOrNull()
                val minute = hm?.groupValues?.get(2)?.toIntOrNull()
                val st = steps.trim().toIntOrNull()
                when {
                    hour == null || minute == null || hour > 23 || minute > 59 ->
                        { formHint = "时间写成 22:00 这样"; return@DialogActionRow }
                    st == null || st !in 100..90000 -> { formHint = "步数填 100–90000"; return@DialogActionRow }
                }
                busy = true
                formHint = null
                scope.launch {
                    try {
                        Api.adminCreateRule(token, userId, name.trim(), hour!!, minute!!, st!!, picked.toList())
                        hint = "已创建规则"
                        showNew = false
                        name = ""
                        reload()
                    } catch (e: ApiException) {
                        formHint = e.message ?: "创建失败"
                    } catch (e: Exception) {
                        formHint = "网络异常，请稍后重试"
                    }
                    busy = false
                }
            },
            secondaryText = "关闭",
            onSecondary = { showNew = false },
        )
    }
}

/** 勾选式设置行（弹窗内用，比 Switch 更省空间） */
@Composable
private fun MiniCheckRow(
    title: String,
    summary: String?,
    checked: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!summary.isNullOrBlank()) {
                Text(
                    summary,
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                )
            }
        }
        Box(
            modifier = Modifier
                .width(18.dp)
                .height(18.dp)
                .background(
                    color = if (checked) MiuixTheme.colorScheme.primary.copy(alpha = 0.16f)
                    else MiuixTheme.colorScheme.onBackground.copy(alpha = 0.06f),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Text("✓", fontSize = 11.sp, color = MiuixTheme.colorScheme.primary)
            }
        }
    }
}

/** 面板内联提示：成功用中性灰、失败用红色，避免每个字都红得刺眼 */
@Composable
private fun LocalHint(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        color = if (text.contains("失败") || text.contains("错误") || text.contains("异常") || text.contains("不正确"))
            MiuixTheme.colorScheme.error
        else MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}
