package com.demu.steps

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.demu.steps.data.Store
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 本地通知（用户零配置，2026-11-01 定稿）：
 * - 前台服务：常驻「刷步服务运行中」通知，进程保持存活（用户亲授思路「发前台通知一直前台保持」）
 * - 本地轮询：每 10 分钟查一次执行记录最新一条，发现新记录（自动化/批量/手动）→ 本地通知提醒
 * - 不走推送通道（UMPush/厂商通道需开发者账号+审核，商业化再上）
 */
class StepMonitorService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private var lastNotifiedId = 0L

    private val poll = object : Runnable {
        override fun run() {
            pollOnce()
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIF_ID, buildPersistentNotification())
        lastNotifiedId = prefs().getLong(KEY_LAST_ID, 0L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacks(poll)
        handler.post(poll)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(poll)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---------- 轮询 ----------
    private fun pollOnce() {
        val token = Store.token ?: return
        if (token.isBlank()) return
        try {
            val url = "https://step.handemu.com/api/steps/history?page=1&page_size=1"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                val body = resp.body?.string() ?: return
                val obj = JSONObject(body)
                val items = obj.optJSONArray("items")
                if (items == null || items.length() == 0) return
                val first = items.getJSONObject(0)
                val id = first.optLong("id", 0L)
                if (id == 0L || id == lastNotifiedId) return
                lastNotifiedId = id
                prefs().edit().putLong(KEY_LAST_ID, id).apply()
                notifyResult(
                    success = first.optBoolean("success"),
                    ruleName = first.optString("rule_name").ifBlank { first.optString("account_label") },
                    steps = first.optInt("steps", 0),
                )
            }
        } catch (_: Exception) {
            // 网络波动/未登录：静默，下次轮询重试
        }
    }

    private fun notifyResult(success: Boolean, ruleName: String, steps: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val label = ruleName.ifBlank { "刷步任务" }
        val title = if (success) "自动化执行成功" else "自动化执行失败"
        val text = if (success) "$label · 已同步 $steps 步" else "$label · $steps 步，点开查看原因"
        val notification = buildResultNotification(title, text)
        nm.notify(NOTIF_RESULT_ID, notification)
    }

    // ---------- 通知构建 ----------
    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "刷步服务",
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "前台运行提示与自动化执行结果" },
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_RESULT_ID,
                "执行结果",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "自动化刷步执行结果提醒" },
        )
    }

    private fun buildPersistentNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("刷步服务运行中")
            .setContentText("自动化执行结果将在此提醒，点击回到 Demu 刷步")
            .setContentIntent(pi)
            .setAutoCancel(false)
            .build()
    }

    private fun buildNotification(title: String, text: String): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(false)
            .build()
    }

    private fun buildResultNotification(title: String, text: String): Notification {
        return Notification.Builder(this, CHANNEL_RESULT_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .build()
    }

    private fun prefs() = getSharedPreferences("step_monitor", Context.MODE_PRIVATE)

    companion object {
        private const val NOTIF_ID = 1001
        private const val NOTIF_RESULT_ID = 1002
        private const val CHANNEL_ID = "step_monitor"
        private const val CHANNEL_RESULT_ID = "step_result"
        private const val KEY_LAST_ID = "last_notified_log_id"
        private const val POLL_INTERVAL_MS = 10 * 60 * 1000L

        fun start(context: Context) {
            val intent = Intent(context, StepMonitorService::class.java)
            try {
                context.startForegroundService(intent)
            } catch (_: Exception) {
                context.startService(intent)
            }
        }
    }
}
