package com.handemu.step.data

/**
 * 键值存储抽象：APK 用 SharedPreferences，网页用 localStorage。
 * 两者共用同一份 `Store`（token / 外观 / 缓存逻辑完全一致）。
 */
interface KvStore {
    fun getString(key: String, def: String? = null): String?
    fun putString(key: String, value: String?)
    fun getInt(key: String, def: Int): Int
    fun putInt(key: String, value: Int)
    fun remove(key: String)
}

/** 兜底实现：进程内内存（页面卸载即失效），仅在平台实现尚未注入时使用 */
object MemoryKvStore : KvStore {
    private val map = mutableMapOf<String, Any?>()
    override fun getString(key: String, def: String?): String? = map[key] as? String ?: def
    override fun putString(key: String, value: String?) { map[key] = value }
    override fun getInt(key: String, def: Int): Int = map[key] as? Int ?: def
    override fun putInt(key: String, value: Int) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
}

object Kv {
    var store: KvStore = MemoryKvStore
}
