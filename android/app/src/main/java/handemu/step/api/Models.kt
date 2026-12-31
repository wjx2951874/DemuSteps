package com.handemu.step.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ---------- 账户（DemuAccount） ----------

@Serializable
data class LegacySampleItem(
    @SerialName("order_no") val orderNo: String = "",
    val points: Int = 0,
    val claimed: Boolean = false,
)

@Serializable
data class LegacyPreviewOut(
    val total: Int = 0,
    val claimed: Int = 0,
    val unclaimed: Int = 0,
    @SerialName("points_pending") val pointsPending: Int = 0,
    @SerialName("points_issued") val pointsIssued: Int = 0,
    val sample: List<LegacySampleItem> = emptyList(),
    val hint: String = "",
)

@Serializable
data class LegacyAdminRow(
    @SerialName("order_no") val orderNo: String = "",
    @SerialName("amount_cny") val amountCny: Float = 0f,
    val points: Int = 0,
    val claimed: Boolean = false,
    @SerialName("claimed_by") val claimedBy: Int? = null,
    @SerialName("claimed_at") val claimedAt: String? = null,
)

@Serializable
data class LegacyOtpOut(
    val ok: Boolean = false,
    @SerialName("sent_to") val sentTo: String = "",
    @SerialName("expires_in") val expiresIn: Int = 0,
)

@Serializable
data class LegacyExportOut(
    val ok: Boolean = false,
    val count: Int = 0,
    val items: List<LegacyAdminRow> = emptyList(),
)

data class LegacyClaimOut(
    val ok: Boolean = false,
    val points: Int = 0,
    val balance: Int = 0,
    val message: String = "",
)

@Serializable
data class LegacyClaimItem(
    @SerialName("order_no") val orderNo: String = "",
    val points: Int = 0,
    @SerialName("claimed_at") val claimedAt: String? = null,
    val code: String? = null,
)

@Serializable
data class LegacyMineOut(
    val items: List<LegacyClaimItem> = emptyList(),
)

@Serializable
data class PasswordChangeOut(
    val token: String,
    val email: String = "",
    val username: String? = null,
    val nickname: String? = null,
    val message: String = "",
)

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
    /** 需求：头像属于 Demu 账户，随 /me 一起下发，换设备也一样 */
    val avatar: String? = null,
    /** 上一次使用的头像（恢复上次头像用）；无历史为 null */
    @SerialName("avatar_previous") val avatarPrevious: String? = null,
    /** /me 校验通过后回发的新令牌（滑动续期），落地后替换本地旧 token；没有则保持原样 */
    val token: String? = null,
)

@Serializable
data class GroupJoinOut(
    @SerialName("group_no") val groupNo: String = "",
    @SerialName("join_code") val joinCode: String = "",
    @SerialName("group_url") val groupUrl: String = "",
    val notice: String = "",
)

@Serializable
data class GroupBindingItem(
    val id: Int = 0,
    @SerialName("masked_qq") val maskedQq: String = "",
    val last4: String = "",
    @SerialName("bound_at") val boundAt: String? = null,
    @SerialName("group_id") val groupId: Int? = null,
)

@Serializable
data class GroupBindingOut(
    val binding: GroupBindingItem? = null,
)

