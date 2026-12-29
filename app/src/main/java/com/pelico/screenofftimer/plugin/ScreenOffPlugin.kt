package com.pelico.screenofftimer.plugin

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.pelico.screenofftimer.Prefs
import com.pelico.screenofftimer.R
import com.pelico.screenofftimer.ScreenOffAdmin
import com.pelico.screenofftimer.TimerService
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.Ui

/** 定时熄屏插件：设为前台服务 + 设备管理器锁屏 + 悬浮窗倒计时。 */
class ScreenOffPlugin : Plugin {
    override val id = "screenoff"
    override val title = "熄屏"
    override val tabTitle = "熄屏"
    override val tabIcon = "⏱"

    private var activity: Activity? = null
    private lateinit var etMinutes: EditText
    private lateinit var statusBox: LinearLayout
    private lateinit var btnStart: Button
    private lateinit var btnCancel: Button

    override fun createView(context: Context): View {
        activity = context as? Activity
        val v = LayoutInflater.from(context).inflate(R.layout.fragment_screenoff, null)
        // 布局里颜色写死为浅色值，深色模式下按映射表整体换肤
        v.setBackgroundColor(Ui.BG)
        val remap = mapOf(
            0xFF1F2733.toInt() to Ui.INK,
            0xFF5C6875.toInt() to Ui.INK2,
            0xFF9AA5B1.toInt() to Ui.INK3,
            0xFF455A64.toInt() to Ui.BTN_TEXT
        )
        fun recolor(view: View) {
            if (view is TextView) remap[view.textColors.defaultColor]?.let { view.setTextColor(it) }
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) recolor(view.getChildAt(i))
            }
        }
        recolor(v)
        // 两张卡片的白底写在 XML 里，深色模式必须换成主题卡底，否则浅字配白底看不清
        v.findViewById<LinearLayout>(R.id.cardDuration).background = Ui.cardBg(context)
        v.findViewById<LinearLayout>(R.id.cardAppearance).background = Ui.cardBg(context)
        etMinutes = v.findViewById(R.id.etMinutes)
        statusBox = v.findViewById(R.id.statusBox)
        btnStart = v.findViewById(R.id.btnStart)
        btnCancel = v.findViewById(R.id.btnCancel)

        val quickButtons = listOf(
            v.findViewById<Button>(R.id.btn15) to 15,
            v.findViewById<Button>(R.id.btn30) to 30,
            v.findViewById<Button>(R.id.btn45) to 45,
            v.findViewById<Button>(R.id.btn60) to 60
        )
        fun refreshQuickSelection() {
            val cur = etMinutes.text.toString().toLongOrNull()
            quickButtons.forEach { (btn, minutes) ->
                val on = cur == minutes.toLong()
                btn.stateListAnimator = null
                if (on) {
                    btn.background = Ui.selectedBg(context)
                    btn.setTextColor(0xFFFFFFFF.toInt())
                } else {
                    btn.background = Ui.btnBg(context)
                    btn.setTextColor(Ui.BTN_TEXT)
                }
            }
        }

        etMinutes.setText(Prefs.getLastMinutes(context).toString())

        quickButtons.forEach { (btn, minutes) ->
            btn.setOnClickListener {
                etMinutes.setText(minutes.toString())
                etMinutes.setSelection(etMinutes.text.length)
                refreshQuickSelection()
            }
        }
        etMinutes.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = refreshQuickSelection()
        })
        refreshQuickSelection()

        btnStart.background = Ui.primaryBg(context)
        btnCancel.background = Ui.btnBg(context)
        btnStart.setOnClickListener { startTimer() }
        btnCancel.setOnClickListener { cancelTimer() }
        setupAppearance(v)

        // 长说明收进折叠块，默认界面只留状态和操作
        val box = v.findViewById<LinearLayout>(R.id.contentBox)
        Ui.collapsible(context, box, "使用说明") { c ->
            c.addView(Ui.body(context,
                "首次使用点状态行右侧的「去开启」，依次激活设备管理器、悬浮窗、通知权限。\n" +
                        "设备需设置锁屏密码或 PIN，否则系统无法锁屏。\n" +
                        "计时期间屏幕保持常亮；悬浮窗单击暂停 / 继续，双击取消。\n" +
                        "下拉控制中心可添加「定时熄屏」磁贴，一键开始或取消。"))
        }
        DebugLog.i("ScreenOffPlugin view created")
        return v
    }

    override fun onResume() {
        val ctx = activity ?: return
        updateStatus()
        val remaining = if (Prefs.isPaused(ctx)) {
            Prefs.getRemaining(ctx)
        } else {
            Prefs.getEndTime(ctx) - System.currentTimeMillis()
        }
        DebugLog.i("screenoff onResume: remaining=$remaining running=${TimerService.isRunning()} paused=${Prefs.isPaused(ctx)}")
        if (remaining > 0L && !TimerService.isRunning()) {
            if (Prefs.isPaused(ctx)) TimerService.resume(ctx)
            else TimerService.start(ctx, Prefs.getEndTime(ctx))
        }
    }

    private fun setupAppearance(v: View) {
        val ctx = activity ?: return
        val sbHue = v.findViewById<SeekBar>(R.id.sbHue)
        val sbAlpha = v.findViewById<SeekBar>(R.id.sbAlpha)
        val sbRadius = v.findViewById<SeekBar>(R.id.sbRadius)
        val tvHue = v.findViewById<TextView>(R.id.tvHueValue)
        val tvAlpha = v.findViewById<TextView>(R.id.tvAlphaValue)
        val tvRadius = v.findViewById<TextView>(R.id.tvRadiusValue)
        val tvPreview = v.findViewById<TextView>(R.id.tvPreview)

        sbHue.progress = Prefs.getBubbleHue(ctx)
        sbAlpha.progress = Prefs.getBubbleAlpha(ctx)
        sbRadius.progress = Prefs.getBubbleRadius(ctx)

        fun refreshLabels() {
            val hue = Prefs.getBubbleHue(ctx)
            tvHue.text = if (hue == 0) "默认黑" else "色相 $hue"
            tvAlpha.text = "${Prefs.getBubbleAlpha(ctx) * 100 / 255}%"
            val r = Prefs.getBubbleRadius(ctx)
            tvRadius.text = if (r == 0) "默认" else "$r"
            tvPreview.background = com.pelico.screenofftimer.BubbleStyle.drawable(ctx, false)
        }

        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                when (seekBar?.id) {
                    R.id.sbHue -> Prefs.setBubbleHue(ctx, progress)
                    R.id.sbAlpha -> Prefs.setBubbleAlpha(ctx, progress)
                    R.id.sbRadius -> Prefs.setBubbleRadius(ctx, progress)
                }
                refreshLabels()
                TimerService.applyFloatingStyle()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }
        sbHue.setOnSeekBarChangeListener(listener)
        sbAlpha.setOnSeekBarChangeListener(listener)
        sbRadius.setOnSeekBarChangeListener(listener)
        refreshLabels()
    }

    private fun hasOverlay(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    private fun isAdminActive(ctx: Context): Boolean {
        val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isAdminActive(ComponentName(ctx, ScreenOffAdmin::class.java))
    }

    private fun hasNotification(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
        } else true

    private fun requestNextPermission() {
        val ctx = activity ?: return
        when {
            !isAdminActive(ctx) -> {
                val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                    putExtra(
                        DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                        ComponentName(ctx, ScreenOffAdmin::class.java)
                    )
                    putExtra(
                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "需要设备管理器权限，才能在倒计时结束时自动熄屏"
                    )
                }
                ctx.startActivity(intent)
            }
            !hasOverlay(ctx) -> ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
            )
            !hasNotification(ctx) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                ctx.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
            }
            else -> Toast.makeText(ctx, "权限已全部就绪", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startTimer() {
        val ctx = activity ?: return
        if (!isAdminActive(ctx)) {
            // 缺设备管理器权限时直接引导，而不是让「开始」按钮死着不响应
            Toast.makeText(ctx, "先授予设备管理器权限才能熄屏", Toast.LENGTH_SHORT).show()
            requestNextPermission()
            return
        }
        val minutes = etMinutes.text.toString().toLongOrNull() ?: 45L
        if (minutes <= 0L) {
            Toast.makeText(ctx, "请输入大于 0 的分钟数", Toast.LENGTH_SHORT).show()
            return
        }
        val endTime = System.currentTimeMillis() + minutes * 60_000L
        Prefs.setLastMinutes(ctx, minutes)
        Prefs.setPaused(ctx, false, 0L)
        Prefs.setEndTime(ctx, endTime)
        TimerService.start(ctx, endTime)
        DebugLog.i("timer started: $minutes min, end=$endTime")
        if (!Settings.canDrawOverlays(ctx)) {
            Toast.makeText(ctx, "悬浮窗权限未开，倒计时只在通知栏显示", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(ctx, "已启动，${minutes} 分钟后熄屏", Toast.LENGTH_SHORT).show()
        }
        updateStatus()
    }

    private fun cancelTimer() {
        val ctx = activity ?: return
        Prefs.clear(ctx)
        TimerService.stop(ctx)
        DebugLog.i("timer cancelled by user")
        Toast.makeText(ctx, "已取消", Toast.LENGTH_SHORT).show()
        updateStatus()
    }

    /**
     * 状态区只有两行：一行结论 + 一行补充。
     * 原先四条「xxx：已授权 ✅」的清单式罗列改成缺什么说什么。
     */
    private fun updateStatus() {
        val ctx = activity ?: return
        val adminOk = isAdminActive(ctx)
        val overlayOk = hasOverlay(ctx)
        val notifOk = hasNotification(ctx)
        val paused = Prefs.isPaused(ctx)
        val remaining = if (paused) Prefs.getRemaining(ctx)
        else Prefs.getEndTime(ctx) - System.currentTimeMillis()
        val running = remaining > 0L

        val missing = buildList {
            if (!adminOk) add("设备管理器")
            if (!overlayOk) add("悬浮窗")
            if (!notifOk) add("通知")
        }

        statusBox.removeAllViews()

        val (head, color) = when {
            running && paused -> "已暂停 · 剩余 ${format(remaining)}" to Ui.WARN
            running -> "运行中 · 剩余 ${format(remaining)}" to Ui.OK
            missing.isNotEmpty() -> "待授权" to Ui.WARN
            else -> "未运行" to Ui.OFF
        }
        statusBox.addView(
            Ui.statusLine(
                context = ctx,
                text = head,
                color = color,
                action = if (missing.isEmpty()) null else "去开启",
                onClick = { requestNextPermission() }
            )
        )
        statusBox.addView(
            Ui.hint(
                ctx,
                when {
                    missing.isNotEmpty() -> "还差 ${missing.joinToString("、")}"
                    running -> "屏幕保持常亮，到点自动熄屏"
                    else -> "权限已就绪，设好时长后开始"
                }
            )
        )

        btnCancel.isEnabled = running
        btnCancel.setTextColor(if (running) Ui.INK2 else Ui.INK3)
        btnStart.text = if (running) "重新计时" else "开始计时"
    }

    private fun format(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        return "%02d:%02d".format(total / 60, total % 60)
    }
}
