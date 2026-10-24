package com.demu.steps.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.SliderPreference

@Composable
fun StepTab(token: String) {
    var zeppBound by remember { mutableStateOf(false) }
    var zeppAccount by remember { mutableStateOf<String?>(null) }
    var zpUser by remember { mutableStateOf("") }
    var zpPass by remember { mutableStateOf("") }
    var bindingForm by remember { mutableStateOf(false) }
    var steps by remember { mutableFloatStateOf(15000f) }
    var running by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var ok by remember { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(token) {
        try {
            val zepp = Api.getZepp(token)
            zeppBound = zepp.bound
            zeppAccount = zepp.zeppAccount
        } catch (e: Exception) {
            message = e.message
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        // ---------- Zepp 绑定 ----------
        SmallTitle(text = "Zepp Life 绑定")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                if (zeppBound && !bindingForm) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "已绑定账号", fontSize = 14.sp)
                            Text(text = zeppAccount ?: "", fontSize = 13.sp)
                        }
                        TextButton(text = "更换", onClick = { bindingForm = true })
                    }
                } else {
                    TextField(
                        value = zpUser,
                        onValueChange = { zpUser = it },
                        label = "Zepp Life 账号",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    TextField(
                        value = zpPass,
                        onValueChange = { zpPass = it },
                        label = "Zepp Life 密码",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            if (zpUser.isBlank() || zpPass.isBlank()) {
                                message = "请填写 Zepp 账号和密码"
                                return@Button
                            }
                            scope.launch {
                                try {
                                    val res = Api.bindZepp(token, zpUser.trim(), zpPass)
                                    zeppBound = true
                                    zeppAccount = res.zeppAccount
                                    bindingForm = false
                                    zpUser = ""
                                    zpPass = ""
                                    message = "已绑定 ${res.zeppAccount}"
                                } catch (e: Exception) {
                                    message = e.message
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(text = "绑定账号") }
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        // ---------- 立即刷步 ----------
        SmallTitle(text = "立即刷步")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                SliderPreference(
                    value = steps,
                    onValueChange = { steps = it },
                    title = "目标步数",
                    valueText = steps.toInt().toString(),
                    valueRange = 1000f..98800f,
                    steps = 977,
                )
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = {
                        running = true
                        ok = null
                        scope.launch {
                            try {
                                val res = Api.runSteps(token, steps.toInt())
                                ok = res.ok
                                message = res.message
                            } catch (e: ApiException) {
                                ok = false
                                message = e.message
                            } catch (e: Exception) {
                                ok = false
                                message = "网络错误：${e.message ?: "无法连接服务器"}"
                            }
                            running = false
                        }
                    },
                    enabled = !running,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(text = if (running) "同步中…" else "立即刷步") }

                if (message != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = message ?: "",
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        Spacer(Modifier.height(48.dp))
    }
}
