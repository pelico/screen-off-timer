package com.pelico.screenofftimer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.View
import android.widget.RemoteViews
import com.pelico.screenofftimer.MainActivity
import com.pelico.screenofftimer.LocationService
import com.pelico.screenofftimer.R
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.DeviceStatus
import com.pelico.screenofftimer.core.TrafficMeter
import com.pelico.screenofftimer.core.TodoStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 桌面小部件「今日流量」·横条（4×2）。
 * 系统自动刷新最快 30 分钟一次（updatePeriodMillis），点一下卡片立即刷新；
 * 未授权「使用情况访问」时降级显示本次开机合计，点右上角「去授权」进系统页。
 */
class TrafficWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        DebugLog.init(context.applicationContext)
        TrafficWidget.updateInstances(context, appWidgetManager, appWidgetIds, square = false)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == TrafficWidget.ACTION_REFRESH) {
            DebugLog.init(context.applicationContext)
            TrafficWidget.refreshAll(context)
            DebugLog.i("traffic widget refreshed by tap")
            return
        }
        super.onReceive(context, intent)
    }
}

/** 桌面小部件「今日流量」·方形（2×2），固定方形不可拉伸。 */
class TrafficSquareWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        DebugLog.init(context.applicationContext)
        TrafficWidget.updateInstances(context, appWidgetManager, appWidgetIds, square = true)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == TrafficWidget.ACTION_REFRESH) {
            DebugLog.init(context.applicationContext)
            TrafficWidget.refreshAll(context)
            DebugLog.i("traffic widget refreshed by tap")
            return
        }
        super.onReceive(context, intent)
    }
}

object TrafficWidget {
    const val ACTION_REFRESH = "com.pelico.screenofftimer.action.TRAFFIC_WIDGET_REFRESH"
    const val ACTION_OPEN_TODO = "com.pelico.screenofftimer.action.OPEN_TODO"
    private const val RC_ROOT = 101
    private const val RC_AUTHORIZE = 102
    private const val RC_TODO = 103

    private fun component(context: Context, square: Boolean): ComponentName =
        ComponentName(
            context,
            if (square) TrafficSquareWidgetProvider::class.java else TrafficWidgetProvider::class.java
        )

    /** 某一形状（方形 / 横条）在桌面上的实例数。 */
    fun countOnHome(context: Context, square: Boolean): Int {
        return try {
            val mgr = AppWidgetManager.getInstance(context) ?: return 0
            mgr.getAppWidgetIds(component(context, square)).size
        } catch (_: Exception) {
            0
        }
    }

    /** 桌面上是否已有任意一个流量小部件。 */
    fun isOnHome(context: Context): Boolean =
        countOnHome(context, false) + countOnHome(context, true) > 0

    /** 刷新桌面上所有实例（横条 + 方形），没有则直接返回。 */
    fun refreshAll(context: Context) {
        val mgr = try {
            AppWidgetManager.getInstance(context)
        } catch (_: Exception) {
            null
        } ?: return
        refreshShape(mgr, context, square = false)
        refreshShape(mgr, context, square = true)
    }

    private fun refreshShape(mgr: AppWidgetManager, context: Context, square: Boolean) {
        val ids = try {
            mgr.getAppWidgetIds(component(context, square))
        } catch (_: Exception) {
            return
        }
        updateInstances(context, mgr, ids, square)
    }

    fun updateInstances(
        context: Context,
        mgr: AppWidgetManager,
        ids: IntArray,
        square: Boolean
    ) {
        if (ids.isEmpty()) return
        val views = build(context, square)
        ids.forEach { id ->
            try {
                mgr.updateAppWidget(id, views)
            } catch (_: Exception) {
            }
        }
        // 小部件每次刷新（系统周期更新 / 用户点击）都会把进程拉起来，
        // 借这个时机顺带自检防丢服务：不在就拉活，并补一颗兜底心跳。
        try {
            LocationService.ensureAlive(context)
        } catch (e: Exception) {
            DebugLog.e("widget ensure alive failed", e)
        }
    }

    fun build(context: Context, square: Boolean): RemoteViews {
        val layout = if (square) R.layout.widget_traffic_square else R.layout.widget_traffic
        val views = RemoteViews(context.packageName, layout)
        val snap = TrafficMeter.snapshot(context)
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(snap.capturedAt))
        val granted = TrafficMeter.hasUsageAccess(context)
        val otherLabel = if (snap.exact) "WiFi" else "其他"
        val mobile = "移动 ${TrafficMeter.formatBytes(snap.mobileBytes)}"
        val other = "$otherLabel ${TrafficMeter.formatBytes(snap.wifiBytes)}"
        val storage = DeviceStatus.storage(context)
        val memory = DeviceStatus.memory(context)

        views.setTextViewText(R.id.tvTitle, if (snap.exact) "今日流量" else "本次开机")
        if (square) {
            views.setTextViewText(R.id.tvMobile, mobile)
            views.setTextViewText(R.id.tvWifi, other)
            views.setTextViewText(R.id.tvDevice1, storage)
            views.setTextViewText(R.id.tvDevice2, memory)
        } else {
            views.setTextViewText(R.id.tvDetail, "$mobile · $other")
            views.setTextViewText(R.id.tvDevice1, "$storage · $memory")
        }
        // 最新一条未完成待办；没有则隐藏整行，点待办行直达待办页
        val todo = TodoStore.latestPending(context)
        val todoVisibility = if (todo == null) View.GONE else View.VISIBLE
        views.setViewVisibility(R.id.divider2, todoVisibility)
        views.setViewVisibility(R.id.tvTodo, todoVisibility)
        if (todo != null) {
            views.setTextViewText(R.id.tvTodo, "□ ${todo.text}")
            views.setOnClickPendingIntent(R.id.tvTodo, todoIntent(context))
        }
        // 整卡点击 = 已授权时立即刷新，未授权时直达授权页。
        // 按华为服务卡片规范「禁止在卡片右上角 30×30vp 区域增加热区或可操作组件」，
        // 不在右上角时间/「去授权」上单独绑定点击。
        views.setOnClickPendingIntent(
            R.id.widgetRoot,
            if (granted) refreshIntent(context) else authorizeIntent(context)
        )
        if (granted) {
            // 方形空间窄，右上角只留时间；横条才带「更新」二字
            views.setTextViewText(R.id.tvUpdated, if (square) time else "$time 更新")
            views.setTextColor(R.id.tvUpdated, context.getColor(R.color.widget_sub))
        } else {
            views.setTextViewText(R.id.tvUpdated, if (square) "去授权" else "去授权 ›")
            views.setTextColor(R.id.tvUpdated, context.getColor(R.color.widget_accent))
        }
        return views
    }

    private fun refreshIntent(context: Context): PendingIntent {
        val intent = Intent(context, TrafficWidgetProvider::class.java).setAction(ACTION_REFRESH)
        return PendingIntent.getBroadcast(
            context, RC_ROOT, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun todoIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_TODO)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            context, RC_TODO, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun authorizeIntent(context: Context): PendingIntent {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            context, RC_AUTHORIZE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
