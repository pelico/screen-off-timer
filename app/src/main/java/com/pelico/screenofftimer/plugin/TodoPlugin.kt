package com.pelico.screenofftimer.plugin

import android.content.Context
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.TodoStore
import com.pelico.screenofftimer.core.Ui
import com.pelico.screenofftimer.widget.TrafficWidget

/** 待办页：增删与勾选，最新一条未完成待办同步到桌面小工具。 */
class TodoPlugin : Plugin {
    override val id = "todo"
    override val title = "待办"
    override val tabTitle = "待办"

    private var context: Context? = null
    private var listBox: LinearLayout? = null

    override fun createView(context: Context): View {
        this.context = context
        val (scroll, box) = Ui.scrollable(context)
        box.addView(Ui.title(context, "待办"))
        box.addView(Ui.hint(context, "最新一条未完成待办会显示在桌面小工具上"))

        val input = Ui.field(context, "记一件事").apply {
            filters = arrayOf(InputFilter.LengthFilter(60))
        }
        val add = TextView(context).apply {
            text = "添加"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Ui.ACCENT)
            setPadding(Ui.dp(context, 12), Ui.dp(context, 10), Ui.dp(context, 2), Ui.dp(context, 10))
            setOnClickListener { submit(input) }
        }
        box.addView(Ui.card(context).apply {
            addView(Ui.row(context).apply {
                addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(add)
            })
        })

        val card = Ui.card(context)
        listBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.addView(listBox)
        box.addView(card)

        input.setOnEditorActionListener { _, _, _ -> submit(input); true }
        render()
        return scroll
    }

    override fun onResume() = render()

    private fun submit(input: EditText) {
        val ctx = context ?: return
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        TodoStore.add(ctx, text)
        input.setText("")
        render()
        TrafficWidget.refreshAll(ctx)
    }

    private fun render() {
        val ctx = context ?: return
        val box = listBox ?: return
        box.removeAllViews()
        val items = TodoStore.list(ctx)
        if (items.isEmpty()) {
            box.addView(Ui.centered(ctx, "还没有待办"))
            return
        }
        items.forEach { item ->
            val row = Ui.row(ctx).apply {
                setPadding(0, Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8))
            }
            val mark = View(ctx).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (item.done) Ui.OK else Ui.OFF)
                }
                layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 12), Ui.dp(ctx, 12)).apply {
                    marginEnd = Ui.dp(ctx, 10)
                }
                setOnClickListener { toggle(item.id) }
            }
            val text = TextView(ctx).apply {
                this.text = item.text
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(if (item.done) Ui.INK3 else Ui.INK)
                if (item.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { toggle(item.id) }
            }
            val del = TextView(ctx).apply {
                setText("删除")
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(Ui.INK3)
                setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4))
                setOnClickListener {
                    TodoStore.remove(ctx, item.id)
                    render()
                    TrafficWidget.refreshAll(ctx)
                }
            }
            row.addView(mark)
            row.addView(text)
            row.addView(del)
            box.addView(row)
        }
    }

    private fun toggle(id: Long) {
        val ctx = context ?: return
        val item = TodoStore.list(ctx).firstOrNull { it.id == id } ?: return
        TodoStore.setDone(ctx, id, !item.done)
        render()
        TrafficWidget.refreshAll(ctx)
    }
}
