package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.launch
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.DrawableRes
import com.demu.steps.R
import com.demu.account.ui.DemuAccountCard
import com.demu.account.ui.DemuAccountPage
import com.demu.account.ui.DemuProfile
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import com.demu.steps.api.MeOut
import com.demu.steps.api.unauthorized
import com.demu.steps.data.Store
import kotlinx.serialization.json.Json
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.icon.extended.Contacts
import top.yukonga.miuix.kmp.icon.extended.More
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlaySpinnerPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 设置 Tab，分四组（HyperFlow beta 风格：全部用 ArrowPreference 循环切换 / SwitchPreference，
 * 废弃 OverlaySpinnerPreference 下拉选择器——点击即生效 + summary 实时可视化）：
 * - 账户：登录/注册、账户信息、退出登录
 * - 外观：只放一条「主题与显示」入口 ArrowPreference，点击进独立二级页 `AppearanceScreen`
 *        （与 HyperFlow beta 的 Route.Theme / ThemeSettingsScreen 同款：深色模式 ArrowPreference
 *        + 悬浮导航栏 Switch + 液态玻璃 Switch（仅悬浮开启时显示）都在二级页里，主页不摊开）
 * - 服务器：固定 https://step.handemu.com（不提供手动地址输入；旧 SharedPreferences 残留地址曾致「网络错误」）
 * - 关于：版本、作者、源代码、隐私说明
 */
