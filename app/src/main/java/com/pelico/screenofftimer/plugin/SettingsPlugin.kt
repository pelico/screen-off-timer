package com.pelico.screenofftimer.plugin

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.KeepAlive
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.TrafficMeter
import com.pelico.screenofftimer.core.Ui
import com.pelico.screenofftimer.widget.TrafficSquareWidgetProvider
import com.pelico.screenofftimer.widget.TrafficWidget
import com.pelico.screenofftimer.widget.TrafficWidgetProvider

/** 设置插件：保活清单（缺什么点什么）+ 日志导出。 */
class SettingsPlugin : Plugin {
    override val id = "settings"
    override val title = "设置"

    private var activity: Activity? = null
    private var viewContext: Context? = null
    private var checklistCard: LinearLayout? = null
    private var widgetCard: LinearLayout? = null
    private var tvLogInfo: TextView? = null

    override fun createView(context: Context): View {
        activity = context as? Activity
        viewContext = context
        val (scroll, box) = Ui.scrollable(context)
        box.addView(Ui.title(context, "设置"))
        box.addView(Ui.hint(context, versionLabel(context)))

        box.addView(sectionLabel(context, "保活自检"))
        checklistCard = Ui.card(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Ui.dp(context, 10) }
        }
        box.addView(checklistCard)

        box.addView(sectionLabel(context, "桌面小部件"))
        widgetCard = Ui.card(context)
        box.addView(widgetCard)

