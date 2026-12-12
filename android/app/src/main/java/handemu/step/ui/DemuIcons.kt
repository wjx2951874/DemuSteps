package com.handemu.step.ui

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

    /** 跑步小人（Material Icons「directions_run」官方 24dp 轮廓，填充路径） */
    val Run: ImageVector by lazy {
        ImageVector.Builder("DemuRun", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(13.49f, 5.48f)
                curveTo(14.59f, 5.48f, 15.49f, 4.58f, 15.49f, 3.48f)
                curveTo(15.49f, 2.38f, 14.59f, 1.48f, 13.49f, 1.48f)
                curveTo(12.39f, 1.48f, 11.49f, 2.38f, 11.49f, 3.48f)
                curveTo(11.49f, 4.58f, 12.39f, 5.48f, 13.49f, 5.48f)
                close()
                moveTo(9.89f, 19.38f)
                lineTo(10.89f, 14.98f)
                lineTo(12.99f, 16.98f)
                lineTo(12.99f, 22.98f)
                lineTo(14.99f, 22.98f)
                lineTo(14.99f, 15.48f)
                lineTo(12.89f, 13.48f)
                lineTo(13.49f, 10.48f)
                curveTo(14.79f, 11.98f, 16.79f, 12.98f, 18.99f, 12.98f)
                lineTo(18.99f, 10.98f)
                curveTo(17.09f, 10.98f, 15.49f, 9.98f, 14.69f, 8.58f)
                lineTo(13.69f, 6.98f)
                curveTo(13.29f, 6.38f, 12.69f, 5.98f, 11.99f, 5.98f)
                curveTo(11.69f, 5.98f, 11.49f, 6.08f, 11.19f, 6.08f)
                lineTo(5.99f, 8.28f)
                lineTo(5.99f, 12.98f)
                lineTo(7.99f, 12.98f)
                lineTo(7.99f, 9.58f)
                lineTo(9.79f, 8.88f)
                lineTo(8.19f, 16.98f)
                lineTo(3.29f, 15.98f)
                lineTo(2.89f, 17.98f)
                lineTo(9.89f, 19.38f)
                close()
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
