package com.example.posewear

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        ctx = this
        // 关键：启动时自动装载本机保存的设置（IP/端口、素材库目录、生成参数等）
        Store.cfg = Settings.load(this)
        Store.personLocator = Store.cfg.personPath
        Store.personBaseName = Store.cfg.personBaseName
        Store.personW = Store.cfg.personW
        Store.personH = Store.cfg.personH
        Store.lastResult = Store.cfg.lastResult
        Store.bgMode = BgMode.normalize(Store.cfg.bgMode)
        Store.ratio = Store.cfg.ratio
        // 三个素材页选项也随设置自动装载，避免重启后按钮选中态丢失
        Store.keepCostume = Store.cfg.keepCostume
        Store.nude = Store.cfg.nude
        Store.keepPose = Store.cfg.keepPose
        Store.halfBody = Store.cfg.halfBody
        Store.poseSystem = Store.cfg.poseSystem
        Store.normalizeModes()
    }

    companion object {
        lateinit var ctx: Context
            private set

        /**
         * 应用级协程作用域：生成任务挂在这里，不随 Fragment 视图销毁而取消。
         * 折叠屏幕 / 切 tab / 锁屏导致 GenerateFragment.onDestroyView 时，
         * 生图仍在后台继续，配合 GenerateService 的前台通知 + WakeLock 保持运行。
         */
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}
