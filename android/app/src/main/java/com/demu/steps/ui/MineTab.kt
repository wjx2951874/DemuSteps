package com.demu.steps.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.steps.api.Api
import com.demu.steps.api.MeOut
import com.demu.steps.data.Store
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField

@Composable
fun MineTab(
    token: String,
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    onLogout: () -> Unit,
) {
    var me by remember { mutableStateOf<MeOut?>(null) }
    var baseUrl by remember { mutableStateOf(Store.baseUrl) }
    var saved by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(token) {
        try {
            me = Api.me(token)
        } catch (e: Exception) {
            saved = e.message
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        SmallTitle(text = "Demu 账户")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row {
                    Text(text = "用户名：", fontSize = 14.sp)
                    Text(text = me?.username ?: "-", fontSize = 14.sp)
                }
                Spacer(Modifier.height(8.dp))
                Row {
                    Text(text = "邮箱：", fontSize = 14.sp)
                    Text(text = me?.email ?: "未填写", fontSize = 14.sp)
                }
                Spacer(Modifier.height(8.dp))
                Row {
                    Text(text = "注册时间：", fontSize = 14.sp)
                    Text(text = me?.createdAt?.replace("T", " ")?.take(16) ?: "-", fontSize = 14.sp)
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        SmallTitle(text = "外观")
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                listOf(0 to "跟随系统", 1 to "浅色", 2 to "深色").forEach { (mode, label) ->
                    TextButton(
                        text = label,
                        onClick = { onThemeModeChange(mode) },
                        colors = if (themeMode == mode) {
                            ButtonDefaults.textButtonColorsPrimary()
                        } else {
                            ButtonDefaults.textButtonColors()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        SmallTitle(text = "服务器")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                TextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = "服务器地址",
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        Store.baseUrl = baseUrl
                        saved = "已保存，重启应用后生效"
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(text = "保存地址") }
                if (saved != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(text = saved ?: "", fontSize = 13.sp)
                }
            }
        }
        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onLogout,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(text = "退出登录") }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "Demu 统一账户 · 刷步仅供娱乐",
            fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(48.dp))
    }
}