        box.addView(sectionLabel(context, "KTV 点歌"))
        val ktvCard = Ui.card(context)
        ktvCard.addView(Ui.body(context, "曲库服务地址（KTV 页顶部地址栏也可改）："))
        val ktvRow = Ui.row(context)
        val ktvUrl = EditText(context).apply {
            setText(com.pelico.screenofftimer.Prefs.getKtvServer(context))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setSingleLine(true)
            hint = "http://100.100.1.1:8090"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        ktvRow.addView(ktvUrl)
        ktvRow.addView(actionLabel(context, "保存") {
            com.pelico.screenofftimer.Prefs.setKtvServer(context, ktvUrl.text.toString())
            Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
        })
        ktvCard.addView(ktvRow)
        ktvCard.addView(Ui.hint(context, "连接 KTV 页会自动用这组账号登录（BASIC 认证）；填错时改这里或清空让系统弹窗。"))
        box.addView(ktvCard)

        box.addView(sectionLabel(context, "调试日志"))
        val logCard = Ui.card(context)
        val logRow = Ui.row(context)
        tvLogInfo = TextView(context).apply {
            text = ""
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Ui.INK2)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        logRow.addView(tvLogInfo)
        logRow.addView(actionLabel(context, "分享") {
            val text = DebugLog.readAll().ifBlank { "（空）" }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "值守助手 调试日志")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(intent, "分享日志"))
        })
        logRow.addView(actionLabel(context, "清空", Ui.INK3) {
            DebugLog.clear()
            refresh()
            Toast.makeText(context, "日志已清空", Toast.LENGTH_SHORT).show()
        })
        logCard.addView(logRow)
        box.addView(logCard)

        refresh()
        return scroll
    }

    private fun sectionLabel(context: Context, text: String): TextView = Ui.section(context, text).apply {
        setPadding(0, Ui.dp(context, 12), 0, Ui.dp(context, 6))
    }

    private fun actionLabel(
        context: Context,
        text: String,
        color: Int = Ui.ACCENT,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(color)
        setPadding(Ui.dp(context, 12), Ui.dp(context, 4), 0, Ui.dp(context, 4))
        setOnClickListener { onClick() }
    }

    private fun versionLabel(context: Context): String {
        val name = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (_: Exception) {
            ""
        }
        val base = "所有配置仅存本机"
        return if (name.isNullOrBlank()) base else "v$name · $base"
    }

    /** 重建保活清单：每项一行，缺什么点什么，就绪的只留一个绿点。 */
    private fun refresh() {
        val ctx = viewContext ?: return
        val card = checklistCard ?: return
        card.removeAllViews()
        val items = KeepAlive.checklist(ctx)
        items.forEachIndexed { index, item ->
            val line = Ui.row(ctx).apply {
                setPadding(0, Ui.dp(ctx, 7), 0, Ui.dp(ctx, 7))
            }
            val color = when {
                !item.mutable -> Ui.OFF
                item.enabled -> Ui.OK
                else -> Ui.WARN
            }
            line.addView(Ui.dot(ctx, color, 6))

            val texts = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(TextView(ctx).apply {
                text = item.title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(if (!item.mutable) Ui.INK2 else Ui.INK)
                setTypeface(null, if (item.mutable && !item.enabled) Typeface.BOLD else Typeface.NORMAL)
            })
            // 只在没开启时说明原因，已就绪不占版面
            if (item.mutable && !item.enabled) {
                texts.addView(TextView(ctx).apply {
                    text = item.desc
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(Ui.INK3)
                    setPadding(0, Ui.dp(ctx, 2), 0, 0)
                })
            }
            line.addView(texts)

            if (item.mutable && !item.enabled) {
                line.addView(actionLabel(ctx, "开启 ›") {
                    KeepAlive.guide(ctx, item)
                    DebugLog.i("guide to settings: ${item.title}")
                })
            } else if (!item.mutable) {
                line.addView(TextView(ctx).apply {
                    text = "手动确认"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(Ui.INK3)
                })
            }
            card.addView(line)
            if (index < items.size - 1) card.addView(Ui.divider(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 1)
                )
            })
        }
        tvLogInfo?.text = "体积 ${formatSize(DebugLog.sizeBytes())}"
        refreshWidgetCard()
    }

    /** 桌面小部件卡片：横条（4×2）/ 方形（2×2）两种，按授权与添加状态给不同提示和入口。 */
    private fun refreshWidgetCard() {
        val ctx = viewContext ?: return
        val card = widgetCard ?: return
        card.removeAllViews()
        val granted = TrafficMeter.hasUsageAccess(ctx)
        val bars = TrafficWidget.countOnHome(ctx, square = false)
        val squares = TrafficWidget.countOnHome(ctx, square = true)
        val added = mutableListOf<String>()
        if (bars > 0) added += "横条"
        if (squares > 0) added += "方形"
        val line = Ui.row(ctx).apply {
            setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4))
        }
        line.addView(Ui.dot(ctx, if (granted) Ui.OK else Ui.WARN))
        val texts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(TextView(ctx).apply {
            text = "今日流量"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Ui.INK)
        })
        texts.addView(TextView(ctx).apply {
            text = when {
                !granted -> "需开启「使用情况访问」才能按天统计"
                added.isNotEmpty() -> "已添加 ${added.joinToString(" + ")}，点小部件可立即刷新"
                else -> "可选方形（2×2）或横条（4×2），点右侧添加"
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Ui.INK3)
            setPadding(0, Ui.dp(ctx, 2), 0, 0)
        })
        line.addView(texts)
        if (!granted) {
            line.addView(actionLabel(ctx, "去授权 ›") { openUsageAccess(ctx) })
        } else {
            line.addView(actionLabel(ctx, "横条 ›") { pinWidget(ctx, square = false) })
            line.addView(actionLabel(ctx, "方形 ›") { pinWidget(ctx, square = true) })
        }
        card.addView(line)
        card.addView(Ui.hint(ctx, "未授权时显示「本次开机」以来的流量；下方附带存储、内存与最新待办，配色随系统主题，每 30 分钟刷新"))
    }

    private fun openUsageAccess(ctx: Context) {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        if (ctx !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(intent)
            DebugLog.i("open usage access settings")
        } catch (_: Exception) {
            Toast.makeText(ctx, "请到 系统设置 → 应用 → 特殊访问权限 → 使用情况访问 中开启", Toast.LENGTH_LONG).show()
        }
    }

    /** 请求系统把对应形状的小部件钉到桌面（API 26+，桌面支持时弹确认框）。 */
    private fun pinWidget(ctx: Context, square: Boolean) {
        val name = if (square) "今日流量 · 方形" else "今日流量 · 横条"
        val tip = "请长按桌面空白处 → 小部件 → 值守助手 → $name"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Toast.makeText(ctx, tip, Toast.LENGTH_LONG).show()
            return
        }
        try {
            val mgr = AppWidgetManager.getInstance(ctx)
            val provider = if (square) TrafficSquareWidgetProvider::class.java else TrafficWidgetProvider::class.java
            val ok = mgr.requestPinAppWidget(ComponentName(ctx, provider), null, null)
            if (ok) {
                DebugLog.i("request pin traffic widget square=$square")
            } else {
                Toast.makeText(ctx, tip, Toast.LENGTH_LONG).show()
            }
        } catch (_: Exception) {
            Toast.makeText(ctx, tip, Toast.LENGTH_LONG).show()
        }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
    }

    override fun onResume() {
        refresh()
    }
}
