package com.example.posewear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat

/**
 * 生成任务的前台服务：保证折叠屏幕 / 锁屏 / 切到后台后，生图协程仍持续运行。
 *
 * 三重保险：
 *  1. startForeground 常驻通知——系统不会因「无可见界面」冻结或回收进程；
 *  2. PARTIAL_WAKE_LOCK——即使屏幕关闭，CPU 继续运行、网络不被 Doze 冻结；
 *  3. 生成任务由 App.appScope（应用级作用域）承载，不随 Fragment 视图销毁而取消。
 *
 * 用完必须调用 stop()，否则 WakeLock 会一直持有。正常完成 / 失败 / 用户中断
 * 三条路径都会在 GenerateFragment 里 stop 掉。
 */
class GenerateService : Service() {

    companion object {
        private const val CHANNEL_ID = "posewear_generate"
        private const val NOTIFY_ID = 1001
        private const val WAKE_TAG = "posewear:generate"

        fun start(ctx: Context) {
            val i = Intent(ctx, GenerateService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ctx.startForegroundService(i)
            else
                ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, GenerateService::class.java))
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFY_ID, buildNotification())
        acquireWakeLock()
        // 任务生命周期由 App.appScope 管理，服务不自动重建：
        // 进程若被杀，任务本就一起结束，重启服务毫无意义。
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID, "生图后台运行", NotificationManager.IMPORTANCE_LOW
                ).apply { description = "生图期间保持应用在后台运行" }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("衣姿工坊正在生图")
            .setContentText("生成中，可锁屏或切到其它应用")
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun acquireWakeLock() {
        if (wakeLock != null) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_TAG).apply {
            // 兜底 30 分钟自动释放，防止极端情况下的泄漏（正常路径由 stop() 释放）
            acquire(30 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }
}
