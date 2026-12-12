package com.handemu.step.ui

import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.handemu.step.data.AdminCache
import com.handemu.step.api.Api
import com.handemu.step.api.ApiException
import com.handemu.step.api.unauthorized
import com.handemu.step.data.RemoteConfig
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 一条可编辑的数字规则 */
private data class RuleField(val key: String, val label: String, val unit: String)

private val BILLING_FIELDS = listOf(
    RuleField("trial_points", "试用赠送积分", "分"),
    RuleField("trial_defer_first", "观察用户先发", "分"),
    RuleField("trial_defer_rest", "首次刷步后补发", "分"),
    RuleField("bind_fee", "绑定账号扣费", "分"),
    RuleField("force_rebind_fee", "强制换绑扣费", "分"),
    RuleField("daily_fee", "当日首刷费", "分"),
    RuleField("free_credit", "免首刷累计积分", "分"),
    RuleField("free_requests", "每日免费次数", "次"),
)

private val RECHARGE_FIELDS = listOf(
    RuleField("point_rate", "零买 1 元兑积分", "分/元"),
    RuleField("trial_upgrade_points", "升级包积分", "分"),
    RuleField("trial_pack_amount", "体验单价", "元"),
    RuleField("trial_upgrade_amount", "升级包单价", "元"),
)

/**
 * 平台管理 →「远程规则」二级页。
 *
 * 改了这里，服务端按新数值算钱（不等发版），客户端最迟下次启动/6 小时内跟上。
 * 开关支持灰度：百分比 + 白名单用户 id，服务端按 user_id 稳定分桶。
 */
