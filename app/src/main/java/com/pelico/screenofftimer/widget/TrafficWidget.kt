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
    private const val RC_ROOT = 101
    private const val RC_AUTHORIZE = 102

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
    }

    fun build(context: Context, square: Boolean): RemoteViews {
        val layout = if (square) R.layout.widget_traffic_square else R.layout.widget_traffic
        val views = RemoteViews(context.packageName, layout)
        val snap = TrafficMeter.snapshot(context)
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(snap.capturedAt))
        val granted = TrafficMeter.hasUsageAccess(context)
        val otherLabel = if (snap.exact) "WiFi" else "其他"

        views.setTextViewText(R.id.tvTitle, if (snap.exact) "今日流量" else "本次开机")
        views.setTextViewText(R.id.tvTotal, TrafficMeter.formatBytes(snap.totalBytes))
        if (square) {
            views.setTextViewText(R.id.tvMobile, "移动 ${TrafficMeter.formatBytes(snap.mobileBytes)}")
            views.setTextViewText(R.id.tvWifi, "$otherLabel ${TrafficMeter.formatBytes(snap.wifiBytes)}")
        } else {
            views.setTextViewText(
                R.id.tvDetail,
                "移动 ${TrafficMeter.formatBytes(snap.mobileBytes)} · $otherLabel ${TrafficMeter.formatBytes(snap.wifiBytes)}"
            )
        }
        // 整卡点击 = 立即刷新；方形卡片由布局中 1:1 底板自动铺满格子宽度并自适应成正方形
        views.setOnClickPendingIntent(R.id.widgetRoot, refreshIntent(context))
        if (granted) {
            // 方形空间窄，右上角只留时间；横条才带「更新」二字
            views.setTextViewText(R.id.tvUpdated, if (square) time else "$time 更新")
            views.setTextColor(R.id.tvUpdated, context.getColor(R.color.widget_sub))
            views.setOnClickPendingIntent(R.id.tvUpdated, refreshIntent(context))
        } else {
            views.setTextViewText(R.id.tvUpdated, if (square) "去授权" else "去授权 ›")
            views.setTextColor(R.id.tvUpdated, context.getColor(R.color.widget_accent))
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
