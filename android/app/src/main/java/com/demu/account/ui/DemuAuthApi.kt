package com.demu.account.ui

/** 统一账户返回的登录态。token 是 Worker 签发的 JWT。 */
data class DemuAuthSession(
    val token: String,
    val email: String = "",
    val username: String = "",
    val nickname: String = "",
)

/**
 * 各项目只实现这一层网络适配，UI 不直接依赖 Ktor / OkHttp / HttpURLConnection。
 * 所有方法都应抛出带可读 message 的异常；UI 会把它显示在表单内。
 *
 * 方法分两组：
 * - 认证：登录 / 注册 / 发码 / 忘记密码 / 邮箱验证码重置 / 用户名占用检测；
 * - 资料：拉取资料、改昵称、换头像、恢复上次头像、换绑邮箱、改密码。
 */
interface DemuAuthApi {
    // ---------- 认证 ----------
    suspend fun login(identifier: String, password: String): DemuAuthSession
    suspend fun sendCode(email: String)
    suspend fun register(
        email: String,
        password: String,
        username: String,
        code: String,
        nickname: String = "",
    ): DemuAuthSession
    suspend fun forgotCode(identifier: String)
    suspend fun resetPassword(identifier: String, code: String, password: String): DemuAuthSession
    /** 检测用户名是否可注册：true=未被占用；不可用 / 格式不符抛异常并带可读 message */
    suspend fun checkUsername(username: String): Boolean

    // ---------- 资料 / 头像 ----------
    /** 拉取当前账户资料（含 avatar、avatar_previous） */
    suspend fun me(): DemuProfile
    suspend fun updateNickname(nickname: String): DemuProfile
    /** 上传新头像（data URL）；传 null 为主动清空，旧图入历史 */
    suspend fun updateAvatar(dataUrl: String?): DemuProfile
    /** 恢复上一次头像：后端把 avatar_previous 回填为当前头像 */
    suspend fun restoreAvatar(): DemuProfile

    // ---------- 邮箱 / 密码 ----------
    /** 发送换绑邮箱验证码：target="old" 发到当前邮箱、"new" 发到 newEmail */
    suspend fun sendChangeEmailCode(target: String, newEmail: String): String
    /** 提交换绑：成功返回最新资料，失败抛异常 */
    suspend fun changeEmail(oldCode: String, newCode: String, newEmail: String): DemuProfile
    /** 修改密码：旧会话全部失效，返回带新 token 的登录态 */
    suspend fun changePassword(oldPassword: String, newPassword: String): DemuAuthSession
    /** 给当前绑定邮箱发重置验证码 */
    suspend fun sendResetCode(): String
    /** 邮箱验证码重置密码：成功返回带新 token 的登录态 */
    suspend fun resetPasswordByCode(code: String, newPassword: String): DemuAuthSession
}
