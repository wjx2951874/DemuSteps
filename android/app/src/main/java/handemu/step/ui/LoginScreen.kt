package com.handemu.step.ui

import androidx.compose.runtime.Composable
import com.demu.account.ui.DemuAccountScreen
import com.handemu.step.api.StepsAccountApi

/**
 * Steps 的统一账户入口。
 *
 * 登录页来自共享库 demu-account-ui：Steps 与其他项目共用同一套
 * Miuix 登录/注册/重置页面。Steps 只保留业务文案和 Api 适配。
 */
@Composable
fun LoginScreen(
    onClose: () -> Unit,
    onLoggedIn: (String) -> Unit,
) {
    DemuBackHandler(enabled = true) { onClose() }
    DemuAccountScreen(
        api = StepsAccountApi(tokenProvider = { null }),
        title = "登录 Demu 账户",
        showBrandHeader = false,
        onLoggedIn = { session -> onLoggedIn(session.token) },
        onClose = onClose,
    )
}
