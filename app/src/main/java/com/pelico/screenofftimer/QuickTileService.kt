package com.pelico.screenofftimer

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * 下拉快捷设置磁贴：点一下用上次的时长开始倒计时，再点取消。
 * 未激活设备管理器时点击跳转到 App 授权。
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
            startActivityAndCollapse(intent)
            return
        }

        if (Prefs.getEndTime(this) > System.currentTimeMillis()) {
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
        val remaining = Prefs.getEndTime(this) - System.currentTimeMillis()
        if (remaining > 0) {
            tile.state = Tile.STATE_ACTIVE
            tile.label = formatTime(remaining)
            tile.contentDescription = "熄屏倒计时 ${formatTime(remaining)}，点击取消"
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
        /** 请求系统刷新磁贴显示，由计时服务每秒调用一次。 */
        fun refresh(context: android.content.Context) {
            requestListeningState(context, ComponentName(context, QuickTileService::class.java))
        }
    }
}
