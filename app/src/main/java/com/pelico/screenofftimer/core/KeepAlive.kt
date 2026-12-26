package com.pelico.screenofftimer.core

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.pelico.screenofftimer.ScreenOffAdmin

/**
 * 保活能力：只做「状态检测 + 跳系统设置引导」，不代用户开启。
 * 参考 SmsForwarder 的做法：厂商自启动页用「探测组件可跳转性」逐个尝试，
 * 跳不了再退回应用详情页手动找。国产 ROM 没有公开 API，只能引导。
 */
object KeepAlive {

    data class Item(
        val title: String,
        val desc: String,
        val enabled: Boolean,
        val mutable: Boolean,
        /** guide() 的路由标签；空串时按 title 匹配。 */
        val action: String = ""
    )

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        // 4.4 没有 Doze / 电池优化白名单（API 23+ 才有），直接视为已忽略，避免把整项判为缺失
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    /** 厂商标识，荣耀/华为单独细分。 */
    fun brand(): String = Build.MANUFACTURER ?: "unknown"

    /** 厂商自启动条目：名称带品牌，荣耀/华为给出更精确的提示。 */
    private fun brandItem(): Item {
        val m = brand()
        val label = when {
            m.equals("honor", true) -> "荣耀自启动管理"
            m.equals("huawei", true) -> "华为自启动管理"
            else -> "厂商自启动 / 后台运行"
        }
        val desc = when {
            m.equals("honor", true) || m.equals("huawei", true) ->
                "设置 → 应用 → 应用启动管理 → 本应用 → 手动管理，三项全开"
            m.equals("xiaomi", true) || m.equals("redmi", true) ->
                "自启动开 + 省电策略「无限制」+ 多任务界面锁定"
            else -> "在系统设置里放行自启动与后台活动（无公开 API，需手动）"
        }
        return Item(label, desc, false, true, action = "autostart")
    }

    fun checklist(context: Context): List<Item> {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
        val admin = dpm.isAdminActive(ComponentName(context, ScreenOffAdmin::class.java))
        val overlay = Compat.canDrawOverlays(context)
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Compat.hasPermission(context, android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        val ignoreBattery = isIgnoringBatteryOptimizations(context)
        val items = mutableListOf(
            Item("设备管理器", "到点自动熄屏所必需", admin, true),
            Item("悬浮窗权限", "显示倒计时悬浮窗", overlay, true),
            Item("通知权限", "前台服务常驻通知", notif, true),
            Item("忽略电池优化", "Doze 下保证网络与转发可达", ignoreBattery, true),
            brandItem(),
            Item("开机自启", "BOOT_COMPLETED 已注册，受 ROM 自启开关约束", true, false)
        )
        if (com.pelico.screenofftimer.Prefs.getLocEnabled(context)) {
            val loc = com.pelico.screenofftimer.LocationService.hasLocationPermission(context) &&
                    com.pelico.screenofftimer.LocationService.hasBackgroundLocation(context)
            items.add(Item("后台位置权限", "「防丢」页选「始终允许」，息屏后持续同步", loc, true, action = "后台位置权限"))
        }
        return items
    }

    /** 引导跳到对应系统设置页；返回是否成功发起。 */
    fun guide(context: Context, item: Item): Boolean {
        val action = if (item.action.isNotBlank()) item.action else item.title
        return when (action) {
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
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                } else {
                    // 4.4 没有悬浮窗授权页，回退到应用详情
                    openAppDetails(context)
                }
                true
            }
            "通知权限" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && context is Activity) {
                    context.requestPermissions(
                        arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 102
                    )
                } else {
                    openAppDetails(context)
                }
                true
            }
            "忽略电池优化" -> {
                // 4.4 没有 Doze / 电池优化白名单（API 23+），该引导项直接不可用，回退到应用详情
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                    openAppDetails(context)
                    return true
                }
                // 直接弹系统白名单对话框；需要 Manifest 声明
                // REQUEST_IGNORE_BATTERY_OPTIMIZATIONS 权限，否则静默失败
                try {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                } catch (_: Exception) {
                    // 退回白名单列表页，让用户手动选「不优化」
                    try {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    } catch (_: Exception) {
                        openAppDetails(context)
                    }
                }
                true
            }
            "autostart", "厂商自启动 / 后台运行" -> {
                openAutoStart(context)
                true
            }
            "后台位置权限" -> {
                val fine = Compat.hasPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) ||
                        Compat.hasPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION)
                val bg = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                        Compat.hasPermission(context, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && fine && !bg && context is Activity) {
                    context.requestPermissions(
                        arrayOf(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION), 202
                    )
                } else {
                    openAppDetails(context)
                }
                true
            }
            else -> {
                openAppDetails(context)
                true
            }
        }
    }

    /**
     * 厂商自启动页直跳清单（参考 SmsForwarder / StackOverflow 验证过的组件）。
     * 荣耀(hihonor)与华为(huawei)优先，逐个探测可跳转性，都不行退回应用详情。
     */
    private fun openAutoStart(context: Context) {
        val candidates = listOf(
            Intent().setComponent(ComponentName(
                "com.hihonor.systemmanager",
                "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppActivity")),
            Intent().setComponent(ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppActivity")),
            Intent().setComponent(ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.optimize.process.ProtectActivity")),
            Intent().setComponent(ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity")),
            Intent().setComponent(ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
            Intent().setComponent(ComponentName(
                "com.oppo.safe",
                "com.oppo.safe.permission.startup.StartupAppListActivity")),
            Intent().setComponent(ComponentName(
                "com.iqoo.secure",
                "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager")),
            Intent().setComponent(ComponentName(
                "com.vivo.permissionmanager",
                "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")),
            Intent().setComponent(ComponentName(
                "com.meizu.safe",
                "com.meizu.safe.permission.SmartBGActivity"))
        )
        for (intent in candidates) {
            if (isCallable(context, intent)) {
                try {
                    context.startActivity(intent)
                    DebugLog.i("autostart jump: ${intent.component?.className}")
                    return
                } catch (_: Exception) {
                }
            }
        }
        DebugLog.w("no autostart page found, fallback to app details")
        openAppDetails(context)
    }

    private fun isCallable(context: Context, intent: Intent): Boolean =
        try {
            context.packageManager.queryIntentActivities(
                intent, PackageManager.MATCH_DEFAULT_ONLY
            ).isNotEmpty()
        } catch (_: Exception) {
            false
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
