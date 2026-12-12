package com.handemu.step.data

import com.handemu.step.platform.clientVersionCode
import com.handemu.step.platform.nowMillis
import com.handemu.step.api.Api
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 远程配置（remote config）：不发版就能改规则、开关入口、改文案。
 *
 * 三层，和后端 `app/remote_config.py` 一一对应：
 *  - params：规则数值（试用积分、绑定费、日费、免费次数、充值换算…）
 *  - flags ：功能开关（按版本/白名单/百分比在服务端解析成布尔再下发）
 *  - texts ：公告文案
 *
 * 可靠性：本地缓存 + 内置默认值兜底。断网、首启、服务器 500 都不会白屏或乱跳规则。
 */
object RemoteConfig {
    /** 6 小时拉一次；App 每次冷启动会在 TTL 到期时顺带刷新 */
    private const val TTL_MS = 6L * 3600 * 1000

    private const val KEY_CACHE = "remote_config_cache"
    private const val KEY_TS = "remote_config_ts"

    private val json = Json { ignoreUnknownKeys = true }

    /** 与后端 DEFAULT_PARAMS 保持一致；首启无缓存时用它，保证离线可用 */
    private val DEFAULT_PARAMS = mapOf(
        "trial_points" to 10.0,
        "trial_defer_first" to 6.0,
        "trial_defer_rest" to 4.0,
        "bind_fee" to 5.0,
        "force_rebind_fee" to 10.0,
        "daily_fee" to 1.0,
        "free_credit" to 10.0,
        "free_requests" to 25.0,
        "point_rate" to 3.0,
        "trial_pack_amount" to 3.0,
        "trial_upgrade_amount" to 4.0,
        "trial_upgrade_points" to 18.0,
    )

    private val DEFAULT_PACKS = mapOf("6.0" to 30, "3.0" to 12, "2.5" to 10)

    /** 开关默认值：服务端没下发时按这里走（保守：后台入口默认开） */
    private val DEFAULT_FLAGS = mapOf(
        "admin_archive" to true,
        "home_notice" to false,
    )

    private val DEFAULT_TEXTS = mapOf("home_notice" to "")

    // 注：原来标了 @Volatile（JVM 专有注解），网页端无法编译；这里只是一次性对象引用赋值，去掉不影响正确性
    private var doc: JsonObject? = null

    private fun load() {
        if (doc != null) return
        doc = runCatching {
            val raw = Kv.store.getString(KEY_CACHE, null) ?: return@runCatching null
            json.parseToJsonElement(raw).jsonObject
        }.getOrNull()
    }

    private fun current(): JsonObject? {
        load()
        return doc
    }

    fun revision(): Int = current().let { d ->
        (d?.get("revision")?.jsonPrimitive?.contentOrNull?.toIntOrNull()) ?: 0
    }

    fun updatedAt(): String =
        current()?.get("updated_at")?.jsonPrimitive?.contentOrNull.orEmpty()

    fun param(key: String, default: Double = 0.0): Double {
        val d = current() ?: return DEFAULT_PARAMS[key] ?: default
        val v = d["params"]?.jsonObject?.get(key)?.jsonPrimitive?.contentOrNull
        return v?.toDoubleOrNull() ?: DEFAULT_PARAMS[key] ?: default
    }

    fun paramInt(key: String, default: Int = 0): Int = param(key, default.toDouble()).toInt()

    fun packs(): Map<Double, Int> {
        val d = current()
        val obj = d?.get("params")?.jsonObject?.get("packs") as? JsonObject
        if (obj == null) return DEFAULT_PACKS.mapKeys { it.key.toDouble() }
        return obj.entries.mapNotNull { (k, v) ->
            val pts = v.jsonPrimitive.contentOrNull?.toIntOrNull() ?: return@mapNotNull null
            k.toDoubleOrNull()?.let { it to pts }
        }.toMap().ifEmpty { DEFAULT_PACKS.mapKeys { it.key.toDouble() } }
    }

    fun text(key: String): String {
        val d = current() ?: return DEFAULT_TEXTS[key].orEmpty()
        return d["texts"]?.jsonObject?.get(key)?.jsonPrimitive?.contentOrNull
            ?: DEFAULT_TEXTS[key].orEmpty()
    }

    /** 服务端已按「版本 + 白名单 + 分桶」解析好，这里只读布尔 */
    fun flag(name: String): Boolean {
        val d = current() ?: return DEFAULT_FLAGS[name] ?: false
        val v = d["flags"]?.jsonObject?.get(name)?.jsonPrimitive?.booleanOrNull
        return v ?: DEFAULT_FLAGS[name] ?: false
    }

    private fun fresh(): Boolean {
        val ts = Kv.store.getString(KEY_TS, "0")?.toLongOrNull() ?: 0L
        return nowMillis() - ts < TTL_MS
    }

    /** 拉取并落盘；失败静默（继续用缓存）。force=true 忽略 TTL */
    suspend fun refresh(token: String?, force: Boolean = false): Boolean {
        if (!force && fresh()) {
            load()
            return false
        }
        return runCatching {
            val obj = Api.appConfig(token, clientVersionCode())
            Kv.store.putString(KEY_CACHE, obj.toString())
            Kv.store.putString(KEY_TS, nowMillis().toString())
            doc = obj
            true
        }.getOrDefault(false)
    }

    /** 用户退出登录时不清：开关与规则跟账号无关，留着下次冷启动更快 */
    fun putForTest(raw: String) {
        Kv.store.putString(KEY_CACHE, raw)
        doc = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
    }
}
