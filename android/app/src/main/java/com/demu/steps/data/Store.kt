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
    private const val KEY_GLASS_ON = "glass_on"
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
        get() = sp.getString(KEY_BASE_URL, DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL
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

    /**
     * 「液态玻璃」开关的独立用户意图（默认开）。
     * 与 HyperFlow 的 `nav_float` / `glass_effect` 两个独立布尔同构：
     * 关掉「悬浮导航栏」时不清掉玻璃意图，重新打开悬浮时恢复上一次的液态玻璃开关状态。
     */
    var glassOn: Boolean
        get() = sp.getBoolean(KEY_GLASS_ON, true)
        set(value) {
            sp.edit().putBoolean(KEY_GLASS_ON, value).apply()
        }

    val isLoggedIn: Boolean
        get() = !token.isNullOrBlank()

    fun clear() {
        sp.edit().remove(KEY_TOKEN).apply()
    }
}
