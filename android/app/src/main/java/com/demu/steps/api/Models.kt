package com.demu.steps.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ---------- 账户（DemuAccount） ----------

@Serializable
data class TokenOut(
    val token: String,
    val email: String,
    val username: String? = null,
    val nickname: String? = null,
)

@Serializable
data class MeOut(
    val id: Int,
    val email: String,
    val username: String? = null,
    val nickname: String? = null,
    @SerialName("email_verified") val emailVerified: Boolean = false,
    @SerialName("is_admin") val isAdmin: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
)

// ---------- 平台管理（管理员） ----------

@Serializable
data class AdminStats(
    @SerialName("total_users") val totalUsers: Int = 0,
    @SerialName("admin_users") val adminUsers: Int = 0,
    @SerialName("total_exec") val totalExec: Int = 0,
    @SerialName("today_exec") val todayExec: Int = 0,
    @SerialName("success_exec") val successExec: Int = 0,
    @SerialName("total_points") val totalPoints: Int = 0,
)

@Serializable
data class AdminUser(
    val id: Int,
    val email: String,
    val nickname: String? = null,
    @SerialName("is_admin") val isAdmin: Boolean = false,
    val status: String = "active",
    val points: Int = 0,
    @SerialName("exec_count") val execCount: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class AdminUsersOut(
    val items: List<AdminUser> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class AdminRecord(
    val id: Int,
    val email: String = "",
    @SerialName("account_label") val accountLabel: String? = null,
    val steps: Int = 0,
    val success: Boolean = false,
    val source: String = "manual",
    @SerialName("rule_name") val ruleName: String? = null,
    val message: String = "",
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class AdminRecordsOut(
    val items: List<AdminRecord> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class CodeGenOut(
    val codes: List<String> = emptyList(),
    val points: Int = 0,
)

@Serializable
data class AdminOrder(
    val id: Int,
    @SerialName("order_no") val orderNo: String,
    @SerialName("user_id") val userId: Int,
    val platform: String = "afdian",
    @SerialName("amount_cny") val amountCny: Float = 0f,
    val points: Int = 0,
    val status: String = "pending",
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class AdminOrdersOut(
    val items: List<AdminOrder> = emptyList(),
)

// ---------- Zepp 多账号 ----------

@Serializable
data class AccountOut(
    val id: Int,
    val account: String,
    val note: String? = null,
    @SerialName("random_min") val randomMin: Int,
    @SerialName("random_max") val randomMax: Int,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class AccountListOut(
    val items: List<AccountOut> = emptyList(),
)

// ---------- 刷步 ----------

@Serializable
data class SingleStepOut(
    val ok: Boolean,
    val steps: Int,
    val account: String? = null,
    val message: String,
)

@Serializable
data class BatchResult(
    @SerialName("account_id") val accountId: Int,
    val account: String,
    val ok: Boolean,
    val steps: Int,
    val message: String,
)

@Serializable
data class BatchOut(
    @SerialName("ok_count") val okCount: Int,
    @SerialName("fail_count") val failCount: Int,
    val results: List<BatchResult> = emptyList(),
)

// ---------- 自动化规则 ----------

@Serializable
data class PerAccountStep(
    val mode: String = "fixed",
    val steps: Int? = null,
    @SerialName("random_min") val randomMin: Int? = null,
    @SerialName("random_max") val randomMax: Int? = null,
)

@Serializable
data class RuleOut(
    val id: Int,
    val name: String = "",
    val enabled: Boolean = true,
    val frequency: String = "daily",
    val weekdays: List<Int> = emptyList(),
    val dates: List<String> = emptyList(),
    val hour: Int = 22,
    val minute: Int = 0,
    @SerialName("account_ids") val accountIds: List<Int> = emptyList(),
    @SerialName("step_mode") val stepMode: String = "fixed",
    @SerialName("fixed_steps") val fixedSteps: Int = 15000,
    @SerialName("random_min") val randomMin: Int = 18000,
    @SerialName("random_max") val randomMax: Int = 25000,
    @SerialName("per_account") val perAccount: Map<String, PerAccountStep> = emptyMap(),
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class RuleListOut(
    val items: List<RuleOut> = emptyList(),
)

// ---------- 历史 ----------

@Serializable
data class LogItem(
    val id: Int,
    @SerialName("account_label") val accountLabel: String? = null,
    val steps: Int,
    val success: Boolean,
    val source: String,
    val message: String = "",
    @SerialName("rule_id") val ruleId: Int? = null,
    @SerialName("rule_name") val ruleName: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class HistoryOut(
    val total: Int,
    val page: Int,
    @SerialName("page_size") val pageSize: Int,
    val items: List<LogItem> = emptyList(),
)

@Serializable
data class ApiError(
    val detail: String? = null,
)
