package com.demu.account.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.browser.window

/**
 * 协议 / 隐私政策弹窗（网页端实现）。
 *
 * APK 端用 WebView 内嵌，浏览器里没必要再套一层 iframe —— 直接新标签页打开原文，
 * 打开后立刻关闭上层弹窗。这样整套登录 UI 能与 APK 共用同一份源码，
 * 而 Android 专有的 WebView 实现被 webapp 的 exclude 名单挡在编译外。
 */
@Composable
internal fun LegalDocDialog(doc: LegalDoc?, onDismiss: () -> Unit, onAgree: () -> Unit = {}) {
    if (doc == null) return
    LaunchedEffect(doc) {
        runCatching { window.open(doc.url, "_blank") }
        onDismiss()
    }
}