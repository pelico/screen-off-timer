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
        if (!Prefs.getLocEnabled(context)) return
        val pending = goAsync()
        val app = context.applicationContext
        thread {
            val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScreenOffTimer::loc_tick")
            wl.acquire(45_000L)
            try {
                if (LocationService.isRunning()) LocationService.poll(app)
                else LocationService.start(app)
                LocationQueue.drainBlocking(app)
                // 同一次唤醒顺带刷新小部件，省掉一次独立的系统唤醒；
                // 退避到 30 分钟时正好和小工具刷新同频
                TrafficWidget.refreshAll(app)
            } catch (e: Exception) {
                DebugLog.e("loc tick failed", e)
            } finally {
                try { wl.release() } catch (_: Exception) {}
                pending.finish()
            }
        }
    }
}
