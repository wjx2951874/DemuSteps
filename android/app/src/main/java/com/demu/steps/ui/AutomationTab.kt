package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.steps.api.AccountOut
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import com.demu.steps.api.LogItem
import com.demu.steps.api.RuleOut
import com.demu.steps.api.unauthorized
import com.demu.steps.data.Store
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Timer
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

private const val WEEKDAY_LABELS = "周一,周二,周三,周四,周五,周六,周日"
private val DATE_RE = Regex("""^\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])$""")


/** 刷步来源中文标签：手动 / 统一 / 快捷指令令牌 / 定时任务 */
internal fun sourceLabel(source: String?): String = when (source) {
    "batch" -> "统一刷步"
    "shortcut" -> "快捷指令"
    "cron" -> "定时任务"
    else -> "手动刷步"
}

/** 本地缓存 JSON：与 Api 同容错（忽略未知字段），兼容前后端字段演进 */
private val cacheJson = Json { ignoreUnknownKeys = true }

private data class PerAccountEdit(
    val mode: String = "fixed",
    val steps: Int = 15000,
    val min: Int = 18000,
    val max: Int = 25000,
)

/**
 * 自动化 Tab：规则列表 + 规则编辑器（独立全屏状态）。
 * 频率：每天 / 工作日 / 周末 / 自定义星期 / 指定日期（节假日日历判断不做）。
 * 步数策略：全局固定 / 全局随机 / 分账号策略；目标账号不勾选 = 全部账号。
 */
