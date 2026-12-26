package com.pelico.screenofftimer.core

import android.content.Context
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
        val pct = Compat.batteryPct(context) ?: return null
        return if (Compat.isCharging(context)) "电量 $pct%（充电中）" else "电量 $pct%"
    }

    private fun network(context: Context): String? {
        val type = Compat.networkType(context) ?: return null
        return "网络 $type"
    }

    private fun screen(context: Context): String? {
        return if (Compat.isScreenOn(context)) "屏幕 亮" else "屏幕 灭"
    }
}
