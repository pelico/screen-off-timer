package com.pelico.screenofftimer.core

import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.abs

/**
 * 极简横向翻页容器（零依赖，替代 ViewPager）。
 *
 * 每个页位是一个占位 FrameLayout，真正内容由外部按需填充 —— 既做懒加载，
 * 也让插件无需感知翻页机制。只在横向手势明确压过纵向时才拦截，
 * 因此页面里的 ScrollView / EditText 垂直滚动与文字选择都不受影响。
 */
class SwipePager @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val strip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val holders = mutableListOf<FrameLayout>()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private var tracker: VelocityTracker? = null
    private var animator: ValueAnimator? = null

    /** 翻页落定后回调（下标）。拖到一半又弹回不触发。 */
    var onPageChanged: ((Int) -> Unit)? = null

    var currentIndex = 0
        private set

    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f

    init {
        addView(strip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }

    fun setUpPages(count: Int) {
        holders.forEach { strip.removeView(it) }
        holders.clear()
        repeat(count) {
            val holder = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(width, LayoutParams.MATCH_PARENT)
            }
            holders.add(holder)
            strip.addView(holder)
        }
        currentIndex = 0
        post { scrollTo(0, 0) }
    }

    fun pageHolder(index: Int): FrameLayout? = holders.getOrNull(index)

    fun setCurrent(index: Int, animate: Boolean = true) {
        if (index == currentIndex) return
        settle(index, animate)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        holders.forEach { holder ->
            val lp = holder.layoutParams as? LinearLayout.LayoutParams ?: return@forEach
            if (lp.width != w) {
                lp.width = w
                holder.layoutParams = lp
            }
        }
        scrollTo(currentIndex * w, 0)
    }

    private fun stopAnim() {
        animator?.cancel()
        animator = null
    }

    private fun recycleTracker() {
        tracker?.recycle()
        tracker = null
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (width == 0 || holders.size < 2) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                dragging = false
                stopAnim()
                recycleTracker()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!dragging && abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.3f) {
                    val atStart = scrollX <= 0 && dx > 0
                    val atEnd = scrollX >= (holders.size - 1) * width && dx < 0
                    if (!atStart && !atEnd) {
                        dragging = true
                        lastX = ev.x
                        // 从这里接管手势，开始采集速度样本
                        recycleTracker()
                        tracker = VelocityTracker.obtain().apply { addMovement(ev) }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) recycleTracker()
                dragging = false
            }
        }
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (holders.size < 2) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = ev.x
                stopAnim()
                recycleTracker()
                tracker = VelocityTracker.obtain().apply { addMovement(ev) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(ev)
                val delta = lastX - ev.x
                lastX = ev.x
                val max = (holders.size - 1) * width
                scrollTo((scrollX + delta.toInt()).coerceIn(0, max), 0)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                var velocity = 0f
                tracker?.let {
                    it.addMovement(ev)
                    it.computeCurrentVelocity(1000)
                    velocity = it.xVelocity
                }
                recycleTracker()
                val w = width.coerceAtLeast(1)
                val offset = scrollX - currentIndex * w
                val target = when {
                    velocity < -minFling -> currentIndex + 1
                    velocity > minFling -> currentIndex - 1
                    offset > w / 4f -> currentIndex + 1
                    offset < -w / 4f -> currentIndex - 1
                    else -> currentIndex
                }
                settle(target, animate = true)
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    private fun settle(index: Int, animate: Boolean) {
        val target = index.coerceIn(0, (holders.size - 1).coerceAtLeast(0))
        val changed = target != currentIndex
        currentIndex = target
        val x = target * width
        val from = scrollX
        stopAnim()
        if (animate && width > 0 && from != x) {
            animator = ValueAnimator.ofInt(from, x).apply {
                duration = 240
                interpolator = DecelerateInterpolator()
                addUpdateListener { scrollTo(it.animatedValue as Int, 0) }
                start()
            }
        } else {
            scrollTo(x, 0)
        }
        if (changed) onPageChanged?.invoke(target)
    }
}
