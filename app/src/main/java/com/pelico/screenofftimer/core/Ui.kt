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
 * 深色模式：手动切换（设置页），MainActivity 启动时调用 applyTheme，
 * 颜色全部收拢为 var，页面在创建时取值，切主题后 recreate 重建即可生效。
 */
object Ui {
    @Volatile
    var dark = false

    var BG = 0xFFF6F7F9.toInt()
    var CARD = 0xFFFFFFFF.toInt()
    var INPUT_BG = 0xFFF4F6F8.toInt()
    var INPUT_STROKE = 0xFFE4E8EC.toInt()
    var INK = 0xFF1F2733.toInt()
    var INK2 = 0xFF5C6875.toInt()
    // 辅助文字从 9AA5B1 提到 6B7785：白底对比度约 4.6:1，户外可读
    var INK3 = 0xFF6B7785.toInt()
    var ACCENT = 0xFF1976D2.toInt()
    var OK = 0xFF2E9E64.toInt()
    var WARN = 0xFFD98423.toInt()
    var OFF = 0xFFC2CCD6.toInt()
    var LINE = 0x14000000
    var BTN_TEXT = 0xFF455A64.toInt()
    var TRACK_OFF = 0xFFB6C2CE.toInt()

    /** 手动切换浅色 / 深色；切完由调用方 recreate 重建页面。 */
    fun applyTheme(isDark: Boolean) {
        dark = isDark
        if (isDark) {
            BG = 0xFF14161A.toInt()
            CARD = 0xFF1E2229.toInt()
            INPUT_BG = 0xFF262C34.toInt()
            INPUT_STROKE = 0xFF3A424C.toInt()
            INK = 0xFFE8ECF2.toInt()
            INK2 = 0xFFB6C0CB.toInt()
            INK3 = 0xFF8592A0.toInt()
            ACCENT = 0xFF5B9DEF.toInt()
            OK = 0xFF41C98A.toInt()
            WARN = 0xFFE5A54E.toInt()
            OFF = 0xFF626D79.toInt()
            LINE = 0x24FFFFFF
            BTN_TEXT = 0xFFC6D0DA.toInt()
            TRACK_OFF = 0xFF4A5560.toInt()
        } else {
            BG = 0xFFF6F7F9.toInt()
            CARD = 0xFFFFFFFF.toInt()
            INPUT_BG = 0xFFF4F6F8.toInt()
            INPUT_STROKE = 0xFFE4E8EC.toInt()
            INK = 0xFF1F2733.toInt()
            INK2 = 0xFF5C6875.toInt()
            INK3 = 0xFF6B7785.toInt()
            ACCENT = 0xFF1976D2.toInt()
            OK = 0xFF2E9E64.toInt()
            WARN = 0xFFD98423.toInt()
            OFF = 0xFFC2CCD6.toInt()
            LINE = 0x14000000
            BTN_TEXT = 0xFF455A64.toInt()
            TRACK_OFF = 0xFFB6C2CE.toInt()
        }
    }

    /** 卡片背景：圆角 14dp + 细描边，颜色随主题。 */
    fun cardBg(context: Context): GradientDrawable = GradientDrawable().apply {
        setColor(CARD)
        cornerRadius = dp(context, 14).toFloat()
        setStroke(dp(context, 1), if (dark) 0x2AFFFFFF.toInt() else 0x0D000000)
    }

    /** 输入框背景：圆角 10dp，浅灰底 + 描边。 */
    fun inputBg(context: Context): GradientDrawable = GradientDrawable().apply {
        setColor(INPUT_BG)
        cornerRadius = dp(context, 10).toFloat()
        setStroke(dp(context, 1), INPUT_STROKE)
    }

    /** 次要按钮背景：圆角 12dp。 */
    fun btnBg(context: Context): GradientDrawable = GradientDrawable().apply {
        setColor(CARD)
        cornerRadius = dp(context, 12).toFloat()
        setStroke(dp(context, 1), INPUT_STROKE)
    }

    /** 选中态背景（快捷时长按钮等）：实色强调蓝。 */
    fun selectedBg(context: Context): GradientDrawable = GradientDrawable().apply {
        setColor(ACCENT)
        cornerRadius = dp(context, 12).toFloat()
    }

    /** 自定义开关轨道：系统轨道是半透明图形，tint 后仍是浅色；这里给实色胶囊。 */
    fun switchTrack(context: Context): android.graphics.drawable.Drawable {
        val on = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, 13).toFloat()
            setSize(dp(context, 44), dp(context, 26))
            setColor(ACCENT)
        }
        val off = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, 13).toFloat()
            setSize(dp(context, 44), dp(context, 26))
            setColor(TRACK_OFF)
        }
        return android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_checked), on)
            addState(intArrayOf(), off)
        }
    }

    /** 深色模式下给弹窗套上暗色主题；浅色模式原样返回。 */
    fun dialogContext(ctx: Context): Context = if (dark) {
        android.view.ContextThemeWrapper(ctx, android.R.style.Theme_Material_Dialog_Alert)
    } else {
        ctx
    }

    /** 主按钮背景：实色强调蓝，圆角 12dp。 */
    fun primaryBg(context: Context): GradientDrawable = GradientDrawable().apply {
        setColor(ACCENT)
        cornerRadius = dp(context, 12).toFloat()
    }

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
            setBackgroundColor(BG)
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
        background = cardBg(context)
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
        background = inputBg(context)
        setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(context, 6) }
    }

    /** 输入框 + 上方小标签：填了值以后仍然知道这一栏是什么。 */
    fun labeledField(context: Context, parent: LinearLayout, label: String, hintText: String, lines: Int = 1): EditText {
        parent.addView(TextView(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(INK2)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(context, 8) }
        })
        return field(context, hintText, lines).also { parent.addView(it) }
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
        setTextColor(BTN_TEXT)
        stateListAnimator = null
        background = btnBg(context)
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
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = android.content.res.ColorStateList(
                states, intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt())
            )
            // 实色轨道：开启实色蓝、关闭明显灰，不再像被禁用
            trackDrawable = switchTrack(context)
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
