package com.handemu.step.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.handemu.step.api.AccountOut
import com.handemu.step.api.Api
import com.handemu.step.api.ApiException
import com.handemu.step.api.LogItem
import com.handemu.step.api.unauthorized
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * 刷步记录（首页与自动化页共用的二级页）。
 *
 * 筛选全部在内存里完成（不走网络）：一次拉最新 200 条，切换来源 / 时间 / 账户立即生效，
 * 不再每点一下胶囊都等接口回来（旧版卡顿就在这里）。
 *
 * @param initialSource 进入时预选的来源：all / auto / manual / shortcut
 */
@Composable
fun StepsRecordScreen(
    token: String?,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    onError: (String, String) -> Unit,
    initialSource: String = "all",
    /** 进入时按该账户预筛选（账户卡片长按「刷步记录」） */
    initialAccountId: Int? = null,
    /** 从某条自动化规则长按「执行记录」进入时，只按该规则过滤（服务端 rule_id 查询） */
    initialRuleId: Int? = null,
    initialRuleName: String = "",
) {
    val scope = rememberCoroutineScope()
    val scroll = MiuixScrollBehavior()

    var raw by remember { mutableStateOf<List<LogItem>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var total by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var accounts by remember { mutableStateOf<List<AccountOut>>(emptyList()) }
    var detail by remember { mutableStateOf<LogItem?>(null) }
    var showHelp by remember { mutableStateOf(false) }

    var sourceFilter by remember { mutableStateOf(initialSource) }
    var daysFilter by remember { mutableIntStateOf(0) }
    var accountFilter by remember { mutableIntStateOf(initialAccountId ?: 0) }
    var ruleFilter by remember { mutableIntStateOf(initialRuleId ?: 0) }
    var ruleFilterName by remember { mutableStateOf(initialRuleName) }

    LaunchedEffect(token) {
        val t = token ?: return@LaunchedEffect
        try {
            accounts = Api.listAccounts(t).items
        } catch (_: Exception) {
            // 账户列表只用于筛选，拉不到不影响记录
        }
    }

    LaunchedEffect(token, ruleFilter) {
        val t = token ?: return@LaunchedEffect
        loading = true
        raw = emptyList()
        try {
            // 后端 /api/steps/history 的 page_size 上限是 100（超过直接 422「数值超出允许范围」），
            // 首屏要 200 条做本地筛选，就连续拉两页合并，而不是一次要 200。
            val first = Api.history(t, page = 1, pageSize = 100, ruleId = ruleFilter.takeIf { it > 0 })
            total = first.total
            var items = first.items
            var nextPage = 1
            if (items.isNotEmpty()) {
                runCatching {
                    val second = Api.history(t, page = 2, pageSize = 100, ruleId = ruleFilter.takeIf { it > 0 })
                    items = items + second.items
                    nextPage = 2
                }
            }
            raw = items
            page = nextPage
        } catch (e: ApiException) {
            if (e.unauthorized) onSessionExpired()
            else if (raw.isEmpty()) onError("加载失败", e.message ?: "无法获取刷步记录")
        } catch (e: Exception) {
            if (raw.isEmpty()) onError("网络错误", "网络异常，请检查网络")
        }
        loading = false
    }

    // 本地筛选：切胶囊零延迟
    val filtered = remember(raw, sourceFilter, daysFilter, accountFilter, loading) {
        val today = LocalDate.now()
        raw.filter { log ->
            val okSource = when (sourceFilter) {
                "app" -> log.source == "manual" || log.source == "batch"
                "rule" -> log.source == "cron"
                "web" -> log.source == "web"
                "shortcut" -> log.source == "shortcut"
                "robot" -> log.source == "robot"
                else -> true
            }
            val okAccount = accountFilter == 0 || log.accountId == accountFilter
            val okDays = if (daysFilter == 0) true else {
                val d = localDateOf(log.createdAt)
                d != null && !d.isBefore(today.minusDays((daysFilter - 1).toLong()))
            }
            okSource && okAccount && okDays
        }
    }

    val listScroll = rememberScrollState()
    val atBottom by remember {
        derivedStateOf {
            val max = listScroll.maxValue
            max > 0 && listScroll.value >= max - 160
        }
    }
    // 200 条以内不摆按钮：滚到底就悄悄把剩下的补齐（最多试 3 次，失败就停下）
    var autoTries by remember { mutableIntStateOf(0) }

    fun loadMore() {
        val t = token ?: return
        if (loadingMore) return
        loadingMore = true
        scope.launch {
            try {
                val next = page + 1
                val h = Api.history(t, page = next, pageSize = 100, ruleId = ruleFilter.takeIf { it > 0 })
                total = maxOf(total, h.total)
                raw = raw + h.items
                page = next
            } catch (_: Exception) {
            }
            loadingMore = false
        }
    }

    LaunchedEffect(atBottom, raw.size, total) {
        if (atBottom && raw.size < total && total in 1..200 && autoTries < 3 && !loadingMore && !loading) {
            autoTries++
            loadMore()
        }
    }

    // 记录页是覆盖在首页上的二级层，不给 BackHandler 时系统返回键会直接退出 App
    DemuBackHandler(enabled = true) { onBack() }

    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        // 必须把 scroll behavior 接到 nestedScroll 上，大标题才会跟着内容上滑收起
        modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                largeTitle = "刷步记录",
                scrollBehavior = scroll,
                title = "刷步记录",
                navigationIcon = { MiuixBackButton(onClick = onBack) },
                actions = {
                    IconButton(onClick = { showHelp = true }) {
                        Icon(
                            imageVector = rememberMiuixIcon(MiuixIcons.Symbol.Info),
                            contentDescription = "记录说明",
                            tint = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(listScroll)
                .padding(padding),
        ) {
            // ---------- 筛选：分段控件（来源 / 时间）+ 账户一行 ----------
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                SegmentedFilter(
                    options = listOf(
                        "全部" to "all",
                        "App" to "app",
                        "自动化" to "rule",
                        "网页" to "web",
                        "机器人" to "robot",
                        "快捷" to "shortcut",
                    ),
                    selected = sourceFilter,
                    onSelect = { sourceFilter = it },
                )
                Spacer(Modifier.height(8.dp))
                SegmentedFilter(
                    options = listOf(
                        "全部时间" to 0,
                        "今天" to 1,
                        "近 7 天" to 7,
                        "近 30 天" to 30,
                    ),
                    selected = daysFilter,
                    onSelect = { daysFilter = it },
                )
                if (ruleFilter > 0) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                                .padding(start = 12.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "只看规则「${ruleFilterName.ifBlank { "#$ruleFilter" }}」",
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "×",
                                fontSize = 14.sp,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.clickable {
                                    ruleFilter = 0
                                    ruleFilterName = ""
                                },
                            )
                        }
                    }
                }
                if (accounts.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AccountChip("全部账户", accountFilter == 0) { accountFilter = 0 }
                        accounts.forEach { acc ->
                            val label = acc.note?.takeIf { it.isNotBlank() } ?: maskAccountText(acc.account)
                            AccountChip(label, accountFilter == acc.id) { accountFilter = acc.id }
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = buildString {
                    if (loading && raw.isEmpty()) append("加载中…")
                    else {
                        append("共 ${filtered.size} 条")
                        if (filtered.size < raw.size) append("（从 ${raw.size} 条中筛选）")
                    }
                },
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                modifier = Modifier.padding(start = 20.dp, bottom = 6.dp),
            )

            when {
                loading && raw.isEmpty() -> Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 80.dp),
                    contentAlignment = Alignment.Center,
                ) { InfiniteProgressIndicator() }

                filtered.isEmpty() -> EmptyRecords()

                else -> {
                    filtered.forEach { log ->
                        RecordRow(
                            log = log,
                            fallbackName = nameOf(log, accounts),
                            ruleFallback = ruleFilterName.takeIf { ruleFilter > 0 && it.isNotBlank() },
                        ) { detail = log }
                        Spacer(Modifier.height(8.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    val hasMore = total > raw.size
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            loadingMore -> Row(verticalAlignment = Alignment.CenterVertically) {
                                InfiniteProgressIndicator(size = 15.dp)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "正在加载更早的记录…",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                                )
                            }

                            // 超过 200 条才给入口，而且滚到底才出现
                            hasMore && total > 200 && atBottom -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { loadMore() }
                                    .background(MiuixTheme.colorScheme.onBackground.copy(alpha = 0.04f))
                                    .padding(horizontal = 11.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    "加载更早的记录",
                                    fontSize = 11.5.sp,
                                    color = MiuixTheme.colorScheme.primary.copy(alpha = 0.85f),
                                )
                            }

                            !hasMore -> Text(
                                text = "已经到底了 · 共 $total 条",
                                fontSize = 11.5.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.35f),
                            )
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                }
            }
        }
    }

    InfoDialog(
        title = "刷步记录说明",
        message = "每张卡片左侧色条：绿色为成功、红色为失败；点击卡片查看明细。\n\n" +
            "首屏只取最近 200 条做本地筛选，切来源/时间/账户立即生效、不再请求接口；" +
            "要更早的记录点页面底部「加载更早的记录」。",
        show = showHelp,
        onDismiss = { showHelp = false },
    )

    detail?.let { lg ->
        OverlayBottomSheet(show = true, onDismissRequest = { detail = null }) {
            // 记录详情不再放大蓝底对勾：成功/失败已经在标题里说清楚了，
            // 顶部那块 76dp 的蓝色图标在深色页上过于抢眼（用户明确要求去掉）。
            MiuixResultContent(
                icon = null,
                title = if (lg.success) "刷步成功" else "刷步失败",
                subtitle = sourceLabel(lg.source),
                confirmText = "完成",
                onConfirm = { detail = null },
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    RecordDetailRow("账户名", nameOf(lg, accounts) ?: "-")
                    RecordDetailRow("账号", lg.accountLabel ?: "-")
                    RecordDetailRow("同步步数", "${lg.steps} 步")
                    RecordDetailRow("来源", sourceLabel(lg.source))
                    if (lg.ruleName?.isNotBlank() == true) RecordDetailRow("执行规则", lg.ruleName ?: "-")
                    RecordDetailRow("执行时间", formatLocalTime(lg.createdAt, withYear = true))
                    if (!lg.success && lg.message.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "失败原因：${lg.message}",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

/** 记录页账户筛选小胶囊（弱化样式：未选透明，选中淡底 + 主色文字） */
@Composable
private fun AccountChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MiuixTheme.colorScheme.secondaryContainer else Color.Transparent
    val fg = if (selected) MiuixTheme.colorScheme.primary
    else MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            color = fg,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** 分段筛选控件：整条灰底 + 选中块（HyperOS 分段控件形态，替代一排胶囊） */
@Composable
private fun <T> SegmentedFilter(
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(MiuixTheme.colorScheme.onBackground.copy(alpha = 0.06f))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (label, value) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) MiuixTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    color = if (isSelected) MiuixTheme.colorScheme.primary
                    else MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 成功状态色（绿）；失败用 colorScheme.error */
private val SuccessGreen = Color(0xFF34C759)

/** 账户名：优先记录里的快照，旧记录（没存账户名）回退到当前账户的备注名 */
private fun nameOf(log: LogItem, accounts: List<AccountOut>): String? =
    log.accountName?.takeIf { it.isNotBlank() }
        ?: accounts.firstOrNull { it.id == log.accountId }?.note?.takeIf { it.isNotBlank() }

/** 单条记录卡片 */
@Composable
private fun RecordRow(
    log: LogItem,
    fallbackName: String?,
    ruleFallback: String? = null,
    onClick: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).clickable(onClick = onClick)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 成功/失败不再用灰底对勾块（一片灰看不出状态），改成左侧细色条：成功绿、失败红
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(26.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (log.success) SuccessGreen else MiuixTheme.colorScheme.error),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = fallbackName
                        ?: log.ruleName?.takeIf { it.isNotBlank() }
                        ?: log.accountLabel ?: "账号",
                    style = MiuixTheme.textStyles.body1,
                    color = MiuixTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        val rn = log.ruleName?.takeIf { it.isNotBlank() } ?: ruleFallback
                        if (log.source == "cron" && rn != null) append("「$rn」 · ")
                        append(sourceLabel(log.source))
                        append(" · ${log.steps} 步")
                        if (!log.success && log.message.isNotBlank()) append(" · 失败")
                    },
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatLocalTime(log.createdAt),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
            )
        }
    }
}

