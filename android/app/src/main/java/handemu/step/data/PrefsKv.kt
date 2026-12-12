package com.handemu.step.data

import android.content.Context
import android.content.SharedPreferences

/** APK 侧的键值存储实现：SharedPreferences（与网页 localStorage 语义一致） */
class PrefsKv private constructor(private val sp: SharedPreferences) : KvStore {
    override fun getString(key: String, def: String?): String? = sp.getString(key, def)
    override fun putString(key: String, value: String?) {
        sp.edit().putString(key, value).apply()
    }
    override fun getInt(key: String, def: Int): Int = sp.getInt(key, def)
    override fun putInt(key: String, value: Int) {
        sp.edit().putInt(key, value).apply()
    }
    override fun remove(key: String) {
        sp.edit().remove(key).apply()
    }

    companion object {
        private const val PREFS = "demu_steps"
        fun install(context: Context) {
            Kv.store = PrefsKv(
                context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            )
        }
    }
}
