package com.pelico.screenofftimer.core

import android.app.AppOpsManager
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.Build
import android.os.Process
import java.util.Calendar
import java.util.Locale

/**
 * 流量统计：
 * - 有「使用情况访问」授权时，用 NetworkStatsManager 取当天 00:00 至今的移动 / WiFi 流量（按天精确）；
 * - 未授权或查询失败时，降级为 TrafficStats 的「本次开机」移动 / 其他合计，不需要任何运行时权限。
 */
object TrafficMeter {

    data class Snapshot(
        val exact: Boolean,
        val mobileBytes: Long,
        val wifiBytes: Long,
        val totalBytes: Long,
        val capturedAt: Long
    )

    fun hasUsageAccess(context: Context): Boolean {
        // AppOpsManager / OPSTR_GET_USAGE_STATS 是 API 23+；4.4 上直接判定无授权，降级到 TrafficStats
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return try {
            val ops = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ops != null && ops.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
            ) == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    fun snapshot(context: Context, now: Long = System.currentTimeMillis()): Snapshot {
        return if (hasUsageAccess(context)) today(context, now) ?: boot(now) else boot(now)
    }

    /** 当天 00:00（本地时区）到 now 的移动 + WiFi 流量；查询异常返回 null 触发降级。 */
    private fun today(context: Context, now: Long): Snapshot? {
        return try {
            // NetworkStatsManager 是 API 23+，4.4 上直接降级
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
            val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return null
            val start = Calendar.getInstance().apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val mobile = bucketBytes(nsm, ConnectivityManager.TYPE_MOBILE, start, now)
            val wifi = bucketBytes(nsm, ConnectivityManager.TYPE_WIFI, start, now)
            Snapshot(true, mobile, wifi, mobile + wifi, now)
        } catch (t: Throwable) {
            DebugLog.w("traffic query failed: ${t.javaClass.simpleName} ${t.message}")
            null
        }
    }

    private fun bucketBytes(nsm: NetworkStatsManager, type: Int, start: Long, end: Long): Long {
        val bucket = nsm.querySummaryForDevice(type, null, start, end) ?: return 0L
        return (bucket.rxBytes + bucket.txBytes).coerceAtLeast(0L)
    }

    /** 无权限降级：本次开机以来的移动流量与其余流量（WiFi / 热点等合计）。 */
    private fun boot(now: Long): Snapshot {
        val total = TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes()
        val mobile = TrafficStats.getMobileRxBytes() + TrafficStats.getMobileTxBytes()
        if (total < 0) return Snapshot(false, 0L, 0L, 0L, now)
        val m = if (mobile > 0) mobile.coerceAtMost(total) else 0L
        return Snapshot(false, m, (total - m).coerceAtLeast(0L), total, now)
    }

    /** 123456789 → "117.7 MB"；大值保留两位小数的 GB。 */
    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.getDefault(), "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.getDefault(), "%.1f MB", mb)
        return String.format(Locale.getDefault(), "%.2f GB", mb / 1024.0)
    }
}
