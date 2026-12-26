package com.pelico.screenofftimer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.pelico.screenofftimer.core.Compat
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.TodoReminder
import com.pelico.screenofftimer.core.TodoStore
import com.pelico.screenofftimer.widget.TrafficWidget

/** 到点弹出通知，点击直达待办页；标记为已提醒，避免重复弹。 */
class TodoReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TodoReminder.ACTION) return
        DebugLog.init(context.applicationContext)
        val id = intent.getLongExtra(TodoReminder.EXTRA_ID, -1L)
        if (id <= 0L) return
        val item = TodoStore.list(context).firstOrNull { it.id == id } ?: return
        if (item.done || item.notified || item.remindAt <= 0L) return

        TodoStore.markNotified(context, id)
        TrafficWidget.refreshAll(context)
        notify(context, item)
        DebugLog.i("todo remind fired: id=$id, text=${item.text}")
    }

    private fun notify(context: Context, item: TodoStore.Item) {
        val nm = Compat.notificationManager(context) ?: return
        val channelId = "todo_remind"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId, "待办提醒", NotificationManager.IMPORTANCE_HIGH
            ).apply { enableVibration(true) }
            nm.createNotificationChannel(channel)
        }
        val open = Intent(context, MainActivity::class.java)
            .setAction(TrafficWidget.ACTION_OPEN_TODO)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(
            context, item.id.toInt(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or Compat.immutableFlag()
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, channelId)
        } else {
            @Suppress("Deprecation")
            Notification.Builder(context)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("待办提醒")
            .setContentText(item.text)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .build()
        try {
            nm.notify(2000 + item.id.toInt(), notification)
        } catch (_: Exception) {
            // 通知权限未授予时静默跳过，待办数据不受影响
        }
    }
}
