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
import androidx.compose.ui.unit.sp
import com.handemu.step.api.AdminRecord
import com.handemu.step.api.Api
import com.handemu.step.api.ApiException
import com.handemu.step.api.unauthorized
import com.handemu.step.platform.todayDateString
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 平台管理 →「今日执行 / 累计执行」二级页。
 *
 * 从概览数字直接点进来：`todayOnly=true` 只看今天（按 Asia/Shanghai 的自然日），
 * false 看全部。列表一律按时间倒序，最新在最上面。
 */
@Composable
fun AdminExecScreen(
    token: String,
    todayOnly: Boolean,
    onBack: () -> Unit,
    onError: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scroll = MiuixScrollBehavior()
    var records by remember { mutableStateOf<List<AdminRecord>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(token) {
        scope.launch {
            loading = true
            try {
                records = Api.adminRecords(token).items
            } catch (e: ApiException) {
                if (e.unauthorized) onError("登录已过期", "请重新登录")
                else onError("加载失败", e.message ?: "请稍后重试")
            } catch (e: Exception) {
                onError("网络错误", e.message ?: "无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    val today = todayDateString()
    val shown = remember(records, todayOnly, today) {
        val sorted = records.sortedByDescending { it.createdAt.orEmpty() }
        if (todayOnly) sorted.filter { it.createdAt.orEmpty().startsWith(today) } else sorted
    }
    val okCount = shown.count { it.success }
    val failCount = shown.size - okCount

    val title = if (todayOnly) "今日执行" else "累计执行"

    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                largeTitle = title,
                scrollBehavior = scroll,
                title = title,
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
                ExecStat("执行次数", shown.size.toString(), Modifier.weight(1f))
                ExecStat("成功", okCount.toString(), Modifier.weight(1f))
                ExecStat("失败", failCount.toString(), Modifier.weight(1f))
            }
            Spacer(Modifier.height(14.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                    when {
                        loading -> ExecHint("读取中…")
                        shown.isEmpty() -> ExecHint(if (todayOnly) "今天还没有执行" else "暂无执行记录")
                        else -> shown.forEach { r ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp, horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = r.accountLabel?.takeIf { it.isNotBlank() } ?: "—",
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
                                        text = "${r.email} · ${r.steps} 步 · ${sourceLabel(r.source)}" +
                                            (r.ruleName?.let { " · $it" } ?: "") +
                                            " · ${adminTime(r.createdAt)}",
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
private fun ExecStat(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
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
private fun ExecHint(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
        modifier = Modifier.padding(14.dp),
    )
}