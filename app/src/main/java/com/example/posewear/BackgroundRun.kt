package com.example.posewear

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/** 后台持续运行的权限辅助：通知（Android 13+）与电池优化白名单。 */
object BackgroundRun {

    /** 是否已加入电池优化白名单（不受 Doze 冻结影响）。 */
    fun ignoredBatteryOptimizations(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = ctx.getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }

    /** 跳转系统「忽略电池优化」授权页。需要 REQUEST_IGNORE_BATTERY_OPTIMIZATIONS 权限。 */
    fun requestIgnoreBatteryOptimizations(ctx: Context) {
        if (ignoredBatteryOptimizations(ctx)) {
            toast("已忽略电池优化，生图可在后台持续运行。")
            return
        }
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            // 部分 ROM 不支持该 intent，退到应用详情页让用户手动设置
            try {
                ctx.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        .setData(Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e2: Exception) {
                toastLong("无法打开后台运行设置：$e2")
            }
        }
    }

    fun batteryHint(ctx: Context): String =
        if (ignoredBatteryOptimizations(ctx))
            "后台运行：已开启（已忽略电池优化）"
        else
            "后台运行：未开启（生图时锁屏可能被冻结）"
}
