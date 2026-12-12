package com.handemu.step.update

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.handemu.step.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 应用内更新下载器：负责下载更新包、通知栏进度展示、完成后拉起安装。
 *
 * 权限（安装未知应用 / 通知）由 MainActivity 的 Activity Result launcher 串联，
 * 权限齐全后调用 [download]。下载包落在应用私有目录 `filesDir/update/`，
 * 安装时经 FileProvider 暴露只读 content Uri。
 */
object AppUpdater {

    private const val CHANNEL_ID = "demu_update"
    private const val NOTIFY_ID = 1001
    private const val APK_NAME = "demu-update.apk"

    /** 33+ 是否已授予通知权限（低版本通知权限默认开启） */
    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** 是否已允许安装来自本应用的未知应用包 */
    fun canInstall(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else true
    }

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID, "应用更新", NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "下载更新包时显示进度，完成后点击安装"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    /**
     * 下载更新包并更新通知进度；完成后通知常驻可点安装，并自动拉起安装器。
     * 失败时通知栏保留错误提示。
     */
    suspend fun download(activity: Activity, url: String) = withContext(Dispatchers.IO) {
        val ctx = activity.applicationContext
        ensureChannel(ctx)
        val dir = File(ctx.filesDir, "update").apply { mkdirs() }
        val apk = File(dir, APK_NAME)
        // 清理上一轮残留的临时包，避免目录堆积
        apk.delete()

        try {
            val call = client().newCall(Request.Builder().url(url).build())
            call.execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val body = resp.body ?: throw IOException("响应为空")
                val total = body.contentLength().coerceAtLeast(0)
                apk.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    var written = 0L
                    var lastPct = -1
                    var lastNotify = 0L
                    val stream = body.byteStream()
                    while (stream.read(buf).also { read = it } != -1) {
                        out.write(buf, 0, read)
                        written += read
                        val pct = if (total > 0) (written * 100 / total).toInt().coerceIn(0, 100) else -1
                        val now = System.currentTimeMillis()
                        val shouldNotify = pct in 0..100 && (
                            (lastPct < 0 || pct - lastPct >= 2) || now - lastNotify >= 600
                        )
                        if (shouldNotify) {
                            lastPct = pct
                            lastNotify = now
                            notifyProgress(ctx, pct)
                        }
                    }
                }
            }
            if (apk.length() <= 0) throw IOException("安装包为空")
            notifyComplete(ctx, activity, apk)
            launchInstaller(activity, apk)
        } catch (e: Exception) {
            notifyFailed(ctx, e.message ?: "下载失败")
        }
    }

    private fun builder(ctx: Context): NotificationCompat.Builder =
        NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setAutoCancel(false)

    private fun notifyProgress(ctx: Context, pct: Int) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = builder(ctx)
            .setContentTitle("Demu 刷步更新")
            .setContentText("正在下载 $pct%")
            .setProgress(100, pct, false)
            .setOngoing(true)
            .build()
        nm.notify(NOTIFY_ID, n)
    }

    private fun installIntent(activity: Activity, apk: File): Intent {
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", apk)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun notifyComplete(ctx: Context, activity: Activity, apk: File) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val installIntent = installIntent(activity, apk)
        val pi = PendingIntent.getActivity(
            activity, 0, installIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = builder(ctx)
            .setContentTitle("Demu 刷步更新")
            .setContentText("下载完成，点击安装")
            .setProgress(0, 0, false)
            .setOngoing(false)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIFY_ID, n)
    }

    private fun notifyFailed(ctx: Context, message: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = builder(ctx)
            .setContentTitle("Demu 刷步更新")
            .setContentText("下载失败：$message")
            .setProgress(0, 0, false)
            .setOngoing(false)
            .build()
        nm.notify(NOTIFY_ID, n)
    }

    private fun launchInstaller(activity: Activity, apk: File) {
        runCatching { activity.startActivity(installIntent(activity, apk)) }
    }
}
