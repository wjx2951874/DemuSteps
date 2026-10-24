package com.demu.steps.api

import com.demu.steps.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class ApiException(message: String, val status: Int = 0) : Exception(message)

object Api {
    /** 账户服务（DemuAccount）独立于刷步业务服务，认证接口走它 */
    private const val AUTH_BASE_URL = "https://account.handemu.com"

    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun parseError(body: String?): String {
        if (body.isNullOrBlank()) return "请求失败"
        return try {
            json.decodeFromString<ApiError>(body).detail ?: "请求失败"
        } catch (e: Exception) {
            "请求失败 (HTTP ${body.take(80)})"
        }
    }

    private suspend fun request(
        method: String,
        path: String,
        body: JsonObject? = null,
        token: String? = null,
        base: String = Store.baseUrl,
    ): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(base + path)
        if (token != null) builder.header("Authorization", "Bearer $token")
        if (body != null) {
            val payload = json.encodeToString(JsonObject.serializer(), body)
            builder.method(method, payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
        } else {
            builder.method(method, null)
        }
        client.newCall(builder.build()).execute().use { resp ->
            val bodyText = resp.body?.string()
            if (!resp.isSuccessful) throw ApiException(parseError(bodyText), resp.code)
            bodyText ?: "{}"
        }
    }

    private inline fun <reified T> decode(text: String): T = json.decodeFromString(text)

    // ---------- 认证（走独立账户服务 DemuAccount）----------
    suspend fun login(email: String, password: String): TokenOut =
        decode(request("POST", "/api/auth/login", buildJsonObject {
            put("email", email); put("password", password)
        }, base = AUTH_BASE_URL))

    /** 发送注册验证码；失败抛 ApiException（含服务端 detail） */
    suspend fun sendCode(email: String) {
        request("POST", "/api/auth/send-code", buildJsonObject {
            put("email", email)
        }, base = AUTH_BASE_URL)
    }

    suspend fun register(email: String, password: String, code: String, nickname: String?): TokenOut =
        decode(request("POST", "/api/auth/register", buildJsonObject {
            put("email", email)
            put("password", password)
            put("code", code)
            if (!nickname.isNullOrBlank()) put("nickname", nickname)
        }, base = AUTH_BASE_URL))

    suspend fun me(token: String): MeOut =
        decode(request("GET", "/api/auth/me", token = token, base = AUTH_BASE_URL))

    // ---------- Zepp 绑定 ----------
    suspend fun getZepp(token: String): ZeppOut =
        decode(request("GET", "/api/zepp", token = token))

    suspend fun bindZepp(token: String, zeppUser: String, zeppPassword: String): ZeppOut =
        decode(request("PUT", "/api/zepp", buildJsonObject {
            put("zepp_user", zeppUser); put("zepp_password", zeppPassword)
        }, token))

    // ---------- 刷步 ----------
    suspend fun runSteps(token: String, steps: Int): StepOut =
        decode(request("POST", "/api/steps", buildJsonObject { put("steps", steps) }, token))

    suspend fun history(token: String, page: Int, pageSize: Int = 20): HistoryOut =
        decode(request("GET", "/api/steps/history?page=$page&page_size=$pageSize", token = token))

    // ---------- 定时 ----------
    suspend fun getCron(token: String): CronOut =
        decode(request("GET", "/api/cron", token = token))

    suspend fun saveCron(token: String, cfg: CronOut): CronOut =
        decode(request("PUT", "/api/cron", buildJsonObject {
            put("enabled", cfg.enabled)
            put("hour", cfg.hour)
            put("minute", cfg.minute)
            put("min_step", cfg.minStep)
            put("max_step", cfg.maxStep)
        }, token))
}
