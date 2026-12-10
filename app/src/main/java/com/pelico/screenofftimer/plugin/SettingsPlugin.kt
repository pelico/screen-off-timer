package com.pelico.screenofftimer.plugin

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.KeepAlive
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.Ui

/** 设置插件：保活清单（缺什么点什么）+ 日志导出。 */
class SettingsPlugin : Plugin {
    override val id = "settings"
    override val title = "设置"

    private var activity: Activity? = null
    private var viewContext: Context? = null
    private var checklistCard: LinearLayout? = null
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
