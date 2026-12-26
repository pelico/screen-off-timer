package com.pelico.screenofftimer.plugin

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.HttpAuthHandler
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * 内嵌 WebView 公共配置：KTV 面板和 KTV 全屏播放页共用。
 * 页面里的 /api、/ws、/hls 都是相对路径，只要 WebView 加载的是曲库服务地址，
 * 这些请求会自动落到曲库服务上，不用改页面代码。
 * 只放行同一地址（同源）的跳转，其余外链交给系统浏览器，避免 WebView 里跑偏。
 */
object KtvWeb {
    @Volatile
    private var base: String = ""

    fun setBase(server: String) {
        base = server.trim().trimEnd('/')
    }

    fun isAllowed(url: String): Boolean {
        if (base.isEmpty()) return true
        val u = Uri.parse(url)
        val h = u.host ?: return true                       // about:blank / data: / blob:
        val b = Uri.parse(base)
        val bh = b.host ?: return true
        val sport = b.port.takeIf { it != -1 } ?: defaultPort(b.scheme)
        val uport = u.port.takeIf { it != -1 } ?: defaultPort(u.scheme)
        return bh.equals(h, ignoreCase = true) && sport == uport
    }

    private fun defaultPort(scheme: String?) = if (scheme == "https") 443 else 80

    @SuppressLint("SetJavaScriptEnabled")
    fun setup(wv: WebView, client: WebViewClient) {
        val s = wv.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.mediaPlaybackRequiresUserGesture = false          // 靠脚本/点击起播，别被手势策略拦
        s.loadWithOverviewMode = false
        s.useWideViewPort = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        wv.setBackgroundColor(0xFF0A0C18.toInt())
        wv.overScrollMode = WebView.OVER_SCROLL_NEVER
        wv.isHorizontalScrollBarEnabled = false
        wv.isVerticalScrollBarEnabled = false
        wv.webViewClient = client
    }

    /** 供子类调用：默认的 BASIC 鉴权处理（预填账号则直接过，否则走系统弹窗）。 */
    fun handleAuth(handler: HttpAuthHandler, user: String, pass: String) {
        if (user.isNotEmpty()) handler.proceed(user, pass) else handler.useHttpAuthUsernamePassword()
    }

    @Suppress("unused")
    fun noop(request: WebResourceRequest?) = Unit
}