@Serializable
data class GroupUnbindOut(
    val ok: Boolean = false,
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
    val username: String? = null,
    val nickname: String? = null,
    @SerialName("is_admin") val isAdmin: Boolean = false,
    val role: String = "user",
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
    val email: String = "",
    val platform: String = "afdian",
    @SerialName("amount_cny") val amountCny: Float = 0f,
    val points: Int = 0,
    val status: String = "pending",
    val expired: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class AdminOrdersOut(
    val items: List<AdminOrder> = emptyList(),
)

// ---------- Zepp Life 多账号 ----------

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
data class RuleSlot(
    val t: String = "22:00",
    val window: Int = 0,
    val stages: Int = 1,
    val gap: Int = 5,
    /** 该时段的目标步数；0 = 跟随规则全局策略（实现按时间递进：8点 1000 步、9点 2000 步…） */
    val steps: Int = 0,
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
    val slots: List<RuleSlot> = emptyList(),
    @SerialName("retry_count") val retryCount: Int = 0,
    @SerialName("retry_gap") val retryGap: Int = 10,
    @SerialName("stagger_seconds") val staggerSeconds: Int = 0,
    @SerialName("skip_done") val skipDone: Boolean = false,
    @SerialName("every_n_days") val everyNDays: Int = 1,
    @SerialName("anchor_date") val anchorDate: String? = null,
    @SerialName("monthly_days") val monthlyDays: List<Int> = emptyList(),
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
    @SerialName("account_id") val accountId: Int? = null,
    @SerialName("account_label") val accountLabel: String? = null,
    @SerialName("account_name") val accountName: String? = null,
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

// ---------- 积分（用户侧，2026-11-01 billing 体系） ----------

@Serializable
data class PointsOut(
    val points: Int = 0,
    @SerialName("balance") val balanceCompat: Int = 0,
    @SerialName("total_recharged") val totalRecharged: Int = 0,
    @SerialName("trial_granted") val trialGranted: Boolean = false,
    @SerialName("used_today") val usedToday: Int = 0,
    /** 今日积分 = 今天实际扣掉的积分（日费 + 超额阶梯合计） */
    @SerialName("today_points") val todayPoints: Int = 0,
    @SerialName("total_used") val totalUsed: Int = 0,
    /** 本次刷步的日费（当日首刷 1 积分；累计已付满 10 积分后免收） */
    @SerialName("daily_fee_pending") val dailyFeePending: Boolean = false,
    /** 仍欠日费的账号 id（日费分账户，提示要能点名） */
    @SerialName("daily_fee_pending_ids") val dailyFeePendingIds: List<Int> = emptyList(),
    @SerialName("daily_fee") val dailyFee: Int = 1,
    /** 每个账号今日第几次、下一次要不要扣钱 */
    @SerialName("account_usage") val accountUsage: List<AccountUsageOut> = emptyList(),
    /** 爱发电充值绑定码：赞助时填进留言，系统靠它确认订单归属 */
    @SerialName("recharge_code") val rechargeCode: String = "",
    /** 账户注册邮箱（脱敏）：留言填邮箱同样可确认归属 */
    @SerialName("bind_email") val bindEmail: String = "",
)

@Serializable
data class AccountUsageOut(
    val id: Int = 0,
    /** 账号备注名（未设则「账号 N」） */
    val label: String = "",
    val used: Int = 0,
    @SerialName("next_no") val nextNo: Int = 1,
    @SerialName("daily_due") val dailyDue: Int = 0,
    @SerialName("tier_due") val tierDue: Int = 0,
    @SerialName("next_due") val nextDue: Int = 0,
    @SerialName("free_requests") val freeRequests: Int = 25,
    /** 是否还没扣满 10 积分（日费未满额）：这段时间 25 次额度是付过 1 积分日费换来的，不能叫免费 */
    @SerialName("within_free_days") val withinFreeDays: Boolean = false,
    /** 已累计扣掉的日费积分（日费 + 超额阶梯合计，满 10 分后进入免费期） */
    @SerialName("daily_fee_paid") val dailyFeePaid: Int = 0,
)

@Serializable
data class PointsRulesOut(
    val rules: String = "",
    @SerialName("legacy_points") val legacyPoints: Int = 30,
    /** 爱发电主页地址（后端可改，用户点「赞助购买」直接跳过去） */
    @SerialName("afdian_url") val afdianUrl: String = "",
)

@Serializable
data class PointLogItem(
    val delta: Int = 0,
    val reason: String = "",
    val ref: String = "",
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class PointLogsOut(
    val items: List<PointLogItem> = emptyList(),
)

@Serializable
data class RedeemOut(
    val ok: Boolean = false,
    val message: String = "",
    val points: Int = 0,
)

@Serializable
data class OrderSubmitOut(
    val ok: Boolean = false,
    val message: String = "",
    @SerialName("order_id") val orderId: Int = 0,
    val status: String = "pending",
)

/** 统一领取结果：爱发电订单 / 微信·支付宝赞赏单号 共用 */
@Serializable
data class ClaimOut(
    val ok: Boolean = false,
    val message: String = "",
    val platform: String = "",
    val points: Int = 0,
    val balance: Int = 0,
    @SerialName("order_id") val orderId: Int = 0,
    val status: String = "pending",
)

@Serializable
data class MyOrder(
    val id: Int,
    @SerialName("order_no") val orderNo: String = "",
    val platform: String = "afdian",
    @SerialName("amount_cny") val amountCny: Float = 0f,
    val points: Int = 0,
    val status: String = "pending",
    val expired: Boolean = false,
    val remark: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class MyOrdersOut(
    val items: List<MyOrder> = emptyList(),
)

// ---------- 支付宝直购（自建 DemuPay 网关）----------

@Serializable
data class DemuPaySku(
    val id: Int,
    val name: String = "",
    val description: String = "",
    @SerialName("price_cents") val priceCents: Int = 0,
    val points: Int = 0,
    @SerialName("max_per_order") val maxPerOrder: Int = 1,
    /** 补差升级包：只对买过 3 元档且没用过的账户可见 */
    @SerialName("upgrade_only") val upgradeOnly: Boolean = false,
)

@Serializable
data class UpgradeEligibleOut(
    val eligible: Boolean = false,
    val reason: String = "",
)

@Serializable
data class DemuPaySkusOut(
    val enabled: Boolean = false,
    val items: List<DemuPaySku> = emptyList(),
)

@Serializable
data class DemuPayCreated(
    val ok: Boolean = false,
    @SerialName("order_no") val orderNo: String = "",
    @SerialName("amount_cents") val amountCents: Int = 0,
    val points: Int = 0,
    @SerialName("expires_at") val expiresAt: String? = null,
    /** alipays:// 深链，App 直接拉起支付宝收银台 */
    val alipays: String = "",
    @SerialName("qr_url") val qrUrl: String = "",
)

@Serializable
data class DemuPayStatus(
    @SerialName("order_no") val orderNo: String = "",
    val status: String = "",
    val points: Int = 0,
    @SerialName("amount_cents") val amountCents: Int = 0,
    @SerialName("push_status") val pushStatus: String = "",
    val credited: Boolean = false,
    val message: String = "",
    val balance: Int = 0,
    /** 原单未超时：alipays:// 深链，可重新拉起收银台继续付 */
    val alipays: String = "",
    @SerialName("qr_url") val qrUrl: String = "",
)
