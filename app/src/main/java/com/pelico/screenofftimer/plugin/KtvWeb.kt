package com.pelico.screenofftimer.plugin

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit

/**
 * 内嵌 WebView 公共配置：KTV 面板和 KTV 全屏播放页共用。
 * 页面里的 /api、/ws、/hls 都是相对路径，只要 WebView 加载的是曲库服务地址，
 * 这些请求会自动落到曲库服务上，不用改页面代码。
 * 只放行同一地址（同源）的跳转，其余外链交给系统浏览器，避免 WebView 里跑偏。
 */
object KtvWeb {
    private const val TAG = "KtvWeb"

    /** 曲库服务地址，如 http://100.100.1.1:8090（trim 过后，无尾斜杠）。 */
    @Volatile
    var server: String = ""
        private set

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    fun setServer(s: String) {
        server = s.trim().trimEnd('/')
    }

    /** 把服务地址转成 WebSocket 地址：http→ws、https→wss。 */
    fun wsUrl(path: String = "/ws"): String {
        val base = server
        return when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://") + path
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://") + path
            else -> base + path
        }
    }

    /**
     * 给 WebView 挂一个「带 BASIC 鉴权 + 302 跟到本服务」的 WebViewClient，返回该 client。
     * 老 TV 上 WebView 里 fillRequest 的 Basic 认证并不可靠（服务端 401 后页面直接白屏/弹系统框），
     * 这里直接自己发一次 HTTP（自动跟随重定向），把最终响应喂给 WebView。
     */
    fun attachAuthClient(wv: WebView, user: String, pass: String, onFail: (String) -> Unit) {
        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val uri = request.url ?: return null
                val s = server
                if (s.isNotEmpty() && !uri.toString().startsWith(s, ignoreCase = true)) return null
                val u = uri.toString()
                // 页面/接口/清单只走本方法；hls 分片和 ws 交给 WebView / 播放器自己处理
                if (u.contains("/live/") || u.contains("/assets/")) return null
                if (request.method != "GET") return null
                return try {
                    val req = okhttp3.Request.Builder().url(u).get()
                        .header("Accept", "*/*")
                        .apply {
                            if (user.isNotEmpty()) {
                                val token = Base64.encodeToString("$user:$pass".toByteArray(), Base64.NO_WRAP)
                                header("Authorization", "Basic $token")
                            }
                        }
                        .build()
                    val resp = http.newCall(req).execute()
                    val code = resp.code
                    val body = resp.body
                    val ct = resp.header("Content-Type") ?: "application/octet-stream"
                    val bytes = body?.bytes() ?: ByteArray(0)
                    if (code >= 400) {
                        Log.w(TAG, "intercept $u -> HTTP $code")
                        onFail("HTTP $code")
                        null
                    } else {
                        val mime = ct.substringBefore(';').trim()
                        val charset = ct.substringAfter("charset=", "").substringBefore(';').trim().ifEmpty { null }
                        val headers = HashMap<String, String>()
                        headers["Access-Control-Allow-Origin"] = "*"
                        WebResourceResponse(mime.ifEmpty { "application/octet-stream" }, charset, code, if (code == 204) "No Content" else "OK", headers, ByteArrayInputStream(bytes))
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "intercept $u failed: $t")
                    onFail(t.message ?: t.javaClass.simpleName)
                    null
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url?.toString() ?: return true
                return !isAllowed(u)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                setDarkBackground(view)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                setDarkBackground(view)
            }
        }
    }

    /** 打开页面时 WebView 的底色：老 TV 默认白底会在加载间隙闪白。 */
    fun prepare(wv: WebView) {
        wv.setBackgroundColor(Color.BLACK)
        if (Build.VERSION.SDK_INT >= 21) wv.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
    }

    private fun setDarkBackground(view: WebView?) {
        if (view == null) return
        try {
            view.evaluateJavascript("(function(){try{document.documentElement.style.background='#07080f';document.body.style.background='#07080f';}catch(e){}})()", null)
        } catch (_: Throwable) {
        }
    }

    fun isAllowed(url: String): Boolean {
        val s = server
        if (s.isEmpty()) return true
        return url.startsWith(s, ignoreCase = true) || url.startsWith("data:") || url.startsWith("about:") || url.startsWith("javascript:")
    }

    /** 同源判断（给外链跳转用，不走 WebView 的 Uri 解析，避免老系统兼容问题）。 */
    fun sameHost(url: String): Boolean {
        val s = server
        if (s.isEmpty()) return true
        val a = s.substringAfter("://").substringBefore('/')
        val b = url.substringAfter("://").substringBefore('/')
        return a.equals(b, ignoreCase = true)
    }
}
