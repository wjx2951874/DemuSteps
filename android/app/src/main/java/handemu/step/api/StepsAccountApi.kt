package com.handemu.step.api

import com.demu.account.ui.DemuAccountApi
import com.demu.account.ui.DemuProfile
import com.demu.account.ui.DemuSession

/**
 * Steps 对共享账户接口 [DemuAccountApi] 的网络适配层。
 *
 * 库 UI 不直接碰 OkHttp / 后端路径，只调这一层；这里把接口方法对到 [Api]，
 * 并把最新资料 / 新 token 通过回调回写给宿主状态与本地缓存。
 *
 * @param tokenProvider 提供当前登录 token（每次调用现取，避免持有过期引用）
 * @param onMeChanged 资料变更后回写最新 [MeOut]，供宿主刷新缓存与账户卡片
 * @param onTokenUpdated 改密 / 重置成功拿到新 token 后回写
 */
class StepsAccountApi(
    private val tokenProvider: () -> String?,
    private val onMeChanged: (MeOut) -> Unit = {},
    private val onTokenUpdated: (String) -> Unit = {},
) : DemuAccountApi {

    private fun requireToken(): String =
        tokenProvider()?.takeIf { it.isNotBlank() }
            ?: throw ApiException("登录状态已失效，请重新登录")

    // ---------- 认证 ----------

    override suspend fun login(identifier: String, password: String): DemuSession =
        Api.login(identifier, password).toSession()

    override suspend fun sendCode(email: String) {
        Api.sendCode(email)
    }

    override suspend fun register(
        email: String,
        password: String,
        username: String,
        code: String,
        nickname: String,
    ): DemuSession {
        val result = Api.register(email, password, username, code)
        if (nickname.isNotBlank()) {
            runCatching { Api.updateProfile(requireToken(), nickname) }
        }
        return result.toSession()
    }

    override suspend fun forgotCode(identifier: String): String {
        Api.forgotCode(identifier)
        return "验证码已发送"
    }

    override suspend fun resetPassword(identifier: String, code: String, password: String): DemuSession =
        Api.resetPassword(identifier, code, password).toSession()

    override suspend fun checkUsername(username: String): Boolean =
        Api.checkUsername(username)

    override suspend fun checkCode(email: String, code: String) {
        Api.checkCode(email, code)
    }

    // ---------- 资料 / 头像 ----------

    override suspend fun me(): DemuProfile {
        val fresh = Api.me(requireToken())
        fresh.token?.takeIf { it.isNotBlank() }?.let(onTokenUpdated)
        onMeChanged(fresh)
        return fresh.toProfile()
    }

    override suspend fun updateNickname(nickname: String): DemuProfile {
        val fresh = Api.updateProfile(requireToken(), nickname)
        onMeChanged(fresh)
        return fresh.toProfile()
    }

    override suspend fun updateAvatar(dataUrl: String?): DemuProfile {
        val fresh = Api.updateAvatar(requireToken(), dataUrl)
        onMeChanged(fresh)
        return fresh.toProfile()
    }

    override suspend fun restoreAvatar(): DemuProfile {
        val fresh = Api.restoreAvatar(requireToken())
        onMeChanged(fresh)
        return fresh.toProfile()
    }

    // ---------- 邮箱 / 密码 ----------

    override suspend fun sendChangeEmailCode(target: String, newEmail: String): String =
        Api.sendChangeEmailCode(requireToken(), target, newEmail)

    override suspend fun changeEmail(oldCode: String, newCode: String, newEmail: String): DemuProfile {
        val fresh = Api.changeEmail(requireToken(), oldCode, newCode, newEmail)
        onMeChanged(fresh)
        return fresh.toProfile()
    }

    override suspend fun changePassword(oldPassword: String, newPassword: String): DemuSession {
        val r = Api.changePassword(requireToken(), oldPassword, newPassword)
        onTokenUpdated(r.token)
        return DemuSession(
            token = r.token,
            email = r.email,
            username = r.username.orEmpty(),
            nickname = r.nickname.orEmpty(),
        )
    }

    override suspend fun sendResetCode(): String =
        Api.sendResetCode(requireToken())

    override suspend fun resetPasswordByCode(code: String, newPassword: String): DemuSession {
        val r = Api.resetPasswordByCode(requireToken(), code, newPassword)
        onTokenUpdated(r.token)
        return r.toSession()
    }

    // ---------- 映射 ----------

    private fun TokenOut.toSession(): DemuSession =
        DemuSession(
            token = token,
            email = email,
            username = username.orEmpty(),
            nickname = nickname.orEmpty(),
        )

    private fun MeOut.toProfile(): DemuProfile =
        DemuProfile(
            id = id,
            email = email,
            username = username.orEmpty(),
            nickname = nickname.orEmpty(),
            avatarUrl = avatar.orEmpty(),
            avatarPrevious = avatarPrevious,
            createdAt = createdAt.orEmpty(),
        )
}
