package com.demu.account.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.steps.ui.DialogActionRow
import com.demu.steps.ui.HyperDialog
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
            fail("请先阅读并同意《用户协议》和《隐私政策》")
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
            fail("请先阅读并同意《用户协议》和《隐私政策》")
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
                        DemuAuthMode.Login -> "登录后设备与配置归入 Demu 账户"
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

    HyperDialog(
        show = legalDoc != null,
        title = legalDoc?.title.orEmpty(),
        onDismiss = { legalDoc = null },
        bottomInset = 20.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = legalDoc?.body.orEmpty(),
                fontSize = 13.sp,
                lineHeight = 21.sp,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.78f),
            )
            Spacer(Modifier.height(16.dp))
        }
        DialogActionRow(
            primaryText = "我知道了",
            onPrimary = { legalDoc = null },
        )
    }
}

enum class LegalDoc(val title: String, val body: String) {
    Terms(
        title = "用户协议",
        body = "生效日期：2026 年 11 月 28 日\n\n" +
            "欢迎使用 Demu Steps（以下简称“本服务”）。本服务由 Demu（个人开发者，以下简称“我们”）运营，" +
            "提供 Zepp Life 步数同步、自动化刷步、积分充值与账户管理等功能，访问入口包括移动客户端与网页 step.handemu.com。\n\n" +
            "一、协议范围\n" +
            "1.1 本协议是你与我们之间就注册、登录和使用本服务达成的约定。你在登录或注册页面勾选同意，" +
            "即表示已完整阅读并接受本协议及《隐私政策》。\n" +
            "1.2 若你未满 18 周岁，应在监护人陪同下阅读，并在取得监护人同意后使用本服务。\n\n" +
            "二、账户\n" +
            "2.1 你需使用有效邮箱注册，并对账户名、密码及账户下的一切操作负责，请勿出借、转让或共享账户。\n" +
            "2.2 你应保证注册信息真实、准确。因信息错误导致无法接收验证码、无法找回密码等后果，由你自行承担。\n" +
            "2.3 如发现账户被他人未经授权使用，请立即修改密码并通过下方联系方式告知我们。\n\n" +
            "三、服务内容与使用规范\n" +
            "3.1 本服务通过 Zepp Life 相关接口提交步数数据，需你自愿绑定本人的 Zepp 账户；绑定凭证经加密后存储。\n" +
            "3.2 自动化规则与定时任务按你设定的时间、步数执行。因第三方服务调整、网络故障或设备离线导致执行失败，" +
            "我们会记录执行结果，但不承担由此产生的间接损失。\n" +
            "3.3 你不得利用本服务从事违法违规活动，包括但不限于伪造身份、攻击或干扰第三方服务、批量注册、" +
            "倒卖账户、利用自动化能力实施欺诈或侵害他人合法权益。\n" +
            "3.4 对异常调用、恶意获取积分或影响服务稳定的账户，我们有权采取限制功能、暂停或终止服务等措施。\n\n" +
            "四、积分与付费\n" +
            "4.1 积分用于兑换刷步次数等虚拟权益，不具有法定货币属性，不可兑换现金、不可转让。\n" +
            "4.2 充值页展示的价格、兑换比例与赠送规则以页面实时显示为准。因备注、订单号填写错误导致未到账的，" +
            "可凭支付凭证申请人工核对。\n" +
            "4.3 除法律另有规定或页面另有说明外，已消耗的积分不予退还。\n\n" +
            "五、知识产权\n" +
            "5.1 本服务的软件、界面、文案等权利归我们或相关权利人所有。未经许可，不得复制、反编译、" +
            "二次分发或用于商业用途。\n" +
            "5.2 你在使用中提交的步数记录、规则配置等数据归你所有，我们仅为提供服务之目的处理。\n\n" +
            "六、免责与责任限制\n" +
            "6.1 本服务按“现状”提供。我们会尽合理努力保障可用性，但不承诺服务完全不中断、无错误。\n" +
            "6.2 因不可抗力、第三方服务中断、网络攻击、你的设备或网络原因造成的损失，我们在法律允许的范围内不承担责任。\n" +
            "6.3 本服务为辅助记录工具，步数结果不作为医疗、保险、薪酬或任何第三方评定的依据。\n\n" +
            "七、协议变更与终止\n" +
            "7.1 我们可能根据功能调整或法律要求更新本协议，更新后会在应用内提示；继续使用视为接受更新后的协议。\n" +
            "7.2 你可随时停止使用并申请注销账户。注销后，除法律要求保留的信息外，我们将删除或匿名化你的数据。\n\n" +
            "八、法律适用与争议解决\n" +
            "8.1 本协议的订立、生效、履行与解释适用中华人民共和国法律。\n" +
            "8.2 因本协议产生的争议，双方应友好协商解决；协商不成的，可向服务提供方所在地有管辖权的人民法院提起诉讼。\n\n" +
            "九、联系我们\n" +
            "如对本协议有疑问，可通过邮箱 support@handemu.com 或应用内“设置 - 关于”中的联系方式与我们联系，" +
            "我们将在 15 个工作日内答复。",
    ),
    Privacy(
        title = "隐私政策",
        body = "生效日期：2026 年 11 月 28 日\n\n" +
            "Demu Steps 重视你的个人信息保护。本政策说明我们收集哪些信息、如何使用与保护，以及你享有的权利。\n\n" +
            "一、我们收集的信息\n" +
            "1.1 账户信息：注册邮箱、用户名、昵称、密码（仅保存不可逆哈希值）、你主动上传的头像。\n" +
            "1.2 第三方账户信息：你主动绑定 Zepp 账户时提交的账号与密码，经加密后存储，仅用于代你提交步数。\n" +
            "1.3 业务数据：刷步记录（时间、步数、来源、关联的自动化规则）、自动化规则配置、积分余额与充值订单信息。\n" +
            "1.4 设备与日志：为保障安全与排查故障，服务器会记录访问时间、IP 地址、请求路径、客户端版本与错误日志。\n\n" +
            "二、我们如何使用信息\n" +
            "2.1 提供账户注册、登录、找回密码与身份校验。\n" +
            "2.2 执行刷步与定时任务，展示历史记录与统计。\n" +
            "2.3 计算积分、核对充值、处理售后与申诉。\n" +
            "2.4 安全风控、反滥用、故障排查与服务优化。\n" +
            "2.5 向你发送验证码、服务通知等必要信息；不会发送与你无关的营销信息。\n\n" +
            "三、存储与保护\n" +
            "3.1 数据存储于中华人民共和国境内的云服务器；Zepp 凭证与账户密码采用加密存储，传输使用 HTTPS。\n" +
            "3.2 我们采取访问控制、最小权限、日志审计等措施，但互联网环境无法保证绝对安全。\n" +
            "3.3 账户信息在账户存续期间保留；刷步记录默认保留 12 个月；注销后 30 日内删除或匿名化，法律另有规定的除外。\n\n" +
            "四、共享、委托处理与公开披露\n" +
            "4.1 为完成步数同步，需将你绑定的 Zepp 账户凭证与步数提交至 Zepp Life 相关服务。\n" +
            "4.2 我们使用云服务器、对象存储、邮件送达、支付与内容分发等第三方服务商，仅向其提供完成服务所必需的信息。\n" +
            "4.3 除法律法规要求或司法机关、行政机关依法调取外，我们不会公开披露你的个人信息。\n" +
            "4.4 我们不会出售你的个人信息。\n\n" +
            "五、你的权利\n" +
            "5.1 你有权查询、更正你的账户资料与业务数据。\n" +
            "5.2 你有权删除刷步记录、解绑 Zepp 账户、注销账户。\n" +
            "5.3 你可通过应用内渠道提出查阅、复制、删除或撤回同意的请求，我们将在 15 个工作日内处理。\n\n" +
            "六、未成年人保护\n" +
            "6.1 本服务主要面向成年人。未满 14 周岁的儿童不应自行注册；未满 18 周岁的未成年人应在监护人同意与指导下使用。\n" +
            "6.2 如我们发现在未取得监护人同意的情况下收集了儿童个人信息，将尽快删除。\n\n" +
            "七、本地存储\n" +
            "网页端使用浏览器本地存储保存登录凭证与界面偏好，用于维持登录状态；你可在浏览器中清除，清除后需重新登录。\n\n" +
            "八、本政策更新\n" +
            "政策更新后会在应用内或网页端提示；涉及处理目的、方式或信息类型的重大变更，会重新征得你的同意。\n\n" +
            "九、联系我们\n" +
            "个人信息保护相关请求可通过邮箱 support@handemu.com 或应用内“设置 - 关于”中的联系方式提出，" +
            "我们将在 15 个工作日内答复。",
    ),
}

