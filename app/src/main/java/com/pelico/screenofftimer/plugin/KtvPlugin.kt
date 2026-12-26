package com.pelico.screenofftimer.plugin

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.HttpAuthHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.pelico.screenofftimer.Prefs
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.Ui

/**
 * KTV 点歌插件（车机/TV 端融合版）：
 * 内嵌 WebView 打开曲库服务里的融合界面（点歌/收藏/已点 + 播放控制）。
 * 顶部薄工具条里放曲库地址 + 刷新 + 进点歌/播放大屏；底部一行状态。
 * 后续把播放层换成原生（Media3/VLC）时，只替换 WebView 这一层。
 */
class KtvPlugin : Plugin {
    override val id = "ktv"
    override val title = "KTV"
    override val tabTitle = "KTV"

    private var activity: Activity? = null
    private var web: WebView? = null
    private var urlField: EditText? = null
    private var status: TextView? = null
    private var currentUrl = ""

    override fun createView(context: Context): View {
        activity = context as? Activity
        val ctx = context
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(0xFF0A0C18.toInt())
        }

        // ---- 顶部薄工具条：地址 + 刷新 + 大屏 ----
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 6), Ui.dp(ctx, 10), Ui.dp(ctx, 6))
            setBackgroundColor(0xFF12142A.toInt())
        }
        val url = EditText(ctx).apply {
            hint = "曲库地址，如 http://100.100.1.1:8090"
            setText(Prefs.getKtvServer(ctx))
            setTextColor(0xFFE8EAF6.toInt())
            setHintTextColor(0xFF7A7F9E.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_GO
            setBackgroundColor(0x00000000)
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        url.setOnEditorActionListener { _, _, _ ->
            hideKeyboard(ctx, url); openUrl()
            true
        }
        bar.addView(url)
        bar.addView(barButton(ctx, "刷新") { openUrl() })
        bar.addView(barButton(ctx, "大屏") { openFullscreen() })
        root.addView(bar)

        val page = WebView(ctx).also { web = it }
        root.addView(page, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val st = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(0xFF7A7F9E.toInt())
            setGravity(Gravity.CENTER_VERTICAL)
            setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 4), Ui.dp(ctx, 12), Ui.dp(ctx, 5))
            setBackgroundColor(0xFF12142A.toInt())
            text = "未连接"
        }
        root.addView(st)
        status = st
        urlField = url

        KtvWeb.setup(page, object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url?.toString() ?: return true
                return !KtvWeb.isAllowed(u)
            }

            override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String) {
                val u = Prefs.getKtvUser(ctx)
                val p = Prefs.getKtvPass(ctx)
                if (u.isNotEmpty()) handler.proceed(u, p) else handler.useHttpAuthUsernamePassword()
            }

            override fun onPageFinished(view: WebView?, u: String?) {
                setStatus("已连接 " + (u ?: "").removePrefix(currentServer()))
                DebugLog.i("ktv page finished: " + (u ?: "").take(100))
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) {
                    val msg = error?.description?.toString().orEmpty()
                    setStatus("连不上曲库服务：" + msg)
                    DebugLog.w("ktv page error: $msg @ $currentUrl")
                    view?.loadDataWithBaseURL(null,
                        "<html><body style='margin:0;background:#0a0c18;color:#8a8aad;font:15px sans-serif'>" +
                            "<div style='padding:28px;line-height:1.7'>连不上曲库服务<br><b style='color:#e8eaf6'>${escape(msg)}</b>" +
                            "<br>地址：$currentUrl<br>检查服务是否启动、地址是否正确</div></body></html>",
                        "text/html", "utf-8", null)
                }
            }
        })

        page.post { openUrl() }
        return root
    }

    private fun escape(s: String) = s.replace("<", "&lt;").replace(">", "&gt;")

    private fun currentServer(): String = urlField?.text?.toString()?.trim()?.trimEnd('/').orEmpty()

    /** 打开融合原型 v3；地址变化后自动把 WebView 的基址同步给白名单。 */
    private fun openUrl() {
        val ctx = web?.context ?: return
        val server = currentServer().ifEmpty { Prefs.getKtvServer(ctx) }
        Prefs.setKtvServer(ctx, server)
        urlField?.setText(server)
        KtvWeb.setBase(server)
        currentUrl = "$server/ktv-proto-v3.html"
        setStatus("加载中…")
        web?.loadUrl(currentUrl)
        DebugLog.i("ktv open $currentUrl")
    }

    /** 全屏Web播放页（半成品，后续接原生播放器）；先用同一服务地址的可替换页。 */
    private fun openFullscreen() {
        val server = currentServer().ifEmpty { return }
        KtvWeb.setBase(server)
        currentUrl = "$server/ktv-proto-v3.html"
        web?.loadUrl(currentUrl)
    }

    private fun hideKeyboard(ctx: Context, v: View) {
        (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun setStatus(t: String) {
        status?.text = t
    }

    private fun barButton(ctx: Context, text: String, onClick: () -> Unit): Button = Button(ctx).apply {
        this.text = text
        isAllCaps = false
        textSize = 12f
        setTextColor(0xFFE8EAF6.toInt())
        setPadding(Ui.dp(ctx, 10), 0, Ui.dp(ctx, 10), 0)
        minWidth = 0
        minimumWidth = 0
        minimumHeight = Ui.dp(ctx, 32)
        background = GradientDrawable().apply {
            cornerRadius = Ui.dp(ctx, 8).toFloat()
            setColor(0xFF242A52.toInt())
            setStroke(Ui.dp(ctx, 1), 0x33FFFFFF)
        }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 34)).apply {
            marginStart = Ui.dp(ctx, 6)
        }
        setOnClickListener { onClick() }
    }

    override fun onResume() {
        web?.onResume()
        if (currentUrl.isNotEmpty() && web?.url.isNullOrEmpty()) web?.post { openUrl() }
    }

    override fun onPause() {
        web?.onPause()
    }
}
