package com.handemu.step.data

/**
 * 本地存储：Demu token / 服务器地址 / 外观与底栏形态 / Zepp Life 凭据（仅内存，不持久化密码）
 */
object Store {
    private const val PREFS = "demu_steps"
    private const val KEY_TOKEN = "token"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_BAR_STYLE = "bar_style"
    /** 业务数据本地缓存：跨境链路慢/抖动时先展示缓存，网络恢复后静默刷新（用户要求不依赖网络） */
    private const val KEY_ACCOUNTS_CACHE = "accounts_cache"
    private const val KEY_RULES_CACHE = "rules_cache"
    private const val KEY_ME_CACHE = "me_cache"
    private const val KEY_POINTS_CACHE = "points_cache"
    private const val KEY_AVATAR = "avatar_b64"
    private const val KEY_GUIDE_READ = "guide_read"
    private const val KEY_GUIDE_BANNER_DISMISSED = "guide_banner_dismissed"
    const val DEFAULT_BASE_URL = "https://step.handemu.com"

    var token: String?
        get() = Kv.store.getString(KEY_TOKEN, null)
        set(value) {
            Kv.store.putString(KEY_TOKEN, value)
        }

    var baseUrl: String
        get() {
            val v = Kv.store.getString(KEY_BASE_URL, DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL
            // 旧版本 SharedPreferences 残留旧服务器地址（CF 隧道等）会导致业务请求全失败
            // （一直弹「网络错误」）；只要不是官方域名一律回退，新版本固定走 step.handemu.com
            return if (v.contains("step.handemu.com")) v else DEFAULT_BASE_URL
        }
        set(value) {
            Kv.store.putString(KEY_BASE_URL, value.trim().trimEnd('/'))
        }

    /** 外观模式：0=跟随系统 1=浅色 2=深色 */
    var themeMode: Int
        get() = Kv.store.getInt(KEY_THEME_MODE, 0)
        set(value) {
            Kv.store.putInt(KEY_THEME_MODE, value)
        }

    /** 底栏形态：0=默认（固定导航栏）1=悬浮胶囊 2=液态玻璃悬浮 */
    var barStyle: Int
        get() = Kv.store.getInt(KEY_BAR_STYLE, 2)
        set(value) {
            Kv.store.putInt(KEY_BAR_STYLE, value)
        }

    /** 账号列表缓存（JSON），无网络时先用它渲染 */
    var accountsCache: String?
        get() = Kv.store.getString(KEY_ACCOUNTS_CACHE, null)
        set(value) {
            Kv.store.putString(KEY_ACCOUNTS_CACHE, value)
        }

    /** 自动化规则列表缓存（JSON），无网络时先用它渲染 */
    var rulesCache: String?
        get() = Kv.store.getString(KEY_RULES_CACHE, null)
        set(value) {
            Kv.store.putString(KEY_RULES_CACHE, value)
        }

    /** 账户信息缓存（JSON）：设置页先展示本地缓存，再后台静默刷新（跨境拉取慢） */
    var meCache: String?
        get() = Kv.store.getString(KEY_ME_CACHE, null)
        set(value) {
            Kv.store.putString(KEY_ME_CACHE, value)
        }

    /** 自定义头像（Base64 Picture 数据，本地存一份，换账号也保留展示） */
    var avatar: String?
        get() = Kv.store.getString(KEY_AVATAR, null)
        set(value) {
            Kv.store.putString(KEY_AVATAR, value)
        }

    /** 积分余额缓存（JSON）：进积分页先秒显上次数据，再静默刷新（用户要求：别每次进来都转圈） */
    var pointsCache: String?
        get() = Kv.store.getString(KEY_POINTS_CACHE, null)
        set(value) {
            Kv.store.putString(KEY_POINTS_CACHE, value)
        }

    /** 已看过教程：看完后首页引导条不再显示 */
    var guideRead: Boolean
        get() = Kv.store.getString(KEY_GUIDE_READ, null) == "1"
        set(value) {
            Kv.store.putString(KEY_GUIDE_READ, if (value) "1" else "0")
        }

    /** 首页教程引导条被手动叉掉：关闭后不再显示（看过教程也会自动隐藏） */
    var guideBannerDismissed: Boolean
        get() = Kv.store.getString(KEY_GUIDE_BANNER_DISMISSED, null) == "1"
        set(value) {
            Kv.store.putString(KEY_GUIDE_BANNER_DISMISSED, if (value) "1" else "0")
        }

    val isLoggedIn: Boolean
        get() = !token.isNullOrBlank()

    fun clear() {
        Kv.store.remove(KEY_TOKEN)
        // 换账号 / 退出时清掉与账号绑定的缓存，避免串数据
        Kv.store.remove(KEY_ME_CACHE)
        Kv.store.remove(KEY_ACCOUNTS_CACHE)
        Kv.store.remove(KEY_RULES_CACHE)
        Kv.store.remove(KEY_POINTS_CACHE)
    }
}
