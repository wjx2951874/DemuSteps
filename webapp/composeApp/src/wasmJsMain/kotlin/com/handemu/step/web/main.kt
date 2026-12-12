package com.handemu.step.web

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document
import org.w3c.dom.HTMLBodyElement

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    // 与 APK 的 MainActivity.onCreate 对应：注入 HTTP / 存储 / 平台钩子后再渲染界面
    installWebPlatform()
    val body = document.body as HTMLBodyElement
    ComposeViewport(body) {
        WebApp()
    }
}
