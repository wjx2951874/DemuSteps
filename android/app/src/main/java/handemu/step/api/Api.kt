package com.handemu.step.api

import com.handemu.step.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import com.demu.account.ui.DemuAccountException
import kotlinx.coroutines.delay

class ApiException(
    message: String,
    status: Int = 0,
    /** 后端结构化错误码，例如 zepp_bound（Zepp 账号已绑在别的 Demu 账户下） */
    code: String? = null,
    /** 结构化错误的完整 detail 对象（含 owner / force_points 等） */
    val extra: JsonObject? = null,
) : DemuAccountException(message, status, code)

/** 401：token 失效/过期/缺失，需要重新登录 */
val ApiException.unauthorized: Boolean get() = status == 401

object Api {
    /** 账户服务（DemuAccount）独立于刷步业务服务，认证接口走它 */
    private const val AUTH_BASE_URL = "https://account.handemu.com"
    /** 刷步业务服务：固定官方域名，不再读本地 Store.baseUrl——
     *  旧版本 SharedPreferences 残留旧服务器地址（CF 隧道等），升级后业务请求全走旧地址，
     *  导致「一直弹网络错误」（登录走 AUTH 固定域名正常，业务全挂）。 */
    private const val STEP_BASE_URL = "https://step.handemu.com"

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 把后端错误体转成一句人话。
     *
     * FastAPI 的 422 长这样：{"detail":[{"type":"string_too_short",
     * "loc":["body","code"],"msg":"String should have at least 4 characters"}]}
     * 旧实现直接把它截断后塞进弹窗，用户看到的就是一坨英文 JSON（且被弹窗裁掉半截）。
     * 现在：detail 是字符串直接用；是数组则取第一条 msg 翻成中文，再不行给兜底文案。
     */
    private data class ApiError(val message: String, val code: String? = null, val extra: JsonObject? = null)

