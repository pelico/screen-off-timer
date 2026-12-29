package com.pelico.screenofftimer.plugin

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputFilter
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.TodoReminder
import com.pelico.screenofftimer.core.TodoStore
import com.pelico.screenofftimer.core.Ui
import com.pelico.screenofftimer.widget.TrafficWidget
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 待办 + 到期提醒：增删、勾选、设置提醒时间，最新一条未完成待办同步到桌面小工具。 */
class TodoPlugin : Plugin {
    override val id = "todo"
    override val title = "待办"
    override val tabTitle = "待办"
    override val tabIcon = "✅"

    private var context: Context? = null
    private var listBox: LinearLayout? = null
    private var remindBtn: TextView? = null
    private var pendingRemindAt = 0L

    override fun createView(context: Context): View {
        this.context = context
        val (scroll, box) = Ui.scrollable(context)
        box.addView(Ui.title(context, "待办"))
        box.addView(Ui.hint(context, "到期会提醒，最新一条未完成待办显示在桌面"))

        val input = Ui.field(context, "记一件事").apply {
            filters = arrayOf(InputFilter.LengthFilter(60))
        }
        val remind = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Ui.INK2)
            setPadding(Ui.dp(context, 10), Ui.dp(context, 10), Ui.dp(context, 10), Ui.dp(context, 10))
            setOnClickListener {
                ensureNotifyPermission(context)
                pickRemind(context, pendingRemindAt) { ts ->
                    pendingRemindAt = ts
                    updateRemindBtn()
                }
            }
        }
        remindBtn = remind
        val add = TextView(context).apply {
            text = "添加"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Ui.ACCENT)
            setPadding(Ui.dp(context, 10), Ui.dp(context, 10), Ui.dp(context, 2), Ui.dp(context, 10))
            setOnClickListener { submit(input) }
        }
        box.addView(Ui.card(context).apply {
            addView(Ui.row(context).apply {
                addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(remind)
                addView(add)
            })
        })

        val card = Ui.card(context)
        listBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.addView(listBox)
        box.addView(card)

        input.setOnEditorActionListener { _, _, _ -> submit(input); true }
        updateRemindBtn()
        render()
        return scroll
    }

    override fun onResume() = render()

    private fun updateRemindBtn() {
        val btn = remindBtn ?: return
        val ctx = context ?: return
        if (pendingRemindAt > System.currentTimeMillis()) {
            btn.text = fmtTime(pendingRemindAt)
            btn.setTextColor(Ui.ACCENT)
        } else {
            pendingRemindAt = 0L
            btn.text = "+ 提醒"
            btn.setTextColor(Ui.INK2)
        }
    }

    private fun submit(input: EditText) {
        val ctx = context ?: return
        val content = input.text.toString().trim()
        if (content.isEmpty()) return
        val at = pendingRemindAt
        if (at > 0L && at <= System.currentTimeMillis()) {
            Toast.makeText(ctx, "提醒时间需晚于当前", Toast.LENGTH_SHORT).show()
            pendingRemindAt = 0L
            updateRemindBtn()
            return
        }
        val item = TodoStore.add(ctx, content, at)
        if (at > 0L) TodoReminder.schedule(ctx, item)
        pendingRemindAt = 0L
        updateRemindBtn()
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
        val now = System.currentTimeMillis()
        items.forEach { item ->
            val row = Ui.row(ctx).apply {
                setPadding(0, Ui.dp(ctx, 8), 0, Ui.dp(ctx, 4))
            }
            val mark = TextView(ctx).apply {
                // 圆形勾选钮：完成实心绿勾，未完成空心圆，看得出来是按钮也能点
                text = if (item.done) "✓" else ""
                gravity = android.view.Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(0xFFFFFFFF.toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (item.done) {
                        setColor(Ui.OK)
                    } else {
                        setColor(0x00000000)
                        setStroke(Ui.dp(ctx, 2), Ui.OFF)
                    }
                }
                layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 22), Ui.dp(ctx, 22)).apply {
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
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(Ui.INK2)
                // 大一点的点击热区，误触代价高（删除不可撤销）
                setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8))
                setOnClickListener {
                    AlertDialog.Builder(Ui.dialogContext(ctx))
                        .setTitle("删除待办")
                        .setMessage(item.text)
                        .setPositiveButton("删除") { _, _ ->
                            TodoReminder.cancel(ctx, item.id)
                            TodoStore.remove(ctx, item.id)
                            render()
                            TrafficWidget.refreshAll(ctx)
                        }
                        .setNegativeButton("取消", null)
                        .show()
                }
            }
            row.addView(mark)
            row.addView(text)
            row.addView(del)
            box.addView(row)

            val remindText = TextView(ctx).apply {
                when {
                    item.remindAt <= 0L -> {
                        this.text = "+ 提醒"
                        setTextColor(Ui.INK3)
                    }
                    item.notified -> {
                        this.text = "已提醒 · ${fmtTime(item.remindAt)}"
                        setTextColor(Ui.INK3)
                    }
                    item.remindAt <= now -> {
                        this.text = "已到期 · ${fmtTime(item.remindAt)}"
                        setTextColor(Ui.WARN)
                    }
                    else -> {
                        this.text = "提醒 ${fmtTime(item.remindAt)}"
                        setTextColor(Ui.ACCENT)
                    }
                }
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(Ui.dp(ctx, 22), 0, 0, Ui.dp(ctx, 6))
                setOnClickListener {
                    ensureNotifyPermission(ctx)
                    pickRemind(ctx, item.remindAt) { ts ->
                        TodoStore.setRemind(ctx, item.id, ts)
                        TodoReminder.cancel(ctx, item.id)
                        if (ts > System.currentTimeMillis()) {
                            TodoStore.list(ctx).firstOrNull { it.id == item.id }?.let {
                                TodoReminder.schedule(ctx, it)
                            }
                        }
                        render()
                    }
                }
            }
            box.addView(remindText)
        }
    }

    private fun toggle(id: Long) {
        val ctx = context ?: return
        val item = TodoStore.list(ctx).firstOrNull { it.id == id } ?: return
        TodoStore.setDone(ctx, id, !item.done)
        if (item.done) {
            if (item.remindAt > System.currentTimeMillis() && !item.notified) {
                TodoReminder.schedule(ctx, TodoStore.list(ctx).first { it.id == id })
            }
        } else {
            TodoReminder.cancel(ctx, id)
        }
        render()
        TrafficWidget.refreshAll(ctx)
    }

    private fun ensureNotifyPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            (context as? Activity)?.requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2001
            )
        }
    }

    /** 快捷时间 + 自定义日期时间 + 清除。 */
    private fun pickRemind(context: Context, current: Long, onPick: (Long) -> Unit) {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance()
        val tomorrow = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val labels = mutableListOf("10 分钟后", "1 小时后", "明天 09:00", "自定义日期时间…")
        if (current > 0L) labels += "清除提醒"
        AlertDialog.Builder(Ui.dialogContext(context)).setTitle("到期提醒")
            .setItems(labels.toTypedArray()) { _, which ->
                when (labels[which]) {
                    "10 分钟后" -> onPick(now + 10 * 60_000L)
                    "1 小时后" -> onPick(now + 60 * 60_000L)
                    "明天 09:00" -> onPick(tomorrow.timeInMillis)
                    "清除提醒" -> onPick(0L)
                    else -> DatePickerDialog(
                        Ui.dialogContext(context),
                        { _, y, m, d ->
                            TimePickerDialog(
                                Ui.dialogContext(context),
                                { _, h, min ->
                                    val c = Calendar.getInstance()
                                    c.set(y, m, d, h, min, 0)
                                    c.set(Calendar.MILLISECOND, 0)
                                    onPick(c.timeInMillis)
                                },
                                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true
                            ).show()
                        },
                        cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)
                    ).apply {
                        datePicker.minDate = now - 1000L
                        setTitle("选择日期")
                    }.show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun fmtTime(ts: Long): String =
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
}
