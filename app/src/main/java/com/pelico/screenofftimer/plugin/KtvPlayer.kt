package com.pelico.screenofftimer.plugin

import android.content.Context
import android.graphics.Color as AColor
import android.graphics.Typeface
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler as AHandler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.pelico.screenofftimer.Prefs
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.DefaultRenderersFactory
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.Tracks
import com.google.android.exoplayer2.ext.okhttp.OkHttpDataSource
import com.google.android.exoplayer2.source.hls.HlsMediaSource
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector
import com.google.android.exoplayer2.ui.PlayerView
import com.google.android.exoplayer2.upstream.DefaultDataSource
import org.json.JSONObject
import java.util.Locale

/**
 * 家悦K歌融合界面 v3 的原生实现（车机/TV 遥控器友好）：
 * 全屏 PlayerView 播 HLS（双音轨走 ExoPlayer 音轨选择），叠加顶栏（下一曲 / 音轨 / 在线）、
 * 左下 点歌/收藏/已点 三个入口、右下 暂停/原唱伴唱/重唱/切歌/调性，右侧面板（曲库/已点）。
 * 10 秒无操作自动隐藏，按任意键唤回；DPAD 方向键按几何位置找焦点。
 */
class KtvPlayer(private val ctx: Context, private val api: KtvApi) {

    /** Activity 级按键钩子（嵌套类，外部用 KtvPlayer.KeyHook 引用）。 */
    open class KeyHook {
        open fun onDispatch(keyCode: Int, event: KeyEvent): Boolean = false
    }

    companion object {
        private const val CYAN = 0xFF36D9F7.toInt()
        private const val VIOLET = 0xFFC736F7.toInt()
        private const val PINK = 0xFFFF4F9B.toInt()
        private const val GOLD = 0xFFFFD35C.toInt()
        private const val GREEN = 0xFF3DDC97.toInt()
        private const val TXT = 0xFFEEF1FF.toInt()
        private const val DIM = 0xFF9296B8.toInt()
        private const val MUTE = 0xFF5D6184.toInt()
        private const val LINE = 0x22FFFFFF
        private const val PANEL_W_Dp = 520
        private const val IDLE_MS = 10000L
    }

    // ---------- 状态 ----------
    private var songs: List<KtvSong> = emptyList()
    private var queue: List<KtvQueueItem> = emptyList()
    private var favIds: Set<String> = emptySet()
    private var cachedIds: Set<String> = emptySet()
    private val saving = HashSet<String>()

    private var tab: String = "sing"            // sing | fav | queue
    private var cat: String = "全部"
    private var kw: String = ""

    private var playingId: String = ""
    private var playingQueueId: String = ""
    private var playingTitle: String = ""
    private var playingArtist: String = ""
    private var playingTracks: Int = 1
    private var voice: String = "original"
    private var keyShift: Int = 0
    private var retryCount: Int = 0

    private var layer: String = "none"            // none | picker | queue
    private var uiHidden: Boolean = false
    private var toastSeq: Long = 0L

    // ---------- 视图 ----------
    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var defaultFactory: DefaultDataSource.Factory? = null
    private var trackSelector: DefaultTrackSelector? = null

    private var topbar: LinearLayout? = null
    private var nowTitle: TextView? = null
    private var nowArtist: TextView? = null
    private var nextChip: TextView? = null
    private var trackChip: TextView? = null
    private var netChip: TextView? = null
    private var netDot: View? = null
    private var miniFill: View? = null
    private var idleOverlay: LinearLayout? = null
    private var dock: LinearLayout? = null
    private var tabSing: TextView? = null
    private var tabFav: TextView? = null
    private var tabQueue: LinearLayout? = null
    private var qBadge: TextView? = null
    private var btnPlay: TextView? = null
    private var btnVoice: TextView? = null
    private var btnKey: TextView? = null
    private var picker: FrameLayout? = null
    private var pickerTitle: TextView? = null
    private var pickerCnt: TextView? = null
    private var searchEdit: EditText? = null
    private var chipsRow: LinearLayout? = null
    private var plist: LinearLayout? = null
    private var queuePane: FrameLayout? = null
    private var queueCnt: TextView? = null
    private var qlist: LinearLayout? = null
    private var uiBanner: TextView? = null
    private var toastView: TextView? = null
    private var reconnectBtn: TextView? = null
    private var rootView: FrameLayout? = null

    private val main = AHandler(Looper.getMainLooper())

    /** Activity 分发钩子：MainActivity.dispatchKeyEvent 把按键先交给当前 KTV 页。 */
    private var hook: KeyHook? = null

