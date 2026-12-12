package com.handemu.step.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * APK 侧 HTTP 实现：OkHttp。
 * 网页侧是 Ktor/fetch，两边共用 `Api` 的业务逻辑。
 */
class OkHttpEngine : HttpEngine {
    private val client = OkHttpClient.Builder()
        // 香港服务器跨境链路 + 用户 VPN 下延迟高：connect 给足 25s，避免频繁误报「网络异常」
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    override suspend fun exec(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        connectTimeoutMs: Long,
        readTimeoutMs: Long,
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (body != null) {
            builder.method(method, body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        } else {
            builder.method(method, null)
        }
        try {
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                resp.code to text
            }
        } catch (e: IOException) {
            // 连接重置 / 超时 / 断网 → 交给 Api 统一重试
            throw NetException(e.message ?: "network error")
        }
    }
}