@Composable
private fun AgreementRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpen: (LegalDoc) -> Unit,
) {
    val primary = MiuixTheme.colorScheme.primary
    val muted = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f)
    val shape = RoundedCornerShape(4.5.dp)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clickable { onCheckedChange(!checked) },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(17.dp)
                    .background(if (checked) primary else Color.Transparent, shape)
                    .border(1.dp, if (checked) primary else muted.copy(alpha = 0.4f), shape),
                contentAlignment = Alignment.Center,
            ) {
                if (checked) {
                    Icon(
                        imageVector = MiuixIcons.Ok,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        Text(
            text = buildAnnotatedString {
                append("我已阅读并同意")
                withLink(
                    LinkAnnotation.Clickable(
                        tag = "terms",
                        styles = TextLinkStyles(SpanStyle(color = primary)),
                        linkInteractionListener = object : LinkInteractionListener {
                            override fun onClick(link: LinkAnnotation) {
                                onOpen(LegalDoc.Terms)
                            }
                        },
                    ),
                ) { append("《用户协议》") }
                append("和")
                withLink(
                    LinkAnnotation.Clickable(
                        tag = "privacy",
                        styles = TextLinkStyles(SpanStyle(color = primary)),
                        linkInteractionListener = object : LinkInteractionListener {
                            override fun onClick(link: LinkAnnotation) {
                                onOpen(LegalDoc.Privacy)
                            }
                        },
                    ),
                ) { append("《隐私政策》") }
            },
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = muted,
            modifier = Modifier.weight(1f),
        )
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
