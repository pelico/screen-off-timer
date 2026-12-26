package com.pelico.screenofftimer.plugin

import android.content.Context
import android.view.View
import com.pelico.screenofftimer.Prefs
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.Plugin

/**
 * KTV 点歌插件（车机/TV 端融合版，原生实现）：
 * ExoPlayer 播 HLS，OkHttp 调曲库/队列/音轨，/ws WebSocket 同步队列与遥控。
 * 不再依赖 WebView（老安卓 TV 自带 WebView 太旧），界面全部原生 View，遥控器方向键/OK/返回可用。
 */
class KtvPlugin : Plugin {
    override val id = "ktv"
    override val title = "KTV"
    override val tabTitle = "KTV"

    private var player: KtvPlayer? = null
    private var api: KtvApi? = null
    private var created: Boolean = false

    override fun createView(context: Context): View {
        val server = Prefs.getKtvServer(context)
        DebugLog.i("ktv native view, server=$server")
        val client = KtvApi(context)
        val p = KtvPlayer(context, client)
        api = client
        player = p
        created = true
        val v = p.createView()
        v.post { p.reconnect() }
        return v
    }

    override fun onResume() {
        if (!created) return
        player?.onResume()
    }

    override fun onPause() {
        // 保持播放：只看屏幕关闭/防误触时才该停，切换 tab 不打断唱歌
        player?.onPause()
    }
}
