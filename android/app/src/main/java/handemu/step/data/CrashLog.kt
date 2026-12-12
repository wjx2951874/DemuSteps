package com.handemu.step.data

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃栈落盘：真机闪烁退时拿到崩溃栈，不依赖 adb logcat。
 *
 * 用法：MainActivity.onCreate 里 CrashLog.install(this)。
 *
 * ⚠️ 取栈死锁问题：本项目「打开二级页就崩」，所以光把栈放进设置页的「崩溃日志」二级页是不够的
 * ——用户点进去就崩，永远拿不到。因此栈会写【三处】，任一路径可用即可取到：
 *   1. `filesDir/crash_last.txt`            —— App 内「崩溃日志」页读取（二级页能进时用）
 *   2. `getExternalFilesDir/crash_last.txt` —— 文件管理器可访问（Android/data/... 或 root 下任意路径）
 *   3. 下次冷启动自动复制到剪贴板 + Toast  —— **完全不依赖任何 UI 交互**，最稳路径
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

        // 外部存储副本：文件管理器 / MT 管理器 / root 下可直接取，进不去 App 二级页也能拿到
        runCatching {
            val ext = ctx.getExternalFilesDir(null)
            if (ext != null) {
                ext.mkdirs()
                File(ext, FILE).writeText(text)
            }
        }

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
        runCatching { File(context.getExternalFilesDir(null), FILE).delete() }
        runCatching { File(context.filesDir, "crash_notified").delete() }
    }

    /**
     * 上次崩溃后——App 再次打开时自动调用：
     * 把栈写进剪贴板并弹 Toast。这是**不依赖任何二级页/弹窗**的取栈路径，
     * 专治「一点二级页就崩 → 拿不到栈」的死锁。
     *
     * @return 崩溃栈全文；无记录返回 null。
     */
    fun consumeAndCopy(context: Context): String? {
        val file = File(context.filesDir, FILE)
        val text = read(context) ?: return null
        // 同一份崩溃只提示一次：记录已提示过的文件 mtime，避免每次冷启动都弹 Toast
        val marker = File(context.filesDir, "crash_notified")
        val mtime = runCatching { file.lastModified() }.getOrDefault(0L)
        val notified = runCatching { marker.readText().trim().toLong() }.getOrDefault(-1L)
        if (notified == mtime) return text
        runCatching { marker.writeText(mtime.toString()) }

        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("DemuSteps 崩溃栈", text))
        }.onFailure { Log.e(TAG, "复制崩溃栈到剪贴板失败", it) }
        runCatching {
            android.widget.Toast.makeText(
                context,
                "检测到上次崩溃，栈已复制到剪贴板，可粘贴反馈给客服",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
        return text
    }
}
