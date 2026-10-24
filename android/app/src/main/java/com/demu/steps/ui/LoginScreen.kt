package com.demu.steps.ui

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
import androidx.compose.runtime.getValue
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
import com.demu.steps.data.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField

private val EMAIL_RE = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

@Composable
fun LoginScreen(
    onLoggedIn: (String) -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var registerMode by remember { mutableStateOf(false) }
    var baseUrl by remember { mutableStateOf(Store.baseUrl) }
    var loading by remember { mutableStateOf(false) }
    var sendCooldown by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun doSendCode() {
        val mail = email.trim()
        if (!EMAIL_RE.matches(mail)) {
            message = "请输入正确的邮箱"
            return
        }
        loading = true
        message = null
        scope.launch {
            try {
                Api.sendCode(mail)
                message = "验证码已发送，请查收邮箱"
                sendCooldown = 60
                for (left in 59 downTo 0) {
                    delay(1000)
                    sendCooldown = left
                    if (left == 0) break
                }
            } catch (e: ApiException) {
                message = e.message
            } catch (e: Exception) {
                message = "网络错误：${e.message ?: "无法连接服务器"}"
            }
            loading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(96.dp))
        Text(
            text = "Demu 刷步",
            fontSize = 30.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Zepp Life 步数同步 · Demu 统一账户",
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                TextField(
                    value = email,
                    onValueChange = { email = it },
                    label = "邮箱",
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                TextField(
                    value = password,
                    onValueChange = { password = it },
                    label = "密码（至少 6 位）",
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (registerMode) {
                    Spacer(Modifier.height(12.dp))
                    TextField(
                        value = nickname,
                        onValueChange = { nickname = it },
                        label = "昵称（可选）",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row {
                        TextField(
                            value = code,
                            onValueChange = { code = it.take(6) },
                            label = "验证码",
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = { doSendCode() },
                            enabled = !loading && sendCooldown == 0,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        ) {
                            Text(text = if (sendCooldown > 0) "${sendCooldown}s" else "发送验证码")
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                TextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = "服务器地址",
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        val mail = email.trim()
                        if (!EMAIL_RE.matches(mail)) {
                            message = "请输入正确的邮箱"
                            return@Button
                        }
                        if (password.length < 6) {
                            message = "密码至少 6 位"
                            return@Button
                        }
                        if (registerMode && !Regex("^\\d{6}$").matches(code.trim())) {
                            message = "请输入 6 位验证码"
                            return@Button
                        }
                        loading = true
                        message = null
                        Store.baseUrl = baseUrl
                        scope.launch {
                            try {
                                val res = if (registerMode) {
                                    Api.register(mail, password, code.trim(), nickname.trim().ifBlank { null })
                                } else {
                                    Api.login(mail, password)
                                }
                                onLoggedIn(res.token)
                            } catch (e: ApiException) {
                                message = e.message
                            } catch (e: Exception) {
                                message = "网络错误：${e.message ?: "无法连接服务器"}"
                            }
                            loading = false
                        }
                    },
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = if (registerMode) "注 册" else "登 录")
                }
                if (!loading && message != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = message ?: "",
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(6.dp))
                TextButton(
                    text = if (registerMode) "返回登录" else "没有账户？注册一个",
                    onClick = { registerMode = !registerMode },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        SmallTitle(text = "Demu 统一账户 · 刷步仅供娱乐")
        Spacer(Modifier.height(48.dp))
    }
}
