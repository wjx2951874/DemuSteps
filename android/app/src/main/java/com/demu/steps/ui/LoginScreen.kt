package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Hide
import top.yukonga.miuix.kmp.icon.extended.Show
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val EMAIL_RE = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
private val USERNAME_RE = Regex("^[a-z0-9_]{4,16}$")
private val CODE_RE = Regex("^\\d{6}$")

/**
 * 登录 / 注册全屏覆盖层（按需弹出，不是启动页）。
 *
 * **版式对齐 HyperOS 原生账户页**（本轮重做，此前版式有三处不合理）：
 * 1. **不再用一张大 Card 兜住表单** —— MIUI/HyperOS 的账户页是"扁平表单直铺 + 分组"，
 *    整屏一张 20dp 内边距的卡片会让表单看起来像居中浮窗而不是页面。
 * 2. **登录 / 注册改为同构双态切换** —— 此前是登录页底部一个文字链跳注册、注册又分
 *    "填资料 → 填昵称"两步，来回跳且第二步丢了第一步的观感上下文。现在共用一套字段组件、
 *    标题位置固定不跳动；注册合并为**单页**，昵称并入第一步（可留空），注册成功即登录。
 * 3. **删掉 72dp 圆形 Logo + 30sp 双行标题堆叠** —— 全屏覆盖层里再放居中 Logo 既占掉
 *    键盘弹出后的可视高度，又和底下 Tab 页的大标题打架。改为一行小品牌标识 + Miuix
 *    `title1` 大标题，层级与 Miuix 二级页一致。
 *
 * 键盘：整页 `imePadding()` + 可滚动，主按钮始终能滚到键盘上方。
 */
