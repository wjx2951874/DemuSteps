package com.handemu.step

import androidx.activity.compose.BackHandler
import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.demu.account.ui.DemuHooks
import com.handemu.step.api.Api
import com.handemu.step.api.Http
import com.handemu.step.api.OkHttpEngine
import com.handemu.step.data.CrashLog
import com.handemu.step.data.PrefsKv
import com.handemu.step.ui.PlatformHooks
import com.handemu.step.data.RemoteConfig
import com.handemu.step.data.Store
import com.handemu.step.ui.MainScreen
import com.handemu.step.update.AppUpdater
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class MainActivity : ComponentActivity() {
    private var imageCallback: ((String?) -> Unit)? = null

    private val pickImageLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        val cb = imageCallback
        imageCallback = null
        if (uri == null) {
            cb?.invoke(null)
        } else {
            cb?.invoke(runCatching { readScaledImage(uri) }.getOrNull())
        }
    }

    /** 待下载的更新包地址（权限串联过程中暂存） */
    private var pendingUpdateUrl: String? = null

    /** 通知权限（33+ 运行时授权）；回调后继续校验安装权限 */
    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { continueAfterNotif() }

    /** 未知应用来源设置页；返回后再次校验安装权限，已授权则开始下载 */
    private val unknownSourceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (AppUpdater.canInstall(this)) {
            startDownload()
        } else {
            PlatformHooks.toast("未授予安装权限，无法更新")
        }
    }

    /** 应用内更新入口：先通知权限、再安装权限，齐全后下载 */
    private fun beginUpdate(url: String) {
        pendingUpdateUrl = url
        if (AppUpdater.hasNotificationPermission(this)) {
            continueAfterNotif()
        } else {
            notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun continueAfterNotif() {
        if (AppUpdater.canInstall(this)) {
            startDownload()
        } else {
            val intent = Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:$packageName")
            )
            unknownSourceLauncher.launch(intent)
        }
    }

    private fun startDownload() {
        val url = pendingUpdateUrl ?: return
        lifecycleScope.launch { AppUpdater.download(this@MainActivity, url) }
    }

    /** 读入图片并缩放到 320px 内，JPEG 质量 82，返回 data URL（直接可传账户接口） */
    private fun readScaledImage(uri: android.net.Uri): String? {
        val input = contentResolver.openInputStream(uri) ?: error("无法读取图片")
        val raw = input.use { it.readBytes() }
        val bmp = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return null
        val maxSide = 320
        val scale = minOf(maxSide.toFloat() / bmp.width, maxSide.toFloat() / bmp.height, 1f)
        val out = if (scale < 1f) {
            android.graphics.Bitmap.createScaledBitmap(
                bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true
            )
        } else bmp
        val bos = java.io.ByteArrayOutputStream()
        out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, bos)
        val b64 = android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP)
        return "data:image/jpeg;base64,$b64"
    }

    /** 外部链接打开：优先系统浏览器/QQ；无应用可处理时复制链接并提示，不再静默失败 */
    private fun openExternalUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        val matched = runCatching { packageManager.resolveActivity(intent, 0) }.getOrNull()
        if (matched != null) {
            runCatching { startActivity(intent) }
        } else {
            val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("demu", url))
            android.widget.Toast.makeText(this, "未找到可打开的应用，链接已复制到剪贴板", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /** 把系统级能力注入共享 UI（Toast / 外链 / 返回键 / 崩溃日志 / 剪贴板） */
    private fun installPlatformHooks() {
        // 版本号注入：设置页展示 + 更新检测比对都取 BuildConfig
        PlatformHooks.versionName = com.handemu.step.BuildConfig.VERSION_NAME
        PlatformHooks.versionCode = com.handemu.step.BuildConfig.VERSION_CODE
        // 设备标识：ANDROID_ID 哈希（重装不变、恢复出厂才变），只用于试用金防刷
        PlatformHooks.deviceId = runCatching {
            val raw = android.provider.Settings.Secure.getString(
                contentResolver, android.provider.Settings.Secure.ANDROID_ID
            ) ?: ""
            val md = java.security.MessageDigest.getInstance("SHA-256")
            md.digest("$raw|demu".toByteArray()).take(16)
                .joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
        }.getOrDefault("")
        PlatformHooks.nowMillis = { System.currentTimeMillis() }
        PlatformHooks.backHandler = { enabled, onBack ->
            BackHandler(enabled = enabled) { onBack() }
        }
        PlatformHooks.toast = { msg ->
            android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
        }
        DemuHooks.toast = { msg -> PlatformHooks.toast(msg) }
        PlatformHooks.openUrl = { url -> openExternalUrl(url) }
        PlatformHooks.startAppUpdate = { url -> beginUpdate(url) }
        PlatformHooks.copyText = { text ->
            val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("demu", text))
        }
        PlatformHooks.saveAvatar = { dataUrl ->
            runCatching {
                java.io.File(filesDir, "demu_avatar.dat").writeText(dataUrl)
                true
            }.getOrDefault(false)
        }
        PlatformHooks.loadAvatar = {
            runCatching {
                val f = java.io.File(filesDir, "demu_avatar.dat")
                if (f.exists()) f.readText().takeIf { it.isNotBlank() } else null
            }.getOrNull()
        }
        PlatformHooks.decodeImage = { dataUrl ->
            runCatching {
                val comma = dataUrl.indexOf(',')
                val b64 = if (comma >= 0) dataUrl.substring(comma + 1) else dataUrl
                val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
        PlatformHooks.pickImage = { cb ->
            imageCallback = cb
            runCatching { pickImageLauncher.launch("image/*") }.onFailure { cb(null) }
        }
        PlatformHooks.readCrash = { CrashLog.read(this) }
        PlatformHooks.clearCrash = { CrashLog.clear(this) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PrefsKv.install(this)
        Http.engine = OkHttpEngine()
        installPlatformHooks()
        CrashLog.install(this)
        // 上次崩溃过 → 冷启动即把栈复制到剪贴板并 Toast。
        // 这是不依赖任何二级页/弹窗的取栈路径（本项目「点二级页就崩」，进设置页取栈会死锁）
        CrashLog.consumeAndCopy(this)
        // 本地通知/前台服务已按用户要求整体移除：常驻通知栏太吵，且自动化是服务端定时执行，
        // 不需要客户端保活与提醒。也不再申请 POST_NOTIFICATIONS（启动不再弹权限框）。
        enableEdgeToEdge()
        // 远程配置：冷启动 TTL 到期才拉（6 小时一次），失败静默用缓存，不阻塞 UI
        lifecycleScope.launch { RemoteConfig.refresh(Store.token) }
        // 启动静默拉一次账户：/me 回发新令牌就就地替换，滑动续期，正常使用不被有效期踢下线；401 留给页面层处理
        lifecycleScope.launch {
            val t = Store.token
            if (!t.isNullOrBlank()) {
                runCatching { Api.me(t) }.onSuccess { me ->
                    me.token?.takeIf { it.isNotBlank() }?.let { Store.token = it }
                }
            }
        }
        setContent {
            DemuApp()
        }
    }
}

@Composable
fun DemuApp() {
    var token by remember { mutableStateOf(Store.token) }
    var themeMode by remember { mutableIntStateOf(Store.themeMode) }
    var barStyle by remember { mutableIntStateOf(Store.barStyle) }

    // 登录覆盖层：游客可直接进主界面，仅在需要资格的操作触发时弹出
    var authVisible by remember { mutableStateOf(false) }
    // 登录成功后需要自动重试的原动作（如游客点「立即刷步」后完成登录）
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    // 全局错误弹窗（业务接口失败、网络错误、会话过期等统一走 Miuix 弹窗）
    var errorVisible by remember { mutableStateOf(false) }
    var errorTitle by remember { mutableStateOf("提示") }
    var errorMessage by remember { mutableStateOf("") }

    val showError: (String, String) -> Unit = { title, message ->
        // 纯网络问题不弹窗打断：用户已经知道网不好，弹一下毫无信息量（用户原话"这种网络提示有啥用"）
        val isNetwork = title.contains("网络") || message.contains("网络") ||
            message.contains("Exception") || message.contains("composition")
        if (isNetwork) {
            PlatformHooks.toast(if (title.contains("网络")) title else "网络异常，请稍后重试")
        } else {
            errorTitle = title
            errorMessage = message
            errorVisible = true
        }
    }

    // 游客触发需要登录的动作：挂起动作并打开登录覆盖层
    val onNeedLogin: (() -> Unit) -> Unit = { action ->
        pendingAction = action
        authVisible = true
    }

    // 设置页主动点登录：无待重试动作
    val onLoginRequested: () -> Unit = {
        pendingAction = null
        authVisible = true
    }

    val onLoggedIn: (String) -> Unit = { newToken ->
        Store.token = newToken
        token = newToken
        authVisible = false
        val action = pendingAction
        pendingAction = null
        action?.invoke()
    }

    val onSessionExpired: () -> Unit = {
        Store.clear()
        token = null
        pendingAction = null
        authVisible = true
        showError("登录已过期", "登录已过期，请重新登录")
    }

    val onLogout: () -> Unit = {
        Store.clear()
        token = null
    }

    // 外观选择：0=跟随系统 1=浅色 2=深色（Miuix 官方 ThemeController 动态切换）
    val controller = remember(themeMode) {
        when (themeMode) {
            1 -> ThemeController(ColorSchemeMode.Light)
            2 -> ThemeController(ColorSchemeMode.Dark)
            else -> ThemeController(ColorSchemeMode.System)
        }
    }

    // ===== 弹窗闪退根治（HyperFlow beta31 同款方案，changelog「弹窗闪退已在 beta31 根治」）=====
    // 根源：Miuix 的弹窗/菜单/气泡内部都调 NavigationBackHandler（见 Miuix 0.9.4 源码
    //   ListPopupLayout.kt:154 / DialogContentLayout.kt:193 / BottomSheetContentLayout.kt:198
    //   / MiuixPopupUtils.kt:530 / SearchBar.kt:122），它需要读 LocalNavigationEventDispatcherOwner。
    //   而 Miuix 会把弹窗提升到根 Scaffold 的 MiuixPopupHost（独立 composition），
    //   那里读不到 owner → 抛 IllegalStateException: No NavigationEventDispatcher was provided → 闪退。
    //   表现：点加号 / 注册账号 / 崩溃日志 / 外观与底栏形态下拉，一打开就崩；切换也会卡住。
    // 根治：在最外层（MiuixTheme 内）兜底 provide 一个空 dispatcher。
    val fallbackDispatcher = remember { NavigationEventDispatcher() }
    val fallbackOwner = remember(fallbackDispatcher) {
        object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = fallbackDispatcher
        }
    }

    MiuixTheme(controller = controller) {
        CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides fallbackOwner) {
        MainScreen(
            token = token,
            onTokenUpdate = { fresh ->
                Store.token = fresh
                token = fresh
            },
            themeMode = themeMode,
            onThemeModeChange = { mode ->
                Store.themeMode = mode
                themeMode = mode
            },
            barStyle = barStyle,
            onBarStyleChange = { style ->
                Store.barStyle = style
                barStyle = style
            },
            onLogout = onLogout,
            authVisible = authVisible,
            onAuthDismiss = {
                authVisible = false
                pendingAction = null
            },
            onNeedLogin = onNeedLogin,
            onLoginRequested = onLoginRequested,
            onLoggedIn = onLoggedIn,
            onSessionExpired = onSessionExpired,
            onError = showError,
            errorVisible = errorVisible,
            errorTitle = errorTitle,
            errorMessage = errorMessage,
            onErrorDismiss = { errorVisible = false },
        )
        }
    }
}
