package com.pelico.screenofftimer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 开机后若倒计时仍未结束，自动恢复服务。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            if (Prefs.isPaused(context)) {
                if (Prefs.getRemaining(context) > 0L) TimerService.resume(context)
            } else {
                val endTime = Prefs.getEndTime(context)
                if (endTime > System.currentTimeMillis()) {
                    TimerService.start(context, endTime)
                }
            }
        }
    }
}
