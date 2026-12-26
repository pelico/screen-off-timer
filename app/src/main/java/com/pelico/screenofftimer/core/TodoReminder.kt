package com.pelico.screenofftimer.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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
            PendingIntent.FLAG_UPDATE_CURRENT or Compat.immutableFlag()
        )
    }

    fun schedule(context: Context, item: TodoStore.Item) {
        val am = Compat.alarmManager(context) ?: return
        val pi = pending(context, item.id)
        if (item.done || item.notified || item.remindAt <= System.currentTimeMillis()) {
            am.cancel(pi)
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.remindAt, pi)
        } else {
            // 4.4 没有 Doze / setExactAndAllowWhileIdle（API 23+），退回普通精确闹钟
            am.setExact(AlarmManager.RTC_WAKEUP, item.remindAt, pi)
        }
        DebugLog.i("todo remind scheduled: id=${item.id}, at=${item.remindAt}")
    }

    fun cancel(context: Context, id: Long) {
        val am = Compat.alarmManager(context) ?: return
        am.cancel(pending(context, id))
    }

    /** 开机或打开 App 时把所有仍有效的提醒重新挂到 AlarmManager。 */
    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        TodoStore.pending(context)
            .filter { !it.notified && it.remindAt > now }
            .forEach { schedule(context, it) }
    }
}
