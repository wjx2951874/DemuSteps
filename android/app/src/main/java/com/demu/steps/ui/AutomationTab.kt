package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.steps.api.AccountOut
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import com.demu.steps.api.LogItem
import com.demu.steps.api.RuleOut
import com.demu.steps.api.RuleSlot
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
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.IntOffset
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.preference.OverlaySpinnerPreference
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
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.CheckboxDefaults
import top.yukonga.miuix.kmp.basic.CheckboxColors
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

private const val WEEKDAY_LABELS = "周一,周二,周三,周四,周五,周六,周日"
private val DATE_RE = Regex("""^\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])$""")


/** 刷步来源中文标签：手动 / 统一 / 快捷指令令牌 / 定时任务 */
internal fun sourceLabel(source: String?): String = when (source) {
    "batch" -> "全部刷步"
    "shortcut" -> "快捷指令"
    "cron" -> "自动化任务"
    "web" -> "网页刷步"
    else -> "App 刷步"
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

    onRecordOpenChange: (Boolean) -> Unit = {},
) {
    // 直接从本地缓存起渲染：切 Tab 重建时不会先空一帧再填（省掉一次可见的「闪空」）
    var rules by remember {
        mutableStateOf(
            Store.rulesCache?.let { c ->
                runCatching { cacheJson.decodeFromString(ListSerializer(RuleOut.serializer()), c) }.getOrNull()
            } ?: emptyList()
        )
    }
    var accounts by remember {
        mutableStateOf(
            Store.accountsCache?.let { c ->
                runCatching { cacheJson.decodeFromString(ListSerializer(AccountOut.serializer()), c) }.getOrNull()
            } ?: emptyList()
        )
    }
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
    // 多时段 / 随机窗口 / 分段 / 重试 / 错峰 / 跳过已刷 / 每 N 天 / 每月
    val slots = remember { mutableStateListOf<RuleSlot>() }
    var slotWindow by remember { mutableIntStateOf(0) }
    var slotStages by remember { mutableIntStateOf(1) }
    var slotGap by remember { mutableIntStateOf(5) }
    var retryCount by remember { mutableIntStateOf(0) }
    var retryGap by remember { mutableIntStateOf(10) }
    // 时段编辑弹窗：列表里只显示文本，点开弹窗才编辑，彻底避免滑动时误触输入框
    var editSlotIndex by remember { mutableIntStateOf(-1) }
    var editSlotTime by remember { mutableStateOf("") }
    var editSlotSteps by remember { mutableStateOf("") }
    var stagger by remember { mutableIntStateOf(0) }
    var skipDone by remember { mutableStateOf(false) }
    var everyN by remember { mutableIntStateOf(2) }
    var anchorDate by remember { mutableStateOf("") }
    var monthlyText by remember { mutableStateOf("") }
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
        slots.clear()
        slots.add(RuleSlot(t = "22:00"))
        slotWindow = 0
        slotStages = 1
        slotGap = 5
        retryCount = 0
        retryGap = 10
        stagger = 0
        skipDone = false
        everyN = 2
        anchorDate = java.time.LocalDate.now().toString()
        monthlyText = ""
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
        slots.clear()
        val loadedSlots = rule.slots.ifEmpty { listOf(RuleSlot(t = "%02d:%02d".format(rule.hour, rule.minute))) }
        slots.addAll(loadedSlots)
        slotWindow = loadedSlots.first().window
        slotStages = loadedSlots.first().stages
        slotGap = loadedSlots.first().gap
        retryCount = rule.retryCount
        retryGap = rule.retryGap
        stagger = rule.staggerSeconds
        skipDone = rule.skipDone
        everyN = rule.everyNDays
        anchorDate = rule.anchorDate ?: java.time.LocalDate.now().toString()
        monthlyText = rule.monthlyDays.joinToString(",")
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
        if (frequency == "every_n_days" && !DATE_RE.matches(anchorDate.trim())) return "每 N 天的起始日期格式应为 YYYY-MM-DD"
        if (frequency == "monthly" && monthlyText.split(",").mapNotNull { it.trim().toIntOrNull() }.none { it in 1..31 }) return "请填写每月执行的日期（1~31）"
        if (slots.isEmpty()) return "请至少添加一个执行时段"
        val slotTimeRe = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")
        if (slots.any { !slotTimeRe.matches(it.t.trim()) }) return "时段格式应为 HH:MM"
        if (slots.map { it.t.trim() }.toSet().size != slots.size) return "时段不能重复"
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
        val firstT = slots.firstOrNull()?.t?.trim() ?: "22:00"
        val firstParts = firstT.split(":")
        put("hour", firstParts.getOrNull(0)?.toIntOrNull() ?: 22)
        put("minute", firstParts.getOrNull(1)?.toIntOrNull() ?: 0)
        putJsonArray("account_ids") { targetIds.forEach { add(it) } }
        put("step_mode", stepMode)
        put("fixed_steps", fixedSteps.toInt())
        put("random_min", randomMin.toInt())
        put("random_max", randomMax.toInt())
        putJsonArray("slots") {
            slots.forEach { sl ->
                add(buildJsonObject {
                    put("t", sl.t.trim())
                    put("window", slotWindow)
                    put("stages", slotStages)
                    put("gap", slotGap)
                    // 每时段可单独定目标步数（0 = 跟随规则全局策略），实现「8点1000步、9点2000步」这种递进
                    put("steps", sl.steps)
                })
            }
        }
        put("retry_count", retryCount)
        put("retry_gap", retryGap)
        put("stagger_seconds", stagger)
        put("skip_done", skipDone)
        put("every_n_days", everyN)
        if (anchorDate.isNotBlank()) put("anchor_date", anchorDate.trim())
        putJsonArray("monthly_days") {
            monthlyText.split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..31 }.distinct().sorted().forEach { add(it) }
        }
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
            "every_n_days" -> "每 $everyN 天"
            "monthly" -> "每月 ${monthlyText.split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..31 }.joinToString("、")} 号"
            else -> frequency
        }
        append(freq)
        append(" ")
        append(slots.joinToString(" / ") { it.t.trim() })
        if (slotWindow > 0) append("（±$slotWindow 分）")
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
                if (e.unauthorized) onSessionExpired() else PlatformHooks.toast("保存失败：${(e.message ?: "请稍后重试").take(24)}")
            } catch (e: Exception) {
                saving = false
                PlatformHooks.toast("保存失败：网络异常")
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
        putJsonArray("slots") {
            slots.forEach { sl ->
                add(buildJsonObject {
                    put("t", sl.t.trim())
                    put("window", slotWindow)
                    put("stages", slotStages)
                    put("gap", slotGap)
                    // 每时段可单独定目标步数（0 = 跟随规则全局策略），实现「8点1000步、9点2000步」这种递进
                    put("steps", sl.steps)
                })
            }
        }
        put("retry_count", retryCount)
        put("retry_gap", retryGap)
        put("stagger_seconds", stagger)
        put("skip_done", skipDone)
        put("every_n_days", everyN)
        if (anchorDate.isNotBlank()) put("anchor_date", anchorDate.trim())
        putJsonArray("monthly_days") {
            monthlyText.split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..31 }.distinct().sorted().forEach { add(it) }
        }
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

    // 规则卡长按菜单（Miuix OverlayListPopup，锚在长按位置）
    var delMenuRule by remember { mutableStateOf<RuleOut?>(null) }
    var delMenuOpen by remember { mutableStateOf(false) }
    var delMenuPos by remember { mutableStateOf(Offset.Zero) }

    fun requestDelete(rule: RuleOut) {
        confirmTitle = "删除规则"
        confirmMessage = "「${rule.name.ifBlank { "未命名规则" }}」删除后将不再执行，且无法恢复。"
        confirmAction = action@{
            val t = currentToken ?: return@action
            scope.launch {
                try {
                    Api.deleteRule(t, rule.id)
                    PlatformHooks.toast("规则已删除")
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
        "every_n_days" -> "每 ${rule.everyNDays} 天"
        "monthly" -> "每月 ${rule.monthlyDays.joinToString("、")} 号"
        else -> rule.frequency
    }

    fun slotSummary(rule: RuleOut): String {
        val list = rule.slots.ifEmpty { listOf(RuleSlot(t = pad2(rule.hour) + ":" + pad2(rule.minute))) }
        val base = list.joinToString(" / ") { it.t }
        val win = list.firstOrNull()?.window ?: 0
        return if (win > 0) "$base（±$win 分）" else base
    }

    fun extraSummary(rule: RuleOut): String = buildString {
        if (rule.retryCount > 0) append("失败重试 ${rule.retryCount} 次 · ")
        if (rule.staggerSeconds > 0) append("错峰 ${rule.staggerSeconds}s · ")
        if (rule.skipDone) append("已刷跳过 · ")
        val st = rule.slots.firstOrNull()?.stages ?: 1
        if (st > 1) append("每时段分 $st 次 · ")
    }.trimEnd(' ', '·')

    fun stepSummary(rule: RuleOut): String = when (rule.stepMode) {
        "fixed" -> "固定 ${rule.fixedSteps} 步"
        "random_global" -> "随机 ${rule.randomMin} ~ ${rule.randomMax} 步"
        else -> "分账号策略"
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 二级页开关必须无条件监听：editorOpen true→false（保存/返回）时也要通知 MainScreen
        // 恢复底部 Tab 栏与正常 insets——之前写在 if(editorOpen) 分支里，保存后该分支销毁、
        // onSubPageChange(false) 永不触发 → 页面卡在二级页态（无 Tab 栏、触摸被吞，「没办法动了」）
        // 二级页走独立窗口：主界面顶栏/底栏不再隐藏（隐藏即重排，就是退出二级页时闪一下的来源）
        LaunchedEffect(editorOpen) { onSubPageChange(editorOpen) }
        // 系统返回：二级页优先返回上一级（编辑器 → 列表；执行记录 → 列表），不直接退出应用
        DemuBackHandler(enabled = editorOpen) { editorOpen = false }
        // 编辑器滚动状态：独立 remember（不能用 .also{} 塞 LaunchedEffect——每次重组重建收集器，
        // 滚动卡顿；且编辑器是二级页，胶囊/backdrop 不显示，不需要 ScrollTick 驱动重录）
        val editScroll = rememberScrollState()

        // ---------- 刷步记录二级页（右上角「i」进入，全部来源的历史） ----------

        if (editorOpen) {
            // 独立窗口承载二级页：主界面不用隐藏顶栏/底栏，退出时不会整页重排
            SubPageWindow(show = true, onDismiss = { if (!saving) editorOpen = false }) {
            Scaffold(
                containerColor = MiuixTheme.colorScheme.surface,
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
                                    modifier = Modifier.size(24.dp),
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
                        .imePadding()
                        .verticalScroll(editScroll)
                        .padding(paddingValues)
                        .padding(horizontal = 16.dp),
                ) {
                    // 大标题与第一张卡之间留白。
                    // 原因：Miuix 的 largeTitle 顶栏把自己的高度算进 Scaffold 的 padding，但
                    // 那份 padding 只到标题文字底边，标题下面几乎不留空 —— 内容会紧贴大标题。
                    // 这里显式补 20dp，是一级页那种「大标题 → 分组卡」的观感距离。
                    Spacer(Modifier.height(20.dp))
                    // 名称与开关同一张卡：小米自动化就是「名称」行 + 「启用」行的紧凑结构
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                // label 初始在框内，聚焦/有内容时上浮
                                TextField(
                                    value = ruleName,
                                    onValueChange = { ruleName = it.take(30) },
                                    label = "规则名",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            ItemDivider()
                            SwitchPreference(
                                checked = enabled,
                                onCheckedChange = { enabled = it },
                                title = "启用规则",
                            )
                        }
                    }
                    // 启用规则 → 触发条件收紧：GroupTitle 自带 16dp 上边距，这里只留 4dp
                    Spacer(Modifier.height(4.dp))

                    // 触发条件：什么时候执行（学米家场景「条件」段）
                    // 7 选 1 改成一条下拉，和设置页外观选择同款，不再铺 7 行单选
                    GroupTitle("触发条件")
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            val freqOptions = listOf(
                                "daily" to "每天",
                                "weekday" to "工作日（周一至周五）",
                                "weekend" to "周末（周六周日）",
                                "custom_weekdays" to "自定义星期",
                                "date_list" to "指定日期",
                                "every_n_days" to "每 N 天",
                                "monthly" to "每月指定几天",
                            )
                            val freqIndex = freqOptions.indexOfFirst { it.first == frequency }.coerceAtLeast(0)
                            OverlaySpinnerPreference(
                                title = "执行频率",
                                // 单行选择卡压矮：默认 InsideMargin 上下各 12dp 把整行撑到 48dp，
                                // 一屏里全是这种「胖条」，观感松散。收到 6dp → 行高约 40dp。
                                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                items = freqOptions.mapIndexed { i, o ->
                                    DropdownItem(
                                        text = o.second,
                                        selected = i == freqIndex,
                                        onClick = { frequency = o.first },
                                    )
                                },
                                selectedIndex = freqIndex,
                                onSelectedIndexChange = { i -> frequency = freqOptions[i].first },
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    if (frequency == "custom_weekdays") {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                WEEKDAY_LABELS.split(",").forEachIndexed { index, label ->
                                    CheckRow(
                                        label = label,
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

                    if (frequency == "every_n_days") {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(text = "每几天执行一次", fontSize = 14.sp)
                                Spacer(Modifier.height(8.dp))
                                IntegerSpinner(
                                    title = "执行间隔",
                                    selected = everyN,
                                    options = (1..30).toList(),
                                    label = { "每 $it 天" },
                                    onSelect = { everyN = it },
                                )
                                Spacer(Modifier.height(12.dp))
                                TextField(
                                    value = anchorDate,
                                    onValueChange = { anchorDate = it.take(10) },
                                    label = "起始日期（YYYY-MM-DD，从这天起算）",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    if (frequency == "monthly") {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                TextField(
                                    value = monthlyText,
                                    onValueChange = { monthlyText = it.take(40) },
                                    label = "每月几号（逗号分隔，如 1,15,28）",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(text = "执行时段", fontSize = 14.sp)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "时段 = 当天的触发时刻（时:分），到点自动刷一次；每个时段当天只执行一次",
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                            )
                            Spacer(Modifier.height(10.dp))
                            slots.forEachIndexed { index, sl ->
                                // 时段不再用滚轮：滚轮和页面滚动抢手势，滑动列表时特别容易误改。
                                // 改成可直接输入的「时:分」框，不打字就不会动。
                                // 列表里不放输入框：滑动列表时手指压在输入框上极易误触发键盘/改值。
                                // 这里只显示文本，点一下开弹窗编辑（时间 + 该时段目标步数）。
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            editSlotIndex = index
                                            editSlotTime = sl.t
                                            editSlotSteps = if (sl.steps > 0) sl.steps.toString() else ""
                                        }
                                        .padding(vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "时段 ${index + 1}",
                                        fontSize = 13.sp,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Text(text = sl.t, fontSize = 15.sp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = if (sl.steps > 0) "${sl.steps} 步" else "跟随规则",
                                        fontSize = 12.sp,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                    )
                                    if (slots.size > 1) {
                                        IconButton(onClick = { slots.removeAt(index) }) {
                                            Icon(imageVector = MiuixIcons.Close, contentDescription = "移除时段")
                                        }
                                    } else {
                                        Spacer(Modifier.width(48.dp))
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Button(
                                    onClick = {
                                        val lastParts = slots.lastOrNull()?.t?.split(":")
                                        val lastH = lastParts?.getOrNull(0)?.toIntOrNull() ?: 21
                                        val lastM = lastParts?.getOrNull(1)?.toIntOrNull() ?: 0
                                        val nextH = (lastH + 1) % 24
                                        if (slots.any { it.t.trim() == "${pad2(nextH)}:${pad2(lastM)}" }) {
                                            showInfo("提示", "该时段已存在，请直接改时间")
                                            return@Button
                                        }
                                        slots.add(RuleSlot(t = "${pad2(nextH)}:${pad2(lastM)}"))
                                    },
                                    colors = ButtonDefaults.buttonColors(),
                                ) { Text(text = "添加时段", fontSize = 13.sp) }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = "共 ${slots.size} 个时段",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    // 执行细节：与「触发条件 / 执行选项」同级的分组，不再塞成卡内一行标题
                    GroupTitle("执行细节")
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            IntegerSpinner(
                                title = "随机延迟",
                                selected = slotWindow,
                                options = listOf(0, 1, 2, 3, 5, 10, 15, 20, 30, 45, 60, 90, 120),
                                label = { if (it == 0) "不延迟" else "±$it 分钟" },
                                onSelect = { slotWindow = it },
                            )
                            ItemDivider()
                            IntegerSpinner(
                                title = "分段提交",
                                selected = slotStages,
                                options = listOf(1, 2, 3),
                                label = { if (it == 1) "一次提交" else "分 $it 次" },
                                onSelect = { slotStages = it },
                            )
                            if (slotStages > 1) {
                                ItemDivider()
                                IntegerSpinner(
                                    title = "分段间隔",
                                    selected = slotGap,
                                    options = (1..10).toList(),
                                    label = { "$it 分钟" },
                                    onSelect = { slotGap = it },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    GroupTitle("执行选项")
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            SwitchPreference(
                                checked = skipDone,
                                onCheckedChange = { skipDone = it },
                                title = "当天已刷过则跳过",
                            )
                            ItemDivider()
                            IntegerSpinner(
                                title = "失败重试",
                                selected = retryCount,
                                options = listOf(0, 1, 2, 3),
                                label = { if (it == 0) "不重试" else "重试 $it 次" },
                                onSelect = { retryCount = it },
                            )
                            if (retryCount > 0) {
                                ItemDivider()
                                IntegerSpinner(
                                    title = "重试间隔",
                                    selected = retryGap,
                                    options = listOf(5, 10, 15, 20, 30, 45, 60),
                                    label = { "$it 分钟" },
                                    onSelect = { retryGap = it },
                                )
                            }
                            ItemDivider()
                            IntegerSpinner(
                                title = "多账号错峰",
                                selected = stagger,
                                options = listOf(0, 5, 10, 15, 20, 30, 45, 60),
                                label = { if (it == 0) "同时执行" else "每个账号间隔 ${it}s" },
                                onSelect = { stagger = it },
                            )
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
                                    CheckRow(
                                        label = accountLabel(a),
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
                        // 三个对号单选改成一条下拉选择框，与其它选择项同一套观感
                        val modeOptions = listOf(
                            "fixed" to "全局固定步数",
                            "random_global" to "全局随机步数",
                            "per_account" to "分账号策略",
                        )
                        val modeIndex = modeOptions.indexOfFirst { it.first == stepMode }.coerceAtLeast(0)
                        OverlaySpinnerPreference(
                            title = "步数策略",
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            items = modeOptions.mapIndexed { i, o ->
                                DropdownItem(
                                    text = o.second,
                                    selected = i == modeIndex,
                                    onClick = { stepMode = o.first },
                                )
                            },
                            selectedIndex = modeIndex,
                            onSelectedIndexChange = { i -> stepMode = modeOptions[i].first },
                        )
                    }
                    Spacer(Modifier.height(16.dp))

                    when (stepMode) {
                        "fixed" -> Card(modifier = Modifier.fillMaxWidth()) {
                            StepNumberField("固定步数", fixedSteps.toInt()) { fixedSteps = it.toFloat() }
                        }

                        "random_global" -> Card(modifier = Modifier.fillMaxWidth()) {
                            StepNumberField("随机步数下限", randomMin.toInt()) { randomMin = it.toFloat() }
                            ItemDivider()
                            StepNumberField("随机步数上限", randomMax.toInt()) { randomMax = it.toFloat() }
                        }

                        else -> targetAccounts().forEach { a ->
                            val edit = perEdits[a.id] ?: PerAccountEdit(min = a.randomMin, max = a.randomMax)
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column {
                                    Text(
                                        text = accountLabel(a),
                                        fontSize = 13.sp,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                    OverlaySpinnerPreference(
                                        title = "步数模式",
                                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                        items = listOf(
                                            DropdownItem(
                                                text = "固定",
                                                selected = edit.mode == "fixed",
                                                onClick = { perEdits[a.id] = edit.copy(mode = "fixed") },
                                            ),
                                            DropdownItem(
                                                text = "随机",
                                                selected = edit.mode == "random",
                                                onClick = { perEdits[a.id] = edit.copy(mode = "random") },
                                            ),
                                        ),
                                        selectedIndex = if (edit.mode == "fixed") 0 else 1,
                                        onSelectedIndexChange = { i ->
                                            perEdits[a.id] = edit.copy(mode = if (i == 0) "fixed" else "random")
                                        },
                                    )
                                    if (edit.mode == "fixed") {
                                        StepNumberField("固定步数", edit.steps) {
                                            perEdits[a.id] = edit.copy(steps = it)
                                        }
                                    } else {
                                        StepNumberField("随机下限", edit.min) {
                                            perEdits[a.id] = edit.copy(min = it)
                                        }
                                        ItemDivider()
                                        StepNumberField("随机上限", edit.max) {
                                            perEdits[a.id] = edit.copy(max = it)
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                    Spacer(Modifier.height(if (barStyle != 0) 96.dp else 0.dp))
                }
            }
            }
        } else {
            // 规则列表滚动状态：顶层 remember + LaunchedEffect（非二级页，backdrop 需要 tick 驱动重录）
            // 仅液态模式才收集滚动：固定/悬浮模式无 backdrop，无条件重录只会白掉帧
            val listScroll = rememberScrollState()
            LaunchedEffect(listScroll, barStyle) {
                if (barStyle != 2) return@LaunchedEffect
                androidx.compose.runtime.snapshotFlow { listScroll.value }.collect { ScrollTick.value++ }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(listScroll)
                    .padding(16.dp),
            ) {
                // 页面大标题已移到 MainScreen 的 Miuix TopAppBar（largeTitle），见 StepTab 同款注释。
                GroupTitle("自动化规则")

                if (rules.isEmpty()) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            if (token == null) {
                                Text(
                                    text = "登录 Demu 账户后即可创建自动化任务",
                                    fontSize = 14.sp,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = { onNeedLogin { } },
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                    minWidth = 0.dp,
                                    insideMargin = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                                ) {
                                    Text("登录 / 注册", fontSize = 14.sp, lineHeight = 18.sp)
                                }
                            } else {
                                Text(text = "暂无自动化规则，请点击右下角加号新建", fontSize = 14.sp)
                            }
                        }
                    }
                } else {
                    // 概览条：一行给结论（在跑几条 / 共几条）
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (rules.any { it.enabled }) MiuixTheme.colorScheme.primary
                                        else MiuixTheme.colorScheme.onBackground.copy(alpha = 0.25f)
                                    ),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "运行中 ${rules.count { it.enabled }} 条 · 共 ${rules.size} 条",
                                fontSize = 15.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    rules.sortedByDescending { it.enabled }.forEach { rule ->
                        Box {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(rule.id) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            if (ev.type == PointerEventType.Press) {
                                                delMenuPos = ev.changes.first().position
                                            }
                                        }
                                    }
                                }
                                .combinedClickable(
                                    onClick = { openEdit(rule) },
                                    onLongClick = {
                                        delMenuRule = rule
                                        delMenuOpen = true
                                    },
                                ),
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (rule.enabled) MiuixTheme.colorScheme.primary
                                                else MiuixTheme.colorScheme.onBackground.copy(alpha = 0.25f)
                                            ),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = rule.name.ifBlank { freqSummary(rule) },
                                            fontSize = 16.sp,
                                            maxLines = 1,
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = "${freqSummary(rule)} · ${slotSummary(rule)}",
                                            fontSize = 12.sp,
                                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                        )
                                    }
                                    Switch(
                                        checked = rule.enabled,
                                        onCheckedChange = { toggleRule(rule, it) },
                                        enabled = rule.id !in switchingIds,
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = buildString {
                                        append(if (rule.accountIds.isEmpty()) "全部账号" else "${rule.accountIds.size} 个账号")
                                        append(" · ${stepSummary(rule)}")
                                        val extra = extraSummary(rule)
                                        if (extra.isNotBlank()) append(" · $extra")
                                    },
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                )
                            }
                        }
                        if (delMenuRule?.id == rule.id) {
                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(delMenuPos.x.toInt(), delMenuPos.y.toInt()) }
                                    .size(1.dp),
                            ) {
                                OverlayListPopup(
                                    show = delMenuOpen,
                                    alignment = PopupPositionProvider.Align.BottomStart,
                                    minWidth = 152.dp,
                                    onDismissRequest = { delMenuOpen = false },
                                ) {
                                    ListPopupColumn {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    delMenuOpen = false
                                                    requestDelete(rule)
                                                }
                                                .padding(horizontal = 20.dp, vertical = 14.dp),
                                        ) {
                                            Text(
                                                text = "删除规则",
                                                fontSize = 15.sp,
                                                color = MiuixTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                }
                            }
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

    // 时段编辑弹窗：默认贴底弹出（HyperOS 原生那种从下面滑上来），
    // 键盘弹出时靠 imePadding 顶上去，正好落在键盘上边；不再默认居中浮动。
    if (editSlotIndex in slots.indices) {
        HyperDialog(
            show = true,
            title = "时段 ${editSlotIndex + 1}",
            onDismiss = { editSlotIndex = -1 },
            bottomInset = 14.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth().imePadding()) {
                // 时间只收数字：输入 "0853" 自动显示成 08:53，避免用户打冒号打错
                val digits = editSlotTime.filter { it.isDigit() }.take(4)
                TextField(
                    value = if (digits.length > 2) digits.take(2) + ":" + digits.drop(2) else digits,
                    onValueChange = { v ->
                        editSlotTime = v.filter { it.isDigit() }.take(4)
                    },
                    label = "时间（输入 4 位数字，如 0853）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                TextField(
                    value = editSlotSteps,
                    onValueChange = { v ->
                        editSlotSteps = v.filter { it.isDigit() }.take(6)
                    },
                    label = "步数（留空 = 用规则里的步数策略）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(18.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    TextButton(
                        text = "取消",
                        onClick = { editSlotIndex = -1 },
                        modifier = Modifier.weight(1f),
                    )
                    // 两个按钮之间留出间隔（之前 weight 平分贴在一起了）
                    Spacer(Modifier.width(16.dp))
                    TextButton(
                        text = "确定",
                        onClick = {
                            val d = editSlotTime.filter { it.isDigit() }
                            if (d.length != 4) {
                                PlatformHooks.toast("请输入 4 位时间，如 0853")
                                return@TextButton
                            }
                            val h = d.take(2).toIntOrNull() ?: -1
                            val mi = d.drop(2).toIntOrNull() ?: -1
                            if (h !in 0..23 || mi !in 0..59) {
                                PlatformHooks.toast("时间不合法，小时 00-23、分钟 00-59")
                                return@TextButton
                            }
                            val t = "%02d:%02d".format(h, mi)
                            if (slots.withIndex().any { it.index != editSlotIndex && it.value.t == t }) {
                                PlatformHooks.toast("该时段已存在")
                                return@TextButton
                            }
                            val st = editSlotSteps.toIntOrNull() ?: 0
                            slots[editSlotIndex] = slots[editSlotIndex].copy(
                                t = t,
                                steps = if (st <= 0) 0 else st.coerceIn(1000, 98800),
                            )
                            editSlotIndex = -1
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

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

/**
 * 整数下拉选择（照搬设置页「界面外观」那套 OverlaySpinnerPreference：点开一列勾选项，选完即收）。
 * 替代原来占半屏的大号 NumberPicker 滚轮。
 */
@Composable
private fun IntegerSpinner(
    title: String,
    selected: Int,
    options: List<Int>,
    label: (Int) -> String,
    onSelect: (Int) -> Unit,
) {
    val index = options.indexOf(selected).let { if (it < 0) 0 else it }
    OverlaySpinnerPreference(
        title = title,
        // 与执行频率一致：压矮单行卡（默认上下 12dp → 48dp 高，太占屏）
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        items = options.mapIndexed { i, v ->
            DropdownItem(
                text = label(v),
                selected = i == index,
                onClick = { onSelect(v) },
            )
        },
        selectedIndex = index,
        onSelectedIndexChange = { i -> onSelect(options[i]) },
    )
}

/** 分组卡内的行间分割线：起点缩进 16dp 与标题文字对齐，颜色用 Miuix 的淡分隔色 */
@Composable
private fun ItemDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 16.dp),
        thickness = 0.5.dp,
        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.08f),
    )
}

/** 账号展示名：有备注就「备注（脱敏账号）」，没备注只显示脱敏账号 */
private fun accountLabel(a: AccountOut): String =
    if (a.note.isNullOrBlank()) a.account else "${a.note}（${a.account}）"

/**
 * 勾选行（自绘）：Miuix 的 Checkbox 一按就会浮出一层按压阴影，用户明确不要。
 * 做法是让 Checkbox 只负责显示（onClick = null，不接收按压），
 * 整行的点击交给 indication = null 的 clickable —— 点文字/空白都能勾，且没有任何按压反馈。
 * 圈底颜色仍是 Miuix 默认（未选中灰底、选中蓝底白勾）。
 */
@Composable
private fun CheckRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(state = ToggleableState(checked), onClick = null)
        Spacer(Modifier.width(16.dp))
        Text(text = label, fontSize = 16.sp)
    }
}

/**
 * 步数输入行：直接填数字，替代原来那条滑块（拖不准、还占两行）。
 * 只收数字、自动夹到 1000..98800；粘贴/删除中间态不会把外面状态写成 0。
 */
@Composable
private fun StepNumberField(title: String, value: Int, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, fontSize = 16.sp, modifier = Modifier.weight(1f))
        TextField(
            value = text,
            onValueChange = { s ->
                val digits = s.filter { it.isDigit() }.take(6)
                text = digits
                digits.toIntOrNull()?.let { onChange(it.coerceIn(1000, 98800)) }
            },
            singleLine = true,
            // 用户反馈输入框偏大：120→92dp、字号 body2、内边距减半
            textStyle = MiuixTheme.textStyles.body2,
            modifier = Modifier.width(92.dp),
        )
    }
}

