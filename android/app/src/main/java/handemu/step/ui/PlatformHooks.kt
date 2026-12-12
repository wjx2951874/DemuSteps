package com.handemu.step.ui

import androidx.compose.runtime.Composable

/**
 * 平台钩子：把 APK 上必须落到系统层的能力（Toast / 打开外链 / 返回键 / 崩溃日志 / 剪贴板）
 * 收敛成可替换的函数，界面代码因此可以在 APK 与网页之间共享同一份。
 *
 * - APK：MainActivity 注入 Toast / Intent / BackHandler 实现
 * - 网页：入口注入 window.open / 网页内提示 / 空返回键
 */
object PlatformHooks {
    /** 系统返回键（网页端为空实现） */
    var backHandler: (@Composable (Boolean, () -> Unit) -> Unit)? = null

    /** 轻提示 */
    var toast: (String) -> Unit = {}

    /** 打开外部链接（爱发电、帮助文档等） */
    var openUrl: (String) -> Unit = {}

    /** 应用内下载更新：Android 走下载器 + 通知进度 + 完成安装；网页端空实现 */
    var startAppUpdate: (String) -> Unit = {}

    /** 复制文本到剪贴板 */
    var copyText: (String) -> Unit = {}

    /** 读取上次崩溃日志（网页端恒为 null） */
    var readCrash: () -> String? = { null }

    /** 清空崩溃日志 */
    var clearCrash: () -> Unit = {}

    /** 选一张图片，回传 data URL（data:image/jpeg;base64,...）；取消时回传 null */
    var pickImage: ((String?) -> Unit) -> Unit = { cb -> cb(null) }

    /** 把 data URL 解码成可绘制位图（Android 用 BitmapFactory，网页用 skia） */
    var decodeImage: (String) -> androidx.compose.ui.graphics.ImageBitmap? = { null }

    /** 头像持久化（APK 写应用私有文件，网页写 localStorage；不依赖 SharedPreferences 大字符串） */
    var saveAvatar: (String) -> Boolean = { true }
    var loadAvatar: () -> String? = { null }

    /** 当前时间（毫秒），网页端用 kotlinx-datetime 提供 */
    var nowMillis: () -> Long = { 0L }

    /** ISO 时间 → 设备本地日期 "yyyy-MM-dd"（失败返回 null） */
    var localDateOf: (String?) -> String? = { null }

    /** 设备本地「今天」的 "yyyy-MM-dd" */
    var todayDate: () -> String = { "" }

    /** 设备本地「今天往前 n 天」的 "yyyy-MM-dd"（n=0 即今天） */
    var dateDaysAgo: (Int) -> String = { "" }

    /** ISO 时间 → 设备本地 "MM-dd HH:mm" / "yyyy-MM-dd HH:mm" */
    var formatLocalTime: (String?, Boolean) -> String = { iso, _ ->
        (iso ?: "").take(16).replace("T", " ")
    }

    /** 客户端标识：APK 记 "app"，网页入口改成 "web"（服务端据此标注刷步来源） */
    var clientTag: String = "app"

    /** 设备标识（ANDROID_ID 的哈希）：用于试用金防刷，一台设备只能领一次试用 */
    var deviceId: String = ""

    /** 显示版本号（APK 取 BuildConfig，网页取构建常量） */
    var versionName: String = "0.6.8-beta"

    /** 版本号（整数，用于更新检测比对；APK 取 BuildConfig.VERSION_CODE） */
    var versionCode: Int = 0
}

/** 统一的返回键处理：APK 走系统返回，网页侧不拦截 */
@Composable
fun DemuBackHandler(enabled: Boolean, onBack: () -> Unit) {
    PlatformHooks.backHandler?.invoke(enabled, onBack)
}
