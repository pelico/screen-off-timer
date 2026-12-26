package com.pelico.screenofftimer.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import com.pelico.screenofftimer.Prefs

/**
 * 推送时附带的设备状态。
 * 全部走系统服务，不申请危险权限（仅 ACCESS_NETWORK_STATE，安装即授予）；
 * 用户在设置页逐项开关，默认只带电量与网络。
 */
object DeviceMeta {

    /** 拼成一行，如「电量 80%（充电中） · 网络 WiFi · 屏幕 亮」；全关时返回空串。 */
    fun line(context: Context): String {
        val parts = mutableListOf<String>()
        if (Prefs.getSmsMetaBattery(context)) battery(context)?.let { parts += it }
        if (Prefs.getSmsMetaNetwork(context)) network(context)?.let { parts += it }
        if (Prefs.getSmsMetaScreen(context)) screen(context)?.let { parts += it }
        return parts.joinToString(" · ")
    }

    private fun battery(context: Context): String? {
        val bm = context.getSystemService(BatteryManager::class.java) ?: return null
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (pct in 0..100) {
            return if (bm.isCharging) "电量 $pct%（充电中）" else "电量 $pct%"
        }
        return null
    }

    private fun network(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val caps = try {
            cm.getNetworkCapabilities(cm.activeNetwork)
        } catch (_: Exception) {
            null
        } ?: return "网络 离线"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "网络 WiFi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "网络 移动数据"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "网络 有线"
            else -> "网络 在线"
        }
    }

    private fun screen(context: Context): String? {
        val pm = context.getSystemService(PowerManager::class.java) ?: return null
        return if (pm.isInteractive) "屏幕 亮" else "屏幕 灭"
    }
}