@Composable
fun AdminRemoteRulesScreen(
    token: String,
    onBack: () -> Unit,
    onError: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scroll = MiuixScrollBehavior()

    // 先用本地缓存/远程配置里的数值把表单撑满，进页面立刻可看可改；再静默拉服务端完整文档
    fun localValues(): Map<String, String> = (BILLING_FIELDS + RECHARGE_FIELDS).associate { f ->
        val v = RemoteConfig.param(f.key, 0.0)
        f.key to (if (v == v.toInt().toDouble()) v.toInt().toString() else v.toString())
    }
    fun localPacks(): String = RemoteConfig.packs().entries.joinToString(", ") { (k, v) ->
        val amt = if (k == k.toInt().toDouble()) k.toInt().toString() else k.toString()
        "$amt=$v"
    }
    fun localFlags(): Map<String, Pair<Boolean, String>> = listOf("admin_archive", "home_notice").associateWith { n ->
        RemoteConfig.flag(n) to "100"
    }

    var values by remember { mutableStateOf(localValues()) }
    var packsText by remember { mutableStateOf(localPacks()) }
    var flags by remember { mutableStateOf(localFlags()) }
    var revision by remember { mutableStateOf(RemoteConfig.revision()) }
    var updatedAt by remember { mutableStateOf(RemoteConfig.updatedAt()) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    fun applyDoc(doc: JsonObject) {
        val params = doc["params"]?.jsonObject
        val m = mutableMapOf<String, String>()
        (BILLING_FIELDS + RECHARGE_FIELDS).forEach { f ->
            val raw = params?.get(f.key)?.jsonPrimitive?.contentOrNull ?: ""
            m[f.key] = raw.trimEnd('0').trimEnd('.').ifBlank { raw }
        }
        values = m
        packsText = runCatching {
            val obj = params?.get("packs")?.jsonObject ?: return@runCatching ""
            obj.entries.joinToString(", ") { (k, v) ->
                val amt = k.toDoubleOrNull()?.let { if (it == it.toInt().toDouble()) it.toInt().toString() else it.toString() } ?: k
                "$amt=${v.jsonPrimitive.contentOrNull ?: "0"}"
            }
        }.getOrDefault("")
        val f = doc["flags"]?.jsonObject
        flags = f?.keys?.associateWith { name ->
            val o = f[name]?.jsonObject
            val on = o?.get("on")?.jsonPrimitive?.contentOrNull == "true"
            val pct = o?.get("percent")?.jsonPrimitive?.contentOrNull ?: "100"
            on to pct
        } ?: emptyMap()
        revision = doc["revision"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
        updatedAt = doc["updated_at"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    fun load() {
        scope.launch {
            if (values.isEmpty()) loading = true
            try {
                val d = Api.adminRemoteConfig(token)["doc"]?.jsonObject ?: JsonObject(emptyMap())
                AdminCache.rulesDoc = d
                applyDoc(d)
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
        AdminCache.rulesDoc?.let { applyDoc(it) }
        load()
    }

    DemuBackHandler(enabled = true) { onBack() }

    fun save() {
        if (saving) return
        val bad = (BILLING_FIELDS + RECHARGE_FIELDS).firstOrNull { f ->
            values[f.key].orEmpty().toDoubleOrNull() == null
        }
        if (bad != null) {
            msg = "「${bad.label}」要填数字"
            return
        }
        val packs = runCatching {
            packsText.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }.associate {
                val parts = it.split("=", "：", ":")
                val amt = parts[0].trim().toDouble()
                val pts = parts[1].trim().toInt()
                require(amt > 0 && pts >= 0) { "套餐「$it」数值不对" }
                amt to pts
            }
        }.getOrElse {
            msg = "充值套餐格式不对，写成 6=30, 3=12"
            return
        }
        scope.launch {
            saving = true
            msg = ""
            try {
                val paramsObj = buildJsonObject {
                    (BILLING_FIELDS + RECHARGE_FIELDS).forEach { f ->
                        val v = values[f.key].orEmpty().toDoubleOrNull() ?: return@forEach
                        put(f.key, JsonPrimitive(v))
                    }
                    put("packs", buildJsonObject {
                        packs.forEach { (amt, pts) ->
                            val label = if (amt == amt.toInt().toDouble()) "${amt.toInt()}.0" else amt.toString()
                            put(label, JsonPrimitive(pts))
                        }
                    })
                }
                val flagsObj = buildJsonObject {
                    flags.forEach { (name, pair) ->
                        put(name, buildJsonObject {
                            put("on", pair.first)
                            put("percent", pair.second.toIntOrNull() ?: 100)
                        })
                    }
                }
                val out = Api.adminSaveRemoteConfig(token, paramsObj, flagsObj)
                val d = out["doc"]?.jsonObject ?: JsonObject(emptyMap())
                AdminCache.rulesDoc = d
                applyDoc(d)
                RemoteConfig.refresh(token, force = true)
                msg = "已保存并生效（服务端立即按新规则计算）"
            } catch (e: ApiException) {
                if (e.unauthorized) onError("登录已过期", "请重新登录") else onError("保存失败", e.message ?: "请稍后重试")
            } catch (e: Exception) {
                onError("网络错误", "无法连接服务器，请检查网络后重试")
            }
            saving = false
        }
    }

    fun reset() {
        scope.launch {
            saving = true
            try {
                val out = Api.adminSaveRemoteConfig(token, reset = true)
                applyDoc(out["doc"]?.jsonObject ?: JsonObject(emptyMap()))
                RemoteConfig.refresh(token, force = true)
                msg = "已恢复默认值"
            } catch (e: ApiException) {
                onError("恢复失败", e.message ?: "请稍后重试")
            } catch (e: Exception) {
                onError("网络错误", e.message ?: "无法连接服务器")
            }
            saving = false
        }
    }

    var confirmReset by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                largeTitle = "远程规则",
                title = "远程规则",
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
            if (loading) LoadingRow("读取远程规则", compact = true)
            Text(
                text = if (loading) "同步中…" else "版本 r$revision · ${updatedAt.ifBlank { "未保存过" }}",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
            )
            Text(
                text = "服务端立即按新数值计算；客户端启动或进入页面时会拉到最新（本地缓存 6 小时）",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
            )

            GroupTitle("计费规则")
            Card(modifier = Modifier.fillMaxWidth()) {
                BILLING_FIELDS.forEach { f ->
                    RuleRow(
                        label = f.label,
                        unit = f.unit,
                        value = values[f.key].orEmpty(),
                        onChange = { values = values + (f.key to it) },
                    )
                }
            }
            Spacer(Modifier.height(14.dp))

            GroupTitle("充值与价目")
            Card(modifier = Modifier.fillMaxWidth()) {
                RECHARGE_FIELDS.forEach { f ->
                    RuleRow(
                        label = f.label,
                        unit = f.unit,
                        value = values[f.key].orEmpty(),
                        onChange = { values = values + (f.key to it) },
                    )
                }
                TextField(
                    value = packsText,
                    onValueChange = { packsText = it },
                    label = "充值套餐（元=积分，逗号分隔）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                )
                Text(
                    text = "例：6=30, 3=12, 2.5=10；不在套餐内的金额按「零买 1 元兑积分」换算",
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                )
            }
            Spacer(Modifier.height(14.dp))

            GroupTitle("功能开关")
            Card(modifier = Modifier.fillMaxWidth()) {
                flags.forEach { (name, pair) ->
                    val label = when (name) {
                        "admin_archive" -> "用户档案入口"
                        "home_notice" -> "首页公告条"
                        else -> name
                    }
                    SwitchPreference(
                        checked = pair.first,
                        onCheckedChange = { on -> flags = flags + (name to (on to pair.second)) },
                        title = label,
                        summary = if (pair.second.toIntOrNull() == 100) "全量可见" else "灰度 ${pair.second}%",
                    )
                    if (pair.first) {
                        TextField(
                            value = pair.second,
                            onValueChange = { pct -> flags = flags + (name to (pair.first to pct)) },
                            label = "灰度百分比（0-100）",
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))

            Button(
                onClick = { save() },
                enabled = !saving && !loading,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(if (saving) "保存中…" else "保存并立即生效")
            }
            Spacer(Modifier.height(8.dp))
            TextButton(
                text = "恢复默认值",
                onClick = { confirmReset = true },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
            )
            if (msg.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(text = msg, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
            }
            Spacer(Modifier.height(28.dp))
        }
    }

    HyperDialog(
        show = confirmReset,
        title = "恢复默认规则？",
        summary = "所有规则数值和开关都会回到出厂默认，线上的计费立即按默认值计算。",
        onDismiss = { confirmReset = false },
    ) {
        DialogActionRow("取消", { confirmReset = false })
        DialogActionRow("恢复默认", {
            confirmReset = false
            reset()
        })
    }
}

@Composable
private fun RuleRow(label: String, unit: String, value: String, onChange: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, fontSize = 15.sp)
            if (unit.isNotBlank()) {
                Text(
                    text = unit,
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        TextField(
            value = value,
            onValueChange = onChange,
            label = "",
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.width(120.dp),
        )
    }
}
