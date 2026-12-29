package com.pelico.screenofftimer

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.PluginRegistry
import com.pelico.screenofftimer.core.SwipePager
import com.pelico.screenofftimer.core.TodoReminder
import com.pelico.screenofftimer.core.Ui
import com.pelico.screenofftimer.plugin.LocationPlugin
import com.pelico.screenofftimer.plugin.ScreenOffPlugin
import com.pelico.screenofftimer.plugin.SettingsPlugin
import com.pelico.screenofftimer.plugin.SmsPlugin
import com.pelico.screenofftimer.plugin.TodoPlugin
import com.pelico.screenofftimer.widget.TrafficWidget

/**
 * 容器：底部标签 + 横向手势翻页。
 * 只管三件事 —— 注册插件、按需创建页面、转发生命周期；不掺业务逻辑。
 */
class MainActivity : Activity() {

    private val plugins: List<Plugin> get() = PluginRegistry.all()

    private lateinit var pager: SwipePager
    private lateinit var tabBar: LinearLayout
    private val labels = mutableListOf<TextView>()
    private val icons = mutableListOf<TextView>()
    private val dots = mutableListOf<View>()
    private val views = mutableMapOf<String, View>()
    private var currentId = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugLog.init(applicationContext)
        DebugLog.i("MainActivity onCreate")
        TodoReminder.rescheduleAll(this)
        applyTheme()

        registerPlugins()
        setContentView(R.layout.activity_main)
        pager = findViewById(R.id.pager)
        tabBar = findViewById(R.id.tabBar)
        findViewById<View>(R.id.rootBox).setBackgroundColor(Ui.BG)
        findViewById<View>(R.id.tabDivider).setBackgroundColor(Ui.LINE)
        tabBar.setBackgroundColor(Ui.CARD)

        pager.setUpPages(plugins.size)
        plugins.forEachIndexed { index, plugin -> tabBar.addView(buildTab(plugin, index)) }

        pager.onPageChanged = { index -> applyPage(index, notifyResume = true) }

        applyPage(0, notifyResume = false)
        if (intent?.action == TrafficWidget.ACTION_OPEN_TODO) {
            val idx = plugins.indexOfFirst { it.id == "todo" }
            if (idx >= 0) pager.setCurrent(idx)
        }
        // 切换深色模式 recreate 后回到原来的页
        restoreTabId?.let { id ->
            val idx = plugins.indexOfFirst { it.id == id }
            if (idx >= 0) pager.setCurrent(idx)
            restoreTabId = null
        }
        DebugLog.i("pager ready, ${plugins.size} pages")
    }

    companion object {
        private var restoreTabId: String? = null
    }

    /** 深色 / 浅色：读取 Prefs 应用到 Ui，并同步状态栏 / 导航栏颜色与图标深浅。 */
    private fun applyTheme() {
        Ui.applyTheme(Prefs.getUiDark(this))
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.CARD
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            var flags = window.decorView.systemUiVisibility
            flags = if (Ui.dark) {
                flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            } else {
                flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
            // 导航栏底色是浅色时也要深色图标，否则三个导航键看不见
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                flags = if (Ui.dark) {
                    flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
                } else {
                    flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                }
            }
            window.decorView.systemUiVisibility = flags
        }
    }

    /** 外观切换入口：记住当前页，切完 recreate 后回到原页。 */
    fun switchTheme(dark: Boolean) {
        if (Prefs.getUiDark(this) == dark) return
        restoreTabId = currentId
        Prefs.setUiDark(this, dark)
        Ui.applyTheme(dark)
        recreate()
    }

    private fun registerPlugins() {
        if (PluginRegistry.all().isNotEmpty()) return
        PluginRegistry.register(TodoPlugin())
        PluginRegistry.register(ScreenOffPlugin())
        PluginRegistry.register(SmsPlugin())
        PluginRegistry.register(LocationPlugin())
        PluginRegistry.register(SettingsPlugin())
    }

    /** 底部标签项：符号图标 + 文字 + 选中圆点。 */
    private fun buildTab(plugin: Plugin, index: Int): View {
        // emoji 字形高度不一，给图标固定高度盒子 + 居中，文字才对得齐
        val icon = TextView(this).apply {
            text = plugin.tabIcon
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            includeFontPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this@MainActivity, 20)
            )
        }
        val label = TextView(this).apply {
            text = plugin.tabTitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
            includeFontPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(this@MainActivity, 3) }
        }
        val dot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Ui.ACCENT)
            }
            layoutParams = LinearLayout.LayoutParams(Ui.dp(this@MainActivity, 4), Ui.dp(this@MainActivity, 4))
                .apply { topMargin = Ui.dp(this@MainActivity, 4) }
            alpha = 0f
        }
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(0, Ui.dp(this@MainActivity, 3), 0, Ui.dp(this@MainActivity, 1))
            isClickable = true
            // 原生点按水波纹，避免点标签没反馈
            val out = TypedValue()
            if (theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)) {
                setBackgroundResource(out.resourceId)
            }
            setOnClickListener {
                if (pager.currentIndex != index) pager.setCurrent(index)
            }
        }
        item.addView(icon)
        item.addView(label)
        item.addView(dot)
        labels.add(label)
        icons.add(icon)
        dots.add(dot)
        return item
    }

    /** 落定到某一页：填内容（懒加载）、刷新标签、通知插件。 */
    private fun applyPage(index: Int, notifyResume: Boolean) {
        val plugin = plugins.getOrNull(index) ?: return
        if (currentId.isNotBlank() && currentId != plugin.id) {
            PluginRegistry.get(currentId)?.onPause()
        }
        currentId = plugin.id

        ensurePage(index)
        // 预建左右邻居，滑动过程中不会露出空白
        ensurePage(index - 1)
        ensurePage(index + 1)

        if (notifyResume) plugin.onResume()
        updateTabs(index)
    }

    private fun ensurePage(index: Int) {
        val plugin = plugins.getOrNull(index) ?: return
        if (views.containsKey(plugin.id)) return
        val holder: FrameLayout = pager.pageHolder(index) ?: return
        val content = plugin.createView(this)
        views[plugin.id] = content
        holder.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun updateTabs(index: Int) {
        labels.forEachIndexed { i, label ->
            val on = i == index
            label.setTextColor(if (on) Ui.ACCENT else Ui.INK2)
            label.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
        }
        dots.forEachIndexed { i, dot ->
            dot.animate().alpha(if (i == index) 1f else 0f).setDuration(140).start()
        }
    }

    /** 供插件跳转到「设置 → 保活自检」等共用入口。 */
    fun openSettingsTab() {
        val idx = plugins.indexOfFirst { it.id == "settings" }
        if (idx >= 0) pager.setCurrent(idx)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == TrafficWidget.ACTION_OPEN_TODO) {
            val idx = plugins.indexOfFirst { it.id == "todo" }
            if (idx >= 0) pager.setCurrent(idx)
        }
    }

    override fun onResume() {
        super.onResume()
        if (currentId.isNotBlank()) PluginRegistry.get(currentId)?.onResume()
        // 打开 App 顺手刷新桌面流量小部件（授权返回 / 数据变化后不用等 30 分钟）
        TrafficWidget.refreshAll(this)
    }

    override fun onPause() {
        super.onPause()
        if (currentId.isNotBlank()) PluginRegistry.get(currentId)?.onPause()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (currentId.isNotBlank()) {
            PluginRegistry.get(currentId)?.onPermissionsResult(requestCode, grantResults)
        }
    }
}
