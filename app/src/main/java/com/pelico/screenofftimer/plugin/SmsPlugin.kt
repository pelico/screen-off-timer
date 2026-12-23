package com.pelico.screenofftimer.plugin

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.pelico.screenofftimer.Prefs
import com.pelico.screenofftimer.R
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.DeviceMeta
import com.pelico.screenofftimer.core.DingTalk
import com.pelico.screenofftimer.core.KeepAlive
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.SmsFilter
import com.pelico.screenofftimer.core.SmsQueue
import com.pelico.screenofftimer.core.Ui
import kotlin.concurrent.thread

/** 短信转发插件：SMS_RECEIVED 静态广播 + 钉钉群机器人 webhook。 */
class SmsPlugin : Plugin {
    override val id = "sms"
    override val title = "短信转发"
    override val tabTitle = "短信推送"

    private var activity: Activity? = null
    private lateinit var etWebhook: EditText
    private lateinit var etSecret: EditText
    private lateinit var etFilterNum: EditText
    private lateinit var etFilterKw: EditText
    private lateinit var swEnable: Switch
    private lateinit var statusBox: LinearLayout
    private var suppressSwitch = false

    override fun createView(context: Context): View {
        activity = context as? Activity
        val (scroll, box) = Ui.scrollable(context)
        box.addView(Ui.title(context, "短信转发"))

        statusBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 6); bottomMargin = Ui.dp(context, 4) }
        }
        box.addView(statusBox)

        // ── 开关 ──
        swEnable = Ui.toggleRow(
            context, box, "启用转发", "收到短信即时推送到钉钉群",
            checked = Prefs.getSmsEnabled(context), bold = true
        ) { checked ->
            if (!suppressSwitch) onToggle(checked)
        }

        // ── 通道配置 ──
        val cardConfig = Ui.card(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 12); bottomMargin = Ui.dp(context, 10) }
        }
        val cfgHead = Ui.row(context)
        cfgHead.addView(TextView(context).apply {
            text = "钉钉通道"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Ui.INK2)
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        var showPlain = false
        val tvReveal = TextView(context).apply {
            text = "显示明文"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Ui.ACCENT)
            setPadding(Ui.dp(context, 8), Ui.dp(context, 2), 0, Ui.dp(context, 2))
        }
        cfgHead.addView(tvReveal)
        cardConfig.addView(cfgHead)

        etWebhook = Ui.field(context, "Webhook 地址", 2).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            // 默认密文显示，防止旁人窥屏泄露 webhook
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        cardConfig.addView(etWebhook)

        cardConfig.addView(TextView(context).apply {
            text = "加签密钥（机器人选了「加签」才需要）"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Ui.INK3)
            setPadding(0, Ui.dp(context, 10), 0, 0)
        })
        etSecret = Ui.field(context, "SEC 开头，未加签留空", 1).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        cardConfig.addView(etSecret)

        tvReveal.setOnClickListener {
            showPlain = !showPlain
            val tm = if (showPlain) HideReturnsTransformationMethod.getInstance()
            else PasswordTransformationMethod.getInstance()
            etWebhook.transformationMethod = tm
            etSecret.transformationMethod = tm
            tvReveal.text = if (showPlain) "隐藏密钥" else "显示明文"
        }

        val btnRow = Ui.row(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 12) }
        }
        val btnSave = Ui.btn(context, "保存配置").apply {
            layoutParams = LinearLayout.LayoutParams(0, Ui.dp(context, 40), 1f).apply {
                marginEnd = Ui.dp(context, 5)
            }
        }
        val btnTest = Ui.btn(context, "发送测试").apply {
            layoutParams = LinearLayout.LayoutParams(0, Ui.dp(context, 40), 1f).apply {
                marginStart = Ui.dp(context, 5)
            }
        }
        btnSave.setOnClickListener { saveConfig() }
        btnTest.setOnClickListener { sendTest() }
        btnRow.addView(btnSave)
        btnRow.addView(btnTest)
        cardConfig.addView(btnRow)
        box.addView(cardConfig)

        // ── 消息附加信息 ──
        val cardMeta = Ui.card(context)
        cardMeta.addView(TextView(context).apply {
            text = "附加信息"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Ui.INK2)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        cardMeta.addView(Ui.hint(context, "选中项一行附在标题下方，发送时实时读取"))

        fun separator() {
            cardMeta.addView(View(context).apply {
                setBackgroundColor(0x14000000)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(context, 1)
                )
            })
        }

        Ui.toggleRow(
            context, cardMeta, "电池电量", "含是否在充电",
            checked = Prefs.getSmsMetaBattery(context)
        ) { on ->
            Prefs.setSmsMetaBattery(context, on)
            DebugLog.i("sms meta battery=$on")
        }
        separator()
        Ui.toggleRow(
            context, cardMeta, "网络状态", "WiFi / 移动数据 / 离线",
            checked = Prefs.getSmsMetaNetwork(context)
        ) { on ->
            Prefs.setSmsMetaNetwork(context, on)
            DebugLog.i("sms meta network=$on")
        }
        separator()
        Ui.toggleRow(
            context, cardMeta, "屏幕状态", "亮屏 / 息屏",
            checked = Prefs.getSmsMetaScreen(context)
        ) { on ->
            Prefs.setSmsMetaScreen(context, on)
            DebugLog.i("sms meta screen=$on")
        }
        box.addView(cardMeta)

        // ── 过滤 ──
        val cardFilter = Ui.card(context)
        cardFilter.addView(TextView(context).apply {
            text = "转发过滤"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Ui.INK2)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        cardFilter.addView(Ui.hint(context, "留空 = 全部转发；都填 = 需同时满足，保存后生效"))
        etFilterNum = Ui.field(context, "指定号码，换行或逗号分隔", 2)
        cardFilter.addView(etFilterNum)
        etFilterKw = Ui.field(context, "内容关键词，如：验证码, 余额", 2)
        cardFilter.addView(etFilterKw)
        box.addView(cardFilter)

        // ── 实时性 ──
        val cardKeep = Ui.card(context)
        cardKeep.addView(TextView(context).apply {
            text = "实时性保障"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Ui.INK2)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        cardKeep.addView(Ui.hint(context, "系统省电模式会限制后台网络，转发可能延迟"))
        val btnBattery = Ui.btn(context, "电池白名单").apply {
            layoutParams = LinearLayout.LayoutParams(0, Ui.dp(context, 40), 1f).apply {
                topMargin = Ui.dp(context, 8); marginEnd = Ui.dp(context, 5)
            }
        }
        val btnAutoStart = Ui.btn(context, "自启动管理").apply {
            layoutParams = LinearLayout.LayoutParams(0, Ui.dp(context, 40), 1f).apply {
                topMargin = Ui.dp(context, 8); marginStart = Ui.dp(context, 5)
            }
        }
        btnBattery.setOnClickListener {
            val ctx = activity ?: return@setOnClickListener
            KeepAlive.guide(ctx, KeepAlive.Item("忽略电池优化", "", true, true))
        }
        btnAutoStart.setOnClickListener {
            val ctx = activity ?: return@setOnClickListener
            KeepAlive.guide(ctx, KeepAlive.Item("厂商自启动 / 后台运行", "", false, true))
        }
        cardKeep.addView(btnBattery)
        cardKeep.addView(btnAutoStart)
        box.addView(cardKeep)

        // ── 帮助（折叠）──
        Ui.collapsible(context, box, "机器人怎么配") { c ->
            c.addView(Ui.body(context,
                "钉钉群 → 设置 → 机器人 → 添加机器人 → 自定义。\n" +
                        "安全设置选「加签」，把 SEC 密钥一并填进来；也可只选「自定义关键词」，让消息里带上该词。\n" +
                        "复制 Webhook 地址填入上方，点「发送测试」，群里收到即打通。"))
        }
        Ui.collapsible(context, box, "收不到短信怎么办") { c ->
            c.addView(Ui.body(context,
                "① 荣耀 / 华为：应用启动管理设为「手动管理」，自启动、关联启动、后台活动三项全开。\n" +
                        "② 荣耀 / 华为：信息 → 更多 → 设置 → 高级，关闭「验证码安全保护」，否则通知类、验证码类短信不给第三方应用。\n" +
                        "③ 在最近任务里划掉本应用等于强制停止，任何应用都收不到广播；下拉卡片选「锁定」可避免被清理，实在被清就再打开一次。"))
        }

        loadConfig()
        refreshStatus()
        return scroll
    }

    override fun onResume() {
        refreshStatus()
        activity?.let { SmsQueue.drain(it) }
    }

    private fun hasSmsPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(android.Manifest.permission.RECEIVE_SMS) ==
                PackageManager.PERMISSION_GRANTED

    private fun requestSmsPermission() {
        val ctx = activity ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            ctx.requestPermissions(arrayOf(android.Manifest.permission.RECEIVE_SMS), 103)
        }
    }

    private fun onToggle(checked: Boolean) {
        val ctx = activity ?: return
        if (!checked) {
            Prefs.setSmsEnabled(ctx, false)
            DebugLog.i("sms forwarding disabled")
            refreshStatus()
            return
        }
        if (!hasSmsPermission(ctx)) {
            revertSwitch()
            requestSmsPermission()
            Toast.makeText(ctx, "需要短信权限才能接收转发", Toast.LENGTH_SHORT).show()
            return
        }
        if (etWebhook.text.isBlank()) {
            revertSwitch()
            Toast.makeText(ctx, "请先填写 Webhook 地址并保存", Toast.LENGTH_SHORT).show()
            return
        }
        saveConfig(silent = true)
        Prefs.setSmsEnabled(ctx, true)
        DebugLog.i("sms forwarding enabled")
        if (!KeepAlive.isIgnoringBatteryOptimizations(ctx)) {
            Toast.makeText(ctx, "建议开启「电池白名单」，省电模式下转发更快", Toast.LENGTH_LONG).show()
        }
        refreshStatus()
    }

    private fun revertSwitch() {
        suppressSwitch = true
        swEnable.isChecked = false
        suppressSwitch = false
    }

    private fun saveConfig(silent: Boolean = false) {
        val ctx = activity ?: return
        Prefs.setSmsWebhook(ctx, etWebhook.text.toString())
        Prefs.setSmsSecret(ctx, etSecret.text.toString())
        Prefs.setSmsFilterNumbers(ctx, etFilterNum.text.toString())
        Prefs.setSmsFilterKeywords(ctx, etFilterKw.text.toString())
        DebugLog.i("sms config saved")
        if (!silent) {
            Toast.makeText(ctx, "已保存", Toast.LENGTH_SHORT).show()
            refreshStatus()
        }
    }

    private fun sendTest() {
        val ctx = activity ?: return
        saveConfig(silent = true)
        val webhook = etWebhook.text.toString()
        if (webhook.isBlank()) {
            Toast.makeText(ctx, "请先填写 Webhook 地址", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(ctx, "发送中…", Toast.LENGTH_SHORT).show()
        val act = activity
        thread {
            val meta = DeviceMeta.line(ctx)
            val body = buildString {
                append("短信转发测试")
                if (meta.isNotEmpty()) append("\n$meta")
                append("\n\n配置成功后，新收到的短信将实时推送到本群。")
            }
            val error = DingTalk.send(webhook, etSecret.text.toString(), body)
            act?.runOnUiThread {
                if (error == null) {
                    DebugLog.i("sms test sent ok")
                    Toast.makeText(act, "发送成功，检查钉钉群", Toast.LENGTH_SHORT).show()
                } else {
                    DebugLog.e("sms test failed: $error")
                    Toast.makeText(act, "失败：$error", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun loadConfig() {
        val ctx = activity ?: return
        etWebhook.setText(Prefs.getSmsWebhook(ctx))
        etSecret.setText(Prefs.getSmsSecret(ctx))
        etFilterNum.setText(Prefs.getSmsFilterNumbers(ctx))
        etFilterKw.setText(Prefs.getSmsFilterKeywords(ctx))
        suppressSwitch = true
        swEnable.isChecked = Prefs.getSmsEnabled(ctx)
        suppressSwitch = false
    }

    /**
     * 状态区：一句结论 + 最多两条补充。
     * 原来六行「短信权限：已授权 ✅」式清单，只在真出问题时才占版面。
     */
    private fun refreshStatus() {
        val ctx = activity ?: return
        val perm = hasSmsPermission(ctx)
        val enabled = Prefs.getSmsEnabled(ctx)
        val webhookOk = Prefs.getSmsWebhook(ctx).isNotBlank()
        val battery = KeepAlive.isIgnoringBatteryOptimizations(ctx)
        val backlog = SmsQueue.size(ctx)
        val filterOn = SmsFilter.split(Prefs.getSmsFilterNumbers(ctx)).isNotEmpty() ||
                SmsFilter.split(Prefs.getSmsFilterKeywords(ctx)).isNotEmpty()
        val active = enabled && perm && webhookOk

        statusBox.removeAllViews()
        val (head, color) = when {
            active -> "转发中" to Ui.OK
            enabled -> "未生效" to Ui.WARN
            else -> "已关闭" to Ui.OFF
        }
        val actionText: String?
        val actionRun: (() -> Unit)?
        if (enabled && !perm) {
            actionText = "去授权"
            actionRun = { requestSmsPermission() }
        } else if (enabled && !webhookOk) {
            actionText = "去填写"
            actionRun = {
                etWebhook.requestFocus()
                activity?.getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(etWebhook, InputMethodManager.SHOW_IMPLICIT)
            }
        } else {
            actionText = null
            actionRun = null
        }
        statusBox.addView(
            Ui.statusLine(
                context = ctx,
                text = head,
                color = color,
                action = actionText,
                onClick = actionRun
            )
        )
        statusBox.addView(
            Ui.hint(
                ctx,
                when {
                    !enabled -> "打开开关后开始转发，长按开关项可查看说明"
                    !perm -> "缺少短信接收权限"
                    !webhookOk -> "还没填 Webhook 地址"
                    else -> "新短信即时推送 · ${if (filterOn) "按规则过滤" else "全部短信"}"
                }
            )
        )
        if (active && !battery) {
            statusBox.addView(
                Ui.hint(ctx, "未加入电池白名单，省电模式下可能延迟").apply {
                    setTextColor(Ui.WARN)
                    setPadding(0, Ui.dp(ctx, 4), 0, 0)
                }
            )
        }
        if (backlog > 0) {
            statusBox.addView(
                Ui.hint(ctx, "待补发 $backlog 条，联网后自动重试").apply {
                    setTextColor(Ui.WARN)
                    setPadding(0, Ui.dp(ctx, 4), 0, 0)
                }
            )
        }
    }
}
