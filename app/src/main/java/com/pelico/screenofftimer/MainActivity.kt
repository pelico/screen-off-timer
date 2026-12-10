package com.pelico.screenofftimer

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.PluginRegistry
import com.pelico.screenofftimer.core.Ui
import com.pelico.screenofftimer.plugin.PlaceholderPlugin
import com.pelico.screenofftimer.plugin.ScreenOffPlugin
import com.pelico.screenofftimer.plugin.SettingsPlugin

/** 标签栏容器：只负责注册插件、切页、转发生命周期。 */
class MainActivity : Activity() {

    private lateinit var container: LinearLayout
    private lateinit var tabBar: LinearLayout
    private val views = mutableMapOf<String, View>()
    private var currentId = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugLog.init(applicationContext)
        DebugLog.i("MainActivity onCreate")

        registerPlugins()

        setContentView(R.layout.activity_main)
        container = findViewById(R.id.pluginContainer)
        tabBar = findViewById(R.id.tabBar)

        PluginRegistry.all().forEach { plugin ->
            val btn = Button(this).apply {
                text = plugin.title
                layoutParams = LinearLayout.LayoutParams(0, Ui.dp(this@MainActivity, 44), 1f).apply {
                    marginStart = Ui.dp(this@MainActivity, 3)
                    marginEnd = Ui.dp(this@MainActivity, 3)
                }
                isAllCaps = false
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
                background = resources.getDrawable(R.drawable.bg_btn_secondary)
                setTextColor(0xFF455A64.toInt())
                setOnClickListener { switchTo(plugin.id) }
            }
            tabBar.addView(btn)
        }

        switchTo(PluginRegistry.all().first().id)
    }

    private fun registerPlugins() {
        if (PluginRegistry.all().isNotEmpty()) return
        PluginRegistry.register(ScreenOffPlugin())
        PluginRegistry.register(
            PlaceholderPlugin(
                "sms", "短信转发",
                "把收到的短信实时转发到钉钉群机器人。\n\n" +
                        "设计要点：静态注册 SMS_RECEIVED（系统广播唤醒，无需常驻即可收到），" +
                        "收到后取短暂 WakeLock 完成网络上报再释放；" +
                        "前台服务 + 忽略电池优化保证 Doze 下网络可达。"
            )
        )
        PluginRegistry.register(
            PlaceholderPlugin(
                "location", "定位上报",
                "按周期或事件上报设备位置。\n\n" +
                        "依赖后台定位权限与前台服务类型声明，" +
                        "需单独申请 ACCESS_FINE_LOCATION 并处理 Android 10+ 的后台定位权限。默认关闭。"
            )
        )
        PluginRegistry.register(
            PlaceholderPlugin(
                "missed", "未接来电",
                "未接来电到来时转发提醒到钉钉。\n\n" +
                        "依赖 READ_CALL_LOG / 通话状态监听，" +
                        "与短信转发共用同一前台服务和网络上报通道。默认关闭。"
            )
        )
        PluginRegistry.register(SettingsPlugin())
    }

    private fun switchTo(id: String) {
        val plugin: Plugin = PluginRegistry.get(id) ?: return
        currentId = id
        container.removeAllViews()
        val v = views.getOrPut(id) { plugin.createView(this) }
        container.addView(v)
        for (i in 0 until tabBar.childCount) {
            val btn = tabBar.getChildAt(i) as Button
            val isCurrent = PluginRegistry.all().getOrNull(i)?.id == id
            btn.alpha = if (isCurrent) 1f else 0.55f
        }
        plugin.onResume()
    }

    override fun onResume() {
        super.onResume()
        if (currentId.isNotBlank()) PluginRegistry.get(currentId)?.onResume()
    }

    override fun onPause() {
        super.onPause()
        if (currentId.isNotBlank()) PluginRegistry.get(currentId)?.onPause()
    }
}