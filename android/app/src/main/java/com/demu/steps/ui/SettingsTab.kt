package com.demu.steps.ui

import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.steps.BuildConfig
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import com.demu.steps.api.MeOut
import com.demu.steps.api.unauthorized
import com.demu.steps.data.CrashLog
import com.demu.steps.data.Store
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Contacts
import top.yukonga.miuix.kmp.icon.extended.More
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlaySpinnerPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 设置 Tab，分四组（HyperFlow beta 风格：全部用 ArrowPreference 循环切换 / SwitchPreference，
 * 废弃 OverlaySpinnerPreference 下拉选择器——点击即生效 + summary 实时可视化）：
 * - Demu 账户：登录/注册、账户信息、退出登录
 * - 外观：只放一条「主题与显示」入口 ArrowPreference，点击进独立二级页 `AppearanceScreen`
 *        （与 HyperFlow beta 的 Route.Theme / ThemeSettingsScreen 同款：深色模式 ArrowPreference
 *        + 悬浮导航栏 Switch + 液态玻璃 Switch（仅悬浮开启时显示）都在二级页里，主页不摊开）
 * - 服务器：刷步服务器地址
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
) {
    val context = LocalContext.current
    var me by remember { mutableStateOf<MeOut?>(null) }
    var accountPage by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    var showServerSheet by remember { mutableStateOf(false) }
    var baseUrlInput by remember { mutableStateOf(Store.baseUrl) }

    // 崩溃日志（存在时设置页才显示入口）
    var crashPage by remember { mutableStateOf(false) }
    var crashText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { crashText = CrashLog.read(context) }

    val sScroll = rememberScrollState()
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
        } catch (e: ApiException) {
            if (e.unauthorized) onSessionExpired() else onError("加载失败", e.message ?: "无法获取账户信息")
        } catch (e: Exception) {
            onError("网络错误", "无法连接服务器，请检查网络后重试")
        }
    }

    fun browse(url: String) {
        context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
    }

    // ---------- 崩溃日志页（真机闪退后无需 adb 即可看到堆栈） ----------
    if (crashPage) {
        val clipboard = LocalClipboardManager.current
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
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
                        onClick = { clipboard.setText(AnnotatedString(crashText.orEmpty())) },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    ) { Text("复制全部") }
                    Spacer(Modifier.width(12.dp))
                    Button(
                        onClick = {
                            CrashLog.clear(context)
                            crashText = null
                            crashPage = false
                        },
                        colors = ButtonDefaults.buttonColors(),
                        modifier = Modifier.weight(1f),
                    ) { Text("清除") }
                }
            }
        }
    } else if (accountPage && token != null && me != null) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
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
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Contacts,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = displayName,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildString {
                        if (!me?.username.isNullOrBlank()) append("@${me?.username} · ")
                        append(me?.email ?: "")
                    },
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        ArrowPreference(title = "邮箱", summary = me?.email ?: "-", onClick = {})
                        ArrowPreference(title = "用户名", summary = "@${me?.username ?: "-"}", onClick = {})
                        ArrowPreference(
                            title = "注册时间",
                            summary = me?.createdAt?.replace("T", " ")?.take(16) ?: "-",
                            onClick = {},
                        )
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
        }
    } else {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(sScroll)
            .padding(16.dp),
    ) {
        // 页面大标题：Miuix 官方 title1 字阶（不自绘字号）
        Text(
            text = "设置",
            style = MiuixTheme.textStyles.title1,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(12.dp))
        // ---------- Demu 账户（小米设置账号卡样式：头像 + 昵称 + 副标题，整卡可点进二级页） ----------
        SmallTitle(text = "Demu 账户")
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
                            text = "使用 Demu 统一账户登录",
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

        // ---------- 主题（与 HyperFlow beta66 SettingsScreen 逐行一致） ----------
        SmallTitle(text = "主题")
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

        // ---------- 服务器 ----------
        SmallTitle(text = "服务器")
        Card(modifier = Modifier.fillMaxWidth()) {
            ArrowPreference(
                title = "刷步服务器地址",
                summary = Store.baseUrl,
                onClick = {
                    baseUrlInput = Store.baseUrl
                    showServerSheet = true
                },
            )
        }
        Spacer(Modifier.height(16.dp))

        // ---------- 关于 ----------
        SmallTitle(text = "关于")
        Card(modifier = Modifier.fillMaxWidth()) {
            ArrowPreference(
                title = "版本号",
                summary = BuildConfig.VERSION_NAME,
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

        Text(
            text = "Demu 统一账户 · 刷步仅供娱乐",
            fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(if (barStyle != 0) 96.dp else 0.dp))
    }
    }

    // ---------- 服务器地址抽屉 ----------
    OverlayBottomSheet(
        show = showServerSheet,
        title = "刷步服务器地址",
        startAction = { TextButton(text = "取消", onClick = { showServerSheet = false }) },
        endAction = {
            TextButton(
                text = "保存",
                onClick = {
                    Store.baseUrl = baseUrlInput
                    showServerSheet = false
                },
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        },
        onDismissRequest = { showServerSheet = false },
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            TextField(
                value = baseUrlInput,
                onValueChange = { baseUrlInput = it },
                label = "服务器地址",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "默认 https://step.handemu.com，一般无需修改。",
                fontSize = 12.sp,
            )
        }
    }

    ConfirmDialog(
        title = "退出登录",
        message = "确定退出当前 Demu 账户吗？",
        confirmText = "退出",
        show = showLogoutConfirm,
        onDismiss = { showLogoutConfirm = false },
        onConfirm = onLogout,
    )

    InfoDialog(
        title = "隐私说明",
        message = "本应用仅用于个人学习与娱乐。Zepp Life 账号密码经加密后存储于你自己的服务端；应用不会收集与上传其他个人信息。刷步数据仅同步至你本人的 Zepp Life 账号。",
        show = showPrivacy,
        onDismiss = { showPrivacy = false },
    )
}
