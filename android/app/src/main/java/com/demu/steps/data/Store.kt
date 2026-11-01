package com.demu.steps.data

import android.content.Context
import android.content.SharedPreferences

/**
 * 本地存储：Demu token / 服务器地址 / 外观与底栏形态 / Zepp 凭据（仅内存，不持久化密码）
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
    const val DEFAULT_BASE_URL = "https://step.handemu.com"

    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    var token: String?
        get() = sp.getString(KEY_TOKEN, null)
        set(value) {
            sp.edit().putString(KEY_TOKEN, value).apply()
        }

    var baseUrl: String
        get() {
            val v = sp.getString(KEY_BASE_URL, DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL
            // 旧版本 SharedPreferences 残留旧服务器地址（CF 隧道等）会导致业务请求全失败
            // （一直弹「网络错误」）；只要不是官方域名一律回退，新版本固定走 step.handemu.com
            return if (v.contains("step.handemu.com")) v else DEFAULT_BASE_URL
        }
        set(value) {
            sp.edit().putString(KEY_BASE_URL, value.trim().trimEnd('/')).apply()
        }

    /** 外观模式：0=跟随系统 1=浅色 2=深色 */
    var themeMode: Int
        get() = sp.getInt(KEY_THEME_MODE, 0)
        set(value) {
            sp.edit().putInt(KEY_THEME_MODE, value).apply()
        }

    /** 底栏形态：0=默认（固定导航栏）1=悬浮胶囊 2=液态玻璃悬浮 */
    var barStyle: Int
        get() = sp.getInt(KEY_BAR_STYLE, 2)
        set(value) {
            sp.edit().putInt(KEY_BAR_STYLE, value).apply()
        }

    /** 账号列表缓存（JSON），无网络时先用它渲染 */
    var accountsCache: String?
        get() = sp.getString(KEY_ACCOUNTS_CACHE, null)
        set(value) {
            sp.edit().putString(KEY_ACCOUNTS_CACHE, value).apply()
        }

    /** 自动化规则列表缓存（JSON），无网络时先用它渲染 */
    var rulesCache: String?
        get() = sp.getString(KEY_RULES_CACHE, null)
        set(value) {
            sp.edit().putString(KEY_RULES_CACHE, value).apply()
        }

    /** 账户信息缓存（JSON）：设置页先展示本地缓存，再后台静默刷新（跨境拉取慢） */
    var meCache: String?
        get() = sp.getString(KEY_ME_CACHE, null)
        set(value) {
            sp.edit().putString(KEY_ME_CACHE, value).apply()
        }

    val isLoggedIn: Boolean
        get() = !token.isNullOrBlank()

    fun clear() {
        sp.edit().remove(KEY_TOKEN).apply()
    }
}
