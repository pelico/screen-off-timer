package com.pelico.screenofftimer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.RemoteViews
import com.pelico.screenofftimer.R
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.TrafficMeter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 桌面小部件「今日流量」。
 * 系统自动刷新最快 30 分钟一次（updatePeriodMillis），点一下卡片立即刷新；
 * 未授权「使用情况访问」时降级显示本次开机合计，点右上角「去授权」进系统页。
 */
class TrafficWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        DebugLog.init(context.applicationContext)
        val views = TrafficWidget.build(context)
        appWidgetIds.forEach { id ->
            try {
                appWidgetManager.updateAppWidget(id, views)
            } catch (_: Exception) {
            }
        }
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
    private const val RC_ROOT = 101
    private const val RC_AUTHORIZE = 102

    /** 桌面上是否已添加小部件。 */
    fun isOnHome(context: Context): Boolean {
        return try {
            val mgr = AppWidgetManager.getInstance(context) ?: return false
            mgr.getAppWidgetIds(ComponentName(context, TrafficWidgetProvider::class.java)).isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    /** 刷新桌面上所有本小部件实例（没有则直接返回）。 */
    fun refreshAll(context: Context) {
        val mgr = try {
            AppWidgetManager.getInstance(context)
        } catch (_: Exception) {
            null
        } ?: return
        val ids = try {
            mgr.getAppWidgetIds(ComponentName(context, TrafficWidgetProvider::class.java))
        } catch (_: Exception) {
            return
        }
        if (ids.isEmpty()) return
        val views = build(context)
        ids.forEach { id ->
            try {
                mgr.updateAppWidget(id, views)
            } catch (_: Exception) {
            }
        }
    }

    fun build(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_traffic)
        val snap = TrafficMeter.snapshot(context)
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(snap.capturedAt))
        val granted = TrafficMeter.hasUsageAccess(context)

        views.setTextViewText(R.id.tvTitle, if (snap.exact) "今日流量" else "本次开机")
        views.setTextViewText(R.id.tvTotal, TrafficMeter.formatBytes(snap.totalBytes))
        views.setTextViewText(
            R.id.tvDetail,
            if (snap.exact) {
                "移动 ${TrafficMeter.formatBytes(snap.mobileBytes)} · WiFi ${TrafficMeter.formatBytes(snap.wifiBytes)}"
            } else {
                "移动 ${TrafficMeter.formatBytes(snap.mobileBytes)} · 其他 ${TrafficMeter.formatBytes(snap.wifiBytes)}"
            }
        )
        // 整卡点击 = 立即刷新
        views.setOnClickPendingIntent(R.id.widgetRoot, refreshIntent(context))
        if (granted) {
            views.setTextViewText(R.id.tvUpdated, "$time 更新")
            views.setTextColor(R.id.tvUpdated, 0xFF9AA5B1.toInt())
            views.setOnClickPendingIntent(R.id.tvUpdated, refreshIntent(context))
        } else {
            views.setTextViewText(R.id.tvUpdated, "去授权 ›")
            views.setTextColor(R.id.tvUpdated, 0xFF1976D2.toInt())
            views.setOnClickPendingIntent(R.id.tvUpdated, authorizeIntent(context))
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

    private fun authorizeIntent(context: Context): PendingIntent {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            context, RC_AUTHORIZE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
