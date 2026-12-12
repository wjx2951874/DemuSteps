package com.handemu.step.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.unit.dp
import com.handemu.step.api.Api
import com.handemu.step.api.ApiException
import com.handemu.step.api.unauthorized
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 平台管理 →「新用户风控」二级页。
 *
 * 原来是把 `trial/stats` 的 JSON 拼成一大段文字塞进弹窗，读不了。
 * 这里改成：三格分发结果 + 风控比例 + 逐条判定（时间 / 邮箱 / 结论 / 分数 / 命中原因）。
 */
@Composable
fun AdminTrialScreen(
    token: String,
    onBack: () -> Unit,
    onError: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scroll = MiuixScrollBehavior()
    var loading by remember { mutableStateOf(true) }
    var full by remember { mutableStateOf(0) }
    var defer by remember { mutableStateOf(0) }
    var denied by remember { mutableStateOf(0) }
    var ratio by remember { mutableStateOf("0") }
    var rows by remember { mutableStateOf<List<TrialRow>>(emptyList()) }

    LaunchedEffect(token) {
        scope.launch {
            loading = true
            try {
                val obj = Api.adminTrialStats(token)
                val counts = obj["counts"]?.let { runCatching { it.jsonObject }.getOrNull() }
                fun n(k: String): Int = counts?.get(k)?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                full = n("full"); defer = n("defer"); denied = n("denied")
                ratio = obj["blocked_ratio"]?.jsonPrimitive?.contentOrNull ?: "0"
                val items = obj["items"] as? JsonArray
                rows = items?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    fun s(k: String): String = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
                    TrialRow(
                        email = s("email").ifBlank { "-" },
                        score = s("score").ifBlank { "0" },
                        tier = s("tier"),
                        reasons = s("reasons"),
                        time = s("created_at"),
                    )
                }?.sortedByDescending { it.time }.orEmpty()
            } catch (e: ApiException) {
                if (e.unauthorized) onError("登录已过期", "请重新登录")
                else onError("加载失败", e.message ?: "请稍后重试")
            } catch (e: Exception) {
                onError("网络错误", e.message ?: "无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                largeTitle = "新用户风控",
                scrollBehavior = scroll,
                title = "新用户风控",
                navigationIcon = { MiuixBackButton(onClick = onBack) },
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TrialStat("正常发放", full.toString(), MiuixTheme.colorScheme.primary, Modifier.weight(1f))
                TrialStat("延迟补发", defer.toString(), MiuixTheme.colorScheme.onBackground.copy(alpha = 0.8f), Modifier.weight(1f))
                TrialStat("拒绝发放", denied.toString(), MiuixTheme.colorScheme.error, Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "触发风控比例 $ratio　·　近 30 天判定，最新在上",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                modifier = Modifier.padding(start = 4.dp),
            )
            Spacer(Modifier.height(14.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                    when {
                        loading -> TrialHint("读取中…")
                        rows.isEmpty() -> TrialHint("暂无判定记录")
                        else -> rows.forEach { r ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp, horizontal = 12.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = r.email,
                                        style = MiuixTheme.textStyles.body2,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = tierLabel(r.tier),
                                        style = MiuixTheme.textStyles.body2,
                                        color = when (r.tier) {
                                            "full" -> MiuixTheme.colorScheme.primary
                                            "defer" -> MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                                            else -> MiuixTheme.colorScheme.error
                                        },
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "${r.score} 分",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = adminTime(r.time),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                                )
                                if (r.reasons.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = r.reasons,
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                                    )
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

private data class TrialRow(
    val email: String,
    val score: String,
    val tier: String,
    val reasons: String,
    val time: String,
)

private fun tierLabel(tier: String): String = when (tier) {
    "full" -> "放行"
    "defer" -> "延迟补发"
    else -> "拒绝"
}

@Composable
private fun TrialStat(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = value, style = MiuixTheme.textStyles.body1, color = color)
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
private fun TrialHint(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
        modifier = Modifier.padding(14.dp),
    )
}