    private fun parseError(body: String?): ApiError {
        if (body.isNullOrBlank()) return ApiError("请求失败")
        val element = runCatching { Json.parseToJsonElement(body) }.getOrNull()
            ?: return ApiError("请求失败")
        val obj = element as? JsonObject ?: return ApiError("请求失败")
        when (val detail = obj["detail"]) {
            is JsonPrimitive -> return ApiError(detail.contentOrNull?.takeIf { it.isNotBlank() } ?: "请求失败")
            is JsonObject -> {
                val msg = (detail["message"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: "请求失败"
                val code = (detail["code"] as? JsonPrimitive)?.contentOrNull
                return ApiError(msg, code, detail)
            }
            is JsonArray -> {
                val first = detail.firstOrNull() as? JsonObject
                val msg = (first?.get("msg") as? JsonPrimitive)?.contentOrNull.orEmpty()
                val field = (first?.get("loc") as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    ?.lastOrNull { it != "body" && it != "query" && it != "path" }
                // 常见 Pydantic 文案 → 中文
                val atLeast = Regex("at least (\\d+) character").find(msg)?.groupValues?.get(1)
                val atMost = Regex("at most (\\d+) character").find(msg)?.groupValues?.get(1)
                val friendly = when {
                    atLeast != null -> "内容太短，至少需要 $atLeast 位"
                    atMost != null -> "内容太长，最多 $atMost 位"
                    msg.contains("Field required") -> "有必填项没填"
                    msg.contains("valid integer") -> "需要填写数字"
                    msg.contains("valid email") -> "邮箱格式不正确"
                    msg.contains("greater than") -> "数值超出允许范围"
                    msg.isNotBlank() -> msg
                    else -> "请求参数不正确"
                }
                return ApiError(if (field != null) "$friendly（$field）" else friendly)
            }
            else -> return ApiError("请求失败")
        }
        return ApiError("请求失败")
    }

    /** 单请求统一重试：仅网络层异常（连接重置/超时/断网）自动重试，最多 3 次，退避 500ms/1s。
     *  HTTP 错误（4xx/5xx 有响应体）不重试——服务端明确拒绝，重试无意义。
     *  解决「网络错误不定期弹出」：跨境链路偶发抖动，一次失败直接弹窗太敏感。 */
    private suspend fun request(
        method: String,
        path: String,
        body: JsonObject? = null,
        token: String? = null,
        base: String = STEP_BASE_URL,
    ): String {
        val engine = Http.engine ?: throw ApiException("网络层未初始化")
        val payload = body?.let { json.encodeToString(JsonObject.serializer(), it) }
        val headers = buildMap {
            put("X-Client", com.handemu.step.ui.PlatformHooks.clientTag)
            com.handemu.step.ui.PlatformHooks.deviceId.takeIf { it.isNotBlank() }?.let { put("X-Device-Id", it) }
            if (token != null) put("Authorization", "Bearer $token")
            if (payload != null) put("Content-Type", "application/json; charset=utf-8")
        }
        var attempt = 0
        while (true) {
            try {
                val (code, text) = engine.exec(
                    method = method,
                    url = base + path,
                    headers = headers,
                    body = payload,
                    connectTimeoutMs = 25_000,
                    readTimeoutMs = 60_000,
                )
                if (code !in 200..299) {
                    val err = parseError(text)
                    throw ApiException(err.message, code, err.code, err.extra)
                }
                return text.ifBlank { "{}" }
            } catch (e: NetException) {
                attempt++
                if (attempt >= 3) throw ApiException("网络错误，请检查网络后重试")
                delay(500L * attempt)
            }
        }
    }

    private inline fun <reified T> decode(text: String): T = json.decodeFromString(text)

    // ---------- 认证（走独立账户服务 DemuAccount）----------
    suspend fun login(identifier: String, password: String): TokenOut =
        decode(request("POST", "/api/auth/login", buildJsonObject {
            put("identifier", identifier); put("password", password)
        }, base = AUTH_BASE_URL))

    suspend fun sendCode(email: String) {
        request("POST", "/api/auth/send-code", buildJsonObject {
            put("email", email)
        }, base = AUTH_BASE_URL)
    }

    suspend fun register(email: String, password: String, username: String, code: String): TokenOut =
        decode(request("POST", "/api/auth/register", buildJsonObject {
            put("email", email)
            put("password", password)
            put("username", username)
            put("code", code)
        }, base = AUTH_BASE_URL))

    /** 第一步预检：只读校验验证码是否正确，不消费验证码；失败抛带可读文案的 ApiException */
    suspend fun checkCode(email: String, code: String) {
        request("POST", "/api/auth/check-code", buildJsonObject {
            put("email", email)
            put("code", code)
        }, base = AUTH_BASE_URL)
    }

    suspend fun me(token: String): MeOut =
        decode(request("GET", "/api/auth/me", token = token, base = AUTH_BASE_URL))

    /** 换绑邮箱：给旧邮箱（target="old"）或新邮箱（target="new"）发验证码，返回提示文案 */
    suspend fun sendChangeEmailCode(token: String, target: String, newEmail: String): String {
        val text = request("POST", "/api/auth/change-email/send-code", buildJsonObject {
            put("target", target)
            if (newEmail.isNotBlank()) put("email", newEmail)
        }, token = token, base = AUTH_BASE_URL)
        return runCatching {
            json.parseToJsonElement(text).jsonObject["message"]?.jsonPrimitive?.content
        }.getOrNull() ?: "验证码已发送"
    }

    /** 换绑邮箱：旧邮箱 + 新邮箱双验证码，一个月只能一次 */
    suspend fun changeEmail(token: String, oldCode: String, newCode: String, newEmail: String): MeOut =
        decode(request("POST", "/api/auth/change-email", buildJsonObject {
            put("oldCode", oldCode)
            put("newCode", newCode)
            put("newEmail", newEmail)
        }, token = token, base = AUTH_BASE_URL))

    /** 修改密码：旧会话全部失效，服务端返回新 token，调用方要写回本地 */
    suspend fun changePassword(token: String, oldPassword: String, newPassword: String): PasswordChangeOut =
        decode(request("POST", "/api/auth/change-password", buildJsonObject {
            put("oldPassword", oldPassword)
            put("newPassword", newPassword)
        }, token = token, base = AUTH_BASE_URL))

    suspend fun updateProfile(token: String, nickname: String): MeOut =
        decode(request("PATCH", "/api/auth/profile", buildJsonObject {
            put("nickname", nickname)
        }, token = token, base = AUTH_BASE_URL))

    /** 头像写回 Demu 账户（data URL，传 null 清空，旧图入历史）；换设备 / 网页端共享同一张 */
    suspend fun updateAvatar(token: String, dataUrl: String?): MeOut =
        decode(request("PATCH", "/api/auth/profile", buildJsonObject {
            put("avatar", dataUrl)
        }, token = token, base = AUTH_BASE_URL))

    /** 恢复上一次头像：后端把 avatar_previous 回填为当前头像，恢复后清空历史 */
    suspend fun restoreAvatar(token: String): MeOut =
        decode(request("PATCH", "/api/auth/profile", buildJsonObject {
            put("avatar", "__restore__")
        }, token = token, base = AUTH_BASE_URL))

    /** 忘记密码：发送重置验证码（接口防枚举，账号不存在也返回成功提示） */
    suspend fun forgotCode(identifier: String) {
        request("POST", "/api/auth/forgot-code", buildJsonObject {
            put("identifier", identifier)
        }, base = AUTH_BASE_URL)
    }

    /** 忘记密码：验码重设密码，成功后直接返回新 token（旧会话全部失效） */
    suspend fun resetPassword(identifier: String, code: String, password: String): TokenOut =
        decode(request("POST", "/api/auth/reset-password", buildJsonObject {
            put("identifier", identifier)
            put("code", code)
            put("password", password)
        }, base = AUTH_BASE_URL))

    /** 用户名占用检测：true=可注册；被占用 / 格式非法由 request 抛带可读文案的 ApiException */
    suspend fun checkUsername(username: String): Boolean {
        val text = request("POST", "/api/auth/check-username", buildJsonObject {
            put("username", username)
        }, base = AUTH_BASE_URL)
        val available = runCatching {
            Json.parseToJsonElement(text).jsonObject["available"]?.jsonPrimitive?.booleanOrNull
        }.getOrNull()
        return available == true
    }

    /** 已登录：给当前绑定邮箱发重置验证码，返回提示文案 */
    suspend fun sendResetCode(token: String): String {
        val text = request("POST", "/api/auth/send-reset-code", token = token, base = AUTH_BASE_URL)
        return runCatching {
            Json.parseToJsonElement(text).jsonObject["message"]?.jsonPrimitive?.contentOrNull
        }.getOrNull() ?: "验证码已发送"
    }

    /** 已登录：邮箱验证码重置密码，返回带新 token 的登录态（旧会话全部失效） */
    suspend fun resetPasswordByCode(token: String, code: String, password: String): TokenOut =
        decode(request("POST", "/api/auth/reset-password-by-code", buildJsonObject {
            put("code", code)
            put("password", password)
        }, token = token, base = AUTH_BASE_URL))

    // ---------- 平台管理（管理员） ----------
    suspend fun groupJoin(token: String): GroupJoinOut =
        decode(request("GET", "/api/group/join", token = token))

    suspend fun groupBinding(token: String): GroupBindingOut =
        decode(request("GET", "/api/group/binding", token = token))

    suspend fun groupUnbind(token: String, bindingId: Int): GroupUnbindOut =
        decode(request("DELETE", "/api/group/binding", buildJsonObject {
            put("binding_id", bindingId)
        }, token = token))

    suspend fun adminStats(token: String): AdminStats =
        decode(request("GET", "/api/admin/stats", token = token))

    suspend fun adminUsers(token: String, q: String = "", page: Int = 1): AdminUsersOut =
        decode(request("GET", "/api/admin/users?q=${encode(q)}&page=$page&page_size=20", token = token))

    suspend fun adminSetRole(token: String, userId: Int, isAdmin: Boolean): AdminUser =
        decode(request("POST", "/api/admin/users/$userId/role", buildJsonObject {
            put("is_admin", isAdmin)
        }, token = token))

    /** 当前调用者角色：user / admin / super（只有 super 能任免管理员） */
    suspend fun adminWhoami(token: String): String {
        val obj = Json.parseToJsonElement(request("GET", "/api/admin/whoami", token = token)).jsonObject
        return obj["role"]?.jsonPrimitive?.contentOrNull ?: "admin"
    }

    /** 设置角色（user / admin / super）；force=true 用于「降级自己是最后一个超管」二次确认 */
    suspend fun adminSetUserRole(token: String, userId: Int, role: String, force: Boolean = false): AdminUser =
        decode(request("POST", "/api/admin/users/$userId/role", buildJsonObject {
            put("role", role)
            if (force) put("force", true)
        }, token = token))

    /** 用户完整档案：身份/积分/绑定账号/当日用量/自动化/执行记录/流水/订单/风控/令牌 */
    suspend fun adminUserOverview(token: String, userId: Int): JsonObject =
        Json.parseToJsonElement(
            request("GET", "/api/admin/users/$userId/overview", token = token)
        ).jsonObject

    /** 重置该账户试用标记（误判处理） */
    suspend fun adminResetTrial(token: String, userId: Int): Boolean {
        request("POST", "/api/admin/users/$userId/reset-trial", token = token)
        return true
    }

    // ---------- 超级管理员代操作（建号 / 代绑 Zepp / 代管规则）----------

    /** 代建 Demu 账户（注册在账户服务上，成功后可直接用邮箱+密码登录） */
    suspend fun adminCreateUser(
        token: String,
        email: String,
        username: String,
        password: String,
        nickname: String,
    ): JsonObject =
        Json.parseToJsonElement(request("POST", "/api/admin/users", buildJsonObject {
            put("email", email)
            put("username", username)
            put("password", password)
            put("nickname", nickname)
        }, token = token)).jsonObject["user"] as? JsonObject ?: JsonObject(emptyMap())

    /** 代绑 Zepp 账号：真实登录验证通过才落库；force=true 时把该号从原账户迁走 */
    suspend fun adminAddZepp(
        token: String,
        userId: Int,
        zeppUser: String,
        zeppPassword: String,
        note: String,
        randomMin: Int,
        randomMax: Int,
        force: Boolean = false,
    ): Int {
        val text = request("POST", "/api/admin/users/$userId/accounts", buildJsonObject {
            put("zepp_user", zeppUser)
            put("zepp_password", zeppPassword)
            put("note", note)
            put("random_min", randomMin)
            put("random_max", randomMax)
            if (force) put("force", true)
        }, token = token)
        return runCatching {
            Json.parseToJsonElement(text).jsonObject["account_id"]?.jsonPrimitive?.contentOrNull?.toInt()
        }.getOrNull() ?: 0
    }

    suspend fun adminDeleteZepp(token: String, userId: Int, accountId: Int): Boolean {
        request("DELETE", "/api/admin/users/$userId/accounts/$accountId", token = token)
        return true
    }

    /** 该用户名下的自动化规则（管理视图，只读关键字段） */
    suspend fun adminUserRules(token: String, userId: Int): JsonArray =
        Json.parseToJsonElement(
            request("GET", "/api/admin/users/$userId/rules", token = token)
        ).jsonObject["items"] as? JsonArray ?: JsonArray(emptyList())

    suspend fun adminCreateRule(
        token: String,
        userId: Int,
        name: String,
        hour: Int,
        minute: Int,
        steps: Int,
        accountIds: List<Int>,
    ): JsonObject =
        Json.parseToJsonElement(request("POST", "/api/admin/users/$userId/rules", buildJsonObject {
            put("name", name)
            put("hour", hour)
            put("minute", minute)
            put("fixed_steps", steps)
            put("account_ids", JsonArray(accountIds.map { JsonPrimitive(it) }))
        }, token = token)).jsonObject

    suspend fun adminToggleRule(token: String, userId: Int, ruleId: Int): Boolean {
        val text = request("POST", "/api/admin/users/$userId/rules/$ruleId/toggle", token = token)
        return runCatching {
            Json.parseToJsonElement(text).jsonObject["enabled"]?.jsonPrimitive?.booleanOrNull
        }.getOrNull() ?: false
    }

    suspend fun adminDeleteRule(token: String, userId: Int, ruleId: Int): Boolean {
        request("DELETE", "/api/admin/users/$userId/rules/$ruleId", token = token)
        return true
    }

    // ---------- 远程配置（remote config）----------

    /** 客户端拉配置：规则数值 / 开关（服务端已按版本+白名单+分桶解析）/ 文案 */
    suspend fun appConfig(token: String?, ver: Int): JsonObject =
        Json.parseToJsonElement(
            request("GET", "/api/app/config?ver=$ver", token = token)
        ).jsonObject

    /** 版本检查：服务端记录的最新安卓版本（未登录也能拉） */
    suspend fun appLatest(): JsonObject =
        Json.parseToJsonElement(request("GET", "/api/app/latest")).jsonObject

    /** 后台读完整配置（含默认值与字段中文名） */
    suspend fun adminRemoteConfig(token: String): JsonObject =
        Json.parseToJsonElement(
            request("GET", "/api/admin/remote-config", token = token)
        ).jsonObject

    /** 后台保存配置；只传要改的部分（服务端做合并 + 校验），reset=true 恢复默认 */
    suspend fun adminSaveRemoteConfig(
        token: String,
        params: JsonObject? = null,
        flags: JsonObject? = null,
        texts: JsonObject? = null,
        reset: Boolean = false,
    ): JsonObject {
        val body = buildJsonObject {
            if (params != null) put("params", params)
            if (flags != null) put("flags", flags)
            if (texts != null) put("texts", texts)
            if (reset) put("reset", true)
        }
        return Json.parseToJsonElement(
            request("POST", "/api/admin/remote-config", body, token = token)
        ).jsonObject
    }

    suspend fun adminUserEmail(token: String, userId: Int, email: String): AdminUser =
        decode(request("POST", "/api/admin/users/$userId/email", buildJsonObject {
            put("email", email)
        }, token = token))

    suspend fun adminUserPassword(token: String, userId: Int, password: String): Boolean {
        request("POST", "/api/admin/users/$userId/password", buildJsonObject {
            put("password", password)
        }, token = token)
        return true
    }

    suspend fun adminUserPoints(token: String, userId: Int): AdminUserPoints =
        decode(request("GET", "/api/admin/users/$userId/points", token = token))

    suspend fun adminAdjustPoints(token: String, userId: Int, delta: Int, note: String): Int =
        decode<AdminPointsResult>(request("POST", "/api/admin/users/$userId/points", buildJsonObject {
            put("delta", delta)
            put("note", note)
        }, token = token)).points

    suspend fun adminSetStatus(token: String, userId: Int, status: String): AdminUser =
        decode(request("POST", "/api/admin/users/$userId/status", buildJsonObject {
            put("status", status)
        }, token = token))

    /** 管理员标记某用户交流群入群状态：pending / joined / rejected */
    suspend fun adminSetGroupStatus(token: String, userId: Int, groupStatus: String) {
        request("POST", "/api/admin/users/$userId/group", buildJsonObject {
            put("group_status", groupStatus)
        }, token = token)
    }

    suspend fun adminRecords(token: String, page: Int = 1): AdminRecordsOut =
        decode(request("GET", "/api/admin/records?page=$page&page_size=30", token = token))

    /** 批量生成兑换码 */
    suspend fun adminGenCodes(token: String, points: Int, count: Int, note: String = ""): CodeGenOut =
        decode(request("POST", "/api/admin/points/codes", buildJsonObject {
            put("points", points); put("count", count); put("note", note)
        }, token = token))

    /** 订单列表（pending/verified/void） */
    suspend fun adminOrders(token: String, status: String = "pending"): AdminOrdersOut =
        decode(request("GET", "/api/admin/points/orders?status=$status", token = token))

    /** 核销/驳回订单 */
    suspend fun adminVerifyOrder(
        token: String,
        orderId: Int,
        approve: Boolean,
        points: Int? = null,
    ) {
        request("POST", "/api/admin/points/orders/$orderId/verify", buildJsonObject {
            put("approve", approve)
            // 驳回不传积分（后端对 points 有 ge=1 校验，传 0 会失败）
            if (points != null) put("points", points)
        }, token = token)
    }

    /** 老用户名单：统计 + 打码样例（免验证码） */
    suspend fun legacyAdminPreview(token: String): LegacyPreviewOut =
        decode(request("GET", "/api/admin/legacy/preview", token = token))

    /** 老用户名单：给固定管理员邮箱发 6 位验证码 */
    suspend fun legacyAdminOtp(token: String): LegacyOtpOut =
        decode(request("POST", "/api/admin/legacy/otp", buildJsonObject {}, token = token))

    /** 老用户名单：验证码换全量单号（一次一码，后端写审计） */
    suspend fun legacyAdminExport(token: String, code: String): LegacyExportOut =
        decode(request("POST", "/api/admin/legacy/export", buildJsonObject {
            put("code", code.trim())
        }, token = token))

    // ---------- 积分（用户侧，2026-11-01 billing 体系） ----------
    /** 统一领取：27 位数字=爱发电订单号，其它=微信/支付宝赞赏单号 */
    suspend fun claimPoints(token: String, orderNo: String): ClaimOut =
        decode(request("POST", "/api/points/claim", buildJsonObject {
            put("order_no", orderNo.trim())
        }, token = token))

    /** 老用户补发：原微信/支付宝订单号直兑 30 积分（一单一次，兑后锁死） */
    suspend fun legacyClaim(token: String, orderNo: String): LegacyClaimOut =
        decode(request("POST", "/api/points/legacy/claim", buildJsonObject {
            put("order_no", orderNo)
        }, token = token))

    /** 老用户补发：我兑过哪些单号 */
    suspend fun legacyMine(token: String): LegacyMineOut =
        decode(request("GET", "/api/points/legacy/mine", token = token))

    /** 试用风控观察：近 N 天分层统计 + 最近判定记录 */
    suspend fun adminTrialStats(token: String): JsonObject =
        Json.parseToJsonElement(request("GET", "/api/admin/trial/stats", token = token)).jsonObject

    /** 管理端：读规则文案（管理员） */
    suspend fun adminPointRules(token: String): PointsRulesOut =
        decode(request("GET", "/api/admin/points/rules", token = token))

    /** 管理端：保存规则文案（空串 = 恢复默认） */
    suspend fun adminSavePointRules(token: String, rules: String, afdianUrl: String = ""): PointsRulesOut =
        decode(request("POST", "/api/admin/points/rules", buildJsonObject {
            put("rules", rules)
            put("afdian_url", afdianUrl)
        }, token = token))

    /** 积分规则文案（后端可随时改，取不到就用本地默认兜底） */
    suspend fun pointsRules(): PointsRulesOut =
        decode(request("GET", "/api/points/rules"))

    suspend fun pointsBalance(token: String): PointsOut =
        decode(request("GET", "/api/points/balance", token = token))

    suspend fun pointsLogs(token: String, limit: Int = 50): PointLogsOut =
        decode(request("GET", "/api/points/logs?limit=$limit", token = token))

    suspend fun redeemPoints(token: String, code: String): RedeemOut =
        decode(request("POST", "/api/points/redeem", buildJsonObject {
            put("code", code.trim().uppercase())
        }, token))

    /** 登记爱发电订单号（待管理员核销） */
    suspend fun submitPointsOrder(token: String, orderNo: String, amountCny: Float = 0f): OrderSubmitOut =
        decode(request("POST", "/api/points/order", buildJsonObject {
            put("order_no", orderNo.trim())
            put("platform", "afdian")
            put("amount_cny", amountCny)
        }, token))

    suspend fun myPointsOrders(token: String): MyOrdersOut =
        decode(request("GET", "/api/points/orders", token = token))

    /** 极简 URL 编码（只处理查询参数里可能出现的字符；Kotlin 通用实现，APK/网页同一份） */
    private fun encode(s: String): String = buildString {
        s.forEach { c ->
            when {
                c.isLetterOrDigit() || c in "-_.~" -> append(c)
                c == ' ' -> append("%20")
                else -> append('%').append(c.code.toString(16).uppercase().padStart(2, '0'))
            }
        }
    }

    // ---------- Zepp Life 多账号 ----------
    suspend fun listAccounts(token: String): AccountListOut =
        decode(request("GET", "/api/accounts", token = token))

    suspend fun createAccount(
        token: String,
        zeppUser: String,
        zeppPassword: String,
        note: String? = null,
        randomMin: Int?,
        randomMax: Int?,
        forceRebind: Boolean = false,
    ): AccountOut = decode(request("POST", "/api/accounts", buildJsonObject {
        put("zepp_user", zeppUser)
        put("zepp_password", zeppPassword)
        if (!note.isNullOrBlank()) put("note", note.trim())
        if (randomMin != null) put("random_min", randomMin)
        if (randomMax != null) put("random_max", randomMax)
        if (forceRebind) put("force_rebind", true)
    }, token))

    suspend fun updateAccount(
        token: String,
        accountId: Int,
        note: String? = null,
        zeppPassword: String? = null,
        randomMin: Int? = null,
        randomMax: Int? = null,
    ): AccountOut = decode(request("PUT", "/api/accounts/$accountId", buildJsonObject {
        if (note != null) put("note", note.trim())
        if (!zeppPassword.isNullOrBlank()) put("zepp_password", zeppPassword)
        if (randomMin != null) put("random_min", randomMin)
        if (randomMax != null) put("random_max", randomMax)
    }, token))

    suspend fun deleteAccount(token: String, accountId: Int) {
        request("DELETE", "/api/accounts/$accountId", token = token)
    }

    // ---------- 刷步 ----------
    suspend fun runSingle(token: String, accountId: Int, mode: String, steps: Int?): SingleStepOut =
        decode(request("POST", "/api/accounts/$accountId/steps", buildJsonObject {
            put("mode", mode)
            if (steps != null) put("steps", steps)
        }, token))

    suspend fun runBatch(token: String, mode: String, steps: Int?): BatchOut =
        decode(request("POST", "/api/steps/batch", buildJsonObject {
            put("mode", mode)
            if (steps != null) put("steps", steps)
        }, token))

    suspend fun history(
        token: String,
        page: Int,
        pageSize: Int = 20,
        source: String? = null,
        accountId: Int? = null,
        days: Int? = null,
        ruleId: Int? = null,
    ): HistoryOut {
        val qs = buildString {
            append("page=$page&page_size=$pageSize")
            if (!source.isNullOrBlank()) append("&source=$source")
            if (accountId != null) append("&account_id=$accountId")
            if (days != null) append("&days=$days")
            if (ruleId != null) append("&rule_id=$ruleId")
        }
        return decode(request("GET", "/api/steps/history?$qs", token = token))
    }

    // ---------- 自动化规则 ----------
    suspend fun listRules(token: String): RuleListOut =
        decode(request("GET", "/api/automation/rules", token = token))

    suspend fun createRule(token: String, body: JsonObject): RuleOut =
        decode(request("POST", "/api/automation/rules", body, token))

    suspend fun updateRule(token: String, ruleId: Int, body: JsonObject): RuleOut =
        decode(request("PUT", "/api/automation/rules/$ruleId", body, token))

    suspend fun deleteRule(token: String, ruleId: Int) {
        request("DELETE", "/api/automation/rules/$ruleId", token = token)
    }
// ---------- 支付宝直购（自建 DemuPay 网关）----------
// App 只跟自己的业务后端说话，签名密钥在服务器之间流转，APK 里不落任何 secret。

suspend fun demupaySkus(): DemuPaySkusOut =
    decode(request("GET", "/api/points/demupay/skus"))

suspend fun demupayUpgradeEligible(token: String): UpgradeEligibleOut =
    decode(request("GET", "/api/points/demupay/upgrade-eligible", token = token))

suspend fun demupayCreateOrder(token: String, productId: Int, qty: Int = 1): DemuPayCreated =
    decode(request("POST", "/api/points/demupay/order", buildJsonObject {
        put("product_id", productId)
        put("qty", qty)
    }, token))

suspend fun demupayQueryOrder(token: String, orderNo: String): DemuPayStatus =
    decode(request("GET", "/api/points/demupay/order/$orderNo", token = token))
}


/** 管理员视角：单个用户的积分与流水 */
@kotlinx.serialization.Serializable
data class AdminUserPoints(
    val points: Int = 0,
    @kotlinx.serialization.SerialName("total_recharged") val totalRecharged: Int = 0,
    val logs: List<AdminPointLog> = emptyList(),
    val codes: List<AdminRedeemLog> = emptyList(),
    val orders: List<AdminOrderLog> = emptyList(),
)

@kotlinx.serialization.Serializable
data class AdminPointLog(
    val id: Int = 0,
    val delta: Int = 0,
    val reason: String = "",
    val ref: String = "",
    @kotlinx.serialization.SerialName("created_at") val createdAt: String = "",
)

@kotlinx.serialization.Serializable
data class AdminRedeemLog(
    val code: String = "",
    val points: Int = 0,
    val note: String = "",
    @kotlinx.serialization.SerialName("used_at") val usedAt: String = "",
)

@kotlinx.serialization.Serializable
data class AdminOrderLog(
    @kotlinx.serialization.SerialName("order_no") val orderNo: String = "",
    val points: Int = 0,
    val status: String = "",
    @kotlinx.serialization.SerialName("amount_cny") val amountCny: Double = 0.0,
    @kotlinx.serialization.SerialName("created_at") val createdAt: String = "",
)

@kotlinx.serialization.Serializable
data class AdminPointsResult(val points: Int = 0, val delta: Int = 0)
