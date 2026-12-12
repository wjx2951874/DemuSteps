package com.handemu.step.api

/**
 * HTTP 执行抽象：APK 用 OkHttp（带连接池 + 超时策略），网页用 fetch/Ktor。
 * `Api` 的路径、请求体、错误解析、重试全在共享代码里，只有真正发请求这一步下沉到平台。
 */
interface HttpEngine {
    /**
     * @return HTTP 状态码 to 响应体文本
     * @throws java.io.IOException 等价的可重试网络异常（由 Api 统一重试）
     */
    suspend fun exec(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        connectTimeoutMs: Long,
        readTimeoutMs: Long,
    ): Pair<Int, String>
}

/** 网络层异常标记：抛这个表示"可重试"（连接重置/超时/断网），HTTP 4xx/5xx 不算 */
class NetException(message: String) : Exception(message)

object Http {
    var engine: HttpEngine? = null
}
