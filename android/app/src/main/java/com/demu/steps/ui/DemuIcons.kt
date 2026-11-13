package com.demu.steps.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 项目自带图标（与 Material Icons 同名同义，但用 Compose 通用 PathBuilder 绘制）。
 *
 * 原因：Compose Multiplatform 不再随版本发布 `material-icons-extended`，
 * APK 与网页要共用同一份界面代码，就不能依赖只有 Android 才有的图标库。
 * 这里只复刻项目实际用到的 3 个：跑步 / 付费 / 空心对勾。
 */
object DemuIcons {

    /** 跑步小人（替代 Icons.Rounded.DirectionsRun） */
    val Run: ImageVector by lazy {
        ImageVector.Builder("DemuRun", 24.dp, 24.dp, 24f, 24f).apply {
            // 头
            path(fill = SolidColor(Color.Black)) {
                moveTo(14.2f, 3f)
                arcTo(2.1f, 2.1f, 0f, false, true, 10.0f, 3f)
                arcTo(2.1f, 2.1f, 0f, false, true, 14.2f, 3f)
                close()
            }
            // 躯干 + 前腿（折线）
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round) {
                moveTo(12.2f, 7.4f)
                lineTo(10.4f, 12.6f)
                lineTo(7.2f, 17.4f)
            }
            // 后腿
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round) {
                moveTo(10.4f, 12.6f)
                lineTo(14.6f, 17.6f)
            }
            // 手臂
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round) {
                moveTo(8.0f, 9.4f)
                lineTo(12.6f, 8.2f)
                lineTo(15.6f, 10.4f)
            }
        }.build()
    }

    /** 付费/积分（替代 Icons.Rounded.Paid） */
    val Paid: ImageVector by lazy {
        ImageVector.Builder("DemuPaid", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f) {
                moveTo(12f, 2.2f)
                arcTo(9.8f, 9.8f, 0f, false, true, 21.8f, 12f)
                arcTo(9.8f, 9.8f, 0f, false, true, 12f, 21.8f)
                arcTo(9.8f, 9.8f, 0f, false, true, 2.2f, 12f)
                arcTo(9.8f, 9.8f, 0f, false, true, 12f, 2.2f)
            }
            // S 形符号
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round) {
                moveTo(14.6f, 8.4f)
                lineTo(11.0f, 8.4f)
                lineTo(9.6f, 11.4f)
                lineTo(14.2f, 12.6f)
                lineTo(12.6f, 15.8f)
                lineTo(9.4f, 15.8f)
            }
            // 竖线
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round) {
                moveTo(12.6f, 6.2f)
                lineTo(12.6f, 17.8f)
            }
        }.build()
    }

    /** 空心对勾（替代 Icons.Rounded.CheckCircleOutline） */
    val OkCircle: ImageVector by lazy {
        ImageVector.Builder("DemuOkCircle", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f) {
                moveTo(12f, 2.2f)
                arcTo(9.8f, 9.8f, 0f, false, true, 21.8f, 12f)
                arcTo(9.8f, 9.8f, 0f, false, true, 12f, 21.8f)
                arcTo(9.8f, 9.8f, 0f, false, true, 2.2f, 12f)
                arcTo(9.8f, 9.8f, 0f, false, true, 12f, 2.2f)
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.0f, strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round) {
                moveTo(7.6f, 12.4f)
                lineTo(10.8f, 15.6f)
                lineTo(16.6f, 8.8f)
            }
        }.build()
    }
}
