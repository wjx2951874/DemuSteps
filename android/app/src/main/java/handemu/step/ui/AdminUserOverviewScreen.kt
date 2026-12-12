package com.handemu.step.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.handemu.step.data.AdminCache
import com.handemu.step.api.Api
import com.handemu.step.api.ApiException
import com.handemu.step.api.unauthorized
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
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 用户档案（结构化展示）：身份 / 积分 / 试用风控 / 绑定账号 / 自动化 / 执行 / 流水 / 订单 / 令牌。
 *
 * 之前是「一坨纯文本塞进弹窗」，字段全靠 \n 拼接，订单号一长就折行、看得人头皮发麻。
 * 现在改成二级页 + 分组卡片 + 左标签右数值，长文本单行省略，细项换行缩进。
 */
@Composable
fun AdminUserOverviewScreen(
    token: String,
    userId: Int,
    fallbackTitle: String,
    onBack: () -> Unit,
    onError: (String, String) -> Unit,
    prefill: com.handemu.step.api.AdminUser? = null,
) {
    val scroll = MiuixScrollBehavior()
    val scope = rememberCoroutineScope()
    // 上次看过的档案直接铺开，再静默刷新；首次进入用列表里的概要先撑住头部
    var doc by remember(userId) { mutableStateOf(AdminCache.overviews[userId]) }
    var loading by remember(userId) { mutableStateOf(doc == null) }
    var busy by remember(userId) { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            doc = runCatching { Api.adminUserOverview(token, userId) }
                .onSuccess { AdminCache.overviews[userId] = it }
                .getOrElse { e ->
                    if (doc == null) onError("加载失败", e.message ?: "请稍后重试")
                    doc
                }
            loading = false
        }
    }

    LaunchedEffect(userId) { reload() }

    /** 管理员标记交流群入群状态：pending 待审批 / joined 已入群 / rejected 已拒绝 */
    fun setGroup(status: String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                Api.adminSetGroupStatus(token, userId, status)
                reload()
            } catch (e: ApiException) {
                if (e.unauthorized) onError("登录已过期", "请重新登录")
                else onError("操作失败", e.message ?: "请稍后重试")
            } catch (e: Exception) {
                onError("网络错误", "无法连接服务器，请检查网络后重试")
            }
            busy = false
        }
    }

    DemuBackHandler(enabled = true) { onBack() }

    val u = ovObj(doc, "user")
    val name = ovP(u, "nickname").ifBlank { prefill?.nickname.orEmpty() }.ifBlank { fallbackTitle }
    val emailText = ovP(u, "email").ifBlank { prefill?.email.orEmpty() }
    val usernameText = ovP(u, "username").ifBlank { prefill?.username.orEmpty() }
    val roleText = ovP(u, "role").ifBlank { prefill?.role.orEmpty() }

    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                largeTitle = "用户档案",
                title = name,
                scrollBehavior = scroll,
                navigationIcon = { MiuixBackButton(onClick = onBack) },
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
        ) {
            if (loading) {
                LoadingRow("读取用户档案")
                return@Column
            }

            // 头部
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(name, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = buildString {
                            if (usernameText.isNotBlank()) append("@").append(usernameText).append(" · ")
                            append(emailText.ifBlank { "-" })
                        },
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    )
                }
                AdminRoleBadge(roleText)
            }

            // ---------- 身份 ----------
            OvSection("身份") {
                OvKeyRow("邮箱", ovP(u, "email"))
                OvKeyRow("用户名", ovP(u, "username").ifBlank { "-" })
                OvKeyRow("昵称", ovP(u, "nickname").ifBlank { "-" })
                OvKeyRow("状态", when (ovP(u, "status")) {
                    "active" -> "正常"
                    "disabled" -> "已禁用"
                    else -> ovP(u, "status").ifBlank { "-" }
                })
                OvKeyRow("邮箱验证", if (ovP(u, "email_verified") == "true") "已验证" else "未验证")
                OvKeyRow("注册时间", ovP(u, "created_at").ifBlank { "-" })
            }

            // ---------- 积分 ----------
            val pt = ovObj(doc, "points")
            OvSection("积分") {
                OvKeyRow("余额", ovP(pt, "balance").ifBlank { "0" })
                OvKeyRow("累计充值", ovP(pt, "total_recharged").ifBlank { "0" })
                OvKeyRow("试用已发", if (ovP(pt, "trial_granted") == "true") "是" else "否")
                OvKeyRow("更新时间", ovP(pt, "updated_at").ifBlank { "-" })
            }

            // ---------- 试用风控 ----------
            OvSection("试用风控") {
                val t = ovObj(doc, "trial")
                OvKeyRow("风险评分", ovP(t, "score").ifBlank { "-" })
                OvKeyRow("处置", when (ovP(t, "tier")) {
                    "full" -> "正常发放"
                    "defer" -> "先发一半，后续补发"
                    "deny", "denied" -> "拒绝发放"
                    else -> ovP(t, "tier").ifBlank { "-" }
                })
                OvKeyRow("命中原因", ovP(t, "reasons").ifBlank { "无" })
                OvKeyRow("邮箱", ovP(t, "email").ifBlank { "-" })
                OvKeyRow("设备指纹", ovP(t, "device").ifBlank { "-" })
                OvKeyRow("IP 段", ovP(t, "ip").ifBlank { "-" })
                OvKeyRow("Zepp 指纹", ovP(t, "zepp_fp").ifBlank { "-" })
                OvKeyRow("待补发", ovP(t, "deferred_points").ifBlank { "0" })
                OvKeyRow("判定时间", ovP(t, "created_at").ifBlank { "-" })
            }

            // ---------- 绑定账号 ----------
            val accs = ovArr(doc, "accounts")
            OvSection("绑定账号（${accs?.size ?: 0}）") {
                if (accs.isNullOrEmpty()) {
                    OvEmpty("还没有绑定 Zepp 账号")
                } else accs.forEach { e ->
                    val a = e as? JsonObject ?: return@forEach
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = ovP(a, "note").ifBlank { "未命名账号" },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = ovP(a, "zepp"),
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = buildString {
                                append("步数 ").append(ovP(a, "rand").ifBlank { "-" })
                                append(" · 指纹 ").append(ovP(a, "fp").ifBlank { "-" })
                            },
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = buildString {
                                append("今日 ").append(ovP(a, "today_count").ifBlank { "0" }).append(" 次")
                                if (ovP(a, "today_charged") == "true") append("（今日已收首刷费）")
                                append(" · 付费 ").append(ovP(a, "paid_days").ifBlank { "0" }).append(" 天")
                                append(" · 累计成功 ").append(ovP(a, "total_success").ifBlank { "0" }).append(" 次")
                            },
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // ---------- 自动化规则 ----------
            val rules = ovArr(doc, "rules")
            OvSection("自动化规则（${rules?.size ?: 0}）") {
                if (rules.isNullOrEmpty()) {
                    OvEmpty("没有自动化规则")
                } else rules.forEach { e ->
                    val r = e as? JsonObject ?: return@forEach
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = ovP(r, "name").ifBlank { "未命名规则" },
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (ovP(r, "enabled") == "true") "启用" else "停用",
                                fontSize = 11.sp,
                                color = if (ovP(r, "enabled") == "true") MiuixTheme.colorScheme.primary
                                else MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                            )
                        }
                        Text(
                            text = buildString {
                                append(ovP(r, "at").ifBlank { "-" })
                                append(" · ").append(ovP(r, "frequency").ifBlank { "-" })
                                append(" · ").append(ovP(r, "accounts").ifBlank { "-" }).append(" 个账号")
                                append(" · 上次 ").append(ovP(r, "last_run").ifBlank { "未执行" })
                            },
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // ---------- 执行记录 ----------
            val steps = ovArr(doc, "steps")
            OvSection("执行记录（最近 ${steps?.size ?: 0} 条）") {
                if (steps.isNullOrEmpty()) OvEmpty("暂无执行记录")
                else steps.forEach { e ->
                    val s = e as? JsonObject ?: return@forEach
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${ovP(s, "at").ifBlank { "-" }} · ${ovP(s, "account").ifBlank { "账号" }}",
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${ovP(s, "steps").ifBlank { "0" }} 步 · ${ovP(s, "source").ifBlank { "-" }}" +
                                    ovP(s, "msg").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = if (ovP(s, "ok") == "true") "成功" else "失败",
                            fontSize = 11.sp,
                            color = if (ovP(s, "ok") == "true") MiuixTheme.colorScheme.primary
                            else MiuixTheme.colorScheme.error,
                        )
                    }
                }
            }

            // ---------- 积分流水 ----------
            val logs = ovArr(doc, "point_logs")
            OvSection("积分流水（最近 ${logs?.size ?: 0} 条）") {
                if (logs.isNullOrEmpty()) OvEmpty("暂无流水")
                else logs.forEach { e ->
                    val l = e as? JsonObject ?: return@forEach
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = ovP(l, "delta"),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (ovP(l, "delta").startsWith("-")) MiuixTheme.colorScheme.error
                            else MiuixTheme.colorScheme.primary,
                            modifier = Modifier.width(46.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ovP(l, "reason").ifBlank { "积分变动" },
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (ovP(l, "ref").isNotBlank()) {
                                Text(
                                    text = ovP(l, "ref"),
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            text = ovP(l, "at"),
                            fontSize = 11.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                        )
                    }
                }
            }

            // ---------- 充值订单 ----------
            val orders = ovArr(doc, "orders")
            OvSection("充值订单（${orders?.size ?: 0}）") {
                if (orders.isNullOrEmpty()) OvEmpty("暂无订单")
                else orders.forEach { e ->
                    val o = e as? JsonObject ?: return@forEach
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "¥${ovP(o, "amount").ifBlank { "0" }} · ${ovP(o, "points").ifBlank { "0" }} 积分",
                                fontSize = 13.sp,
                                maxLines = 1,
                            )
                            Text(
                                text = ovP(o, "order_no"),
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = when (ovP(o, "status")) {
                                "verified" -> "已核销"
                                "void" -> "已作废"
                                else -> ovP(o, "status").ifBlank { "-" }
                            },
                            fontSize = 11.sp,
                            color = if (ovP(o, "status") == "verified") MiuixTheme.colorScheme.primary
                            else MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = adminTime(ovP(o, "at")),
                            fontSize = 11.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                        )
                    }
                }
            }

            // ---------- 快捷指令令牌 ----------
            val tokens = ovArr(doc, "tokens")
            OvSection("快捷指令令牌（${tokens?.size ?: 0}）") {
                if (tokens.isNullOrEmpty()) OvEmpty("没有令牌")
                else tokens.forEach { e ->
                    val k = e as? JsonObject ?: return@forEach
                    OvKeyRow(
                        ovP(k, "label").ifBlank { "令牌" },
                        buildString {
                            append(if (ovP(k, "revoked") == "true") "已吊销" else "有效")
                            append(" · 建 ").append(adminTime(ovP(k, "created")))
                            if (ovP(k, "last_used").isNotBlank()) append(" · 最近 ").append(adminTime(ovP(k, "last_used")))
                        },
                    )
                }
            }

            // ---------- QQ机器人与交流群 ----------
            val grp = ovObj(doc, "group")
            if (grp != null) {
                val grpStatus = ovP(grp, "group_status")
                OvSection("QQ机器人与交流群") {
                    OvKeyRow("QQ 群号", ovP(grp, "group_no").ifBlank { "-" })
                    OvKeyRow("专属口令", ovP(grp, "join_code").ifBlank { "-" })
                    OvKeyRow("入群状态", when (grpStatus) {
                        "joined" -> "已入群"
                        "rejected" -> "已拒绝"
                        else -> "待审批"
                    })
                    if (ovP(grp, "joined_at").isNotBlank()) OvKeyRow("入群时间", adminTime(ovP(grp, "joined_at")))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        TextButton(
                            text = "已入群",
                            enabled = !busy,
                            colors = if (grpStatus == "joined") ButtonDefaults.textButtonColorsPrimary()
                                else ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                            onClick = { setGroup("joined") },
                        )
                        TextButton(
                            text = "待审批",
                            enabled = !busy,
                            colors = if (grpStatus == "pending") ButtonDefaults.textButtonColorsPrimary()
                                else ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                            onClick = { setGroup("pending") },
                        )
                        TextButton(
                            text = "已拒绝",
                            enabled = !busy,
                            colors = ButtonDefaults.textButtonColors(
                                color = MiuixTheme.colorScheme.error.copy(alpha = 0.12f),
                                textColor = MiuixTheme.colorScheme.error,
                            ),
                            insideMargin = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                            onClick = { setGroup("rejected") },
                        )
                    }
                }
            }

            val note = runCatching {
                (doc?.get("d1_note") as? JsonPrimitive)?.contentOrNull
            }.getOrNull()
            if (!note.isNullOrBlank()) {
                OvSection("账号服务备注") { OvEmpty(note) }
            }

            Spacer(Modifier.height(36.dp))
        }
    }
}

@Composable
private fun OvSection(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Text(
        text = title,
        fontSize = 12.sp,
        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
        modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp),
    )
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            content()
        }
    }
}

@Composable
private fun OvKeyRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
            modifier = Modifier.width(88.dp),
            maxLines = 1,
        )
        Text(
            text = value.ifBlank { "-" },
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun OvEmpty(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.4f),
        modifier = Modifier.padding(vertical = 4.dp),
    )
}

private fun ovP(o: JsonObject?, k: String): String =
    (o?.get(k) as? JsonPrimitive)?.contentOrNull ?: ""

private fun ovObj(o: JsonObject?, k: String): JsonObject? = o?.get(k) as? JsonObject
private fun ovArr(o: JsonObject?, k: String): JsonArray? = o?.get(k) as? JsonArray
