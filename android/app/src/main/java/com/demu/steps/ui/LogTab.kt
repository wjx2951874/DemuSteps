package com.demu.steps.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.steps.api.Api
import com.demu.steps.api.LogItem
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton

@Composable
fun LogTab(token: String) {
    var items by remember { mutableStateOf<List<LogItem>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var total by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun load(p: Int) {
        loading = true
        try {
            val res = Api.history(token, p)
            items = res.items
            page = res.page
            total = res.total
            message = null
        } catch (e: Exception) {
            message = e.message
        }
        loading = false
    }

    LaunchedEffect(token) { load(1) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        SmallTitle(text = "刷步记录")
        Card(modifier = Modifier.fillMaxWidth()) {
            if (loading && items.isEmpty()) {
                Text(
                    text = "加载中…",
                    textAlign = TextAlign.Center,
                    fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )
            } else if (items.isEmpty()) {
                Text(
                    text = "暂无记录",
                    textAlign = TextAlign.Center,
                    fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().height(420.dp)) {
                    items(items, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(text = "${item.steps} 步", fontSize = 16.sp)
                                    Spacer(Modifier.padding(start = 6.dp))
                                    Text(
                                        text = if (item.success) "成功" else "失败",
                                        fontSize = 11.sp,
                                        color = if (item.success) {
                                            androidx.compose.ui.graphics.Color(0xFF4CAF50)
                                        } else {
                                            androidx.compose.ui.graphics.Color(0xFFF44336)
                                        },
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "${item.createdAt?.replace("T", " ")?.take(16) ?: ""} · ${if (item.source == "cron") "定时" else "手动"}",
                                    fontSize = 12.sp,
                                )
                            }
                            Text(
                                text = item.message,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 12.dp).weight(0.6f),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        text = "上一页",
                        onClick = { if (page > 1) scope.launch { load(page - 1) } },
                        enabled = page > 1,
                    )
                    Text(
                        text = "$page / ${(total + 19) / 20}",
                        fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                    TextButton(
                        text = "下一页",
                        onClick = { if (page * 20 < total) scope.launch { load(page + 1) } },
                        enabled = page * 20 < total,
                    )
                }
            }
            if (message != null) {
                Text(
                    text = message ?: "",
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                )
            }
        }
        Spacer(Modifier.height(48.dp))
    }
}
