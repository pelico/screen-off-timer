package com.pelico.screenofftimer.core

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import com.pelico.screenofftimer.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 桌面卡片下方的设备状态，全部走系统服务 / 本地配置，不申请任何运行时权限。
 */
object DeviceStatus {

    fun battery(context: Context): String = try {
        val bm = context.getSystemService(BatteryManager::class.java)
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        when {
            pct !in 0..100 -> "--"
            bm?.isCharging == true -> "电量 $pct% 充电中"
            else -> "电量 $pct%"
        }
    } catch (_: Exception) {
        "--"
    }

    fun storage(context: Context): String = try {
        val stat = StatFs(Environment.getDataDirectory().path)
        "存储 剩 ${TrafficMeter.formatBytes(stat.availableBytes)}"
    } catch (_: Exception) {
        "--"
    }

    fun memory(context: Context): String = try {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
        "内存 可用 ${TrafficMeter.formatBytes(info.availMem)}"
    } catch (_: Exception) {
        "--"
    }

    fun screenOff(context: Context): String {
        val end = Prefs.getEndTime(context)
        val now = System.currentTimeMillis()
        return when {
            Prefs.isPaused(context) -> "熄屏 已暂停"
            end > now -> "熄屏 " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(end))
            else -> "熄屏 未设"
        }
    }
}