@Composable
fun LoginScreen(
    onClose: () -> Unit,
    onLoggedIn: (String) -> Unit,
) {
    /** 0=登录 1=注册 2=忘记密码 */
    var mode by remember { mutableIntStateOf(0) }

    var identifier by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }

    var loading by remember { mutableStateOf(false) }
    var sendCooldown by remember { mutableIntStateOf(0) }

    var dialogVisible by remember { mutableStateOf(false) }
    var dialogTitle by remember { mutableStateOf("提示") }
    var dialogMessage by remember { mutableStateOf("") }
    /** true=纯提示单按钮「我知道了」；false=双按钮（左「忘记密码」跳重置 + 右「我知道了」） */
    var dialogSimple by remember { mutableStateOf(true) }
    val showDialog: (String, String) -> Unit = { title, message ->
        dialogTitle = title
        dialogMessage = message
        // 默认只有一个「我知道了」；只有「登录失败」这种可能是密码错的场景才提示忘记密码
        dialogSimple = true
        dialogVisible = true
    }
    /** 登录失败：此时才需要「忘记密码」入口 */
    val showLoginFailDialog: (String, String) -> Unit = { title, message ->
        dialogTitle = title
        dialogMessage = message
        dialogSimple = false
        dialogVisible = true
    }
    /** 重置密码流程内的提示：只有「我知道了」一个按钮（用户：重置流程里不该再出现「忘记密码」） */
    val showResetDialog: (String, String) -> Unit = { title, message ->
        dialogTitle = title
        dialogMessage = message
        dialogSimple = true
        dialogVisible = true
    }

    val scope = rememberCoroutineScope()
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

    // 系统返回键：注册/重置页先退回登录页，只有登录页才关闭整个覆盖层（此前直接退出 App）
    DemuBackHandler(enabled = true) {
        if (mode != 0) {
            mode = 0
            code = ""
            password = ""
            keyboard?.hide()
        } else {
            keyboard?.hide()
            onClose()
        }
    }

    fun validateEmail(text: String): Boolean {
        if (!EMAIL_RE.matches(text.trim())) {
            showDialog("提示", "请输入正确的邮箱格式")
            return false
        }
        return true
    }

    fun validatePassword(): Boolean {
        // 重置密码流程（mode=2）内提示用单按钮弹窗（用户：重置流程里不该出现「忘记密码」按钮）
        val dlg = if (mode == 2) showResetDialog else showDialog
        if (password.length < 6 || password.length > 16) {
            dlg("提示", "密码长度需为 6-16 位")
            return false
        }
        var kinds = 0
        if (password.any { it in 'a'..'z' }) kinds++
        if (password.any { it in 'A'..'Z' }) kinds++
        if (password.any { it in '0'..'9' }) kinds++
        if (password.any { !it.isLetterOrDigit() }) kinds++
        if (kinds < 2) {
            dlg("提示", "密码需包含大小写字母、数字、特殊字符中的至少两类")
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
                showLoginFailDialog("登录失败", e.message ?: "请检查账号密码后重试")
            } catch (e: Exception) {
                showDialog("提示", "网络错误：无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    /** 忘记密码：发送重置验证码（接口防枚举，账号不存在也返回成功提示） */
    fun doSendResetCode() {
        if (identifier.isBlank()) {
            showResetDialog("提示", "请输入邮箱或用户名")
            return
        }
        loading = true
        scope.launch {
            try {
                Api.forgotCode(identifier.trim())
                sendCooldown = 60
                showResetDialog("提示", "若该账号已注册，重置验证码已发送到绑定邮箱（10 分钟内有效）")
                for (left in 59 downTo 0) {
                    delay(1000)
                    sendCooldown = left
                    if (left == 0) break
                }
            } catch (e: ApiException) {
                showResetDialog("提示", e.message ?: "验证码发送失败")
            } catch (e: Exception) {
                showResetDialog("提示", "网络错误：无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    /** 忘记密码：验码重设并自动登录（重置成功直接返回新 token） */
    fun doReset() {
        if (identifier.isBlank()) {
            showResetDialog("提示", "请输入邮箱或用户名")
            return
        }
        if (!CODE_RE.matches(code.trim())) {
            showResetDialog("提示", "请输入 6 位数字验证码")
            return
        }
        if (!validatePassword()) return
        loading = true
        scope.launch {
            try {
                val res = Api.resetPassword(identifier.trim(), code.trim(), password)
                onLoggedIn(res.token)
            } catch (e: ApiException) {
                showResetDialog("提示", e.message ?: "重置失败，请稍后重试")
            } catch (e: Exception) {
                showResetDialog("提示", "网络错误：无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    /** 注册（单页，含可选昵称）：注册成功即登录；昵称保存失败不阻断登录。 */
    fun doRegister() {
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
        if (nickname.trim().length > 32) {
            showDialog("提示", "昵称最长 32 字符")
            return
        }
        loading = true
        scope.launch {
            try {
                val res = Api.register(email.trim(), password, username.trim(), code.trim())
                val name = nickname.trim()
                if (name.isNotEmpty()) {
                    // 昵称是锦上添花，失败也照常登录（之后可在设置页改）
                    runCatching { Api.updateProfile(res.token, name) }
                }
                onLoggedIn(res.token)
            } catch (e: ApiException) {
                showDialog("提示", e.message ?: "注册失败，请稍后重试")
            } catch (e: Exception) {
                showDialog("提示", "网络错误：无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // 与 MainScreen 登录覆盖层 Box(surface) 及 TopAppBar(surface) 同色——之前用 background 导致「上边下边颜色不一样」
            .background(MiuixTheme.colorScheme.surface),
    ) {
        // 提交中：整页只留居中 64dp Miuix 转圈（用户要求「全屏覆盖」，不用局部小转圈）
        FullScreenLoading(show = loading, indicatorSize = 20.dp, boxed = false)
        // ---------- 二级菜单形态：Miuix TopAppBar（刷步页同款 largeTitle，随滚动折叠）----------
        val topBarScroll = MiuixScrollBehavior()
        TopAppBar(
            title = "Demu 账户",
            largeTitle = "Demu 账户",
            navigationIcon = { MiuixBackButton(onClick = onClose) },
            scrollBehavior = topBarScroll,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .nestedScroll(topBarScroll.nestedScrollConnection)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            // 整体垂直居中：不再贴顶（用户要求「不用这么靠上，把整体都居中」）
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.height(8.dp))

        // ---------- 次级标题：登录/注册文案（大标题固定为「Demu 账户」）----------
        Text(
            text = when (mode) {
                0 -> "登录你的 Demu 账户"
                1 -> "注册你的 Demu 账户"
                else -> "重置密码"
            },
            style = MiuixTheme.textStyles.title1,
            color = MiuixTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))

        // ---------- 副标题行：白色说明 ----------
        Text(
            text = when (mode) {
                0 -> "登录后才能同步 Zepp 步数与使用自动化"
                1 -> "使用邮箱注册，验证码 10 分钟内有效"
                else -> "输入绑定邮箱获取验证码，重置后自动登录"
            },
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(26.dp))

        // ---------- 表单：直铺，不套大 Card（HyperOS 账户页同款）----------
        // 提交中整页由 FullScreenLoading 全屏覆盖（居中 64dp 转圈），此处正常渲染表单
        when (mode) {
            0 -> {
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
                    label = "密码",
                )
                Spacer(Modifier.height(4.dp))
                // 忘记密码：小字右对齐（用户要求「弄个小一点的一行字，放在右边」）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "忘记密码？",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable { mode = 2 }
                            .padding(vertical = 8.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { doLogin() },
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "登录")
                }
                Spacer(Modifier.height(12.dp))
                TextButton(
                    text = "没有账户？注册一个",
                    onClick = { mode = 1 },
                    colors = ButtonDefaults.textButtonColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            1 -> {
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
                    label = "密码（6-16 位）",
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TextField(
                        value = code,
                        onValueChange = { code = it.take(6) },
                        label = "验证码",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { doSendCode() },
                        enabled = sendCooldown == 0,
                        colors = ButtonDefaults.buttonColors(),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = if (sendCooldown > 0) "${sendCooldown}s" else "发送验证码",
                            fontSize = 14.sp,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                TextField(
                    value = nickname,
                    onValueChange = { nickname = it },
                    label = "昵称（可选）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "昵称只用于展示，留空将使用邮箱前缀，之后可在设置页修改。",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = { doRegister() },
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "注册并登录")
                }
                Spacer(Modifier.height(12.dp))
                TextButton(
                    text = "已有账户？直接登录",
                    onClick = { mode = 0 },
                    colors = ButtonDefaults.textButtonColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            else -> {
                TextField(
                    value = identifier,
                    onValueChange = { identifier = it },
                    label = "邮箱 / 用户名",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TextField(
                        value = code,
                        onValueChange = { code = it.take(6) },
                        label = "验证码",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { doSendResetCode() },
                        enabled = sendCooldown == 0,
                        colors = ButtonDefaults.buttonColors(),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = if (sendCooldown > 0) "${sendCooldown}s" else "发送验证码",
                            fontSize = 14.sp,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                PasswordField(
                    password = password,
                    onPasswordChange = { password = it },
                    visible = passwordVisible,
                    onVisibleChange = { passwordVisible = it },
                    label = "新密码（6-16 位）",
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = { doReset() },
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "重置并登录")
                }
                Spacer(Modifier.height(12.dp))
                TextButton(
                    text = "返回登录",
                    onClick = { mode = 0 },
                    colors = ButtonDefaults.textButtonColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

            Spacer(Modifier.height(48.dp))
        }
    }

    // 重置流程内：纯提示单按钮「我知道了」（HyperFlow 同款，无「忘记密码」按钮）
    if (dialogSimple) {
        HyperDialog(
            show = dialogVisible,
            title = dialogTitle,
            summary = dialogMessage,
            centered = true,
            onDismiss = { dialogVisible = false },
        ) {
            Button(
                onClick = { dialogVisible = false },
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("我知道了") }
        }
    } else {
        // 登录/注册错误弹窗：左白「忘记密码」跳重置，右蓝「我知道了」关闭（Miuix 双按钮贴底范式）
        ConfirmDialog(
            title = dialogTitle,
            message = dialogMessage,
            confirmText = "我知道了",
            cancelText = "忘记密码",
            show = dialogVisible,
            onDismiss = { dialogVisible = false },
            onConfirm = { dialogVisible = false },
            onCancel = {
                dialogVisible = false
                mode = 2
                password = ""
            },
        )
    }
}

@Composable
private fun PasswordField(
    password: String,
    onPasswordChange: (String) -> Unit,
    visible: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    label: String = "密码",
) {
    TextField(
        value = password,
        onValueChange = onPasswordChange,
        label = label,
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
