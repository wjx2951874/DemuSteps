package com.demu.steps.data

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃栈落盘：真机闪烁退时，让用户在 App 内就能拿到崩溃栈，不依赖 adb logcat。
 *
 * 用法：MainActivity.onCreate 里 CrashLog.install(this)。崩溃发生在主线程（Compose
 * 组合/重组异常也走这里），保存后照常交给系统，App 仍会退出；下次启动在
 * 设置 → 崩溃日志 里读取。
 */
object CrashLog {
    private const val TAG = "DemuStepsCrash"
    private const val FILE = "crash_last.txt"
    private const val MAX_KEEP = 5

    private var app: Context? = null

    fun install(context: Context) {
        app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { save(throwable) }
            Log.e(TAG, "崩溃已记录", throwable)
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun save(throwable: Throwable) {
        val ctx = app ?: return
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        val text = buildString {
            appendLine("时间：$stamp")
            appendLine("版本：${deviceLine(ctx)}")
            appendLine(throwable.toString())
            // 原因链：Compose/Looper 经常把真实异常包一层
            var cause = throwable.cause
            var depth = 0
            while (cause != null && depth < 5) {
                appendLine("Caused by: $cause")
                cause = cause.cause
                depth++
            }
            appendLine()
            for (element in throwable.stackTrace) {
                appendLine("    at $element")
            }
        }
        File(ctx.filesDir, FILE).writeText(text)

        // 保留最近若干份，便于对比多次崩溃
        val copy = File(ctx.filesDir, "crash_${System.currentTimeMillis()}.txt")
        if (MAX_KEEP > 0) runCatching { copy.writeText(text) }
        runCatching {
            ctx.filesDir
                .listFiles { f -> f.name.startsWith("crash_") }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(MAX_KEEP)
                ?.forEach { it.delete() }
        }
    }

    private fun deviceLine(ctx: Context): String {
        val pkg = runCatching {
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            "${info.versionName} (${info.longVersionCode})"
        }.getOrDefault("unknown")
        return "$pkg | ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} | API ${android.os.Build.VERSION.SDK_INT}"
    }

    /** 上次崩溃栈全文；没有则 null。 */
    fun read(context: Context): String? =
        runCatching {
            val f = File(context.filesDir, FILE)
            if (f.exists() && f.length() > 0) f.readText() else null
        }.getOrNull()

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE).delete() }
    }
}
