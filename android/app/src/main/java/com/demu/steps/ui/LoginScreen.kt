package com.demu.steps.ui

import androidx.compose.runtime.Composable
import com.demu.account.ui.DemuAccountScreen
import com.demu.account.ui.DemuAuthApi
import com.demu.account.ui.DemuAuthSession
import com.demu.steps.api.Api
import com.demu.steps.api.TokenOut

/**
 * Steps 的统一账户入口。
 *
 * 登录页已抽到 demu-account-ui：DemuSteps 与 DemuConnect 共用同一套
 * Miuix 登录/注册/重置页面。Steps 只保留业务文案和 Api 适配。
 */
@Composable
fun LoginScreen(
    onClose: () -> Unit,
    onLoggedIn: (String) -> Unit,
) {
    DemuBackHandler(enabled = true) { onClose() }
    DemuAccountScreen(
        api = StepsAuthApi,
        subtitle = "Demu 刷步 · 登录后同步 Zepp Life 步数与自动化",
        onLoggedIn = { session -> onLoggedIn(session.token) },
        onClose = onClose,
        showBrandHeader = false,
        compactTitle = true,
    )
}

private object StepsAuthApi : DemuAuthApi {
    override suspend fun login(identifier: String, password: String): DemuAuthSession =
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
    ): DemuAuthSession {
        val result = Api.register(email, password, username, code)
        if (nickname.isNotBlank()) {
            runCatching { Api.updateProfile(result.token, nickname) }
        }
        return result.toSession()
    }

    override suspend fun forgotCode(identifier: String) {
        Api.forgotCode(identifier)
    }

    override suspend fun resetPassword(identifier: String, code: String, password: String): DemuAuthSession =
        Api.resetPassword(identifier, code, password).toSession()

    private fun TokenOut.toSession() = DemuAuthSession(
        token = token,
        email = email,
        username = username.orEmpty(),
        nickname = nickname.orEmpty(),
    )
}
