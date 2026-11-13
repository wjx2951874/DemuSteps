package com.demu.steps.web

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document
import org.w3c.dom.HTMLBodyElement

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val body = document.body as HTMLBodyElement
    ComposeViewport(body) {
        App()
    }
}
