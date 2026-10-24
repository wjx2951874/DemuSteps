package com.demu.steps.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TokenOut(
    val token: String,
    val email: String,
    val nickname: String? = null,
)

@Serializable
data class MeOut(
    val id: Int,
    val email: String,
    val nickname: String? = null,
    @SerialName("email_verified") val emailVerified: Boolean = false,
    @SerialName("is_admin") val isAdmin: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class ZeppOut(
    val bound: Boolean = false,
    @SerialName("zepp_account") val zeppAccount: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class StepOut(
    val ok: Boolean,
    val steps: Int,
    val message: String,
)

@Serializable
data class CronOut(
    val enabled: Boolean,
    val hour: Int,
    val minute: Int,
    @SerialName("min_step") val minStep: Int,
    @SerialName("max_step") val maxStep: Int,
)

@Serializable
data class LogItem(
    val id: Int,
    val steps: Int,
    val success: Boolean,
    val source: String,
    val message: String = "",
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
