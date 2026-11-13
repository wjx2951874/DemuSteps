package com.demu.steps.web

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun App() {
    var switchOn by remember { mutableStateOf(true) }
    var text by remember { mutableStateOf("") }

    MiuixTheme {
        Scaffold(topBar = { TopAppBar(title = "DemuSteps · Miuix Web") }) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "刷步",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 12.dp)
                )

                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(20.dp)) {
                        Text("剩余积分", fontSize = 13.sp, color = Color(0x8A000000))
                        Spacer(Modifier.height(6.dp))
                        Text("128", fontSize = 40.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            StatCol("今日已用", "3")
                            StatCol("累计已用", "57")
                            StatCol("累计充值", "100")
                        }
                    }
                }

                GroupTitle("账户")
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column {
                        ListRow("Demu 账户", "翰德姆 · 已登录")
                        ListRow("Zepp 账号", "13468328658")
                        ListRow("积分中心", "余额 128 积分 · 今日已用 3 次")
                    }
                }

                GroupTitle("偏好")
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("跟随系统深色", Modifier.weight(1f))
                            Switch(switchOn, { switchOn = it })
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("发起步数", Modifier.weight(1f))
                            TextField(text, { text = it }, modifier = Modifier.width(120.dp))
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button({ }, Modifier.weight(1f)) { Text("开始刷步") }
                    Button({ }, Modifier.weight(1f)) { Text("清空") }
                }

                Spacer(Modifier.height(24.dp))
                Text(
                    "如果这一页与 APK 内观感一致，说明网页可以完全复用 Miuix。",
                    fontSize = 13.sp,
                    color = Color(0x8A000000),
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun StatCol(label: String, value: String) {
    Column {
        Text(value, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Text(label, fontSize = 12.sp, color = Color(0x8A000000))
    }
}

@Composable
private fun GroupTitle(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        color = Color(0x8A000000),
        modifier = Modifier.padding(start = 28.dp, top = 18.dp, bottom = 8.dp)
    )
}

@Composable
private fun ListRow(title: String, subtitle: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF3482FF).copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Text(title.take(1), fontSize = 15.sp, color = Color(0xFF3482FF), fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            Text(subtitle, fontSize = 12.sp, color = Color(0x8A000000))
        }
        Text("›", fontSize = 18.sp, color = Color(0x4D000000))
    }
}