@Composable
fun SettingsTab(
    token: String?,
    onTokenUpdate: (String) -> Unit = {},
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    barStyle: Int,
    onBarStyleChange: (Int) -> Unit,
    onLoginRequested: () -> Unit,
    onLogout: () -> Unit,
    onSessionExpired: () -> Unit,
    onError: (String, String) -> Unit,
    onSubPageChange: (Boolean) -> Unit,
) {
    // 先展示本地缓存（跨境拉取慢，避免进设置页等半天），后台静默刷新
    var me by remember {
        mutableStateOf<MeOut?>(
            Store.meCache?.let { c ->
                runCatching { Json { ignoreUnknownKeys = true }.decodeFromString<MeOut>(c) }.getOrNull()
            }
        )
    }
    var accountPage by remember { mutableStateOf(false) }
    var adminPage by remember { mutableStateOf(false) }
    var pointsPage by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    // 头像操作菜单：修改 / 清除 / 恢复上一次
    var showAvatarMenu by remember { mutableStateOf(false) }
    // 积分余额（设置页入口 summary 展示）：先读本地缓存秒显，再静默刷新
    var pointsBalance by remember {
        mutableStateOf(
            Store.pointsCache?.let {
                runCatching {
                    kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                        .decodeFromString<com.demu.steps.api.PointsOut>(it).points
                }.getOrNull()
            }
        )
    }
    var pointsUsedToday by remember {
        mutableStateOf(
            Store.pointsCache?.let {
                runCatching {
                    kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                        .decodeFromString<com.demu.steps.api.PointsOut>(it).usedToday
                }.getOrNull()
            }
        )
    }

    // 昵称编辑（Worker PATCH /api/auth/profile 已支持）
    var editNickname by remember { mutableStateOf(false) }
    var nicknameInput by remember { mutableStateOf("") }
    var savingNickname by remember { mutableStateOf(false) }

    // 崩溃日志（存在时设置页才显示入口）
    var crashPage by remember { mutableStateOf(false) }
    var crashText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { crashText = PlatformHooks.readCrash() }
    // 使用教程二级页
    var guidePage by remember { mutableStateOf(false) }
    // 二级页走独立窗口：主界面顶栏/底栏不再隐藏（隐藏即重排，退出时就是那一下闪）
    LaunchedEffect(accountPage, adminPage, pointsPage, crashPage, guidePage) {
        onSubPageChange(accountPage || adminPage || pointsPage || crashPage || guidePage)
    }
    // 系统返回：二级页返回列表，不直接退出应用
    DemuBackHandler(enabled = accountPage || adminPage || pointsPage || crashPage || guidePage) {
        if (accountPage) accountPage = false
        if (adminPage) adminPage = false
        if (pointsPage) pointsPage = false
        if (crashPage) crashPage = false
        if (guidePage) guidePage = false
    }

    val sScroll = rememberScrollState()
    val scope = rememberCoroutineScope()

    /** 用最新账户资料刷新本地状态与缓存，头像以账户为准 */
    fun applyMe(fresh: MeOut) {
        me = fresh
        Store.meCache = runCatching {
            Json { ignoreUnknownKeys = true }.encodeToString(MeOut.serializer(), fresh)
        }.getOrNull()
        fresh.avatar?.let { Store.avatar = it }
    }

    /** 修改头像：打开系统相册；取消（dataUrl 为空）不上传、不清空、不弹提示 */
    fun pickNewAvatar() {
        showAvatarMenu = false
        PlatformHooks.pickImage { dataUrl ->
            val t = token ?: return@pickImage
            if (dataUrl == null) return@pickImage
            scope.launch {
                runCatching { Api.updateAvatar(t, dataUrl) }
                    .onSuccess { applyMe(it); PlatformHooks.toast("头像已同步到 Demu 账户") }
                    .onFailure { PlatformHooks.toast("同步失败：${it.message?.toUserMessage() ?: "网络异常"}") }
            }
        }
    }

    /** 清除头像：主动操作才清空，旧图入历史可恢复 */
    fun clearCurrentAvatar() {
        val t = token ?: return
        showAvatarMenu = false
        scope.launch {
            runCatching { Api.updateAvatar(t, null) }
                .onSuccess { applyMe(it); PlatformHooks.toast("头像已清除") }
                .onFailure { PlatformHooks.toast("操作失败：${it.message?.toUserMessage() ?: "网络异常"}") }
        }
    }

    /** 恢复上一次头像 */
    fun restorePreviousAvatar() {
        val t = token ?: return
        showAvatarMenu = false
        scope.launch {
            runCatching { Api.restoreAvatar(t) }
                .onSuccess { applyMe(it); PlatformHooks.toast("已恢复上一次头像") }
                .onFailure { PlatformHooks.toast("恢复失败：${it.message?.toUserMessage() ?: "网络异常"}") }
        }
    }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val crashScroll = MiuixScrollBehavior()
    val accountScroll = MiuixScrollBehavior()
    val guideScroll = MiuixScrollBehavior()
    // 滚动 tick：只服务液态玻璃 backdrop 重录；非液态模式短路，避免每帧整屏重绘
    LaunchedEffect(sScroll, barStyle) {
        if (barStyle != 2) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { sScroll.value }.collect { ScrollTick.value++ }
    }

    LaunchedEffect(token) {
        if (token == null) {
            me = null
            return@LaunchedEffect
        }
        try {
            me = Api.me(token)
            // 头像以账户为准（换设备 / 网页端上传过的都能显示）
            me?.avatar?.let { Store.avatar = it }
            // 成功即写缓存：下次进设置页秒显
            Store.meCache = runCatching {
                Json { ignoreUnknownKeys = true }.encodeToString(MeOut.serializer(), me!!)
            }.getOrNull()
            // 顺带拉积分余额（入口 summary 展示；失败静默，不影响设置页）
            runCatching {
                val p = Api.pointsBalance(token)
                pointsBalance = p.points
                pointsUsedToday = p.usedToday
                Store.pointsCache = kotlinx.serialization.json.Json { encodeDefaults = true }
                    .encodeToString(com.demu.steps.api.PointsOut.serializer(), p)
            }
        } catch (e: ApiException) {
            if (e.unauthorized) onSessionExpired() else onError("加载失败", e.message ?: "无法获取账户信息")
        } catch (e: Exception) {
            // 有缓存时静默失败（用户要求不弹网错打扰），无缓存才提示
            if (Store.meCache == null) onError("网络错误", "无法连接服务器，请检查网络后重试")
        }
    }

    // ---------- 头像操作菜单（修改 / 清除 / 恢复上一次） ----------
    HyperDialog(
        show = showAvatarMenu,
        title = "头像",
        onDismiss = { showAvatarMenu = false },
    ) {
        TextButton(
            text = "修改头像",
            onClick = { pickNewAvatar() },
            colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        TextButton(
            text = "恢复上一次头像",
            onClick = { restorePreviousAvatar() },
            enabled = me?.avatarPrevious != null,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        TextButton(
            text = "清除头像",
            onClick = { clearCurrentAvatar() },
            colors = ButtonDefaults.textButtonColors(
                color = MiuixTheme.colorScheme.error,
                textColor = MiuixTheme.colorScheme.error,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(20.dp))
        TextButton(
            text = "取消",
            onClick = { showAvatarMenu = false },
            modifier = Modifier.fillMaxWidth(),
        )
    }

    fun browse(url: String) {
        PlatformHooks.openUrl(url)
    }

    // ---------- 崩溃日志页（真机闪退后无需 adb 即可看到堆栈） ----------
    if (crashPage) {
        // 二级页统一走独立窗口：主界面不隐藏顶栏/底栏，退出时不整页重排
        SubPageWindow(show = true, onDismiss = { crashPage = false }) {
        Scaffold(
            containerColor = MiuixTheme.colorScheme.surface,
            modifier = Modifier.fillMaxSize().nestedScroll(crashScroll.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    largeTitle = "崩溃日志",
                    scrollBehavior = crashScroll,
                    title = "崩溃日志",
                    navigationIcon = { MiuixBackButton(onClick = { crashPage = false }) },
                )
            },
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(16.dp),
            ) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        Text(text = crashText ?: "暂无崩溃记录", fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { PlatformHooks.copyText(crashText.orEmpty()) },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    ) { Text("复制全部") }
                    Spacer(Modifier.width(12.dp))
                    Button(
                        onClick = {
                            PlatformHooks.clearCrash()
                            crashText = null
                            crashPage = false
                        },
                        colors = ButtonDefaults.buttonColors(),
                        modifier = Modifier.weight(1f),
                    ) { Text("清除") }
                }
            }
        }
        }
    } else if (guidePage) {
        SubPageWindow(show = true, onDismiss = { guidePage = false }) {
        Scaffold(
            containerColor = MiuixTheme.colorScheme.surface,
            modifier = Modifier.fillMaxSize().nestedScroll(guideScroll.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    largeTitle = "使用教程",
                    scrollBehavior = guideScroll,
                    title = "使用教程",
                    navigationIcon = { MiuixBackButton(onClick = { guidePage = false }) },
                )
            },
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                GuideSectionTitle("一、注册并登录 Demu 账户")
                GuideBody("在网页或安卓 App 上注册并登录 Demu 账户。")

                GuideSectionTitle("二、注册 Zepp Life 账号并与 Demu 刷步关联")
                GuideBody("Demu 刷步只能修改 Zepp Life 账户里的步数，所以需要先注册一个 Zepp Life 账号并绑定至 Demu 刷步。")
                GuideSub("注册 Zepp Life 账户")
                GuideBody("1. 在应用商店下载「Zepp Life（原小米运动）」，打开后在登录页点底部「注册」，地区选「中国大陆」（注册后不能再改）。")
                GuideBody("2. 用邮箱注册并设置登录密码；邮箱和密码一定要记牢，后面在 Demu 刷步绑定账号时要填。")
                GuideBody("3. 勾选「我已阅读并同意」相关协议后提交。不要用 Apple、小米、微信等第三方账号一键登录，否则 Demu 没法用账号密码绑定。")
                GuideImage(R.drawable.guide_login, "① Zepp Life 登录页：点底部「注册」进入注册")
                GuideImage(R.drawable.guide_register, "② 注册页：选中国大陆，用邮箱注册、设密码并牢记，勾选协议后提交")
                GuideSub("绑定到 Demu 刷步")
                GuideBody("回到 Demu 新增账号：填写 Zepp Life 的邮箱、登录密码和备注（如「主号」），提交后系统先校验账密是否正确。绑定一个 Zepp Life 账号扣 5 积分；新注册赠送 10 积分试用；一个 Zepp Life 账号只能绑定在一个 Demu 账户下。")

                GuideSectionTitle("三、绑定第三方平台")
                GuideBody("若希望步数出现在微信运动、支付宝运动等平台，需先在 Zepp Life 里完成授权绑定。")
                GuideBody("1. 打开 Zepp Life，进入「我的 → 第三方接入」，选择要同步的平台：微信在扫码后按提示关注「华米科技」公众号并完成绑定；支付宝跳转后点「确认授权」。")
                GuideBody("2. 首次绑定后刷步数据有延迟，直接到对应平台的运动页面查看即可。")
                GuideNote("QQ 运动暂不支持同步；部分用户的微信/支付宝账号可能被平台风控，可能步数不同步、被平台暂时封禁步数排名等功能，届时请暂停使用本工具至功能恢复。")

                GuideSectionTitle("四、手动刷步")
                GuideBody("可在安卓 App 或网页上操作。")
                GuideBody("1. 在账号卡片点「刷步」，可选固定步数，或在随机区间内自动取值。")
                GuideBody("2. 提交后等待结果：成功后步数写入 Zepp Life，会同步到第三节已绑定的平台。")
                GuideBody("3. 可在「执行记录」里查看每次刷步的步数、时间、来源和结果，其中失败的刷步会显示原因。")

                GuideSectionTitle("五、自动化刷步")
                GuideBody("1. 新建规则，选择生效账号、步数方式和执行时间（每天 / 每周指定日期 / 每月指定日期 / 其他自定义规则），保存后自动生效。")
                GuideBody("2. 远端服务器将会按照自动化规则自动执行，可在记录里查看执行情况；规则随时可开关、编辑或删除。")

                GuideSectionTitle("六、iOS 快捷指令")
                GuideBody("除网页外，iPhone 还能用「快捷指令」调用服务：")
                GuideBody("1. 根据指引前往网页注册 Demu 账户，并在快捷指令中输入 Demu 账号和密码以获取令牌（后期可在网页中管理用户令牌）。")
                GuideBody("2. 在 iOS「快捷指令」里根据提示为指定 Zepp Life 账户按照自定义规则刷步。")
                GuideBody("3. 可加到主屏幕或小组件，一键运行。")

                GuideSectionTitle("七、常见问题")
                GuideBody("提交成功但平台看不到步数：先确认 Zepp Life 第三方已绑定（若已绑定仍未同步，可能账号被第三方平台风控，建议过一段时间再使用本工具）；数据有延迟，稍后再看。")
                GuideBody("提示「账号或密码错误」：确认 Zepp Life 是用账号密码登录，而不是微信 / 小米一键登录；可在 Zepp Life 内重置密码后再填。")
                GuideBody("提示积分不足：进「积分中心」通过兑换码或爱发电订单充值；刷步失败不扣费。")
                GuideBody("长期不同步：可在 Zepp Life 内注销后重新注册，重新完成第三方绑定，再回 Demu 绑定。")
                GuideNote("服务规则按当前方案执行，平台保留调整权；具体积分与扣费以「积分中心」展示为准。")
            }
        }
        }
    } else if (adminPage && token != null && me?.isAdmin == true) {
        SubPageWindow(show = true, onDismiss = { adminPage = false }) {
        AdminPage(
            token = token,
            onBack = { adminPage = false },
            onError = { title, msg -> onError(title, msg) },
        )
        }
    } else if (pointsPage && token != null) {
        SubPageWindow(show = true, onDismiss = { pointsPage = false }) {
        PointsPage(
            token = token,
            onBack = {
                pointsPage = false
                // 返回后刷新余额 summary
                scope.launch {
                    runCatching {
                        val p = Api.pointsBalance(token)
                        pointsBalance = p.points
                        pointsUsedToday = p.usedToday
                    }
                }
            },
            onSessionExpired = onSessionExpired,
            onError = onError,
        )
        }
    } else if (accountPage && token != null && me != null) {
        // 共享 Demu 账户 UI（demu-account-ui）：头像 / 昵称 / 邮箱 / 密码 / 退出都在组件里，
        // Steps 只给回调，不再自己拼一套表单，免得各 App 界面越走越偏。
        val t = token!!
        // 退出确认框：二级页现在画在主窗口里（见 SubPageWindow 注释），
        // Miuix 的 OverlayDialog 宿主就在同一个窗口的根 Scaffold 上，
        // 所以这里直接用原生 ConfirmDialog 即可，弹层正常显示在二级页之上。
        SubPageWindow(
            show = true,
            onDismiss = { accountPage = false },
            overlay = {
                ConfirmDialog(
                    title = "退出登录",
                    message = "确定退出当前账户吗？",
                    confirmText = "退出",
                    cancelText = "取消",
                    confirmDanger = true,
                    show = showLogoutConfirm,
                    onDismiss = { showLogoutConfirm = false },
                    onConfirm = {
                        showLogoutConfirm = false
                        accountPage = false
                        onLogout()
                    },
                )
            },
        ) {
        DemuAccountPage(
            profile = DemuProfile(
                nickname = me?.nickname ?: "",
                username = me?.username ?: "",
                email = me?.email ?: "",
                avatarUrl = me?.avatar ?: "",
                createdAt = me?.createdAt ?: "",
            ),
            onBack = { accountPage = false },
            onLogout = { showLogoutConfirm = true },
            onUpdateNickname = { newName ->
                val name = newName.trim()
                if (name.isBlank()) {
                    onError("提示", "昵称不能为空")
                } else {
                    savingNickname = true
                    scope.launch {
                        try {
                            me = Api.updateProfile(t, name)
                            Store.meCache = runCatching {
                                Json { ignoreUnknownKeys = true }
                                    .encodeToString(MeOut.serializer(), me!!)
                            }.getOrNull()
                        } catch (e: ApiException) {
                            if (e.unauthorized) onSessionExpired() else onError("保存失败", e.message ?: "昵称修改失败")
                        } catch (_: Exception) {
                            onError("保存失败", "网络错误，请稍后重试")
                        }
                        savingNickname = false
                    }
                }
            },
            onPickAvatar = { showAvatarMenu = true },
            // 换绑邮箱：旧邮箱 + 新邮箱各一个验证码（服务端限制一个月一次）
            onSendEmailCode = { target, newEmail ->
                Api.sendChangeEmailCode(t, target, newEmail)
            },
            onChangeEmail = { oldCode, newCode, newEmail ->
                val fresh = Api.changeEmail(t, oldCode, newCode, newEmail)
                me = fresh
                Store.meCache = runCatching {
                    Json { ignoreUnknownKeys = true }.encodeToString(MeOut.serializer(), fresh)
                }.getOrNull()
                DemuProfile(
                    nickname = fresh.nickname ?: "",
                    username = fresh.username ?: "",
                    email = fresh.email,
                    avatarUrl = fresh.avatar ?: "",
                    createdAt = fresh.createdAt ?: "",
                )
            },
            // 修改密码：服务端让旧 token 全部失效并下发新 token，这里必须写回，否则后续请求全 401
            onChangePassword = { oldPwd, newPwd ->
                val r = Api.changePassword(t, oldPwd, newPwd)
                Store.token = r.token
                onTokenUpdate(r.token)
                r.message.ifBlank { "密码已更新" }
            },
            // 忘记密码：邮箱验证码重置（不需要旧密码），成功后同样写回新 token
            onSendResetCode = {
                Api.forgotCode(me?.email ?: "")
                "验证码已发送到当前邮箱"
            },
            onResetPassword = { code, newPwd ->
                val r = Api.resetPassword(me?.email ?: "", code, newPwd)
                Store.token = r.token
                onTokenUpdate(r.token)
                r.token
            },
            savingNickname = savingNickname,
        )
        }
    } else {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(sScroll)
            .padding(16.dp),
    ) {
        // 页面大标题已移到 MainScreen 的 Miuix TopAppBar（largeTitle），见 StepTab 同款注释。
        // ---------- 账户（共享 DemuAccountCard：Steps 当前账号卡样式） ----------
        GroupTitle("账户")
        val accountProfile = if (token != null) {
            DemuProfile(
                nickname = me?.nickname ?: "",
                username = me?.username ?: "",
                email = me?.email ?: "",
                createdAt = me?.createdAt ?: "",
            )
        } else null
        DemuAccountCard(
            profile = accountProfile,
            onClick = {
                if (token == null) onLoginRequested() else accountPage = true
            },
            avatar = if (token != null) {
                { size ->
                    DemuAvatar(
                        size = size,
                        editable = false,
                        onClick = { showAvatarMenu = true },
                    )
                }
            } else null,
        )
        // 积分中心：并入「账户」分组，用设置项行样式（标题 + 右侧数值 + 箭头，和版本号那一行一致）
        if (token != null) {
            Spacer(Modifier.height(8.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "积分中心",
                    summary = pointsBalance?.let { "$it 积分" } ?: "",
                    onClick = { pointsPage = true },
                )
            }

            // 管理员入口：紧跟在积分中心下面，同一分组内，不再单开「平台管理」分组
            if (me?.isAdmin == true) {
                Spacer(Modifier.height(8.dp))
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = "管理后台",
                        summary = "用户管理 · 兑换码 · 订单核销 · 执行记录",
                        onClick = { adminPage = true },
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        // ---------- 主题（与 HyperFlow beta66 SettingsScreen 逐行一致） ----------
        GroupTitle("主题")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column {
                // 界面外观：跟随系统 / 浅色 / 深色
                // （页内 Overlay 气泡，Scaffold 宿主托管，KSU 下不闪退；
                //   WindowSpinnerPreference 另开独立 window 在 KSU 环境弹不出/闪退，已弃用）
                val themeOptions = listOf("跟随系统", "浅色", "深色")
                val themeIndex = themeMode.coerceIn(0, 2)
                OverlaySpinnerPreference(
                    title = "界面外观",
                    summary = "可单独设置App的界面外观",
                    items = themeOptions.mapIndexed { i, label ->
                        DropdownItem(
                            text = label,
                            selected = i == themeIndex,
                            onClick = { onThemeModeChange(i) },
                        )
                    },
                    selectedIndex = themeIndex,
                    onSelectedIndexChange = { i -> onThemeModeChange(i) },
                )

                // 底栏形态：默认 / 悬浮 / 液态玻璃（外观同款 OverlaySpinnerPreference 勾选式）
                // 这就是切换液态玻璃的地方：点开下拉直接三选一，当前项打勾
                val barOptions = listOf("默认", "悬浮", "液态玻璃")
                val barIndex = barStyle.coerceIn(0, 2)
                OverlaySpinnerPreference(
                    title = "底栏形态",
                    summary = "悬浮导航栏为胶囊样式，液态玻璃带模糊背景",
                    items = barOptions.mapIndexed { i, label ->
                        DropdownItem(
                            text = label,
                            selected = i == barIndex,
                            onClick = { onBarStyleChange(i) },
                        )
                    },
                    selectedIndex = barIndex,
                    onSelectedIndexChange = { i -> onBarStyleChange(i) },
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        // ---------- 关于 ----------
        GroupTitle("关于")
        Card(modifier = Modifier.fillMaxWidth()) {
            ArrowPreference(
                title = "版本号",
                summary = PlatformHooks.versionName,
                onClick = {},
            )
            ArrowPreference(
                title = "作者",
                summary = "酷安 @翰德姆",
                onClick = { browse("https://www.coolapk.com/u/4112338") },
            )
            ArrowPreference(
                title = "查看源代码",
                summary = "GitHub 私有仓库",
                onClick = { browse("https://github.com/wjx2951874/DemuSteps") },
            )
            ArrowPreference(
                title = "隐私政策",
                onClick = { browse("https://step.handemu.com/legal/privacy") },
            )
            ArrowPreference(
                title = "使用教程",
                summary = "Zepp 绑定 · 刷步 · 定时 · 快捷指令",
                onClick = { guidePage = true },
            )
            if (crashText != null) {
                ArrowPreference(
                    title = "崩溃日志",
                    summary = "上次崩溃的堆栈，点开可复制发给作者",
                    onClick = { crashPage = true },
                )
            }
        }
        Spacer(Modifier.height(24.dp))

        Spacer(Modifier.height(if (barStyle != 0) 96.dp else 0.dp))
    }
    }

    // 昵称保存中：全屏加载（居中 64dp 大转圈）
    FullScreenLoading(show = savingNickname)

}

/** 只读信息行（Miuix 原生文字，无箭头不可点）：用于邮箱/用户名/注册时间等静态字段 */
@Composable
private fun InfoRow(title: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackground,
        )
    }
}

/** 教程小节标题：body1 加粗 */
@Composable
private fun GuideSectionTitle(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body1,
        fontWeight = FontWeight.Bold,
        color = MiuixTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
    )
}

/** 教程小节标题：body2 加粗，次于章节标题 */
@Composable
private fun GuideSub(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        fontWeight = FontWeight.Bold,
        color = MiuixTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
    )
}

/** 教程正文：body2 常规行距 */
@Composable
private fun GuideBody(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onBackground,
        modifier = Modifier.padding(vertical = 3.dp),
    )
}

/** 教程备注：浅灰卡片 + 次要色小字 */
@Composable
private fun GuideNote(text: String) {
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            modifier = Modifier.padding(12.dp),
        )
    }
}

/** 教程配图：圆角截图 + 次要色图注 */
@Composable
private fun GuideImage(@DrawableRes resId: Int, caption: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Image(
            painter = painterResource(resId),
            contentDescription = caption,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp)),
        )
        Text(
            text = caption,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