@Composable
fun AutomationTab(
    token: String?,
    barStyle: Int,
    onNeedLogin: (() -> Unit) -> Unit,
    onSessionExpired: () -> Unit,
    onError: (String, String) -> Unit,
    onSubPageChange: (Boolean) -> Unit,
    // 刷步记录二级页：MainScreen 右上角「i」圆圈进入（含手动/统一/快捷指令/定时全部来源）
    recordOpen: Boolean = false,
    onRecordOpenChange: (Boolean) -> Unit = {},
) {
    var rules by remember { mutableStateOf<List<RuleOut>>(emptyList()) }
    var accounts by remember { mutableStateOf<List<AccountOut>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val currentToken by rememberUpdatedState(token)
    val scope = rememberCoroutineScope()
    val recordScroll = MiuixScrollBehavior()
    val editorScroll = MiuixScrollBehavior()

    var infoVisible by remember { mutableStateOf(false) }
    var infoTitle by remember { mutableStateOf("提示") }
    var infoMessage by remember { mutableStateOf("") }
    var confirmVisible by remember { mutableStateOf(false) }
    var confirmTitle by remember { mutableStateOf("确认") }
    var confirmMessage by remember { mutableStateOf("") }
    var confirmAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun showInfo(title: String, message: String) {
        infoTitle = title
        infoMessage = message
        infoVisible = true
    }

    // ---------- 编辑器状态 ----------
    var editorOpen by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf<Int?>(null) }
    // 开关请求进行中的规则 id 集合（防抖 + 视觉禁用，解决「点了又跳回去」的抖动）
    var switchingIds by remember { mutableStateOf(setOf<Int>()) }
    var ruleName by remember { mutableStateOf("") }
    var enabled by remember { mutableStateOf(true) }
    var frequency by remember { mutableStateOf("daily") }
    val weekdayOn = remember { mutableStateListOf(false, false, false, false, false, false, false) }
    val dates = remember { mutableStateListOf<String>() }
    var dateInput by remember { mutableStateOf("") }
    var hour by remember { mutableIntStateOf(22) }
    var minute by remember { mutableIntStateOf(0) }
    val targetIds = remember { mutableStateListOf<Int>() }
    var stepMode by remember { mutableStateOf("fixed") }
    var fixedSteps by remember { mutableFloatStateOf(15000f) }
    var randomMin by remember { mutableFloatStateOf(18000f) }
    var randomMax by remember { mutableFloatStateOf(25000f) }
    val perEdits = remember { mutableStateMapOf<Int, PerAccountEdit>() }

    fun loadRules() {
        val t = currentToken ?: return
        // 本地缓存兜底：跨境链路慢/断网时先渲染上次数据（用户要求数据落本地）
        if (rules.isEmpty()) {
            Store.rulesCache?.let { cached ->
                runCatching {
                    rules = cacheJson.decodeFromString(ListSerializer(RuleOut.serializer()), cached)
                }
            }
        }
        if (accounts.isEmpty()) {
            Store.accountsCache?.let { cached ->
                runCatching {
                    accounts = cacheJson.decodeFromString(ListSerializer(AccountOut.serializer()), cached)
                }
            }
        }
        // 无缓存才全屏转圈；有缓存静默后台刷新
        loading = rules.isEmpty()
        scope.launch {
            try {
                val rs = Api.listRules(t).items
                val accs = Api.listAccounts(t).items
                // 合并：切换请求进行中的规则保留本地乐观值，防止服务器旧值覆盖导致开关「点了又跳回去」
                val localEnabled = rules.associate { it.id to it.enabled }
                rules = rs.map { r ->
                    if (r.id in switchingIds && r.id in localEnabled) r.copy(enabled = localEnabled.getValue(r.id)) else r
                }
                accounts = accs
                runCatching {
                    Store.rulesCache = cacheJson.encodeToString(ListSerializer(RuleOut.serializer()), rs)
                    Store.accountsCache = cacheJson.encodeToString(ListSerializer(AccountOut.serializer()), accs)
                }
            } catch (e: ApiException) {
                if (e.unauthorized) onSessionExpired()
                else if (rules.isEmpty()) onError("加载失败", e.message ?: "无法获取规则列表")
                // 有缓存：静默保持展示，不弹错误打扰
            } catch (e: Exception) {
                if (rules.isEmpty()) onError("网络错误", "网络异常，请检查网络")
            }
            loading = false
        }
    }

    LaunchedEffect(token) {
        if (token == null) {
            rules = emptyList()
            accounts = emptyList()
            return@LaunchedEffect
        }
        loadRules()
    }

    fun openNew() {
        ruleName = ""
        enabled = true
        frequency = "daily"
        weekdayOn.fill(false)
        dates.clear()
        dateInput = ""
        hour = 22
        minute = 0
        targetIds.clear()
        stepMode = "fixed"
        fixedSteps = 15000f
        randomMin = 18000f
        randomMax = 25000f
        perEdits.clear()
        accounts.forEach { a ->
            perEdits[a.id] = PerAccountEdit(min = a.randomMin, max = a.randomMax)
        }
        editingId = null
        editorOpen = true
    }

    fun openEdit(rule: RuleOut) {
        editingId = rule.id
        ruleName = rule.name
        enabled = rule.enabled
        frequency = rule.frequency
        weekdayOn.clear()
        weekdayOn.addAll((0..6).map { it in rule.weekdays })
        dates.clear()
        dates.addAll(rule.dates)
        dateInput = ""
        hour = rule.hour
        minute = rule.minute
        targetIds.clear()
        targetIds.addAll(rule.accountIds)
        stepMode = rule.stepMode
        fixedSteps = rule.fixedSteps.toFloat()
        randomMin = rule.randomMin.toFloat()
        randomMax = rule.randomMax.toFloat()
        perEdits.clear()
        accounts.forEach { a ->
            val saved = rule.perAccount[a.id.toString()]
            perEdits[a.id] = PerAccountEdit(
                mode = saved?.mode ?: "fixed",
                steps = saved?.steps ?: a.randomMin,
                min = saved?.randomMin ?: a.randomMin,
                max = saved?.randomMax ?: a.randomMax,
            )
        }
        editorOpen = true
    }

    fun targetAccounts(): List<AccountOut> {
        return if (targetIds.isEmpty()) accounts else accounts.filter { it.id in targetIds }
    }

    fun validateEditor(): String? {
        if (frequency == "custom_weekdays" && weekdayOn.none { it }) return "请至少选择一个星期"
        if (frequency == "date_list" && dates.isEmpty()) return "请至少添加一个指定日期"
        if (randomMin > randomMax) return "随机步数下限不能大于上限"
        if (stepMode == "per_account") {
            targetAccounts().forEach { a ->
                val e = perEdits[a.id] ?: return "账号 ${a.account} 未配置步数策略"
                if (e.mode == "fixed" && e.steps < 1000) return "账号 ${a.account} 固定步数不能少于 1000"
                if (e.mode == "random" && e.min > e.max) return "账号 ${a.account} 随机下限不能大于上限"
            }
        }
        return null
    }

    fun buildEditorBody(): JsonObject = buildJsonObject {
        put("name", ruleName.trim())
        put("enabled", enabled)
        put("frequency", frequency)
        putJsonArray("weekdays") { weekdayOn.forEachIndexed { i, on -> if (on) add(i) } }
        putJsonArray("dates") { dates.forEach { add(it) } }
        put("hour", hour)
        put("minute", minute)
        putJsonArray("account_ids") { targetIds.forEach { add(it) } }
        put("step_mode", stepMode)
        put("fixed_steps", fixedSteps.toInt())
        put("random_min", randomMin.toInt())
        put("random_max", randomMax.toInt())
        putJsonObject("per_account") {
            if (stepMode == "per_account") {
                targetAccounts().forEach { a ->
                    val e = perEdits[a.id] ?: return@forEach
                    putJsonObject(a.id.toString()) {
                        put("mode", e.mode)
                        if (e.mode == "fixed") put("steps", e.steps)
                        else {
                            put("random_min", e.min)
                            put("random_max", e.max)
                        }
                    }
                }
            }
        }
    }

    /** 编辑器当前配置摘要（保存确认弹窗的提示卡文案）。 */
    fun editorSummary(): String = buildString {
        val freq = when (frequency) {
            "daily" -> "每天"
            "weekday" -> "工作日"
            "weekend" -> "周末"
            "custom_weekdays" -> {
                val labels = WEEKDAY_LABELS.split(",")
                val picked = weekdayOn.indices.filter { weekdayOn[it] }.sorted().mapNotNull { labels.getOrNull(it) }
                if (picked.isEmpty()) "自定义星期" else "每周" + picked.joinToString("、")
            }

            "date_list" -> "指定日期（${dates.size} 天）"
            else -> frequency
        }
        append(freq)
        append(" ")
        append(pad2(hour) + ":" + pad2(minute))
        append(" · ")
        append(if (targetIds.isEmpty()) "全部账号" else "${targetIds.size} 个账号")
        append(" · ")
        append(
            when (stepMode) {
                "fixed" -> "固定 ${fixedSteps.toInt()} 步"
                "random_global" -> "随机 ${randomMin.toInt()}~${randomMax.toInt()} 步"
                else -> "分账号策略"
            }
        )
    }

    fun saveRule() {
        val t = currentToken ?: run {
            onNeedLogin { openNew() }
            return
        }
        saving = true
        scope.launch {
            try {
                val body = buildEditorBody()
                if (editingId == null) Api.createRule(t, body) else Api.updateRule(t, editingId!!, body)
                saving = false
                editorOpen = false
                PlatformHooks.toast("自动化已保存")
                loadRules()
            } catch (e: ApiException) {
                saving = false
                if (e.unauthorized) onSessionExpired() else showInfo("保存失败", e.message ?: "保存失败，请稍后重试")
            } catch (e: Exception) {
                saving = false
                showInfo("网络错误", "网络异常，请检查网络")
            }
        }
    }

    /** 保存前先校验，校验通过直接保存（对勾一键保存 + Toast，已去掉确认弹窗）。 */
    fun requestSave() {
        val error = validateEditor()
        if (error != null) {
            showInfo("提示", error)
            return
        }
        saveRule()
    }

    fun buildToggleBody(rule: RuleOut, on: Boolean): JsonObject = buildJsonObject {
        put("name", rule.name)
        put("enabled", on)
        put("frequency", rule.frequency)
        putJsonArray("weekdays") { rule.weekdays.forEach { add(it) } }
        putJsonArray("dates") { rule.dates.forEach { add(it) } }
        put("hour", rule.hour)
        put("minute", rule.minute)
        putJsonArray("account_ids") { rule.accountIds.forEach { add(it) } }
        put("step_mode", rule.stepMode)
        put("fixed_steps", rule.fixedSteps)
        put("random_min", rule.randomMin)
        put("random_max", rule.randomMax)
        putJsonObject("per_account") {
            rule.perAccount.forEach { (key, entry) ->
                putJsonObject(key) {
                    put("mode", entry.mode)
                    entry.steps?.let { put("steps", it) }
                    entry.randomMin?.let { put("random_min", it) }
                    entry.randomMax?.let { put("random_max", it) }
                }
            }
        }
    }

    fun toggleRule(rule: RuleOut, on: Boolean) {
        val t = currentToken ?: return
        // 请求进行中：忽略重复点击（防抖），避免开关来回跳
        if (rule.id in switchingIds) return
        // 乐观更新：本地立即翻转，视觉不抖；失败再回滚
        switchingIds = switchingIds + rule.id
        rules = rules.map { if (it.id == rule.id) it.copy(enabled = on) else it }
        scope.launch {
            try {
                Api.updateRule(t, rule.id, buildToggleBody(rule, on))
            } catch (e: ApiException) {
                // 失败回滚到点击前状态 + 提示
                rules = rules.map { if (it.id == rule.id) it.copy(enabled = rule.enabled) else it }
                if (e.unauthorized) onSessionExpired() else onError("操作失败", e.message ?: "切换失败，请稍后重试")
            } catch (e: Exception) {
                rules = rules.map { if (it.id == rule.id) it.copy(enabled = rule.enabled) else it }
                onError("网络错误", "无法连接服务器，请检查网络后重试")
            } finally {
                switchingIds = switchingIds - rule.id
            }
        }
    }

    fun requestDelete(rule: RuleOut) {
        confirmTitle = "删除规则"
        confirmMessage = "确定删除这条自动化规则吗？"
        confirmAction = action@{
            val t = currentToken ?: return@action
            scope.launch {
                try {
                    Api.deleteRule(t, rule.id)
                    showInfo("提示", "规则已删除")
                    loadRules()
                } catch (e: ApiException) {
                    if (e.unauthorized) onSessionExpired() else showInfo("删除失败", e.message ?: "删除失败，请稍后重试")
                } catch (e: Exception) {
                    showInfo("网络错误", "无法连接服务器，请检查网络后重试")
                }
            }
        }
        confirmVisible = true
    }

    fun freqSummary(rule: RuleOut): String = when (rule.frequency) {
        "daily" -> "每天"
        "weekday" -> "工作日（周一至周五）"
        "weekend" -> "周末（周六周日）"
        "custom_weekdays" -> {
            val labels = WEEKDAY_LABELS.split(",")
            val picked = rule.weekdays.sorted().mapNotNull { labels.getOrNull(it) }
            if (picked.isEmpty()) "自定义星期" else "每周 " + picked.joinToString("、")
        }

        "date_list" -> "指定日期（${rule.dates.size} 天）"
        else -> rule.frequency
    }

    fun stepSummary(rule: RuleOut): String = when (rule.stepMode) {
        "fixed" -> "固定 ${rule.fixedSteps} 步"
        "random_global" -> "随机 ${rule.randomMin} ~ ${rule.randomMax} 步"
        else -> "分账号策略"
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 二级页开关必须无条件监听：editorOpen/recordOpen true→false（保存/返回）时也要通知 MainScreen
        // 恢复底部 Tab 栏与正常 insets——之前写在 if(editorOpen) 分支里，保存后该分支销毁、
        // onSubPageChange(false) 永不触发 → 页面卡在二级页态（无 Tab 栏、触摸被吞，「没办法动了」）
        LaunchedEffect(editorOpen, recordOpen) { onSubPageChange(editorOpen || recordOpen) }
        // 系统返回：二级页优先返回上一级（编辑器 → 列表；执行记录 → 列表），不直接退出应用
        DemuBackHandler(enabled = editorOpen || recordOpen) {
            if (editorOpen) editorOpen = false else onRecordOpenChange(false)
        }
        // 编辑器滚动状态：独立 remember（不能用 .also{} 塞 LaunchedEffect——每次重组重建收集器，
        // 滚动卡顿；且编辑器是二级页，胶囊/backdrop 不显示，不需要 ScrollTick 驱动重录）
        val editScroll = rememberScrollState()

        // ---------- 刷步记录二级页（右上角「i」进入，全部来源的历史） ----------
        if (recordOpen) {
            var logs by remember { mutableStateOf<List<LogItem>>(emptyList()) }
            var logLoading by remember { mutableStateOf(false) }
            var detailLog by remember { mutableStateOf<LogItem?>(null) }
            val t = currentToken
            LaunchedEffect(recordOpen, t) {
                if (t == null) return@LaunchedEffect
                logLoading = true
                try {
                    // 刷步记录 = 全部来源（manual 手动 / batch 统一 / shortcut 快捷指令令牌 / cron 定时）
                    val h = Api.history(t, page = 1, pageSize = 50)
                    logs = h.items
                } catch (e: ApiException) {
                    if (e.unauthorized) onSessionExpired() else if (logs.isEmpty()) onError("加载失败", e.message ?: "无法获取刷步记录")
                } catch (e: Exception) {
                    if (logs.isEmpty()) onError("网络错误", "网络异常，请检查网络")
                }
                logLoading = false
            }
            Scaffold(
                modifier = Modifier.fillMaxSize().nestedScroll(recordScroll.nestedScrollConnection),
                topBar = {
                    TopAppBar(
                        largeTitle = "刷步记录",
                        scrollBehavior = recordScroll,
                        title = "刷步记录",
                        navigationIcon = { MiuixBackButton(onClick = { onRecordOpenChange(false) }) },
                    )
                },
            ) { paddingValues ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(paddingValues)
                        .padding(16.dp),
                ) {
                    if (logLoading && logs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 60.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            InfiniteProgressIndicator(size = 20.dp, color = MiuixTheme.colorScheme.primary)
                        }
                    } else if (logs.isEmpty()) {
                        // Miuix 空态
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 80.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = MiuixIcons.Info,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.3f),
                                    modifier = Modifier.size(48.dp),
                                )
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = "暂无刷步记录",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "App 刷步、快捷指令、定时任务的结果都会显示在这里",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.3f),
                                )
                            }
                        }
                    } else {
                        logs.forEach { log ->
                            // 执行记录卡片：中性卡（不再整卡蓝/红背景）+ 左侧 4dp 彩色状态条 + 可点开详情
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                                    .clickable { detailLog = log },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min)
                                        .padding(start = 0.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    // 彩色状态条：成功 primary / 失败 error（InstallerX 状态条风格）
                                    Box(
                                        modifier = Modifier
                                            .width(4.dp)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                                            .background(
                                                if (log.success) MiuixTheme.colorScheme.primary
                                                else MiuixTheme.colorScheme.error,
                                            ),
                                    )
                                    Spacer(Modifier.width(14.dp))
                                    Icon(
                                        imageVector = if (log.success) MiuixIcons.Ok else MiuixIcons.Close,
                                        contentDescription = null,
                                        tint = if (log.success) MiuixTheme.colorScheme.primary
                                        else MiuixTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        // 规则名优先（cron 快照），无规则名回落账号名
                                        Text(
                                            text = log.ruleName?.takeIf { it.isNotBlank() }
                                                ?: log.accountLabel ?: "账号",
                                            style = MiuixTheme.textStyles.body1,
                                            color = MiuixTheme.colorScheme.onBackground,
                                        )
                                        Text(
                                            text = buildString {
                                                append(sourceLabel(log.source))
                                                append(" · 已同步 ${log.steps} 步")
                                                if (!log.success && log.message.isNotBlank()) append(" · ${shortFailReason(log.message)}")
                                            },
                                            style = MiuixTheme.textStyles.body2,
                                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = formatLogTime(log.createdAt),
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        imageVector = MiuixIcons.ChevronForward,
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.3f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                    // 执行记录详情弹窗：点卡片弹出（规则名 + 完整执行时间 + 账号 + 步数 + 失败原因全文）
                    detailLog?.let { lg ->
                        OverlayBottomSheet(
                            show = true,
                            onDismissRequest = { detailLog = null },
                        ) {
                            MiuixResultContent(
                                icon = if (lg.success) MiuixIcons.Ok else MiuixIcons.Close,
                                title = "执行详情",
                                subtitle = "规则执行结果",
                                confirmText = "完成",
                                onConfirm = { detailLog = null },
                            ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                DetailRow("状态", if (lg.success) "成功" else "失败")
                                DetailRow("来源", sourceLabel(lg.source))
                                if (lg.ruleName?.isNotBlank() == true) DetailRow("执行规则", lg.ruleName ?: "-")
                                DetailRow("账号", lg.accountLabel ?: "-")
                                DetailRow("同步步数", "${lg.steps} 步")
                                DetailRow(
                                    "执行时间",
                                    lg.createdAt?.replace("T", " ")?.take(19) ?: "-",
                                )
                                if (!lg.success && lg.message.isNotBlank()) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = "失败原因：${lg.message}",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.error,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                                                    }
                        }
                    }
                }
            }
            return@Box
        }

        if (editorOpen) {
            // 二级页打开：通知 MainScreen 隐藏底部 Tab 与顶栏（用户统一改造要求）
            Scaffold(
                modifier = Modifier.fillMaxSize().nestedScroll(editorScroll.nestedScrollConnection),
                topBar = {
                    TopAppBar(
                        largeTitle = "编辑自动化",
                        scrollBehavior = editorScroll,
                        title = "编辑自动化",
                        navigationIcon = { MiuixBackButton(onClick = { editorOpen = false }) },
                        actions = {
                            // 新版小米对勾样式保存按钮（一点保存）
                            IconButton(onClick = { requestSave() }) {
                                Icon(
                                    imageVector = MiuixIcons.Ok,
                                    contentDescription = "保存",
                                    tint = MiuixTheme.colorScheme.primary,
                                )
                            }
                        },
                    )
                },
            ) { paddingValues ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        // 编辑器二级页：胶囊/backdrop 不显示，滚动不驱动 ScrollTick（每像素全局重绘会卡死滚动）
                        .verticalScroll(editScroll)
                        .padding(paddingValues)
                        .padding(horizontal = 16.dp),
                ) {
                    // 规则名：学小米自动化的「名称 + 条件 + 动作」结构，第一行先命名
                    Card(modifier = Modifier.fillMaxWidth()) {
                        TextField(
                            value = ruleName,
                            onValueChange = { ruleName = it.take(30) },
                            label = "规则名（可选，如：睡前刷步）",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(16.dp))

                    Card(modifier = Modifier.fillMaxWidth()) {
                        SwitchPreference(
                            checked = enabled,
                            onCheckedChange = { enabled = it },
                            title = "启用规则",
                        )
                    }
                    Spacer(Modifier.height(16.dp))

                    // 触发条件：什么时候执行（学米家场景「条件」段）
                    GroupTitle("触发条件")
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            RadioButtonPreference(
                                title = "每天",
                                selected = frequency == "daily",
                                onClick = { frequency = "daily" },
                            )
                            RadioButtonPreference(
                                title = "工作日（周一至周五）",
                                selected = frequency == "weekday",
                                onClick = { frequency = "weekday" },
                            )
                            RadioButtonPreference(
                                title = "周末（周六周日）",
                                selected = frequency == "weekend",
                                onClick = { frequency = "weekend" },
                            )
                            RadioButtonPreference(
                                title = "自定义星期",
                                selected = frequency == "custom_weekdays",
                                onClick = { frequency = "custom_weekdays" },
                            )
                            RadioButtonPreference(
                                title = "指定日期",
                                selected = frequency == "date_list",
                                onClick = { frequency = "date_list" },
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    if (frequency == "custom_weekdays") {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                WEEKDAY_LABELS.split(",").forEachIndexed { index, label ->
                                    CheckboxPreference(
                                        title = label,
                                        checked = weekdayOn[index],
                                        onCheckedChange = { weekdayOn[index] = it },
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    if (frequency == "date_list") {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextField(
                                        value = dateInput,
                                        onValueChange = { dateInput = it.take(10) },
                                        label = "日期（YYYY-MM-DD）",
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Button(
                                        onClick = {
                                            if (!DATE_RE.matches(dateInput.trim())) {
                                                showInfo("提示", "日期格式不正确，应为 YYYY-MM-DD")
                                                return@Button
                                            }
                                            val d = dateInput.trim()
                                            if (d in dates) {
                                                showInfo("提示", "该日期已添加")
                                                return@Button
                                            }
                                            dates.add(d)
                                            dateInput = ""
                                        },
                                        colors = ButtonDefaults.buttonColors(),
                                    ) { Text(text = "添加") }
                                }
                                Spacer(Modifier.height(10.dp))
                                dates.forEach { d ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(text = d, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                        IconButton(onClick = { dates.remove(d) }) {
                                            Icon(imageVector = MiuixIcons.Close, contentDescription = "移除")
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(text = "执行时间", fontSize = 14.sp)
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NumberPicker(
                                    value = hour,
                                    onValueChange = { hour = it },
                                    range = 0..23,
                                    label = { it.toString().padStart(2, '0') },
                                    wrapAround = true,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(text = ":", fontSize = 20.sp, modifier = Modifier.padding(horizontal = 4.dp))
                                NumberPicker(
                                    value = minute,
                                    onValueChange = { minute = it },
                                    range = 0..59,
                                    label = { it.toString().padStart(2, '0') },
                                    wrapAround = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    // 执行动作：对哪些账号做什么（学米家场景「动作」段）
                    GroupTitle("执行动作")
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(
                                text = "目标账号（不勾选 = 全部账号）",
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                            if (accounts.isEmpty()) {
                                Text(
                                    text = "暂无账号，可先在刷步页添加",
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            } else {
                                accounts.forEach { a ->
                                    CheckboxPreference(
                                        title = a.account,
                                        checked = a.id in targetIds,
                                        onCheckedChange = { on ->
                                            if (on) targetIds.add(a.id) else targetIds.remove(a.id)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            RadioButtonPreference(
                                title = "全局固定步数",
                                selected = stepMode == "fixed",
                                onClick = { stepMode = "fixed" },
                            )
                            RadioButtonPreference(
                                title = "全局随机步数",
                                selected = stepMode == "random_global",
                                onClick = { stepMode = "random_global" },
                            )
                            RadioButtonPreference(
                                title = "分账号策略",
                                selected = stepMode == "per_account",
                                onClick = { stepMode = "per_account" },
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    when (stepMode) {
                        "fixed" -> Card(modifier = Modifier.fillMaxWidth()) {
                            SliderPreference(
                                value = fixedSteps,
                                onValueChange = { fixedSteps = it },
                                title = "固定步数",
                                valueText = fixedSteps.toInt().toString(),
                                valueRange = 1000f..98800f,
                                steps = 977,
                            )
                        }

                        "random_global" -> Card(modifier = Modifier.fillMaxWidth()) {
                            SliderPreference(
                                value = randomMin,
                                onValueChange = { randomMin = it },
                                title = "随机步数下限",
                                valueText = randomMin.toInt().toString(),
                                valueRange = 1000f..98800f,
                                steps = 977,
                            )
                            SliderPreference(
                                value = randomMax,
                                onValueChange = { randomMax = it },
                                title = "随机步数上限",
                                valueText = randomMax.toInt().toString(),
                                valueRange = 1000f..98800f,
                                steps = 977,
                            )
                        }

                        else -> targetAccounts().forEach { a ->
                            val edit = perEdits[a.id] ?: PerAccountEdit(min = a.randomMin, max = a.randomMax)
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                    Text(
                                        text = a.account,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                    RadioButtonPreference(
                                        title = "固定",
                                        selected = edit.mode == "fixed",
                                        onClick = { perEdits[a.id] = edit.copy(mode = "fixed") },
                                    )
                                    RadioButtonPreference(
                                        title = "随机",
                                        selected = edit.mode == "random",
                                        onClick = { perEdits[a.id] = edit.copy(mode = "random") },
                                    )
                                    if (edit.mode == "fixed") {
                                        SliderPreference(
                                            value = edit.steps.toFloat(),
                                            onValueChange = { perEdits[a.id] = edit.copy(steps = it.toInt()) },
                                            title = "固定步数",
                                            valueText = edit.steps.toString(),
                                            valueRange = 1000f..98800f,
                                            steps = 977,
                                        )
                                    } else {
                                        SliderPreference(
                                            value = edit.min.toFloat(),
                                            onValueChange = { perEdits[a.id] = edit.copy(min = it.toInt()) },
                                            title = "随机下限",
                                            valueText = edit.min.toString(),
                                            valueRange = 1000f..98800f,
                                            steps = 977,
                                        )
                                        SliderPreference(
                                            value = edit.max.toFloat(),
                                            onValueChange = { perEdits[a.id] = edit.copy(max = it.toInt()) },
                                            title = "随机上限",
                                            valueText = edit.max.toString(),
                                            valueRange = 1000f..98800f,
                                            steps = 977,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                    Spacer(Modifier.height(if (barStyle != 0) 96.dp else 0.dp))
                }
            }
        } else {
            // 规则列表滚动状态：顶层 remember + LaunchedEffect（非二级页，backdrop 需要 tick 驱动重录）
            val listScroll = rememberScrollState()
            LaunchedEffect(listScroll) {
                androidx.compose.runtime.snapshotFlow { listScroll.value }.collect { ScrollTick.value++ }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(listScroll)
                    .padding(16.dp),
            ) {
                // 页面大标题已移到 MainScreen 的 Miuix TopAppBar（largeTitle），见 StepTab 同款注释。
                GroupTitle("自动化规则")

                if (rules.isEmpty()) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(text = "暂无自动化规则，请点击右下角加号新建", fontSize = 14.sp)
                        }
                    }
                } else {
                    rules.forEach { rule ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = { openEdit(rule) },
                                    onLongClick = { requestDelete(rule) },
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(imageVector = MiuixIcons.Timer, contentDescription = null)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rule.name.ifBlank { "${freqSummary(rule)}  ${pad2(rule.hour) + ":" + pad2(rule.minute)}" },
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = buildString {
                                            if (rule.name.isNotBlank()) {
                                                append("${freqSummary(rule)}  ${pad2(rule.hour) + ":" + pad2(rule.minute)} · ")
                                            }
                                            append(if (rule.accountIds.isEmpty()) "全部账号" else "${rule.accountIds.size} 个账号")
                                            append(" · ${stepSummary(rule)}")
                                        },
                                        fontSize = 12.sp,
                                    )
                                }
                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { toggleRule(rule, it) },
                                    // 请求进行中禁用该行，防止重复点击来回跳
                                    enabled = rule.id !in switchingIds,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
                Spacer(Modifier.height(if (barStyle != 0) 96.dp else 0.dp))
            }

            // 右下角加号：抬到悬浮底栏之上，不贴边（未登录时先弹登录，登录后自动继续新建）
            DemuFab(
                barStyle = barStyle,
                imageVector = MiuixIcons.Add,
                contentDescription = "新建规则",
                onClick = {
                    if (token == null) onNeedLogin { openNew() } else openNew()
                },
            )
        }

        // 保存自动化规则：点对勾直接保存 + Toast 轻提示（用户要求去掉确认弹窗，太鸡肋）
        // （原 OverlayBottomSheet 确认弹窗已按用户要求移除：直接保存，Toast 提示「自动化已保存」）
    }

    // 保存中全屏加载（居中 64dp 大转圈，用户要求覆盖全屏）
    FullScreenLoading(show = saving)

    InfoDialog(
        title = infoTitle,
        message = infoMessage,
        show = infoVisible,
        onDismiss = { infoVisible = false },
    )
    ConfirmDialog(
        title = confirmTitle,
        message = confirmMessage,
        confirmText = "删除",
        cancelText = "取消",
        show = confirmVisible,
        onDismiss = { confirmVisible = false },
        onConfirm = { confirmAction?.invoke() },
    )
}

/** 两位补零（替代 String.format，APK 与网页共用） */
private fun pad2(v: Int): String = if (v < 10) "0$v" else "$v"

/** ISO 时间 → "MM-dd HH:mm"（不依赖 java.time，网页端同样可用） */
private fun formatLogTime(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return try {
        // 形如 2026-11-13T10:26:56.123456+08:00 / 2026-11-13T10:26:56Z
        val date = iso.substring(5, 10)          // MM-dd
        val time = iso.substring(11, 16)         // HH:mm
        "$date $time"
    } catch (e: Exception) {
        iso.take(16)
    }
}

/** 失败原因精简（用户要求：别废话，直接「账号或密码错误，刷步失败」级别） */
private fun shortFailReason(msg: String?): String {
    val m = msg ?: return "刷步失败，请稍后重试"
    return when {
        m.contains("401") || m.contains("accessToken") || m.contains("token") ->
            "账号或密码错误，刷步失败"
        m.isBlank() -> "刷步失败，请稍后重试"
        else -> m
    }
}

/** 执行详情行：标题左、值右（Miuix 原生文字） */
@Composable
private fun DetailRow(title: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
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
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}
