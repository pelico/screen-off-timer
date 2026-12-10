package com.pelico.screenofftimer.plugin

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.pelico.screenofftimer.R
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.KeepAlive
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.Ui

/** 设置插件：保活 checklist + 调试日志导出。 */
class SettingsPlugin : Plugin {
    override val id = "settings"
    override val title = "设置"

    private var activity: Activity? = null

    override fun createView(context: Context): View {
        activity = context as? Activity
        val (scroll, box) = Ui.scrollable(context)
        box.addView(Ui.title(context, "设置"))
        box.addView(Ui.subtitle(context, "保活状态自检与日志导出"))

        box.addView(Ui.section(context, "保活清单"))
        val checklistCard = Ui.card(context)
        box.addView(checklistCard)

        box.addView(Ui.section(context, "调试日志"))
        val logCard = Ui.card(context)
        val tvLogInfo = TextView(context).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(0xFF546E7A.toInt())
        }
        logCard.addView(tvLogInfo)

        val btnShare = Button(context).apply {
            text = "分享日志"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(context, 42)
            ).apply { topMargin = Ui.dp(context, 10) }
        }
        val btnClear = Button(context).apply {
            text = "清空日志"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(context, 42)
            ).apply { topMargin = Ui.dp(context, 8) }
        }
        logCard.addView(btnShare)
        logCard.addView(btnClear)
        box.addView(logCard)

        fun refresh() {
            checklistCard.removeAllViews()
            KeepAlive.checklist(context).forEach { item ->
                val row = TextView(context).apply {
                    val mark = if (item.enabled) "✅" else "❌"
                    text = "$mark  ${item.title}\n     ${item.desc}"
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(0xFF37474F.toInt())
                    setPadding(0, Ui.dp(context, 6), 0, Ui.dp(context, 6))
                }
                checklistCard.addView(row)
                if (item.mutable && !item.enabled) {
                    val btn = Button(context).apply {
                        text = "前往开启 · ${item.title}"
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(context, 38)
                        ).apply { bottomMargin = Ui.dp(context, 6) }
                    }
                    btn.setOnClickListener {
                        KeepAlive.guide(context, item)
                        DebugLog.i("guide to settings: ${item.title}")
                    }
                    checklistCard.addView(btn)
                }
            }
            tvLogInfo.text = "当前日志 ${DebugLog.readAll().length} 字符（保存在应用私有目录）"
        }

        btnShare.setOnClickListener {
            val text = DebugLog.readAll().ifBlank { "（空）" }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "ScreenOffTimer 调试日志")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(intent, "分享日志"))
        }
        btnClear.setOnClickListener {
            DebugLog.clear()
            refresh()
            Toast.makeText(context, "日志已清空", Toast.LENGTH_SHORT).show()
        }

        refresh()
        return scroll
    }

    override fun onResume() {
        DebugLog.i("SettingsPlugin onResume")
    }
}