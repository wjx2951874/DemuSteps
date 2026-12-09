package com.demu.account.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.demu.steps.ui.DialogActionRow
import top.yukonga.miuix.kmp.layout.DialogDefaults
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Hide
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Show
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val EMAIL_RE = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
private val USERNAME_RE = Regex("^[a-z0-9_]{4,16}$")
private val CODE_RE = Regex("^\\d{6}$")

enum class DemuAuthMode { Login, Register, Reset }

/**
 * 统一的 Demu 账户页。
 *
 * 设计约束：
 * 1. 全屏二级页，Miuix TopAppBar + 大标题；表单直铺，不塞大卡片。
 * 2. 错误只显示在表单内，不再用弹窗，避免“重置页里出现忘记密码”的复用问题。
 * 3. “忘记密码”只在登录态出现；注册/重置态永远没有这个入口。
 * 4. 密码眼睛图标语义固定：明文时显示 Hide，密文时显示 Show。
 */
@Composable
fun DemuAccountScreen(
    api: DemuAuthApi,
    onLoggedIn: (DemuAuthSession) -> Unit,
    onClose: () -> Unit,
    subtitle: String = "一个账户，连接 DemuSteps、DemuConnect 等所有服务",
    initialMode: DemuAuthMode = DemuAuthMode.Login,
    showRegister: Boolean = true,
    showReset: Boolean = true,
    embedded: Boolean = false,
    showBrandHeader: Boolean = true,
    compactTitle: Boolean = false,
) {
    var mode by remember { mutableStateOf(initialMode) }
    var identifier by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var cooldown by remember { mutableIntStateOf(0) }
    var formError by remember { mutableStateOf<String?>(null) }
    var agreed by remember { mutableStateOf(false) }
    var legalDoc by remember { mutableStateOf<LegalDoc?>(null) }
    val scope = rememberCoroutineScope()

    fun resetError() {
        formError = null
    }

    fun fail(message: String) {
        formError = message
    }

    fun checkPassword(): Boolean {
        if (password.length !in 6..64) {
            fail("密码长度需为 6-64 位")
            return false
        }
        return true
    }

    fun sendCode(target: String, reset: Boolean) {
        val addr = target.trim()
        if (addr.isBlank()) {
            fail(if (reset) "请输入邮箱或用户名" else "请输入邮箱")
            return
        }
        if (!reset && !EMAIL_RE.matches(addr)) {
            fail("请输入正确的邮箱格式")
            return
        }
        loading = true
        formError = null
        scope.launch {
            try {
                if (reset) api.forgotCode(addr) else api.sendCode(addr)
                cooldown = 60
                for (left in 59 downTo 0) {
                    delay(1000)
                    cooldown = left
                    if (left == 0) break
                }
            } catch (e: Exception) {
                fail(e.message ?: "验证码发送失败")
            } finally {
                loading = false
            }
        }
    }

    fun login() {
        if (identifier.isBlank()) {
            fail("请输入邮箱或用户名")
            return
        }
        if (!checkPassword()) return
        if (!agreed) {
            fail("请先阅读并同意《Demu 统一账户服务协议》和《隐私政策》")
            return
        }
        loading = true
        formError = null
        scope.launch {
            try {
                onLoggedIn(api.login(identifier.trim(), password))
            } catch (e: Exception) {
                fail(e.message ?: "登录失败，请检查账号密码")
            } finally {
                loading = false
            }
        }
    }

    fun register() {
        if (!EMAIL_RE.matches(email.trim())) {
            fail("请输入正确的邮箱格式")
            return
        }
        if (!USERNAME_RE.matches(username.trim())) {
            fail("用户名需为 4-16 位小写字母、数字或下划线")
            return
        }
        if (!checkPassword()) return
        if (!CODE_RE.matches(code.trim())) {
            fail("请输入 6 位数字验证码")
            return
        }
        if (nickname.trim().length > 32) {
            fail("昵称最长 32 字符")
            return
        }
        if (!agreed) {
            fail("请先阅读并同意《Demu 统一账户服务协议》和《隐私政策》")
            return
        }
        loading = true
        formError = null
        scope.launch {
            try {
                onLoggedIn(
                    api.register(
                        email = email.trim(),
                        password = password,
                        username = username.trim(),
                        code = code.trim(),
                        nickname = nickname.trim(),
                    )
                )
            } catch (e: Exception) {
                fail(e.message ?: "注册失败，请稍后重试")
            } finally {
                loading = false
            }
        }
    }

    fun reset() {
        if (identifier.isBlank()) {
            fail("请输入邮箱或用户名")
            return
        }
        if (!CODE_RE.matches(code.trim())) {
            fail("请输入 6 位数字验证码")
            return
        }
        if (!checkPassword()) return
        loading = true
        formError = null
        scope.launch {
            try {
                onLoggedIn(api.resetPassword(identifier.trim(), code.trim(), password))
            } catch (e: Exception) {
                fail(e.message ?: "重置失败，请稍后重试")
            } finally {
                loading = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .then(if (embedded) Modifier else Modifier.statusBarsPadding())
            .background(MiuixTheme.colorScheme.surface),
    ) {
        val scroll = MiuixScrollBehavior()
        if (!embedded) {
            if (compactTitle) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = MiuixIcons.Back,
                            contentDescription = "返回",
                            tint = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            } else {
                TopAppBar(
                    title = "Demu 账户",
                    largeTitle = "Demu 账户",
                    scrollBehavior = scroll,
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(
                                imageVector = MiuixIcons.Back,
                                contentDescription = "返回",
                                tint = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    },
                )
            }
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding(),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .nestedScroll(scroll.nestedScrollConnection)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(if (compactTitle) 26.dp else 12.dp))
                if (!compactTitle && showBrandHeader) {
                    BrandHeader(subtitle)
                    Spacer(Modifier.height(16.dp))
                }

                Card(Modifier.fillMaxWidth(), cornerRadius = 24.dp) {
                    Column(Modifier.padding(20.dp)) {
                Text(
                    text = when (mode) {
                        DemuAuthMode.Login -> "登录你的 Demu 账户"
                        DemuAuthMode.Register -> "注册Demu账户"
                        DemuAuthMode.Reset -> "重置密码"
                    },
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when (mode) {
                        DemuAuthMode.Login -> "步数、自动化规则与设备配置随账户同步"
                        DemuAuthMode.Register -> "使用邮箱注册，验证码 10 分钟内有效"
                        DemuAuthMode.Reset -> "输入绑定邮箱或用户名获取验证码，重置后自动登录"
                    },
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(20.dp))

                formError?.let { message ->
                    Text(
                        text = message,
                        color = Color(0xFFE5484D),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                    )
                }

                when (mode) {
                    DemuAuthMode.Login -> {
                        TextField(
                            value = identifier,
                            onValueChange = { identifier = it; resetError() },
                            label = "邮箱或用户名",
                            singleLine = true,
                            enabled = !loading,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        PasswordField(
                            value = password,
                            onValueChange = { password = it; resetError() },
                            visible = passwordVisible,
                            onVisibleChange = { passwordVisible = it },
                            enabled = !loading,
                        )
                        Spacer(Modifier.height(2.dp))
                        if (showReset) Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Text(
                                text = "忘记密码？",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(vertical = 8.dp)
                                    .clickable {
                                        mode = DemuAuthMode.Reset
                                        password = ""
                                        formError = null
                                    },
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        AgreementRow(
                            checked = agreed,
                            onCheckedChange = { agreed = it },
                            onOpen = { legalDoc = it },
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { login() },
                            enabled = !loading,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("登录")
                        }
                        if (showRegister) {
                            Spacer(Modifier.height(10.dp))
                            TextButton(
                                text = "没有账户？注册一个",
                                onClick = {
                                    mode = DemuAuthMode.Register
                                    formError = null
                                },
                                colors = ButtonDefaults.textButtonColors(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    DemuAuthMode.Register -> {
                        TextField(
                            value = email,
                            onValueChange = { email = it; resetError() },
                            label = "邮箱",
                            singleLine = true,
                            enabled = !loading,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        TextField(
                            value = username,
                            onValueChange = { username = it; resetError() },
                            label = "用户名（4-16 位小写字母/数字/下划线）",
                            singleLine = true,
                            enabled = !loading,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        PasswordField(
                            value = password,
                            onValueChange = { password = it; resetError() },
                            visible = passwordVisible,
                            onVisibleChange = { passwordVisible = it },
                            enabled = !loading,
                            label = "密码（6-64 位）",
                        )
                        Spacer(Modifier.height(12.dp))
                        CodeRow(
                            code = code,
                            onCodeChange = { code = it.take(6); resetError() },
                            enabled = !loading,
                            cooldown = cooldown,
                            onSend = { sendCode(email, reset = false) },
                        )
                        Spacer(Modifier.height(12.dp))
                        TextField(
                            value = nickname,
                            onValueChange = { nickname = it; resetError() },
                            label = "昵称（可选）",
                            singleLine = true,
                            enabled = !loading,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "昵称只用于展示，留空会使用邮箱前缀。",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(14.dp))
                        AgreementRow(
                            checked = agreed,
                            onCheckedChange = { agreed = it },
                            onOpen = { legalDoc = it },
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { register() },
                            enabled = !loading,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("注册并登录")
                        }
                        Spacer(Modifier.height(10.dp))
                        TextButton(
                            text = "已有账户？直接登录",
                            onClick = {
                                mode = DemuAuthMode.Login
                                formError = null
                            },
                            colors = ButtonDefaults.textButtonColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    DemuAuthMode.Reset -> {
                        TextField(
                            value = identifier,
                            onValueChange = { identifier = it; resetError() },
                            label = "邮箱或用户名",
                            singleLine = true,
                            enabled = !loading,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        CodeRow(
                            code = code,
                            onCodeChange = { code = it.take(6); resetError() },
                            enabled = !loading,
                            cooldown = cooldown,
                            onSend = { sendCode(identifier, reset = true) },
                        )
                        Spacer(Modifier.height(12.dp))
                        PasswordField(
                            value = password,
                            onValueChange = { password = it; resetError() },
                            visible = passwordVisible,
                            onVisibleChange = { passwordVisible = it },
                            enabled = !loading,
                            label = "新密码（6-64 位）",
                        )
                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = { reset() },
                            enabled = !loading,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("重置并登录")
                        }
                        Spacer(Modifier.height(10.dp))
                        TextButton(
                            text = "返回登录",
                            onClick = {
                                mode = DemuAuthMode.Login
                                formError = null
                            },
                            colors = ButtonDefaults.textButtonColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                }
            }
            }

            if (loading) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.78f)),
                    contentAlignment = Alignment.Center,
                ) {
                    InfiniteProgressIndicator(size = 28.dp, color = MiuixTheme.colorScheme.onSurface)
                }
            }
        }
    }

    LegalWebDialog(legalDoc, onDismiss = { legalDoc = null })
}

enum class LegalDoc(val title: String, val url: String) {
    Terms("Demu 统一账户服务协议", "https://step.handemu.com/legal/account"),
    Privacy("隐私政策", "https://step.handemu.com/legal/privacy"),
}

@Composable
private fun LegalWebDialog(doc: LegalDoc?, onDismiss: () -> Unit) {
    if (doc == null) return
    val context = LocalContext.current
    // WebView 与弹窗卡片共用 Miuix 官方背景 / 前景色，避免深色模式下出现黑底突兀感。
    val cardBg = DialogDefaults.backgroundColor()
    val onSurface = MiuixTheme.colorScheme.onSurface
    val fgHex = String.format("%06X", onSurface.toArgb() and 0xFFFFFF)
    val bgHex = String.format("%06X", cardBg.toArgb() and 0xFFFFFF)
    val webView = remember(doc, fgHex, bgHex) {
        WebView(context).apply {
            webViewClient = WebViewClient()
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            setBackgroundColor(cardBg.toArgb())
            loadUrl("${doc.url}?embedded=1&fg=$fgHex&bg=$bgHex&t=" + System.currentTimeMillis())
        }
    }
    DisposableEffect(doc) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }
    // 登录页本身处于独立 Dialog 窗口内，Miuix OverlayDialog 依赖外层 Scaffold 的 overlay 宿主，
    // 在这一层挂不上宿主会不显示；这里自己开系统窗口（同 DemuSheetDialog / WindowConfirmDialog），
    // 卡片仍走 Miuix 官方背景与圆角，保持 MX 观感。
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
                    .heightIn(max = 620.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(cardBg)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {},
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = doc.title,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        color = onSurface,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(14.dp))
                    AndroidView(
                        factory = { webView },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(440.dp)
                            .clip(RoundedCornerShape(14.dp)),
                    )
                    Spacer(Modifier.height(14.dp))
                    DialogActionRow(
                        primaryText = "关闭",
                        onPrimary = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun AgreementRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpen: (LegalDoc) -> Unit,
) {
    val primary = MiuixTheme.colorScheme.primary
    val muted = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f)
    val linkColors = ButtonDefaults.textButtonColors(
        color = Color.Transparent,
        disabledColor = Color.Transparent,
        textColor = primary,
        disabledTextColor = muted,
    )
    val linkStyle = TextStyle(color = primary, fontSize = 13.5.sp, lineHeight = 19.sp)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            state = ToggleableState(checked),
            onClick = { onCheckedChange(!checked) },
        )
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "我已阅读并同意",
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                color = muted,
            )
            Spacer(Modifier.width(2.dp))
            TextButton(
                text = "《Demu 统一账户服务协议》",
                onClick = { onOpen(LegalDoc.Terms) },
                colors = linkColors,
                insideMargin = PaddingValues(0.dp),
                minWidth = 0.dp,
                minHeight = 0.dp,
                cornerRadius = 0.dp,
                textStyle = linkStyle,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "和",
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                color = muted,
            )
            Spacer(Modifier.width(4.dp))
            TextButton(
                text = "《隐私政策》",
                onClick = { onOpen(LegalDoc.Privacy) },
                colors = linkColors,
                insideMargin = PaddingValues(0.dp),
                minWidth = 0.dp,
                minHeight = 0.dp,
                cornerRadius = 0.dp,
                textStyle = linkStyle,
            )
        }
    }
}

@Composable
private fun BrandHeader(subtitle: String) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(48.dp)
                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "D",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "Demu 账户",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.5f),
            )
        }
    }
}

@Composable
private fun CodeRow(
    code: String,
    onCodeChange: (String) -> Unit,
    enabled: Boolean,
    cooldown: Int,
    onSend: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextField(
            value = code,
            onValueChange = onCodeChange,
            label = "验证码",
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
        Button(
            onClick = onSend,
            enabled = enabled && cooldown == 0,
            colors = ButtonDefaults.buttonColors(),
            modifier = Modifier.height(48.dp),
        ) {
            Text(
                text = if (cooldown > 0) "${cooldown}s" else "发送验证码",
                fontSize = 13.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    visible: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    enabled: Boolean,
    label: String = "密码",
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        singleLine = true,
        enabled = enabled,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { onVisibleChange(!visible) }, enabled = enabled) {
                Icon(
                    imageVector = if (visible) MiuixIcons.Hide else MiuixIcons.Show,
                    contentDescription = if (visible) "隐藏密码" else "显示密码",
                    tint = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}
