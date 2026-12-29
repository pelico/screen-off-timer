package com.pelico.screenofftimer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.LocationQueue
import com.pelico.screenofftimer.widget.TrafficWidget
import kotlin.concurrent.thread

/** AlarmManager 周期心跳：确保定位服务存活，并给离线队列补发一个短时唤醒窗口。 */
class LocationTickReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TICK = "com.pelico.screenofftimer.LOC_TICK"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TICK) return
        // 进程被闹钟冷启动时没有别的入口初始化日志，必须在这里先 init 才能落盘
        DebugLog.init(context.applicationContext)
        if (!Prefs.getLocEnabled(context)) return
        val pending = goAsync()
        val app = context.applicationContext
        thread {
            val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScreenOffTimer::loc_tick")
            wl.acquire(45_000L)
            try {
                if (LocationService.isRunning()) {
                    LocationService.poll(app)
                } else {
                    LocationService.start(app)
                    // startForegroundService 是异步的，等最多 3 秒确认是否真的起来了
                    var waited = 0
                    while (!LocationService.isRunning() && waited < 3000) {
                        Thread.sleep(300)
                        waited += 300
                    }
                }
                LocationQueue.drainBlocking(app)
                // 同一次唤醒顺带刷新小部件，省掉一次独立的系统唤醒；
                // 退避到 30 分钟时正好和小工具刷新同频
                TrafficWidget.refreshAll(app)
                if (!LocationService.isRunning()) {
                    // 这次拉活被 ROM 拦下（如荣耀的启动管理），续一颗兜底闹钟，
                    // 保证心跳链不断，10 分钟后还会再试
                    LocationService.armBackupTick(app)
                }
            } catch (e: Exception) {
                DebugLog.e("loc tick failed", e)
            } finally {
                try { wl.release() } catch (_: Exception) {}
                pending.finish()
            }
        }
    }
}
