package com.demu.steps.ui

import android.content.Intent
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.steps.BuildConfig
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import com.demu.steps.api.MeOut
import com.demu.steps.api.unauthorized
import com.demu.steps.data.Store
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

/**
 * 设置 Tab，分四组（HyperFlow beta 风格：全部用 ArrowPreference 循环切换 / SwitchPreference，
 * 废弃 OverlaySpinnerPreference 下拉选择器——点击即生效 + summary 实时可视化）：
 * - Demu 账户：登录/注册、账户信息、退出登录
 * - 主题：外观（跟随系统→浅色→深色 循环）、底栏形态（默认→悬浮→液态玻璃 循环）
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
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    var showServerSheet by remember { mutableStateOf(false) }
    var baseUrlInput by remember { mutableStateOf(Store.baseUrl) }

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

    // 外观：0=跟随系统 1=浅色 2=深色（循环切换，HyperFlow Theme 同款交互）
    val themeSummary = when (themeMode) {
        1 -> "浅色"
        2 -> "深色"
        else -> "跟随系统"
    }

    // 底栏形态：0=默认 1=悬浮 2=液态玻璃（循环切换）
    val barStyleSummary = when (barStyle) {
        0 -> "固定导航栏"
        1 -> "悬浮胶囊"
        else -> "液态玻璃悬浮"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(sScroll)
            .padding(16.dp),
    ) {
        // 页面大标题（与 Tab 同名）
        Text(
            text = "设置",
            fontSize = 28.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        )
        Spacer(Modifier.height(12.dp))
        // ---------- Demu 账户 ----------
        SmallTitle(text = "Demu 账户")
        Card(modifier = Modifier.fillMaxWidth()) {
            if (token == null) {
                ArrowPreference(
                    title = "登录 / 注册",
                    summary = "使用 Demu 统一账户登录",
                    onClick = onLoginRequested,
                )
            } else {
                val displayName = me?.nickname ?: me?.username ?: me?.email ?: "未登录"
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(text = displayName, fontSize = 16.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = buildString {
                            if (!me?.username.isNullOrBlank()) append("@${me?.username} · ")
                            append(me?.email ?: "")
                        },
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "注册时间 ${me?.createdAt?.replace("T", " ")?.take(16) ?: "-"}",
                        fontSize = 12.sp,
                    )
                }
                ArrowPreference(
                    title = "退出登录",
                    summary = "退出当前 Demu 账户",
                    onClick = { showLogoutConfirm = true },
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        // ---------- 主题 ----------
        SmallTitle(text = "主题")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column {
                // HyperFlow ThemeSettings 同款：点击循环切换，summary 实时显示当前值
                ArrowPreference(
                    title = "外观",
                    summary = "当前：$themeSummary（点击切换）",
                    onClick = {
                        onThemeModeChange((themeMode + 1) % 3)
                    },
                )
                ArrowPreference(
                    title = "底栏形态",
                    summary = "当前：$barStyleSummary（点击切换）",
                    onClick = {
                        onBarStyleChange((barStyle + 1) % 3)
                    },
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
        }
        Spacer(Modifier.height(24.dp))

        Text(
            text = "Demu 统一账户 · 刷步仅供娱乐",
            fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(96.dp))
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
