package com.pelico.screenofftimer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.LocationQueue
import com.pelico.screenofftimer.core.SmsQueue
import com.pelico.screenofftimer.core.TodoReminder
import kotlin.concurrent.thread

/**
 * 开机 / 覆盖安装后恢复：倒计时未结束自动恢复服务、重建待办提醒闹钟、
 * 恢复防丢上报并补发离线队列。AlarmManager 与前台服务都会被重启/升级清掉。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        DebugLog.init(context.applicationContext)
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
                action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        DebugLog.i("restore on $action")
        if (Prefs.isPaused(context)) {
            if (Prefs.getRemaining(context) > 0L) TimerService.resume(context)
        } else {
            val endTime = Prefs.getEndTime(context)
            if (endTime > System.currentTimeMillis()) {
                TimerService.start(context, endTime)
            }
        }
        // 重建未到期的待办提醒；关机期间错过的立即补一条通知
        TodoReminder.rescheduleAll(context)
        // 恢复防丢上报并补发离线定位点
        if (Prefs.getLocEnabled(context)) {
            LocationService.start(context)
            LocationQueue.drain(context)
        }
        // 补发之前发送失败的短信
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
