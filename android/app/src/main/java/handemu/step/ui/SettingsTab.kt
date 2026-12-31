package com.handemu.step.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.account.ui.DemuAccountCard
import com.demu.account.ui.DemuAccountPage
import com.demu.account.ui.DemuProfile
import com.handemu.step.api.Api
import com.handemu.step.api.ApiException
import com.handemu.step.api.GroupBindingItem
import com.handemu.step.api.GroupJoinOut
import com.handemu.step.api.MeOut
import com.handemu.step.api.PointsOut
import com.handemu.step.api.StepsAccountApi
import com.handemu.step.api.unauthorized
import com.handemu.step.data.Store
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.icon.extended.Contacts
import top.yukonga.miuix.kmp.icon.extended.More
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlaySpinnerPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 前台存活期同步云端头像 / 资料 / 积分的间隔：15 分钟 */
private const val ACCOUNT_SYNC_INTERVAL_MS = 15 * 60 * 1000L

/**
 * 设置 Tab，分四组（HyperFlow beta 风格：全部用 ArrowPreference 循环切换 / SwitchPreference，
 * 废弃 OverlaySpinnerPreference 下拉选择器——点击即生效 + summary 实时可视化）：
 * - 账户：登录/注册、账户信息、退出登录
 * - 外观：只放一条「主题与显示」入口 ArrowPreference，点击进独立二级页 `AppearanceScreen`
 *        （与 HyperFlow beta 的 Route.Theme / ThemeSettingsScreen 同款：深色模式 ArrowPreference
 *        + 悬浮导航栏 Switch + 液态玻璃 Switch（仅悬浮开启时显示）都在二级页里，主页不摊开）
 * - 服务器：固定 https://step.handemu.com（不提供手动地址输入；旧 SharedPreferences 残留地址曾致「网络错误」）
 * - 关于：版本号、检测更新、教程、隐私政策、账户协议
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
    /** 打开使用教程二级页 */
    onOpenGuide: () -> Unit = {},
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
                        .decodeFromString<com.handemu.step.api.PointsOut>(it).points
                }.getOrNull()
            }
        )
    }
    var pointsUsedToday by remember {
        mutableStateOf(
            Store.pointsCache?.let {
                runCatching {
                    kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                        .decodeFromString<com.handemu.step.api.PointsOut>(it).usedToday
                }.getOrNull()
            }
        )
    }

    // 昵称编辑（Worker PATCH /api/auth/profile 已支持）
    var editNickname by remember { mutableStateOf(false) }
    var nicknameInput by remember { mutableStateOf("") }
    var savingNickname by remember { mutableStateOf(false) }

    // QQ机器人与交流群：群号 + 专属入群口令（登录后惰性生成）
    var groupDlg by remember { mutableStateOf(false) }
    var groupInfo by remember { mutableStateOf<GroupJoinOut?>(null) }
    // 口令默认脱敏；每次打开弹窗重置为隐藏，点「显示」展开后才允许复制
    var codeVisible by remember { mutableStateOf(false) }
    LaunchedEffect(groupDlg) { if (groupDlg) codeVisible = false }
    // 机器人 QQ 绑定快照（脱敏末四位）与解绑状态
    var groupBinding by remember { mutableStateOf<GroupBindingItem?>(null) }
    var groupBindingLoading by remember { mutableStateOf(false) }
    var groupUnbinding by remember { mutableStateOf(false) }
    var showUnbindConfirm by remember { mutableStateOf(false) }

    // 检测更新：拉取服务端最新版本，有新版弹更新弹窗
    var updateChecking by remember { mutableStateOf(false) }
    var updateLatest by remember { mutableStateOf<JsonObject?>(null) }
    // 二级页走独立窗口：主界面顶栏/底栏不再隐藏（隐藏即重排，退出时就是那一下闪）
    LaunchedEffect(accountPage, adminPage, pointsPage) {
        onSubPageChange(accountPage || adminPage || pointsPage)
    }
    // 系统返回：二级页返回列表，不直接退出应用
    DemuBackHandler(enabled = accountPage || adminPage || pointsPage) {
        if (accountPage) accountPage = false
        if (adminPage) adminPage = false
        if (pointsPage) pointsPage = false
    }

    val sScroll = rememberScrollState()
    val scope = rememberCoroutineScope()

    /** 用最新账户资料刷新本地状态与缓存，头像以账户为准 */
    fun applyMe(fresh: MeOut) {
        me = fresh
        // /me 回发了新令牌就就地替换，实现滑动续期，正常使用不被 7 天有效期踢下线。
        fresh.token?.takeIf { it.isNotBlank() }?.let {
            Store.token = it
            onTokenUpdate(it)
        }
        Store.meCache = runCatching {
            Json { ignoreUnknownKeys = true }.encodeToString(MeOut.serializer(), fresh)
        }.getOrNull()
        // 头像以云端为准：有图回写本地私有文件覆盖旧图，清空则一并清本地，
        // 否则本地旧图会一直盖住云端新头像（换设备 / 网页端改过都看不到）。
        val av = fresh.avatar
        if (av.isNullOrBlank()) AvatarStore.clear() else AvatarStore.save(av)
    }

    /** 静默刷新积分余额与今日用量；失败不打扰 */
    suspend fun refreshPoints() {
        val t = token ?: return
        runCatching {
            val p = Api.pointsBalance(t)
            pointsBalance = p.points
            pointsUsedToday = p.usedToday
            Store.pointsCache = kotlinx.serialization.json.Json { encodeDefaults = true }
                .encodeToString(PointsOut.serializer(), p)
        }
    }

    /** 打开QQ机器人与交流群弹窗；登录后拉取自己的专属入群口令 */
    fun openGroup() {
        groupDlg = true
        val t = token ?: return
        scope.launch {
            if (groupInfo == null) {
                try { groupInfo = Api.groupJoin(t) }
                catch (e: ApiException) { if (e.unauthorized) onSessionExpired() else onError("加载失败", e.message ?: "请稍后重试") }
                catch (e: Exception) { onError("网络错误", "无法连接服务器，请检查网络后重试") }
            }
            groupBindingLoading = true
            try { groupBinding = Api.groupBinding(t).binding }
            catch (e: ApiException) { if (e.unauthorized) onSessionExpired() }
            catch (e: Exception) { /* 绑定状态拉取失败静默，不打扰加群流程 */ }
            finally { groupBindingLoading = false }
        }
    }

    /** 解除与机器人 QQ 的绑定；确认后调用，成功后清空本地绑定快照 */
    fun unbindQq() {
        val t = token ?: return
        val item = groupBinding ?: return
        scope.launch {
            groupUnbinding = true
            try {
                Api.groupUnbind(t, item.id)
                groupBinding = null
                showUnbindConfirm = false
                PlatformHooks.toast("已解除 QQ 绑定")
            } catch (e: ApiException) {
                if (e.unauthorized) onSessionExpired() else onError("解绑失败", e.message ?: "请稍后重试")
            } catch (e: Exception) {
                onError("解绑失败", "网络错误，请稍后重试")
            } finally { groupUnbinding = false }
        }
    }

    /** 定时同步云端：拉最新资料 + 积分，刷新头像 / 昵称 / 邮箱 / 积分缓存；失败静默 */
    suspend fun refreshMe() {
        val t = token ?: return
        try {
            applyMe(Api.me(t))
            refreshPoints()
        } catch (e: ApiException) {
            if (e.unauthorized) onSessionExpired()
        } catch (e: Exception) {
            // 有缓存继续用，不弹网错打扰
        }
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
    val accountScroll = MiuixScrollBehavior()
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
        // 首进拉取：有缓存先秒显，无缓存且失败才提示
        try {
            applyMe(Api.me(token))
            refreshPoints()
        } catch (e: ApiException) {
            if (e.unauthorized) onSessionExpired() else onError("加载失败", e.message ?: "无法获取账户信息")
        } catch (e: Exception) {
            // 有缓存时静默失败（用户要求不弹网错打扰），无缓存才提示
            if (Store.meCache == null) onError("网络错误", "无法连接服务器，请检查网络后重试")
        }
        // 前台存活期定时同步云端头像 / 资料 / 积分；离开本页或退出登录协程自动取消
        while (true) {
            delay(ACCOUNT_SYNC_INTERVAL_MS)
            refreshMe()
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
                textColor = Color.White,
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

    // ---------- QQ机器人与交流群（群号 + 专属入群口令） ----------
    HyperDialog(
        show = groupDlg,
        title = "QQ机器人与交流群",
        summary = "加群申请时填写专属口令，方便管理员核对身份、快速通过",
        onDismiss = { groupDlg = false },
    ) {
        val groupNo = groupInfo?.groupNo?.ifBlank { "370266741" } ?: "370266741"
        GroupInfoRow(
            label = "QQ 群号",
            value = groupNo,
            onCopy = { PlatformHooks.copyText(groupNo) },
            onOpen = {
                val url = groupInfo?.groupUrl?.ifBlank { null }
                    ?: "https://qm.qq.com/cgi-bin/qm/qr?group_code=370266741"
                PlatformHooks.openUrl(url)
            },
        )
        Spacer(Modifier.height(12.dp))
        if (token == null) {
            Text(
                "登录后自动生成你的专属入群口令",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
            )
        } else {
            val code = groupInfo?.joinCode?.ifBlank { null }
            GroupInfoRow(
                label = "专属入群口令",
                value = code ?: "生成中…",
                copyable = code != null,
                onCopy = { code?.let { PlatformHooks.copyText(it) } },
                revealed = codeVisible,
                onReveal = { codeVisible = true },
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "专属口令等同你的账户所有权凭证，请勿泄露给他人；一旦被他人获知，可能被冒用身份入群或进行操作。",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.error,
            )
        }
        if (token != null) {
            Spacer(Modifier.height(12.dp))
            when {
                groupBindingLoading -> Text(
                    "正在加载绑定状态…",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                )
                groupBinding != null -> {
                    val binding = groupBinding
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            "已绑定 QQ",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                        )
                        Text(
                            binding?.maskedQq ?: "",
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onBackground,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "解绑后机器人将立即把该 QQ 移出本群；移出后可重新申请加群，并凭专属口令核验重新绑定。请确认该 QQ 已不属于你后再解绑。",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                    )
                    Spacer(Modifier.height(10.dp))
                    TextButton(
                        text = if (groupUnbinding) "解绑中…" else "解除 QQ 绑定",
                        onClick = { showUnbindConfirm = true },
                        enabled = !groupUnbinding,
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.error,
                            textColor = Color.White,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                else -> Text(
                    "未绑定机器人 QQ；在群内通过口令核验后自动绑定。",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                )
            }
        }
        groupInfo?.notice?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(12.dp))
            Text(
                it,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
            )
        }
        Spacer(Modifier.height(20.dp))
        TextButton(
            text = "关闭",
            onClick = { groupDlg = false },
            modifier = Modifier.fillMaxWidth(),
        )
    }

    // 解除 QQ 绑定二次确认：写明后果，确认后才调用解绑
    HyperDialog(
        show = showUnbindConfirm,
        title = "解除 QQ 绑定",
        onDismiss = { showUnbindConfirm = false },
    ) {
        Text(
            "解绑后机器人将立即把该 QQ 移出本群；移出后可重新申请加群，并凭专属口令核验重新绑定。请确认该 QQ 已不属于你后再解绑。",
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
        )
        Spacer(Modifier.height(20.dp))
        TextButton(
            text = if (groupUnbinding) "解绑中…" else "确认解除",
            onClick = { unbindQq() },
            enabled = !groupUnbinding,
            colors = ButtonDefaults.textButtonColors(
                color = MiuixTheme.colorScheme.error,
                textColor = Color.White,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        TextButton(
            text = "取消",
            onClick = { showUnbindConfirm = false },
            modifier = Modifier.fillMaxWidth(),
        )
    }

    fun browse(url: String) {
        PlatformHooks.openUrl(url)
    }

    /** 拉取服务端最新版本并与本地版本号比对，有新版弹更新提示 */
    fun checkUpdate() {
        if (updateChecking) return
        scope.launch {
            updateChecking = true
            try {
                val latest = Api.appLatest()["latest"]?.jsonObject
                val vc = latest?.get("version_code")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                if (vc > PlatformHooks.versionCode) {
                    updateLatest = latest
                } else {
                    PlatformHooks.toast("当前已是最新版本")
                }
            } catch (e: Exception) {
                PlatformHooks.toast("检查更新失败，请稍后重试")
            } finally {
                updateChecking = false
            }
        }
    }

    if (adminPage && token != null && me?.isAdmin == true) {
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
        val pageApi = StepsAccountApi(
            tokenProvider = { t },
            onMeChanged = { fresh ->
                me = fresh
                Store.meCache = runCatching {
                    Json { ignoreUnknownKeys = true }.encodeToString(MeOut.serializer(), fresh)
                }.getOrNull()
            },
            onTokenUpdated = { nt -> Store.token = nt; onTokenUpdate(nt) },
        )
        DemuAccountPage(
            api = pageApi,
            profile = DemuProfile(
                id = me?.id ?: 0,
                nickname = me?.nickname ?: "",
                username = me?.username ?: "",
                email = me?.email ?: "",
                avatarUrl = me?.avatar ?: "",
                avatarPrevious = me?.avatarPrevious,
                createdAt = me?.createdAt ?: "",
            ),
            onBack = { accountPage = false },
            onLogout = { showLogoutConfirm = true },
            onSessionExpired = onSessionExpired,
            onSessionUpdated = { session ->
                Store.token = session.token
                onTokenUpdate(session.token)
            },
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
                title = "检测更新",
                summary = if (updateChecking) "正在检查…" else PlatformHooks.versionName,
                onClick = { checkUpdate() },
            )
            ArrowPreference(
                title = "QQ机器人与交流群",
                summary = if (token != null) "QQ 群 370266741 · 专属加群口令见详情" else "QQ 群 370266741",
                onClick = { openGroup() },
            )
            ArrowPreference(
                title = "使用教程",
                summary = "Zepp 绑定 · 刷步 · 定时 · 快捷指令",
                onClick = { onOpenGuide() },
            )
            ArrowPreference(
                title = "隐私政策",
                onClick = { browse("https://step.handemu.com/legal/privacy") },
            )
            ArrowPreference(
                title = "Demu 统一账户服务协议",
                onClick = { browse("https://step.handemu.com/legal/account") },
            )
        }
        Spacer(Modifier.height(24.dp))

        Spacer(Modifier.height(if (barStyle != 0) 96.dp else 0.dp))
    }
    }

    // 昵称保存中：全屏加载（居中 64dp 大转圈）
    FullScreenLoading(show = savingNickname)

    // 检测更新：有新版时弹更新弹窗
    val latest = updateLatest
    if (latest != null) {
        val latestName = latest["version_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val downloadUrl = latest["download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val releaseNote = latest["release_note"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val force = latest["force"]?.jsonPrimitive?.contentOrNull?.toBoolean() ?: false
        ConfirmDialog(
            title = "发现新版本",
            message = buildString {
                if (latestName.isNotBlank()) append("版本 $latestName\n")
                if (releaseNote.isNotBlank()) append(releaseNote)
            }.trim(),
            confirmText = "去下载",
            cancelText = if (force) null else "稍后",
            show = true,
            onDismiss = { updateLatest = null },
            onConfirm = {
                if (downloadUrl.isNotBlank()) {
                    PlatformHooks.startAppUpdate(downloadUrl)
                } else {
                    PlatformHooks.toast("暂未提供下载地址，请稍后再试")
                }
            },
        )
    }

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

/**
 * 交流群弹窗里的一行：标签 + 值 + 操作按钮（可选“打开”跳转 QQ）。
 * 敏感口令传 [onReveal]：默认 [revealed]=false 显示掩码，点「显示」展开后才出现「复制」。
 */
@Composable
private fun GroupInfoRow(
    label: String,
    value: String,
    copyable: Boolean = true,
    onCopy: () -> Unit,
    onOpen: (() -> Unit)? = null,
    revealed: Boolean = true,
    onReveal: (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                label,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
            )
            Text(
                if (revealed) value else "••••••",
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onBackground,
            )
        }
        if (onOpen != null) {
            TextButton(
                text = "打开",
                onClick = onOpen,
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
        if (onReveal != null) {
            if (revealed) {
                TextButton(
                    text = "复制",
                    enabled = copyable,
                    colors = ButtonDefaults.textButtonColors(
                        color = MiuixTheme.colorScheme.background,
                        textColor = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    ),
                    onClick = {
                        onCopy()
                        PlatformHooks.toast("已复制")
                    },
                )
            } else {
                TextButton(
                    text = "显示",
                    onClick = onReveal,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        } else {
            TextButton(
                text = "复制",
                enabled = copyable,
                colors = ButtonDefaults.textButtonColors(
                    color = MiuixTheme.colorScheme.background,
                    textColor = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                ),
                onClick = {
                    onCopy()
                    PlatformHooks.toast("已复制")
                },
            )
        }
    }
}