@Composable
private fun EmptyRecords() {
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 80.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = rememberMiuixIcon(MiuixIcons.Symbol.Info),
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.3f),
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "没有符合条件的记录",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "换个筛选条件试试，或先刷一次步",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.3f),
            )
        }
    }
}

@Composable
private fun RecordDetailRow(title: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackground,
        )
    }
}

/** 账号脱敏（与 StepTab 同款规则） */
private fun maskAccountText(raw: String): String {
    if (raw.length < 7) return raw
    return raw.take(3) + "****" + raw.takeLast(4)
}

/** 记录时间的本地日期（「今天 / 近 N 天」筛选用） */
private fun localDateOf(iso: String?): LocalDate? {
    if (iso.isNullOrBlank()) return null
    return try {
        OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate()
    } catch (e: Exception) {
        null
    }
}

/**
 * 后端返回 UTC ISO 时间（带 +00:00），这里换算成设备本地时区显示。
 * 此前直接截取 ISO 字符串展示，等于显示 UTC，用户看到「下午 6 点执行」而实际是凌晨 2 点。
 */
fun formatLocalTime(iso: String?, withYear: Boolean = false): String {
    if (iso.isNullOrBlank()) return ""
    return try {
        val t = OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault())
        val mm = t.monthValue.toString().padStart(2, '0')
        val dd = t.dayOfMonth.toString().padStart(2, '0')
        val hh = t.hour.toString().padStart(2, '0')
        val mi = t.minute.toString().padStart(2, '0')
        if (withYear) "${t.year}-$mm-$dd $hh:$mi" else "$mm-$dd $hh:$mi"
    } catch (e: Exception) {
        iso.take(16).replace("T", " ")
    }
}
