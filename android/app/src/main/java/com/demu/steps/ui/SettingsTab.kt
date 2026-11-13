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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    var showPrivacy by remember { mutableStateOf(false) }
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
    // 账户信息 / 平台管理 / 积分中心 / 崩溃日志等二级页打开时：通知 MainScreen 隐藏底部 Tab 与顶栏
    LaunchedEffect(accountPage, adminPage, pointsPage, crashPage) {
        onSubPageChange(accountPage || adminPage || pointsPage || crashPage)
    }
    // 系统返回：二级页返回列表，不直接退出应用
    DemuBackHandler(enabled = accountPage || adminPage || pointsPage || crashPage) {
        if (accountPage) accountPage = false
        if (adminPage) adminPage = false
        if (pointsPage) pointsPage = false
        if (crashPage) crashPage = false
    }

    val sScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val crashScroll = MiuixScrollBehavior()
    // 头像变更计数（换图后触发重组）
    var avatarTick by remember { mutableIntStateOf(0) }
    val accountScroll = MiuixScrollBehavior()
    // 滚动 tick：驱动液态玻璃 backdrop 重录（滚动不黑块）
    LaunchedEffect(sScroll) {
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

    fun browse(url: String) {
        PlatformHooks.openUrl(url)
    }

    // ---------- 崩溃日志页（真机闪退后无需 adb 即可看到堆栈） ----------
    if (crashPage) {
        Scaffold(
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
    } else if (adminPage && token != null && me?.isAdmin == true) {
        AdminPage(
            token = token,
            onBack = { adminPage = false },
            onError = { title, msg -> onError(title, msg) },
        )
    } else if (pointsPage && token != null) {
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
    } else if (accountPage && token != null && me != null) {
        Scaffold(
            modifier = Modifier.fillMaxSize().nestedScroll(accountScroll.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    largeTitle = "账户信息",
                    scrollBehavior = accountScroll,
                    title = "账户信息",
                    navigationIcon = { MiuixBackButton(onClick = { accountPage = false }) },
                )
            },
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(sScroll)
                    .padding(paddingValues)
                    .padding(16.dp),
            ) {
                val displayName = me?.nickname ?: me?.username ?: me?.email ?: "未登录"
                // 账户卡：加大圆滑（80dp 头像 + 24dp 内边距 + 24dp 大圆角），
                // 昵称在上，用户名/邮箱分两行在下（用户要求；注册时间不在此展示）
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 24.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 头像：可自定义（点一下从相册选图，存本地；没有自定义时用默认图标）
                        val avatarBmp = remember(avatarTick) { AvatarStore.bitmap() }
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .clip(CircleShape)
                                .background(MiuixTheme.colorScheme.primary)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    PlatformHooks.pickImage { dataUrl ->
                                        if (dataUrl != null) {
                                            if (!AvatarStore.save(dataUrl)) {
                                                PlatformHooks.toast("图片太大，请换一张小一点的")
                                            } else {
                                                avatarTick++
                                                // 头像属于 Demu 账户：上传写回，换设备/网页端都是这一张
                                                scope.launch {
                                                    runCatching { Api.updateAvatar(token, dataUrl) }
                                                        .onSuccess {
                                                            // 用服务端回传的信息刷新本地账户缓存（昵称/头像以账户为准）
                                                            Store.meCache = runCatching {
                                                                Json { ignoreUnknownKeys = true }
                                                                    .encodeToString(MeOut.serializer(), it)
                                                            }.getOrNull()
                                                            PlatformHooks.toast("头像已同步到 Demu 账户")
                                                        }
                                                        .onFailure {
                                                            PlatformHooks.toast("头像已保存在本地，同步失败：${it.message ?: "网络异常"}")
                                                        }
                                                }
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (avatarBmp != null) {
                                Image(
                                    bitmap = avatarBmp,
                                    contentDescription = "头像",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(80.dp).clip(CircleShape),
                                )
                            } else {
                                Icon(
                                    imageVector = MiuixIcons.Contacts,
                                    contentDescription = null,
                                    tint = androidx.compose.ui.graphics.Color.White,
                                    modifier = Modifier.size(44.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(18.dp))
                        Column {
                            Text(
                                text = displayName,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = "@${me?.username ?: "-"}",
                                fontSize = 14.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = me?.email ?: "-",
                                fontSize = 14.sp,
                                color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        ArrowPreference(
                            title = "昵称",
                            summary = me?.nickname?.takeIf { it.isNotBlank() } ?: "点击修改",
                            onClick = {
                                nicknameInput = me?.nickname ?: ""
                                editNickname = true
                            },
                        )
                        // 以下为只读信息行：无箭头、不可点（用户要求「没法点的不要给带小箭头的感觉」）
                        InfoRow("邮箱", me?.email ?: "-")
                        InfoRow("用户名", "@${me?.username ?: "-"}")
                        InfoRow("注册时间", me?.createdAt?.replace("T", " ")?.take(16) ?: "-")
                    }
                }
                Spacer(Modifier.height(24.dp))
                TextButton(
                    text = "退出登录",
                    onClick = { showLogoutConfirm = true },
                    colors = ButtonDefaults.textButtonColors(
                        textColor = MiuixTheme.colorScheme.error,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(48.dp))
            }

            // ---------- 昵称编辑弹窗（贴底 Miuix 范式） ----------
            HyperDialog(
                title = "修改昵称",
                summary = "昵称用于展示，修改后立即生效",
                show = editNickname,
                onDismiss = { if (!savingNickname) editNickname = false },
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TextField(
                        value = nicknameInput,
                        onValueChange = { nicknameInput = it.take(24) },
                        singleLine = true,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { editNickname = false },
                            colors = ButtonDefaults.buttonColors(),
                            modifier = Modifier.weight(1f),
                        ) { Text("取消") }
                        Spacer(Modifier.width(20.dp))
                        Button(
                            onClick = {
                                val t = token ?: return@Button
                                val name = nicknameInput.trim()
                                if (name.isBlank()) return@Button
                                savingNickname = true
                                scope.launch {
                                    try {
                                        me = Api.updateProfile(t, name)
                                        Store.meCache = runCatching {
                                            Json { ignoreUnknownKeys = true }.encodeToString(MeOut.serializer(), me!!)
                                        }.getOrNull()
                                        editNickname = false
                                    } catch (e: ApiException) {
                                        if (e.unauthorized) onSessionExpired()
                                    } catch (_: Exception) {
                                    }
                                    savingNickname = false
                                }
                            },
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.weight(1f),
                        ) { Text("保存") }
                    }
                }
            }
        }
    } else {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(sScroll)
            .padding(16.dp),
    ) {
        // 页面大标题已移到 MainScreen 的 Miuix TopAppBar（largeTitle），见 StepTab 同款注释。
        // ---------- 账户（小米设置账号卡样式：头像 + 昵称 + 副标题，整卡可点进二级页） ----------
        GroupTitle("账户")
        if (token == null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                onClick = onLoginRequested,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Contacts,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "登录 / 注册", fontSize = 15.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "登录后可跨设备同步账户与刷步配置",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                        )
                    }
                    // 未登录态：整卡就是登录入口，不再显示 More 箭头（登录后才进二级页）
                }
            }
        } else {
            val displayName = me?.nickname ?: me?.username ?: me?.email ?: "未登录"
            Card(
                modifier = Modifier.fillMaxWidth(),
                onClick = { accountPage = true },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Contacts,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = displayName, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "邮箱 ${me?.email ?: "-"} · 注册 ${me?.createdAt?.replace("T", " ")?.take(16) ?: "-"}",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                        )
                    }
                    Icon(
                        imageVector = MiuixIcons.More,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        // ---------- 积分（登录态显示；余额/兑换码/订单/流水在二级页） ----------
        if (token != null) {
            GroupTitle("积分")
            Card(
                modifier = Modifier.fillMaxWidth(),
                onClick = { pointsPage = true },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "积分中心", fontSize = 15.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = pointsBalance?.let { "余额 $it 积分 · 今日已用 ${pointsUsedToday ?: 0} 次 · 兑换/充值" }
                                ?: "余额加载中 · 兑换码 / 爱发电充值",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                        )
                    }
                    Icon(
                        imageVector = MiuixIcons.More,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }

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

        // ---------- 平台管理（仅管理员显示，与网页端管理后台同功能） ----------
        if (me?.isAdmin == true) {
            GroupTitle("平台管理")
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "管理后台",
                    summary = "用户管理 · 兑换码 · 订单核销 · 执行记录",
                    onClick = { adminPage = true },
                )
            }
            Spacer(Modifier.height(16.dp))
        }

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
                title = "隐私说明",
                onClick = { showPrivacy = true },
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

    ConfirmDialog(
        title = "退出登录",
        message = "确定退出当前账户吗？",
        confirmText = "退出",
        show = showLogoutConfirm,
        onDismiss = { showLogoutConfirm = false },
        onConfirm = {
            // 退出时同步关闭账户二级页：触发 LaunchedEffect(accountPage) → onSubPageChange(false)
            // 恢复底部 Tab 栏与正常 insets，避免「退出后 Tab 消失、页面划不走」
            accountPage = false
            onLogout()
        },
    )

    // 隐私说明弹窗：HyperFlow SettingsScreen 同款（左对齐正文 + 「知道了」大按钮），
    // 不走 InfoDialog——后者正文居中且强制 20dp 间距，长段落观感与 HyperFlow 不一致
    PrivacyDialog(
        show = showPrivacy,
        text = "本应用的所有数据均在你的许可下处理：Zepp Life 账号密码经加密后仅存储于" +
            "你自己配置的刷步服务器，App 本身不上传任何其他个人信息；步数数据仅同步至" +
            "你本人的 Zepp Life 账号，可随时在应用内删除账户与全部数据。",
        onDismiss = { showPrivacy = false },
    )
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
