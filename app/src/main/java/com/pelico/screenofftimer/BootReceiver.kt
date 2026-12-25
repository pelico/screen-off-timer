package com.pelico.screenofftimer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.pelico.screenofftimer.core.LocationQueue
import com.pelico.screenofftimer.core.SmsQueue
import com.pelico.screenofftimer.core.TodoReminder
import kotlin.concurrent.thread

/** 开机后若倒计时仍未结束，自动恢复服务；同时补发短信转发积压队列。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (Prefs.isPaused(context)) {
            if (Prefs.getRemaining(context) > 0L) TimerService.resume(context)
        } else {
            val endTime = Prefs.getEndTime(context)
            if (endTime > System.currentTimeMillis()) {
                TimerService.start(context, endTime)
            }
        }
        // 开机后重建未到期的待办提醒（AlarmManager 在重启后清空）
        TodoReminder.rescheduleAll(context)
        // 开机后恢复防丢上报并补发离线定位点
        if (Prefs.getLocEnabled(context)) {
            LocationService.start(context)
            LocationQueue.drain(context)
        }
        // 开机后补发之前发送失败的短信
        if (Prefs.getSmsEnabled(context) &&
            Prefs.getSmsWebhook(context).isNotBlank() &&
            SmsQueue.size(context) > 0
        ) {
            val pending = goAsync()
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScreenOffTimer:queue")
            wl.acquire(60_000L)
            thread {
                try {
                    SmsQueue.drainBlocking(context.applicationContext)
                } finally {
                    try { wl.release() } catch (_: Exception) {}
                    pending.finish()
                }
            }
        }
    }
}
