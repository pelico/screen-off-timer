package com.pelico.screenofftimer.core

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.view.inputmethod.InputMethodManager

/**
 * API 19（Android 4.4）兼容层。
 * 4.4 上没有 `Context.getSystemService(Class)`、`Context.getColor`、`BatteryManager.isCharging`、
 * `PowerManager.isInteractive`、`NetworkCapabilities` 等 API（均为 21+/23+），
 * 统一在这里做版本判断；24+ 行为与原来完全一致。
 */
object Compat {

    fun isApi21(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP

    fun batteryManager(context: Context): BatteryManager? =
        if (isApi21()) context.getSystemService(BatteryManager::class.java)
        else context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager

    fun connectivityManager(context: Context): ConnectivityManager? =
        if (isApi21()) context.getSystemService(ConnectivityManager::class.java)
        else context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    fun powerManager(context: Context): PowerManager? =
        if (isApi21()) context.getSystemService(PowerManager::class.java)
        else context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    fun activityManager(context: Context): ActivityManager? =
        if (isApi21()) context.getSystemService(ActivityManager::class.java)
        else context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

    fun alarmManager(context: Context): AlarmManager? =
        if (isApi21()) context.getSystemService(AlarmManager::class.java)
        else context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    fun notificationManager(context: Context): NotificationManager? =
        if (isApi21()) context.getSystemService(NotificationManager::class.java)
        else context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    fun inputMethodManager(context: Context): InputMethodManager? =
        if (isApi21()) context.getSystemService(InputMethodManager::class.java)
        else context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    fun color(context: Context, resId: Int): Int =
        if (isApi21()) context.getColor(resId)
        else context.resources.getColor(resId)

    fun color(resources: Resources, resId: Int): Int = resources.getColor(resId)

    /** 4.4 上 Context.getDrawable 是 API 21+，退回 Resources.getDrawable。 */
    fun drawable(context: Context, resId: Int): android.graphics.drawable.Drawable? =
        if (isApi21()) context.getDrawable(resId)
        else context.resources.getDrawable(resId)

    /** 4.4 上 checkSelfPermission 是 API 23+，退回 PackageManager.checkPermission。 */
    fun hasPermission(context: Context, permission: String): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            context.packageManager.checkPermission(permission, context.packageName) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
        }

    /** 4.4 上 PendingIntent.FLAG_IMMUTABLE 是 API 23+ 的 flag，低版本传 0。 */
    fun immutableFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) android.app.PendingIntent.FLAG_IMMUTABLE else 0

    /** 4.4 上 Settings.canDrawOverlays 是 API 23+，退回 AppOpsManager 查询。 */
    fun canDrawOverlays(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) return android.provider.Settings.canDrawOverlays(context)
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? android.app.AppOpsManager ?: return false
        return try {
            val mode = appOps.checkOpNoThrow(
                "android:system_alert_window", android.os.Process.myUid(), context.packageName
            )
            mode == android.app.AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    /** 4.4 上 BatteryManager 没有 isCharging，退回读粘性电量广播。 */
    fun isCharging(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val bm = batteryManager(context) ?: return false
            return bm.isCharging
        }
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
    }

    /** 4.4 上 PowerManager 没有 isInteractive，退回读屏幕状态广播。 */
    fun isScreenOn(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val pm = powerManager(context) ?: return false
            return pm.isInteractive
        }
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_SCREEN_ON))
        return intent?.getBooleanExtra("state", false) ?: false
    }

    /**
     * 4.4 上 BatteryManager.getIntProperty 返回 -1（且部分 ROM 24+ 也不支持），
     * 统一优先走 getIntProperty，取不到再退回粘性电量广播。
     */
    fun batteryPct(context: Context): Int? {
        val bm = batteryManager(context)
        val prop = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try { bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1 } catch (_: Exception) { -1 }
        } else -1
        if (prop in 0..100) return prop
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
    }

    /** 4.4 上 NetworkCapabilities / activeNetwork 不存在，退回旧的 networkInfo 判断。 */
    fun networkType(context: Context): String? {
        val cm = connectivityManager(context) ?: return null
        if (isApi21()) {
            val caps = try {
                cm.getNetworkCapabilities(cm.activeNetwork)
            } catch (_: Exception) {
                null
            } ?: return "离线"
            return when {
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动数据"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "有线"
                else -> "在线"
            }
        }
        @Suppress("DEPRECATION")
        val info = cm.activeNetworkInfo ?: return "离线"
        @Suppress("DEPRECATION")
        return when (info.type) {
            ConnectivityManager.TYPE_WIFI -> "WiFi"
            ConnectivityManager.TYPE_MOBILE -> "移动数据"
            ConnectivityManager.TYPE_ETHERNET -> "有线"
            else -> "在线"
        }
    }
}