    private fun handleKeyForActivity(keyCode: Int, event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) kickIdle()
        if (uiHidden) {
            if (keyCode in intArrayOf(
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_MENU
                )
            ) {
                showUi()
                (tabSing ?: tabQueue)?.requestFocus()
                return true
            }
        }
        return false
    }

    /** 给 Activity 用：KTV 页是否正在显示。 */
    fun isCurrentPage(): Boolean = currentVisible
    private var currentVisible: Boolean = false
    fun setPageVisible(v: Boolean) { currentVisible = v }

    // 进度/上报定时器
    private val tickRunnable = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && playingId.isNotEmpty()) {
                val dur = p.duration
                if (dur > 0) {
                    val frac = (p.currentPosition.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    val w = ((rootView?.width ?: 0) * frac).toInt()
                    val lp = miniFill?.layoutParams
                    if (lp != null && lp.width != w) {
                        lp.width = w
                        miniFill?.layoutParams = lp
                    }
                }
            }
            if (playingQueueId.isNotEmpty() && p != null) {
                api.sendProgress(playingQueueId, p.currentPosition, p.duration, !p.isPlaying)
            }
            main.postDelayed(this, 500)
        }
    }

    // ---------- 工具 ----------
    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics
    ).toInt()

    private fun round(color: Int, radiusDp: Int, strokeColor: Int = 0, strokeDp: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }

    private fun tv(text: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView = TextView(ctx).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
    }

    private fun keyName(k: Int): String = when {
        k == 0 -> "C"
        k > 0 -> "+$k"
        else -> "$k"
    }

    private fun toast(msg: String) {
        val t = toastView ?: return
        t.text = msg
        t.animate().cancel()
        t.alpha = 1f
        val seq = ++toastSeq
        main.postDelayed({ if (seq == toastSeq) t.animate().alpha(0f).setDuration(260).start() }, 1600)
    }

    // ---------- 构建界面 ----------
    fun createView(): View {
        favIds = Prefs.getKtvFav(ctx)
        cachedIds = Prefs.getKtvCached(ctx)
        val root = FrameLayout(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(AColor.BLACK)
            isFocusable = true
            isFocusableInTouchMode = true
        }
        rootView = root

        // 1) 视频层
        val pv = PlayerView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            useController = false
            setShutterBackgroundColor(AColor.BLACK)
            setBackgroundColor(AColor.BLACK)
            keepScreenOn = true
        }
        root.addView(pv)
        playerView = pv

        // 2) 待机提示（居中）
        val idle = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        idle.addView(tv("家悦K歌", 44f, CYAN, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.15f
        })
        idle.addView(tv("点下方的「点歌」选歌，视频不中断", 15f, 0x88FFFFFF.toInt()).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        })
        root.addView(idle)
        idleOverlay = idle

        // 3) 顶栏：当前歌 / 下一曲胶囊 / 音轨胶囊 / 在线胶囊
        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        }
        nowTitle = tv("—", 15f, TXT, true)
        nowArtist = tv("", 12f, 0xFFB9BFE6.toInt()).apply { setPadding(dp(8), 0, 0, 0) }
        top.addView(nowTitle)
        top.addView(nowArtist)
        top.addView(View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        nextChip = tv("下一曲 待点歌", 12f, 0xFFC6CBE8.toInt(), true).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = round(0xB8121528.toInt(), 8, LINE, 1)
            setOnClickListener { openLayer("queue") }
        }
        trackChip = tv("音轨 —", 12f, DIM, true).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = round(0xB8121528.toInt(), 8, LINE, 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) }
        }
        val netBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = round(0xB8121528.toInt(), 8, LINE, 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) }
        }
        netDot = View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(6), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(MUTE)
            }
        }
        netChip = tv("离线", 12f, DIM, true)
        netBox.addView(netDot)
        netBox.addView(netChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
        top.addView(nextChip)
        top.addView(trackChip)
        top.addView(netBox)
        root.addView(top)
        topbar = top

        // 4) 隐藏时的操作提示
        uiBanner = tv("方向键 唤出操作条 · OK 确认 · 返回 收起", 11.5f, 0xFFCFE6FF.toInt(), true).apply {
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = round(0xE60A0C18.toInt(), 999, 0x6636D9F7.toInt(), 1)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(52) }
            visibility = View.GONE
        }
        root.addView(uiBanner)

        // 5) 底部细进度条
        val progWrap = FrameLayout(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM)
            setBackgroundColor(0x24FFFFFF)
        }
        miniFill = View(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(CYAN, VIOLET))
        }
        progWrap.addView(miniFill)
        root.addView(progWrap)

        // 6) 右侧面板（曲库 + 已点，同一位置）
        picker = buildPicker()
        root.addView(picker)
        queuePane = buildQueuePane()
        root.addView(queuePane)

        // 7) 底部 dock
        dock = buildDock()
        root.addView(dock)

        // 8) toast + 重连条
        toastView = tv("", 13f, 0xFFE8FBFF.toInt(), true).apply {
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = round(0xF20A0C18.toInt(), 999, 0xCC36D9F7.toInt(), 1)
            gravity = Gravity.CENTER
            alpha = 0f
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(64) }
        }
        root.addView(toastView)
        reconnectBtn = tv("连不上曲库服务，按 OK 重试", 13f, GOLD, true).apply {
            setPadding(dp(16), dp(9), dp(16), dp(9))
            background = round(0xE60A0C18.toInt(), 999, 0xCCFF5F87.toInt(), 1)
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(100) }
            setOnClickListener { reconnect() }
        }
        root.addView(reconnectBtn)

        // 根视图：方向键/返回在分发给焦点子视图之前先过这里（隐藏时任意键唤回）
        root.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) kickIdle()
            onRootKey(keyCode, event)
        }
        // Activity 级分发：隐藏状态下子视图会先吃掉方向键/OK，所以要在最前面截住。
        (ctx as? android.app.Activity)?.let { act ->
            hook = object : KeyHook() {
                override fun onDispatch(keyCode: Int, event: KeyEvent): Boolean {
                    return handleKeyForActivity(keyCode, event)
                }
            }
            (act as? com.pelico.screenofftimer.MainActivity)?.hookKtv = hook
        }
        root.post { focusDefault() }
        return root
    }

    private fun focusDefault() {
        (tabSing ?: tabFav)?.requestFocus()
    }

    private fun buildPicker(): FrameLayout {
        val pane = FrameLayout(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(dp(PANEL_W_Dp), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFC141830.toInt(), 0xFC0A0C18.toInt())
            )
            visibility = View.GONE
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        // 标题
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(12), dp(8))
        }
        pickerTitle = tv("点歌", 16f, TXT, true)
        pickerCnt = tv("", 11f, DIM).apply { setPadding(dp(8), 0, 0, 0) }
        val close = tv("✕", 15f, TXT, true).apply {
            gravity = Gravity.CENTER
            background = round(0x0DFFFFFF, 999, LINE, 1)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            isFocusable = true
            setOnClickListener { closeLayers() }
        }
        head.addView(pickerTitle)
        head.addView(pickerCnt)
        head.addView(View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        head.addView(close)
        col.addView(head)

        // 搜索框
        val searchBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
            background = round(0x10FFFFFF, 12, LINE, 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)).apply {
                setMargins(dp(12), 0, dp(12), dp(8))
            }
        }
        searchBox.addView(tv("🔍", 14f, DIM))
        val se = EditText(ctx).apply {
            hint = "搜歌名 / 歌手"
            setHintTextColor(MUTE)
            setTextColor(TXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setSingleLine(true)
            background = null
            setPadding(dp(8), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    kw = s?.toString().orEmpty()
                    renderPicker()
                }
            })
            setOnEditorActionListener { v, _, _ ->
                (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                    ?.hideSoftInputFromWindow(v.windowToken, 0)
                true
            }
        }
        searchEdit = se
        searchBox.addView(se)
        col.addView(searchBox)

        // 分类 chips（横向滚动）
        val chips = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), 0, dp(12), dp(8))
        }
        chipsRow = chips
        val chipScroll = ScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(chips)
        }
        col.addView(chipScroll)

        // 歌曲列表（纵向滚动，由 VerticalFocusScroll 保证遥控焦点可见）
        val sv = VerticalFocusScroll(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(2), dp(10), dp(14))
        }
        sv.addView(list)
        plist = list
        col.addView(sv)
        pane.addView(col)
        return pane
    }

    private fun buildQueuePane(): FrameLayout {
        val pane = FrameLayout(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(dp(PANEL_W_Dp), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFC141830.toInt(), 0xFC0A0C18.toInt())
            )
            visibility = View.GONE
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(12), dp(8))
        }
        head.addView(tv("已点歌曲", 16f, TXT, true))
        queueCnt = tv("", 11f, DIM).apply { setPadding(dp(8), 0, 0, 0) }
        val close = tv("✕", 15f, TXT, true).apply {
            gravity = Gravity.CENTER
            background = round(0x0DFFFFFF, 999, LINE, 1)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            isFocusable = true
            setOnClickListener { closeLayers() }
        }
        head.addView(queueCnt)
        head.addView(View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        head.addView(close)
        col.addView(head)

        val sv = VerticalFocusScroll(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(2), dp(10), dp(12))
        }
        sv.addView(list)
        qlist = list
        col.addView(sv)

        val actions = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
        }
        actions.addView(actionButton("清空队列", 0xFFFF8FB8.toInt()) {
            val waiting = queue.filter { it.status != "playing" }
            if (waiting.isEmpty()) {
                toast("队列已经是空的")
            } else {
                waiting.forEach { api.queueDel(it.queueId) }
                toast("已清空待唱队列")
            }
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        actions.addView(actionButton("随机来一首", TXT) {
            if (songs.isEmpty()) {
                api.fetchSongs { list ->
                    songs = list
                    renderChips(); renderPicker()
                }
                toast("曲库还没加载，稍后再点")
            } else {
                val pick = songs.random()
                api.enqueueSong(pick.id, "随机", cb = { ok, _ ->
                    if (ok) toast("已点《${pick.title}》") else toast("点歌失败")
                })
            }
        }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(8) })
        col.addView(actions)
        pane.addView(col)
        return pane
    }

    private fun actionButton(text: String, color: Int, onClick: () -> Unit): TextView = tv(text, 12.5f, color, true).apply {
        gravity = Gravity.CENTER
        background = round(0x0FFFFFFF, 10, LINE, 1)
        isFocusable = true
        onFocusChangeListener = object : android.view.View.OnFocusChangeListener {
            override fun onFocusChange(v: View?, hasFocus: Boolean) {
                val has = hasFocus
                background = round(if (has) 0x3336D9F7 else 0x0FFFFFFF, 10, if (has) CYAN else LINE, 1)
            }
        }
        setOnClickListener { onClick() }
    }

    private fun buildDock(): LinearLayout {
        val dockRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        }
        // 左：三个同款色块入口（点歌 / 收藏 / 已点），成一组
        val tabsBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tabSing = dockTab("🎤 点歌", 0xFF0F7F5E.toInt(), "sing")
        tabFav = dockTab("❤ 收藏", 0xFF6C3A95.toInt(), "fav")
        tabsBox.addView(tabSing)
        tabsBox.addView(tabFav)

        val qWrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)).apply { marginEnd = dp(8) }
            background = round(0xFF9A5A1E.toInt(), 12)
            isFocusable = true
            setOnFocusChangeListener { _, has ->
                background = round(0xFF9A5A1E.toInt(), 12, if (has) 0xD9FFFFFF.toInt() else 0, if (has) 2 else 0)
            }
            setOnClickListener { onTab("queue") }
        }
        qWrap.addView(tv("🎵 已点", 13f, TXT, true))
        qBadge = tv("0", 10f, AColor.WHITE, true).apply {
            gravity = Gravity.CENTER
            minWidth = dp(18)
            setPadding(dp(5), 0, dp(5), 0)
            background = round(0x52000000, 9)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(18)).apply { marginStart = dp(6) }
        }
        qWrap.addView(qBadge)
        tabQueue = qWrap
        tabsBox.addView(qWrap)
        tabSing?.let { attachIdle(it) }
        tabFav?.let { attachIdle(it) }
        attachIdle(qWrap)
        dockRow.addView(tabsBox)

        dockRow.addView(View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })

        // 右：播放控制玻璃条
        val ops = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = round(0xCC0A0C18.toInt(), 12, LINE, 1)
        }
        btnPlay = opButton("⏸ 暂停", true) { togglePlay() }
        btnVoice = opButton("🎤 原唱", false) { toggleVoice() }
        btnKey = opButton("调 C", false) { cycleKey() }
        // 顺序：暂停 / 原唱 / 重唱 / 切歌 / 调
        ops.addView(btnPlay)
        ops.addView(btnVoice)
        ops.addView(opButton("↺ 重唱", false) { repeatSong() })
        ops.addView(opButton("⏭ 切歌", false) { nextSong() })
        ops.addView(btnKey)
        for (i in 0 until ops.childCount) attachIdle(ops.getChildAt(i))
        dockRow.addView(ops)
        return dockRow
    }

    private fun attachIdle(v: View): View {
        v.setOnKeyListener { _, _, ev -> if (ev.action == KeyEvent.ACTION_DOWN) kickIdle(); false }
        return v
    }

    private fun dockTab(text: String, color: Int, tabKey: String): TextView = tv(text, 13f, TXT, true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(14), 0, dp(12), 0)
        minWidth = dp(92)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)).apply { marginEnd = dp(8) }
        background = round(color, 12)
        isFocusable = true
        onFocusChangeListener = object : android.view.View.OnFocusChangeListener {
            override fun onFocusChange(v: View?, hasFocus: Boolean) {
                val has = hasFocus
                background = round(color, 12, if (has) 0xD9FFFFFF.toInt() else 0, if (has) 2 else 0)
            }
        }
        setOnClickListener { onTab(tabKey) }
    }

    private fun opButton(text: String, primary: Boolean, onClick: () -> Unit): TextView = tv(text, 12.5f, if (primary) 0xFF08202B.toInt() else TXT, true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(10), 0, dp(10), 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply { marginStart = dp(3); marginEnd = dp(3) }
        background = if (primary) round(CYAN, 8, 0x40FFFFFF, 1) else round(0x00000000, 8)
        isFocusable = true
        val base = if (primary) CYAN else 0x00000000
        onFocusChangeListener = object : android.view.View.OnFocusChangeListener {
            override fun onFocusChange(v: View?, hasFocus: Boolean) {
                val has = hasFocus
                background = if (primary) round(CYAN, 8, if (has) CYAN else 0x40FFFFFF, 1)
                else round(if (has) 0x8036D9F7.toInt() else 0x00000000, 8, if (has) CYAN else 0, if (has) 2 else 0)
            }
        }
        setOnClickListener { onClick() }
    }

    // ---------- 播放 ----------
    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val httpFactory = OkHttpDataSource.Factory(api.mediaClient).setUserAgent("KtvPlayer/1.0")
        defaultFactory = DefaultDataSource.Factory(ctx, httpFactory)
        val ts = DefaultTrackSelector(ctx)
        trackSelector = ts
        val renderersFactory = DefaultRenderersFactory(ctx).setEnableDecoderFallback(true)
        val exo = ExoPlayer.Builder(ctx, renderersFactory)
            .setTrackSelector(ts)
            .build()
        exo.setHandleAudioBecomingNoisy(true)
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && playingId.isNotEmpty()) {
                    // 播完自动切下一首（与 web/tv 一致）
                    api.queueNext()
                }
                if (state == Player.STATE_READY && playingId.isNotEmpty()) retryCount = 0
                updatePlayButtons()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePlayButtons()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (playingId.isNotEmpty() && retryCount < 3) {
                    retryCount++
                    main.postDelayed({ if (playingId.isNotEmpty()) prepareCurrent() }, 1200)
                } else {
                    toast("播放失败：" + (error.message ?: error.errorCodeName))
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                renderTrackChip()
            }
        })
        player = exo
        playerView?.player = exo
        return exo
    }

    private fun prepareCurrent() {
        val exo = ensurePlayer()
        val url = Prefs.getKtvServer(ctx) + "/hls/$playingId/master.m3u8"
        val item = MediaItem.Builder()
            .setUri(Uri.parse(url))
            .setMediaId(playingId)
            .build()
        val source = HlsMediaSource.Factory(defaultFactory!!)
            .setAllowChunklessPreparation(true)
            .createMediaSource(item)
        exo.setMediaSource(source)
        exo.prepare()
        exo.playWhenReady = true
        applyVoiceTrack()
        renderTrackChip()
        api.sendState(false, voice)
    }

    /** 选原唱/伴唱音轨：HLS master 里两条 AUDIO 是同一个音轨组的前两轨（0=原唱,1=伴唱）。 */
    private fun applyVoiceTrack() {
        val exo = player ?: return
        try {
            // 同组多音轨（每条 master 的 AUDIO 在 AdaptiveTrackSelection 里是一个 group 的多条 track）
            val group = exo.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.length >= 2 }
            if (group != null) {
                val idx = if (voice == "original") 0 else 1
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                    .setOverrideForType(
                        com.google.android.exoplayer2.trackselection.TrackSelectionOverride(
                            group.mediaTrackGroup, idx
                        )
                    )
                    .build()
                return
            }
            // 还没解析出来：下次 onTracksChanged 再试一次
            if (exo.currentTracks.isEmpty) {
                main.postDelayed({ if (playingId.isNotEmpty()) applyVoiceTrack() }, 300)
            }
        } catch (_: Throwable) {
        }
    }

    private fun renderTrackChip() {
        val multi = playingTracks >= 2
        val text = when {
            playingId.isEmpty() -> "音轨 —"
            !multi -> "音轨 单轨"
            voice == "original" -> "音轨 原唱"
            else -> "音轨 伴唱"
        }
        trackChip?.text = text
        val col = when {
            !multi -> GOLD
            voice == "original" -> GREEN
            else -> PINK
        }
        val bg = when {
            !multi -> 0x29FFD35C
            voice == "original" -> 0x243DDC97
            else -> 0x24FF4F9B
        }
        val st = when {
            !multi -> 0x66FFD35C
            voice == "original" -> 0x733DDC97
            else -> 0x80FF4F9B.toInt()
        }
        trackChip?.setTextColor(col)
        trackChip?.background = round(bg, 8, st, 1)
    }

    private fun onQueueChanged(list: List<KtvQueueItem>) {
        queue = list
        val playing = list.firstOrNull { it.status == "playing" }
        if (playing != null) {
            idleOverlay?.visibility = View.GONE
            if (playing.songId != playingId || playing.queueId != playingQueueId) {
                playingId = playing.songId
                playingQueueId = playing.queueId
                playingTitle = playing.title
                playingArtist = playing.artist
                playingTracks = songs.firstOrNull { it.id == playing.songId }?.tracks ?: 2
                voice = "original"
                keyShift = 0
                retryCount = 0
                renderNow()
                prepareCurrent()
            }
        } else if (playingId.isNotEmpty()) {
            playingId = ""
            playingQueueId = ""
            playingTitle = ""
            playingArtist = ""
            try { player?.stop() } catch (_: Throwable) {}
            idleOverlay?.visibility = View.VISIBLE
            renderNow()
        }
        renderQueue()
        renderBadge()
        renderPicker()
    }

    // ---------- 控制 ----------
    private fun togglePlay() {
        val p = player
        if (playingId.isEmpty() || p == null) { toast("先点一首歌"); return }
        if (p.isPlaying) p.pause() else p.play()
        updatePlayButtons()
        api.sendState(!p.isPlaying, voice)
    }

    private fun repeatSong() {
        val p = player
        if (playingId.isEmpty() || p == null) { toast("先点一首歌"); return }
        p.seekTo(0)
        p.playWhenReady = true
        toast("重唱")
        api.sendState(false, voice)
    }

    private fun nextSong() {
        if (playingId.isEmpty()) { toast("先点一首歌"); return }
        toast("已切歌 → 下一首")
        api.queueNext()
    }

    private fun toggleVoice() {
        if (playingId.isEmpty()) { toast("先点一首歌"); return }
        if (playingTracks < 2) { toast("这首歌是单音轨，切伴唱无效"); return }
        voice = if (voice == "original") "accompaniment" else "original"
        applyVoiceTrack()
        api.switchVoice(playingId, voice)
        renderNow()
        api.sendState(!(player?.isPlaying ?: false), voice)
        toast(if (voice == "original") "原唱" else "伴唱模式")
    }

    private fun cycleKey() {
        if (playingId.isEmpty()) { toast("先点一首歌"); return }
        keyShift = if (keyShift >= 6) -6 else keyShift + 1
        val k = keyShift
        renderNow()
        toast("调性 ${keyName(k)}（播放器暂不支持硬件变调）")
    }

    private fun updatePlayButtons() {
        val paused = !(player?.isPlaying ?: false)
        btnPlay?.text = if (playingId.isEmpty()) "⏸ 暂停" else if (paused) "▶ 继续" else "⏸ 暂停"
    }

    // ---------- 面板 ----------
    private fun onTab(which: String) {
        if ((layer == "picker" && tab == which) || (layer == "queue" && which == "queue")) {
            closeLayers()
            return
        }
        if (which == "queue") {
            tab = "queue"
            renderQueue()
            openLayer("queue")
            return
        }
        tab = which
        cat = "全部"
        kw = ""
        searchEdit?.setText("")
        renderChips()
        renderPicker()
        openLayer("picker")
    }

    private fun openLayer(which: String) {
        layer = which
        picker?.visibility = if (which == "picker") View.VISIBLE else View.GONE
        queuePane?.visibility = if (which == "queue") View.VISIBLE else View.GONE
        restyleTabs()
        renderNow()
        if (which == "picker") {
            (plist?.getChildAt(0) ?: searchEdit)?.requestFocus()
        } else if (which == "queue") {
            (qlist?.getChildAt(0) ?: tabQueue)?.requestFocus()
        }
        kickIdle()
    }

    private fun closeLayers() {
        layer = "none"
        picker?.visibility = View.GONE
        queuePane?.visibility = View.GONE
        restyleTabs()
        renderNow()
        focusDefault()
        kickIdle()
    }

    private fun restyleTabs() {
        val singOn = layer == "picker" && tab == "sing"
        val favOn = layer == "picker" && tab == "fav"
        val qOn = layer == "queue"
        tabSing?.background = round(0xFF0F7F5E.toInt(), 12, if (singOn) 0xD9FFFFFF.toInt() else 0, if (singOn) 2 else 0)
        tabFav?.background = round(0xFF6C3A95.toInt(), 12, if (favOn) 0xD9FFFFFF.toInt() else 0, if (favOn) 2 else 0)
        tabQueue?.background = round(0xFF9A5A1E.toInt(), 12, if (qOn) 0xD9FFFFFF.toInt() else 0, if (qOn) 2 else 0)
    }

    private fun renderChips() {
        val row = chipsRow ?: return
        row.removeAllViews()
        row.visibility = if (tab == "sing") View.VISIBLE else View.GONE
        if (tab != "sing") return
        val cats = linkedSetOf("全部")
        songs.map { it.cat }.filter { it.isNotEmpty() }.forEach { cats.add(it) }
        for (c in cats) {
            val on = c == cat
            row.addView(tv(c, 12f, if (on) 0xFF08202B.toInt() else DIM, on).apply {
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = round(if (on) CYAN else 0x0DFFFFFF, 999, if (on) 0 else LINE, 1)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
                isFocusable = true
                setOnClickListener {
                    cat = c
                    renderChips(); renderPicker()
                }
            })
        }
    }

    private fun visibleSongs(): List<KtvSong> {
        val k = kw.trim().lowercase()
        return songs.filter { s ->
            val textOk = k.isEmpty() || s.title.lowercase().contains(k) || s.artist.lowercase().contains(k)
            val catOk = tab != "sing" || cat == "全部" || s.cat == cat
            val favOk = tab != "fav" || s.id in favIds
            textOk && catOk && favOk
        }
    }

    private fun renderPicker() {
        val list = visibleSongs()
        pickerTitle?.text = if (tab == "fav") "收藏" else "点歌"
        pickerCnt?.text = if (songs.isEmpty()) "" else "${list.size} 首"
        val box = plist ?: return
        box.removeAllViews()
        if (list.isEmpty()) {
            box.addView(tv(if (songs.isEmpty()) "正在加载曲库…" else "没有匹配的歌曲，换个关键词试试", 13f, MUTE).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(30), dp(10), dp(30))
            })
            return
        }
        val inQueue = queue.map { it.songId }.toSet()
        for (s in list) box.addView(pickerRow(s, s.id in inQueue || playingId == s.id))
    }

    private fun pickerRow(s: KtvSong, queued: Boolean): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = round(0xAA1A1D33.toInt(), 12, LINE, 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
            isFocusable = true
            onFocusChangeListener = object : android.view.View.OnFocusChangeListener {
            override fun onFocusChange(v: View?, hasFocus: Boolean) {
                val has = hasFocus
                background = round(if (has) 0x3336D9F7 else 0xAA1A1D33.toInt(), 12, if (has) 0x8C36D9F7.toInt() else LINE, 1)
            }
        }
        }
        // 封面
        row.addView(tv(s.title.take(1), 18f, 0x99FFFFFF.toInt(), true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF2B3A67.toInt(), 0xFF12152B.toInt())
            ).apply { cornerRadius = dp(10).toFloat() }
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        })
        // 文字
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(tv(s.title, 13.5f, TXT, true).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        val multi = s.tracks >= 2
        titleRow.addView(tv(if (multi) "双轨" else "单轨", 10f, if (multi) GREEN else GOLD, true).apply {
            setPadding(dp(6), dp(1), dp(6), dp(1))
            background = round(if (multi) 0x333DDC97 else 0x29FFD35C, 6, if (multi) 0x733DDC97 else 0x66FFD35C, 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) }
        })
        col.addView(titleRow)
        col.addView(tv(s.artist + (if (playingId == s.id) " · 正在播放" else ""), 11f, DIM).apply { setPadding(0, dp(2), 0, 0) })
        row.addView(col)

        // 收藏
        val favOn = s.id in favIds
        row.addView(tv(if (favOn) "♥" else "♡", 16f, if (favOn) PINK else DIM, true).apply {
            gravity = Gravity.CENTER
            background = round(if (favOn) 0x24FF4F9B else 0x0DFFFFFF, 9, if (favOn) 0x80FF4F9B.toInt() else LINE, 1)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(6) }
            isFocusable = true
            setOnClickListener { toggleFav(s.id) }
        })
        // 手动缓存：缓存中… / 已存（只读）/ 缓存
        val saved = s.id in cachedIds
        val busy = s.id in saving
        row.addView(tv(when { busy -> "缓存中…"; saved -> "已存"; else -> "缓存" }, 12f, if (saved || busy) CYAN else DIM, true).apply {
            gravity = Gravity.CENTER
            background = round(if (saved) 0x2436D9F7 else 0x0DFFFFFF, 9, if (saved || busy) 0x7336D9F7 else LINE, 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply { marginEnd = dp(6); minimumWidth = dp(54) }
            isFocusable = true
            setOnClickListener { saveSong(s.id) }
        })
        // 点歌（整行点了就是点歌；右侧按钮只是看得见的入口）
        row.addView(tv(if (queued) "✓ 已点" else "＋ 点歌", 12f, if (queued) GREEN else TXT, true).apply {
            gravity = Gravity.CENTER
            background = round(if (queued) 0x243DDC97 else 0x1FFFFFFF, 10, if (queued) 0x663DDC97 else LINE, 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply { minimumWidth = dp(62) }
            isFocusable = true
            setOnClickListener {
                if (queued || playingId == s.id) toast("已在队列中") else addSong(s)
            }
        })
        row.setOnClickListener {
            if (queued || playingId == s.id) toast("已在队列中") else addSong(s)
        }
        attachIdle(row)
        for (i in 0 until row.childCount) attachIdle(row.getChildAt(i))
        return row
    }

    private fun addSong(s: KtvSong) {
        if (playingId == s.id) { toast("《${s.title}》正在播放中"); return }
        if (queue.any { it.songId == s.id }) { toast("《${s.title}》已经在队列里了"); return }
        api.enqueueSong(s.id, "电视端", cb = { ok, _ ->
            if (ok) toast("已点《${s.title}》") else toast("点歌失败")
        })
    }

    private fun toggleFav(songId: String) {
        val on = Prefs.toggleKtvFav(ctx, songId)
        favIds = Prefs.getKtvFav(ctx)
        val t = songs.firstOrNull { it.id == songId }?.title.orEmpty()
        toast((if (on) "已收藏" else "已取消收藏") + "《$t》")
        renderPicker()
    }

    /** 手动缓存：点一下才变成「已存」（先本地标记，真实离线缓存后续接缓存层）。 */
    private fun saveSong(songId: String) {
        if (songId in cachedIds || songId in saving) return
        saving.add(songId)
        renderPicker()
        main.postDelayed({
            saving.remove(songId)
            Prefs.addKtvCached(ctx, songId)
            cachedIds = Prefs.getKtvCached(ctx)
            val t = songs.firstOrNull { it.id == songId }?.title.orEmpty()
            toast("《$t》已缓存到本地")
            renderPicker()
        }, 900)
    }

    private fun renderQueue() {
        val list = qlist ?: return
        queueCnt?.text = if (queue.isEmpty()) "" else "${queue.size} 首"
        list.removeAllViews()
        if (queue.isEmpty()) {
            list.addView(tv("还没有待唱歌曲", 13f, MUTE).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(30), dp(10), dp(4))
            })
            list.addView(tv("点底部「点歌」去选歌", 13f, MUTE).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(0), dp(10), dp(30))
            })
            return
        }
        queue.forEachIndexed { i, q ->
            val playing = q.status == "playing"
            val item = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = round(if (playing) 0x1236D9F7 else 0xAA1A1D33.toInt(), 12, if (playing) 0x7336D9F7 else LINE, 1)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
                isFocusable = true
            }
            item.addView(tv(if (playing) "▶" else "${i + 1}", 12f, MUTE, true))
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), 0, dp(6), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(tv(q.title, 13f, TXT, true))
            col.addView(tv(q.artist + " · " + (if (playing) "播放中" else q.nickname.ifEmpty { "匿名" }), 11f, DIM))
            item.addView(col)
            if (!playing) {
                item.addView(tv("↑", 12f, DIM, true).apply {
                    gravity = Gravity.CENTER
                    background = round(0x0DFFFFFF, 8, LINE, 1)
                    layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(6) }
                    isFocusable = true
                    setOnClickListener { api.queueTop(q.queueId) }
                })
                item.addView(tv("✕", 12f, DIM, true).apply {
                    gravity = Gravity.CENTER
                    background = round(0x0DFFFFFF, 8, LINE, 1)
                    layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                    isFocusable = true
                    setOnClickListener { api.queueDel(q.queueId) }
                })
            }
            attachIdle(item)
            for (c in 0 until item.childCount) attachIdle(item.getChildAt(c))
            list.addView(item)
        }
    }

    private fun renderNextChip() {
        val waiting = queue.firstOrNull { it.status == "waiting" }
        val n = queue.count { it.status == "waiting" }
        nextChip?.text = if (waiting != null) {
            val more = if (n > 1) " +${n - 1}" else ""
            "下一曲 ${waiting.title}${if (waiting.artist.isNotEmpty()) " · " + waiting.artist else ""}$more"
        } else "下一曲 待点歌"
    }

    private fun renderBadge() {
        val n = queue.size
        qBadge?.text = "$n"
        qBadge?.visibility = if (n > 0) View.VISIBLE else View.GONE
        renderNextChip()
    }

    private fun renderNow() {
        nowTitle?.text = if (playingId.isEmpty()) "—" else playingTitle
        nowArtist?.text = if (playingId.isEmpty()) "" else playingArtist
        renderTrackChip()
        renderNextChip()
        updatePlayButtons()
        val multi = playingTracks >= 2
        btnVoice?.text = when {
            playingId.isEmpty() || voice == "original" -> "🎤 原唱"
            else -> "🎧 伴唱"
        }
        btnVoice?.setTextColor(
            when {
                playingId.isEmpty() || !multi -> TXT
                voice == "original" -> GREEN
                else -> 0xFFFF8FB8.toInt()
            }
        )
        val kn = keyName(keyShift)
        btnKey?.text = if (keyShift == 0) "调 C" else "调 $kn"
    }

    // ---------- 空闲隐藏 ----------
    private val idleRunnable = Runnable { if (layer == "none") hideUi() }

    private fun kickIdle() {
        main.removeCallbacks(idleRunnable)
        if (layer == "none") main.postDelayed(idleRunnable, IDLE_MS)
    }

    private fun showUi() {
        uiHidden = false
        dock?.animate()?.alpha(1f)?.translationY(0f)?.setDuration(180)?.start()
        topbar?.animate()?.alpha(1f)?.translationY(0f)?.setDuration(180)?.start()
        uiBanner?.visibility = View.GONE
        dock?.visibility = View.VISIBLE
        topbar?.visibility = View.VISIBLE
        kickIdle()
    }

    private fun hideUi() {
        if (layer != "none") { kickIdle(); return }
        uiHidden = true
        dock?.animate()?.alpha(0f)?.translationY(dp(20).toFloat())?.setDuration(260)?.start()
        topbar?.animate()?.alpha(0f)?.translationY(-dp(8).toFloat())?.setDuration(260)?.start()
        uiBanner?.visibility = View.VISIBLE
        // 把焦点收回根视图，避免焦点在不可见控件上
        rootView?.requestFocus()
    }

    // ---------- 根视图按键：隐藏时唤回 / 返回键 ----------
    private fun onRootKey(keyCode: Int, event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (layer != "none") { closeLayers(); return true }
            if (!uiHidden) { hideUi(); return true }
            return false
        }
        if (uiHidden) {
            // 隐藏状态下任意方向键/OK 唤回（先回到界面，再按一次才会移动焦点）
            if (keyCode in intArrayOf(
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_MENU
                )
            ) {
                showUi()
                (tabSing ?: tabQueue)?.requestFocus()
                return true
            }
        }
        // 菜单键（部分 TV 遥控器有）：隐藏时唤回，显示时收起
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (uiHidden) {
                showUi()
                (tabSing ?: tabQueue)?.requestFocus()
            } else {
                hideUi()
            }
            return true
        }
        return false
    }

    /** 任意按键/触摸都算活动：刷新空闲计时。 */
    fun onUserActivity() {
        if (uiHidden) showUi() else kickIdle()
    }

    // ---------- 生命周期 ----------
    fun onResume() {
        currentVisible = true
        kickIdle()
        main.removeCallbacks(tickRunnable)
        main.post(tickRunnable)
        main.post { if (connUp) api.fetchQueue() else reconnect() }
    }

    fun onPause() {
        currentVisible = false
        // 切到别的 tab：KTV 不在前台，别让方向键继续被它吃掉
        (ctx as? com.pelico.screenofftimer.MainActivity)?.let { act -> if (act.hookKtv === hook) act.hookKtv = null }
        main.removeCallbacks(idleRunnable)
        main.removeCallbacks(tickRunnable)
    }

    fun onDestroy() {
        main.removeCallbacks(idleRunnable)
        main.removeCallbacks(tickRunnable)
        api.disconnectWs()
        try { player?.release() } catch (_: Throwable) {}
        player = null
    }

    // ---------- 连接服务 ----------
    private var connUp: Boolean = false

    fun reconnect() {
        reconnectBtn?.visibility = View.GONE
        connUp = false
        netChip?.text = "连接中…"
        netChip?.setTextColor(DIM)
        api.onConn = { ok ->
            connUp = ok
            netChip?.text = if (ok) "在线" else "离线"
            netChip?.setTextColor(if (ok) GREEN else GOLD)
            (netDot?.background as? GradientDrawable)?.setColor(if (ok) GREEN else MUTE)
            reconnectBtn?.visibility = if (ok) View.GONE else View.VISIBLE
        }
        api.onQueue = { list -> onQueueChanged(list) }
        api.onControl = { action, msg -> onRemote(action, msg) }
        api.onEffect = { effect, nick -> toast("🎉 $nick · $effect") }
        api.fetchSongs { list ->
            songs = list
            renderChips(); renderPicker()
            // 曲库回来后重算「在播歌曲」的轨数
            queue.firstOrNull { it.status == "playing" }?.let { p ->
                if (p.songId == playingId) { playingTracks = songs.firstOrNull { it.id == playingId }?.tracks ?: playingTracks; renderNow() }
            }
        }
        api.fetchQueue { list -> onQueueChanged(list) }
        api.connect()
    }

    private fun onRemote(action: String, msg: JSONObject) {
        when (action) {
            "play_pause" -> togglePlay()
            "voice" -> toggleVoice()
            "repeat" -> repeatSong()
            "next" -> api.queueNext()
        }
    }

}

/**
 * 纵向列表滚动容器：焦点移出可视区（方向键上下）时自动滚到能看见的位置。
 * TV/遥控器场景下，普通 ScrollView 不会跟着焦点滚动。
 */
class VerticalFocusScroll(ctx: Context) : ScrollView(ctx) {
    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        if (focused == null) return
        val rect = Rect()
        focused.getDrawingRect(rect)
        offsetDescendantRectToMyCoords(focused, rect)
        // rect 现在相对本 ScrollView 的内容坐标
        val viewTop = scrollY
        val viewBottom = scrollY + height
        val pad = dp(48)
        if (rect.top < viewTop + pad) {
            smoothScrollTo(0, (rect.top - pad).coerceAtLeast(0))
        } else if (rect.bottom > viewBottom - pad) {
            smoothScrollTo(0, (rect.bottom - height + pad).coerceAtLeast(0))
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
