package com.pelico.screenofftimer.core

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.pelico.screenofftimer.R

/**
 * 纯代码构建视图的小工具，避免为每页建 XML。
 * 视觉基调：浅灰底 + 无边框白卡，文字分三级（主 / 次 / 辅助），状态用圆点而非文字对勾。
 */
object Ui {
    val BG = 0xFFF6F7F9.toInt()
    val INK = 0xFF1F2733.toInt()
    val INK2 = 0xFF5C6875.toInt()
    val INK3 = 0xFF9AA5B1.toInt()
    val ACCENT = 0xFF1976D2.toInt()
    val OK = 0xFF2E9E64.toInt()
    val WARN = 0xFFD98423.toInt()
    val OFF = 0xFFC2CCD6.toInt()
    val LINE = 0x14000000

    fun dp(context: Context, value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics
    ).toInt()

    fun scrollable(context: Context): Pair<ScrollView, LinearLayout> {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(context, 18), dp(context, 10), dp(context, 18), dp(context, 28))
        }
        val scroll = ScrollView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(box)
        }
        return scroll to box
    }

    /** 页面标题：不再配副标题，一句话说明放到需要的地方。 */
    fun title(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setTextColor(INK)
        typeface = Typeface.DEFAULT_BOLD
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(context, 10); bottomMargin = dp(context, 2) }
    }

    /** 新方法名下的小字说明；subtitle 保留给旧调用。 */
    fun hint(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(INK3)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(context, 2) }
    }

    fun subtitle(context: Context, text: String): TextView = hint(context, text)

    fun section(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(INK2)
        typeface = Typeface.DEFAULT_BOLD
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(context, 10); bottomMargin = dp(context, 6) }
    }

    fun body(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(INK2)
        setLineSpacing(dp(context, 4).toFloat(), 1f)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    fun card(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = Compat.drawable(context, R.drawable.bg_card)
        setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(context, 10) }
    }

    fun row(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    fun dot(context: Context, color: Int, size: Int = 7): View = View(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        layoutParams = LinearLayout.LayoutParams(dp(context, size), dp(context, size)).apply {
            marginEnd = dp(context, 8)
        }
    }

    /**
     * 状态行：一个圆点 + 一句状态，右侧可选动作文字。
     * 替代原来「权限：已授权 ✅」这类调试式清单。
     */
    fun statusLine(
        context: Context,
        text: String,
        color: Int,
        action: String? = null,
        actionColor: Int = ACCENT,
        onClick: (() -> Unit)? = null
    ): LinearLayout = row(context).apply {
        addView(dot(context, color))
        addView(TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(INK)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (action != null) {
            addView(TextView(context).apply {
                this.text = action
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(actionColor)
                setPadding(dp(context, 10), dp(context, 6), 0, dp(context, 6))
                setOnClickListener { onClick?.invoke() }
            })
        }
    }

    fun divider(context: Context): View = View(context).apply {
        setBackgroundColor(LINE)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)
        ).apply { topMargin = dp(context, 10); bottomMargin = dp(context, 10) }
    }

    fun field(context: Context, hintText: String, lines: Int = 1): EditText = EditText(context).apply {
        hint = hintText
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(INK)
        setHintTextColor(INK3)
        setSingleLine(lines <= 1)
        minLines = lines
        background = Compat.drawable(context, R.drawable.bg_input)
        setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(context, 6) }
    }

    fun centered(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(INK3)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(context, 20) }
    }

    fun btn(context: Context, text: String): Button = Button(context).apply {
        this.text = text
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(0xFF455A64.toInt())
        stateListAnimator = null
        background = Compat.drawable(context, R.drawable.bg_btn_secondary)
        minHeight = 0
        minWidth = 0
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 42)
        )
    }

    /**
     * 开关行：左侧标题与说明，右侧 Switch。样式统一在这里，避免每处重写 tint。
     * 返回 Switch，方便外部在载入配置时静默回填。
     */
    fun toggleRow(
        context: Context,
        parent: LinearLayout,
        title: String,
        desc: String? = null,
        checked: Boolean,
        bold: Boolean = false,
        onChange: (Boolean) -> Unit
    ): android.widget.Switch {
        val container = row(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(context, 6); bottomMargin = dp(context, 6) }
        }
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (bold) 16f else 14f)
            setTextColor(INK)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        })
        if (desc != null) {
            texts.addView(TextView(context).apply {
                text = desc
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(INK3)
                setPadding(0, dp(context, 2), 0, 0)
            })
        }
        container.addView(texts)
        val sw = android.widget.Switch(context).apply {
            isChecked = checked
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
                val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
                thumbTintList = android.content.res.ColorStateList(
                    states, intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt())
                )
                trackTintList = android.content.res.ColorStateList(
                    states, intArrayOf(ACCENT, 0xFFDCE3EA.toInt())
                )
            }
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }
        container.addView(sw)
        parent.addView(container)
        return sw
    }

    /** 折叠块：默认收起，点标题展开。长篇说明走这里，默认界面保持干净。 */
    fun collapsible(
        context: Context,
        parent: LinearLayout,
        label: String,
        build: (LinearLayout) -> Unit
    ) {
        val card = card(context)
        val head = TextView(context).apply {
            text = "$label  ▾"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(INK2)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(context, 2), 0, dp(context, 2))
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(context, 8), 0, 0)
        }
        build(box)
        head.setOnClickListener {
            val open = box.visibility != View.VISIBLE
            box.visibility = if (open) View.VISIBLE else View.GONE
            head.text = "$label  ${if (open) "▴" else "▾"}"
        }
        card.addView(head)
        card.addView(box)
        parent.addView(card)
    }
}
