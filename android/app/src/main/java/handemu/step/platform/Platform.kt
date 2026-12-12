package com.handemu.step.platform

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.handemu.step.BuildConfig
import com.handemu.step.R
import java.time.LocalDate
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 平台差异层（Android 实现）。
 *
 * 为什么需要它：网页端（`step.handemu.com`）直接复用 `android/app/src/main/java` 下的共享 UI 源码，
 * 任何 Android 专属 API（Intent / WebView / R 资源 / java.time / BuildConfig）都会让 wasmJs 编不过，
 * 之前就是这个原因导致「网页版一直失败，改点东西只能发 APK」。
 *
 * 约定：平台相关能力都收敛到本文件，网页端在 `webapp/composeApp/src/wasmJsMain/kotlin/com/handemu/step/platform/PlatformWeb.kt`
 * 提供同包同签名的实现，并在 `webapp/composeApp/build.gradle.kts` 的 exclude 名单里挡掉本文件。
 */

/** 当前毫秒时间戳（RemoteConfig 的 TTL 用） */
fun nowMillis(): Long = System.currentTimeMillis()

/** 客户端版本号，服务端按它决定下发哪套配置 */
fun clientVersionCode(): Int = BuildConfig.VERSION_CODE

/** 今日日期 yyyy-MM-dd（按北京时间，与后端计费口径一致） */
fun todayDateString(): String = LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString()

/**
 * 打开外部链接（支付宝收银台等）。返回是否成功拉起，调用方据此决定是否走二维码兜底。
 */
@Composable
fun rememberUrlOpener(): (String) -> Boolean {
    val context = LocalContext.current
    return { url ->
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    }
}

/**
 * 系统 Dialog 的遮罩透明度。Miuix 的 OverlayDialog 依赖外层 Scaffold 的宿主，
 * 在独立 window 里挂不上，所以这类弹窗自己开系统窗口，遮罩深浅得手动对齐。
 */
@Composable
fun DialogDimEffect(amount: Float) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.setDimAmount(amount)
        onDispose { }
    }
}

/** 教程配图：圆角截图 + 次要色图注（网页端没有这些截图资源，只显示图注） */
@Composable
fun TutorialImage(key: String, caption: String) {
    val resId = when (key) {
        "guide_login" -> R.drawable.guide_login
        "guide_register" -> R.drawable.guide_register
        else -> 0
    }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        if (resId != 0) {
            Image(
                painter = painterResource(resId),
                contentDescription = caption,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp)),
            )
        }
        Text(
            text = caption,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}