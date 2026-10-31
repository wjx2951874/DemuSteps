package com.demu.steps.ui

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsRun
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Hide
import top.yukonga.miuix.kmp.icon.extended.Show
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val EMAIL_RE = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
private val USERNAME_RE = Regex("^[a-z0-9_]{4,16}$")
private val CODE_RE = Regex("^\\d{6}$")

/**
 * 登录 / 注册全屏覆盖层（按需弹出，不是启动页）。
 * - 登录：邮箱或用户名 + 密码
 * - 注册两步：第一步邮箱 / 用户名 / 密码 / 验证码；第二步填昵称（可跳过）
 * - 浮动标签；主按钮 Miuix 主色蓝；发送验证码 60s 倒计时；所有错误走 Miuix 弹窗
 */
@Composable
fun LoginScreen(
    onClose: () -> Unit,
    onLoggedIn: (String) -> Unit,
) {
    var isLogin by remember { mutableStateOf(true) }
    var regStep by remember { mutableIntStateOf(1) }

    var identifier by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var pendingToken by remember { mutableStateOf<String?>(null) }

    var loading by remember { mutableStateOf(false) }
    var sendCooldown by remember { mutableIntStateOf(0) }

    var dialogVisible by remember { mutableStateOf(false) }
    var dialogTitle by remember { mutableStateOf("提示") }
    var dialogMessage by remember { mutableStateOf("") }
    val showDialog: (String, String) -> Unit = { title, message ->
        dialogTitle = title
        dialogMessage = message
        dialogVisible = true
    }

    val scope = rememberCoroutineScope()

    fun validateEmail(text: String): Boolean {
        if (!EMAIL_RE.matches(text.trim())) {
            showDialog("提示", "请输入正确的邮箱格式")
            return false
        }
        return true
    }

    fun validatePassword(): Boolean {
        if (password.length < 6 || password.length > 64) {
            showDialog("提示", "密码长度需为 6-64 位")
            return false
        }
        return true
    }

    fun doSendCode() {
        if (!validateEmail(email)) return
        loading = true
        scope.launch {
            try {
                Api.sendCode(email.trim())
                sendCooldown = 60
                showDialog("提示", "验证码已发送，请查收邮箱（10 分钟内有效）")
                for (left in 59 downTo 0) {
                    delay(1000)
                    sendCooldown = left
                    if (left == 0) break
                }
            } catch (e: ApiException) {
                showDialog("提示", e.message ?: "验证码发送失败")
            } catch (e: Exception) {
                showDialog("提示", "网络错误：无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    fun doLogin() {
        if (identifier.isBlank()) {
            showDialog("提示", "请输入邮箱或用户名")
            return
        }
        if (!validatePassword()) return
        loading = true
        scope.launch {
            try {
                val res = Api.login(identifier.trim(), password)
                onLoggedIn(res.token)
            } catch (e: ApiException) {
                showDialog("提示", e.message ?: "登录失败，请稍后重试")
            } catch (e: Exception) {
                showDialog("提示", "网络错误：无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    fun doRegisterStep1() {
        if (!validateEmail(email)) return
        if (!USERNAME_RE.matches(username.trim())) {
            showDialog("提示", "用户名格式不正确（4-16 位小写字母、数字或下划线）")
            return
        }
        if (!validatePassword()) return
        if (!CODE_RE.matches(code.trim())) {
            showDialog("提示", "请输入 6 位数字验证码")
            return
        }
        loading = true
        scope.launch {
            try {
                val res = Api.register(email.trim(), password, username.trim(), code.trim())
                pendingToken = res.token
                regStep = 2
            } catch (e: ApiException) {
                showDialog("提示", e.message ?: "注册失败，请稍后重试")
            } catch (e: Exception) {
                showDialog("提示", "网络错误：无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    fun finishRegister(skipNickname: Boolean) {
        val token = pendingToken ?: return
        val name = nickname.trim()
        if (skipNickname || name.isBlank()) {
            onLoggedIn(token)
            return
        }
        if (name.length > 32) {
            showDialog("提示", "昵称最长 32 字符")
            return
        }
        loading = true
        scope.launch {
            try {
                Api.updateProfile(token, name)
                onLoggedIn(token)
            } catch (e: ApiException) {
                showDialog("提示", e.message ?: "昵称保存失败，可稍后在设置页修改")
            } catch (e: Exception) {
                showDialog("提示", "网络错误：昵称未保存，可稍后在设置页修改")
            }
            loading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            IconButton(onClick = onClose) {
                Icon(imageVector = MiuixIcons.Close, contentDescription = "关闭")
            }
        }

        Spacer(Modifier.height(20.dp))

        // 圆形 Logo（HyperFlow 圈圈风格：主色圆底 + 白图标）
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.DirectionsRun,
                contentDescription = "Demu 刷步",
                tint = Color.White,
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.height(16.dp))

        Text(
            text = when {
                isLogin -> "Demu 刷步"
                regStep == 1 -> "注册账户"
                else -> "设置昵称"
            },
            fontSize = 30.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Zepp Life 步数同步 · Demu 统一账户",
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                when {
                    isLogin -> {
                        TextField(
                            value = identifier,
                            onValueChange = { identifier = it },
                            label = "邮箱 / 用户名",
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        PasswordField(
                            password = password,
                            onPasswordChange = { password = it },
                            visible = passwordVisible,
                            onVisibleChange = { passwordVisible = it },
                        )
                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = { doLogin() },
                            enabled = !loading,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (loading) {
                                CircularProgressIndicator(modifier = Modifier.height(20.dp))
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(text = "登 录")
                        }
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            text = "没有账户？注册一个",
                            onClick = { isLogin = false; regStep = 1 },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    regStep == 1 -> {
                        TextField(
                            value = email,
                            onValueChange = { email = it },
                            label = "邮箱",
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        TextField(
                            value = username,
                            onValueChange = { username = it },
                            label = "用户名",
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        PasswordField(
                            password = password,
                            onPasswordChange = { password = it },
                            visible = passwordVisible,
                            onVisibleChange = { passwordVisible = it },
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextField(
                                value = code,
                                onValueChange = { code = it.take(6) },
                                label = "验证码",
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(10.dp))
                            Button(
                                onClick = { doSendCode() },
                                enabled = !loading && sendCooldown == 0,
                                colors = ButtonDefaults.buttonColors(),
                                modifier = Modifier.align(Alignment.CenterVertically),
                            ) {
                                Text(text = if (sendCooldown > 0) "${sendCooldown}s 后可重发" else "发送验证码")
                            }
                        }
                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = { doRegisterStep1() },
                            enabled = !loading,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (loading) {
                                CircularProgressIndicator(modifier = Modifier.height(20.dp))
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(text = "下一步")
                        }
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            text = "已有账户？直接登录",
                            onClick = { isLogin = true },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    else -> {
                        TextField(
                            value = nickname,
                            onValueChange = { nickname = it },
                            label = "昵称（可选）",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "昵称仅用于展示，之后可在设置页修改；不填将使用邮箱前缀。",
                            fontSize = 12.sp,
                        )
                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = { finishRegister(skipNickname = false) },
                            enabled = !loading,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (loading) {
                                CircularProgressIndicator(modifier = Modifier.height(20.dp))
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(text = "完成")
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { regStep = 1 }) {
                                Icon(imageVector = MiuixIcons.Back, contentDescription = "上一步")
                            }
                            TextButton(
                                text = "跳过，先不设置",
                                onClick = { finishRegister(skipNickname = true) },
                                colors = ButtonDefaults.textButtonColors(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        SmallTitle(text = "Demu 统一账户 · 刷步仅供娱乐")
        Spacer(Modifier.height(48.dp))
    }

    InfoDialog(
        title = dialogTitle,
        message = dialogMessage,
        show = dialogVisible,
        onDismiss = { dialogVisible = false },
    )
}

@Composable
private fun PasswordField(
    password: String,
    onPasswordChange: (String) -> Unit,
    visible: Boolean,
    onVisibleChange: (Boolean) -> Unit,
) {
    TextField(
        value = password,
        onValueChange = onPasswordChange,
        label = "密码",
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { onVisibleChange(!visible) }) {
                Icon(
                    imageVector = if (visible) MiuixIcons.Hide else MiuixIcons.Show,
                    contentDescription = if (visible) "隐藏密码" else "显示密码",
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}
