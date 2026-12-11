package com.demu.steps.platform

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.browser.window
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 平台差异层（网页端实现），与 `android/app/.../platform/Platform.kt` 同包同签名。
 *
 * BuildConfig / Intent / R 资源 / java.time 在 wasmJs 下都不存在，这里给出浏览器等价物：
 * 时间走 JS Date，外链直接新标签页，教程截图在网页端不展示（只留图注）。
 */

private fun jsNow(): Double = js("Date.now()").unsafeCast<Double>()

private fun jsToday(): String = js(
    "(() => { const d = new Date(); const p = n => String(n).padStart(2, '0');" +
        " return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()); })()"
).unsafeCast<String>()

fun nowMillis(): Long = jsNow().toLong()

/** 网页端没有 Android versionCode；服务端按 0 走默认配置即可 */
fun clientVersionCode(): Int = 0

fun todayDateString(): String = jsToday()

@Composable
fun rememberUrlOpener(): (String) -> Boolean = { url ->
    runCatching { window.open(url, "_blank") }.isSuccess
}

/** 浏览器没有需要手动对齐的系统遮罩，空实现 */
@Composable
fun DialogDimEffect(amount: Float) {
    // no-op
}

@Composable
fun TutorialImage(key: String, caption: String) {
    // 教程截图是 APK 内置资源，网页端只保留图注，避免出现破图
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            text = caption,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
        )
    }
}