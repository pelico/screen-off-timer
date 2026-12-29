package com.pelico.screenofftimer

import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * 下拉快捷设置磁贴：开始 / 取消倒计时。
 * 暂停状态下点击 = 继续。未激活设备管理器时点击跳转到 App 授权。
 */
class QuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()

        val dpm = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = ComponentName(this, ScreenOffAdmin::class.java)
        if (!dpm.isAdminActive(admin)) {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // targetSdk 34 下 Intent 版本已弃用且可能抛异常，必须传 PendingIntent
                val pi = PendingIntent.getActivity(
                    this, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }

        val pausedRemaining = Prefs.getRemaining(this)
        if (Prefs.isPaused(this) && pausedRemaining > 0L) {
            // 暂停中 → 继续
            val endTime = System.currentTimeMillis() + pausedRemaining
            Prefs.setEndTime(this, endTime)
            Prefs.setPaused(this, false, 0L)
            TimerService.start(this, endTime)
        } else if (!Prefs.isPaused(this) && Prefs.getEndTime(this) > System.currentTimeMillis()) {
            // 运行中 → 取消
            Prefs.clear(this)
            TimerService.stop(this)
        } else {
            val endTime = System.currentTimeMillis() + Prefs.getLastMinutes(this) * 60_000L
            Prefs.setEndTime(this, endTime)
            TimerService.start(this, endTime)
        }
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val paused = Prefs.isPaused(this)
        val remaining = if (paused) {
            Prefs.getRemaining(this)
        } else {
            Prefs.getEndTime(this) - System.currentTimeMillis()
        }
        if (remaining > 0) {
            tile.state = Tile.STATE_ACTIVE
            tile.label = formatTime(remaining)
            tile.contentDescription = if (paused) {
                "熄屏倒计时已暂停 ${formatTime(remaining)}，点击继续"
            } else {
                "熄屏倒计时 ${formatTime(remaining)}，点击取消"
            }
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.label = "定时熄屏"
            tile.contentDescription = "点击开始 ${Prefs.getLastMinutes(this)} 分钟熄屏倒计时"
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        tile.updateTile()
    }

    private fun formatTime(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d".format(h, m) else "%02d:%02d".format(m, s)
    }

    companion object {
        /** 请求系统刷新磁贴显示，由计时服务按退避间隔调用。 */
        fun refresh(context: Context) {
            requestListeningState(context, ComponentName(context, QuickTileService::class.java))
        }
    }
}
