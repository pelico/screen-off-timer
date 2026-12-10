package com.pelico.screenofftimer.core

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.pelico.screenofftimer.ScreenOffAdmin

/**
 * 保活能力：只做「状态检测 + 跳系统设置引导」，不代用户开启。
 * 代码能做的只有检测与跳转，国产 ROM 的自启动/后台运行必须用户手动放行。
 */
object KeepAlive {

    data class Item(
        val title: String,
        val desc: String,
        val enabled: Boolean,
        val mutable: Boolean
    )

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun checklist(context: Context): List<Item> {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
        val admin = dpm.isAdminActive(ComponentName(context, ScreenOffAdmin::class.java))
        val overlay = Settings.canDrawOverlays(context)
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val ignoreBattery = pm.isIgnoringBatteryOptimizations(context.packageName)
        return listOf(
            Item("设备管理器", "到点自动熄屏所必需", admin, true),
            Item("悬浮窗权限", "显示倒计时悬浮窗", overlay, true),
            Item("通知权限", "前台服务常驻通知", notif, true),
            Item("忽略电池优化", "Doze 下保证网络与转发可达", ignoreBattery, true),
            Item("厂商自启动 / 后台运行", "国产 ROM 需手动放行（无公开 API）", false, false),
            Item("开机自启", "BOOT_COMPLETED 已注册，受 ROM 自启开关约束", true, false)
        )
    }

    /** 引导跳到对应系统设置页；返回是否成功发起。 */
    fun guide(context: Context, item: Item): Boolean = when (item.title) {
        "设备管理器" -> {
            val intent = Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(
                    android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                    ComponentName(context, ScreenOffAdmin::class.java)
                )
                putExtra(
                    android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "需要设备管理器权限，才能在倒计时结束时自动熄屏"
                )
            }
            context.startActivity(intent)
            true
        }
        "悬浮窗权限" -> {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
            )
            true
        }
        "通知权限" -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && context is Activity) {
                context.requestPermissions(
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 102
                )
                true
            } else {
                openAppDetails(context)
                true
            }
        }
        "忽略电池优化" -> {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                )
            } catch (_: Exception) {
                openAppDetails(context)
            }
            true
        }
        "厂商自启动 / 后台运行" -> {
            openAppDetails(context)
            true
        }
        else -> false
    }

    fun openAppDetails(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }
}
