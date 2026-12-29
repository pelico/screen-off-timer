package com.pelico.screenofftimer.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.pelico.screenofftimer.TodoReminderReceiver

/** 待办到期提醒：系统精确闹钟调度，重启/升级后统一重建。 */
object TodoReminder {

    const val ACTION = "com.pelico.screenofftimer.TODO_REMIND"
    const val EXTRA_ID = "todo_id"

    private fun pending(context: Context, id: Long): PendingIntent {
        val intent = Intent(context, TodoReminderReceiver::class.java).apply {
            action = ACTION
            putExtra(EXTRA_ID, id)
        }
        return PendingIntent.getBroadcast(
            context, id.toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(context: Context, item: TodoStore.Item) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pending(context, item.id)
        if (item.done || item.notified || item.remindAt <= System.currentTimeMillis()) {
            am.cancel(pi)
            return
        }
        try {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.remindAt, pi)
            } else {
                window(am, item.remindAt, pi)
            }
        } catch (_: SecurityException) {
            // 无精确闹钟权限时退到窗口闹钟，最多延迟几分钟
            window(am, item.remindAt, pi)
        }
        DebugLog.i("todo remind scheduled: id=${item.id}, at=${item.remindAt}")
    }

    private fun window(am: AlarmManager, at: Long, pi: PendingIntent) {
        am.setWindow(AlarmManager.RTC_WAKEUP, at, 10L * 60 * 1000L, pi)
    }

    fun cancel(context: Context, id: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pending(context, id))
    }

    /** 开机或打开 App 时把所有仍有效的提醒重新挂到 AlarmManager；关机期间错过的立即补一条通知。 */
    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        TodoStore.pending(context).forEach { item ->
            if (item.notified) return@forEach
            if (item.remindAt > now) {
                schedule(context, item)
            } else if (item.remindAt > 0L) {
                // 到期时间已过但还没提醒过（多半是关机/升级期间错过的），马上补一条
                TodoStore.markNotified(context, item.id)
                TodoReminderReceiver().notifyItem(context, item)
            }
        }
    }
}
