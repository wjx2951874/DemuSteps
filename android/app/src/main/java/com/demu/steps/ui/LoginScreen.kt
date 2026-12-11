package com.demu.steps.ui

import androidx.compose.runtime.Composable
import com.demu.account.ui.DemuAccountScreen
import com.demu.steps.api.StepsAccountApi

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
        subtitle = "Demu 刷步 · 登录后同步 Zepp Life 步数与自动化",
        onLoggedIn = { session -> onLoggedIn(session.token) },
        onClose = onClose,
        showBrandHeader = false,
        compactTitle = true,
    )
}
