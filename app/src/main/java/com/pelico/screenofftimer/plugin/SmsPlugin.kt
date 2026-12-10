package com.pelico.screenofftimer.plugin

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.pelico.screenofftimer.Prefs
import com.pelico.screenofftimer.R
import com.pelico.screenofftimer.core.DebugLog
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

    private var activity: Activity? = null
    private lateinit var etWebhook: EditText
    private lateinit var etSecret: EditText
    private lateinit var etFilterNum: EditText
    private lateinit var etFilterKw: EditText
    private lateinit var swEnable: Switch
    private lateinit var tvStatus: TextView
    private var suppressSwitch = false

    override fun createView(context: Context): View {
        activity = context as? Activity
        val (scroll, box) = Ui.scrollable(context)
        box.addView(Ui.title(context, "短信转发"))
        box.addView(Ui.subtitle(context, "收到短信实时推送到钉钉群机器人"))

        // 状态卡
        val cardStatus = Ui.card(context)
        tvStatus = Ui.body(context, "")
        cardStatus.addView(tvStatus)
        box.addView(cardStatus)

        swEnable = Switch(context).apply {
            text = "启用短信转发"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 4); bottomMargin = Ui.dp(context, 8) }
        }
        box.addView(swEnable)
        swEnable.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitch) return@setOnCheckedChangeListener
            onToggle(checked)
        }

        // 配置卡
        val cardConfig = Ui.card(context)
        cardConfig.addView(Ui.section(context, "Webhook 地址"))
        etWebhook = EditText(context).apply {
            hint = "https://oapi.dingtalk.com/robot/send?access_token=..."
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            setSingleLine(false)
            minLines = 2
            background = context.getDrawable(R.drawable.bg_input)
            setPadding(Ui.dp(context, 12), Ui.dp(context, 10), Ui.dp(context, 12), Ui.dp(context, 10))
            // 默认密文显示，防止旁人窥屏泄露 webhook
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        cardConfig.addView(etWebhook)

        cardConfig.addView(Ui.section(context, "加签密钥（机器人选了「加签」才填）"))
        etSecret = EditText(context).apply {
            hint = "SEC 开头的密钥，未加签可留空"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            setSingleLine(false)
            minLines = 1
            background = context.getDrawable(R.drawable.bg_input)
            setPadding(Ui.dp(context, 12), Ui.dp(context, 10), Ui.dp(context, 12), Ui.dp(context, 10))
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        cardConfig.addView(etSecret)

        // 明文/密文切换
        var showPlain = false
        val btnReveal = Ui.btn(context, "👁 显示明文")
        btnReveal.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, 8) }
        btnReveal.setOnClickListener {
            showPlain = !showPlain
            val tm = if (showPlain) HideReturnsTransformationMethod.getInstance()
            else PasswordTransformationMethod.getInstance()
            etWebhook.transformationMethod = tm
            etSecret.transformationMethod = tm
            btnReveal.text = if (showPlain) "🙈 隐藏为密文" else "👁 显示明文"
        }
        cardConfig.addView(btnReveal)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 10) }
        }
        val btnSave = Ui.btn(context, "保存配置")
        val btnTest = Ui.btn(context, "发送测试")
        listOf(btnSave to View.OnClickListener { saveConfig() },
            btnTest to View.OnClickListener { sendTest() }).forEach { (btn, l) ->
            btn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(context, 3); marginEnd = Ui.dp(context, 3)
            }
            btn.setOnClickListener(l)
            btnRow.addView(btn)
        }
        cardConfig.addView(btnRow)

        // 过滤规则卡
        cardConfig.addView(Ui.section(context, "转发过滤（可选）"))
        cardConfig.addView(Ui.body(context,
            "两个条件都留空 = 全部转发；任一填写即生效；都填 = 必须同时满足。保存配置后生效。"))
        cardConfig.addView(Ui.subtitle(context, "号码白名单（支持换行/逗号分隔多个）"))
        etFilterNum = EditText(context).apply {
            hint = "如：10086\n13800138000\n留空 = 不限号码"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            setSingleLine(false)
            minLines = 2
            background = context.getDrawable(R.drawable.bg_input)
            setPadding(Ui.dp(context, 12), Ui.dp(context, 10), Ui.dp(context, 12), Ui.dp(context, 10))
        }
        cardConfig.addView(etFilterNum)
        cardConfig.addView(Ui.subtitle(context, "内容关键词（包含任一即转发）"))
        etFilterKw = EditText(context).apply {
            hint = "如：验证码, 余额\n留空 = 不限内容"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            setSingleLine(false)
            minLines = 2
            background = context.getDrawable(R.drawable.bg_input)
            setPadding(Ui.dp(context, 12), Ui.dp(context, 10), Ui.dp(context, 12), Ui.dp(context, 10))
        }
        cardConfig.addView(etFilterKw)
        box.addView(cardConfig)

        // 保活引导卡
        val cardKeep = Ui.card(context)
        cardKeep.addView(Ui.section(context, "实时性保障"))
        cardKeep.addView(Ui.body(context, "Doze 省电模式下网络会被限制，转发可能延迟。建议开启「忽略电池优化」；短信接收本身靠系统广播唤醒，无需额外常驻。"))
        val btnBattery = Ui.btn(context, "申请忽略电池优化")
        btnBattery.setOnClickListener {
            val ctx = activity ?: return@setOnClickListener
            KeepAlive.guide(ctx, KeepAlive.Item("忽略电池优化", "", true, true))
        }
        cardKeep.addView(btnBattery)
        val btnAutoStart = Ui.btn(context, "厂商自启动管理")
        btnAutoStart.setOnClickListener {
            val ctx = activity ?: return@setOnClickListener
            KeepAlive.guide(ctx, KeepAlive.Item("厂商自启动 / 后台运行", "", false, true))
        }
        cardKeep.addView(btnAutoStart)
        box.addView(cardKeep)

        // 使用说明
        val cardHelp = Ui.card(context)
        cardHelp.addView(Ui.section(context, "配置步骤"))
        cardHelp.addView(Ui.body(context,
            "1. 钉钉群里右上角「群设置 → 机器人 → 添加机器人 → 自定义」。\n" +
            "2. 安全设置勾选「加签」，记下 SEC 开头的密钥（或选「自定义关键词」，消息含该关键词即放行）。\n" +
            "3. 复制 Webhook 地址填入上方，点「发送测试」，群里收到消息即打通。\n" +
            "4. 打开顶部开关启用转发。所有配置只存在本机。"))
        cardHelp.addView(Ui.section(context, "荣耀 / 华为用户注意"))
        cardHelp.addView(Ui.body(context,
            "① 应用启动管理：设为「手动管理」，自启动 / 关联启动 / 后台活动三项全开，否则锁屏后进程会被杀。\n" +
            "② 验证码安全保护：系统信息 app 会拦截通知类短信给第三方应用。到 信息 → 更多 → 设置 → 高级 关闭「验证码安全保护」，否则银行/验证码类短信转发不到。"))
        cardHelp.addView(Ui.section(context, "不要清理后台"))
        cardHelp.addView(Ui.body(context,
            "在最近任务里划掉本应用或「一键清理」会强制停止它，短信将完全收不到转发（系统级限制，任何应用都无法对抗）。\n" +
            "建议：最近任务里下拉本应用卡片选择「锁定」，清理就不会杀它；万一被清理，重新打开一次本应用即自动恢复转发。"))
        box.addView(cardHelp)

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

    private fun onToggle(checked: Boolean) {
        val ctx = activity ?: return
        if (!checked) {
            Prefs.setSmsEnabled(ctx, false)
            DebugLog.i("sms forwarding disabled")
            refreshStatus()
            return
        }
        if (!hasSmsPermission(ctx)) {
            suppressSwitch = true
            swEnable.isChecked = false
            suppressSwitch = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                ctx.requestPermissions(arrayOf(android.Manifest.permission.RECEIVE_SMS), 103)
            }
            Toast.makeText(ctx, "需要短信权限才能接收转发", Toast.LENGTH_SHORT).show()
            return
        }
        if (etWebhook.text.isBlank()) {
            suppressSwitch = true
            swEnable.isChecked = false
            suppressSwitch = false
            Toast.makeText(ctx, "请先填写 Webhook 地址并保存", Toast.LENGTH_SHORT).show()
            return
        }
        saveConfig(silent = true)
        Prefs.setSmsEnabled(ctx, true)
        DebugLog.i("sms forwarding enabled")
        if (!KeepAlive.isIgnoringBatteryOptimizations(ctx)) {
            Toast.makeText(ctx, "建议开启「忽略电池优化」，否则 Doze 下转发可能延迟", Toast.LENGTH_LONG).show()
        }
        refreshStatus()
    }

    private fun saveConfig(silent: Boolean = false) {
        val ctx = activity ?: return
        Prefs.setSmsWebhook(ctx, etWebhook.text.toString())
        Prefs.setSmsSecret(ctx, etSecret.text.toString())
        Prefs.setSmsFilterNumbers(ctx, etFilterNum.text.toString())
        Prefs.setSmsFilterKeywords(ctx, etFilterKw.text.toString())
        DebugLog.i("sms config saved")
        if (!silent) Toast.makeText(ctx, "已保存", Toast.LENGTH_SHORT).show()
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
            val error = DingTalk.send(webhook, etSecret.text.toString(),
                "✅ 短信转发测试消息\n配置成功后，新收到的短信将实时推送到本群。")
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

    private fun refreshStatus() {
        val ctx = activity ?: return
        val perm = hasSmsPermission(ctx)
        val enabled = Prefs.getSmsEnabled(ctx)
        val webhookOk = Prefs.getSmsWebhook(ctx).isNotBlank()
        val battery = KeepAlive.isIgnoringBatteryOptimizations(ctx)
        val backlog = SmsQueue.size(ctx)
        val filterOn = SmsFilter.split(Prefs.getSmsFilterNumbers(ctx)).isNotEmpty() ||
                SmsFilter.split(Prefs.getSmsFilterKeywords(ctx)).isNotEmpty()
        tvStatus.text = listOf(
            "短信权限：${if (perm) "已授权 ✅" else "未授权 ❌"}",
            "Webhook：${if (webhookOk) "已配置 ✅" else "未配置 ❌"}",
            "转发开关：${if (enabled && perm && webhookOk) "已启用 ✅" else if (enabled) "未生效（权限或配置不全）⚠️" else "未启用"}",
            "过滤规则：${if (filterOn) "已设置" else "未设置（转发全部）"}",
            "电池白名单：${if (battery) "已忽略优化 ✅" else "未开启（可选）"}",
            "待补发：${if (backlog > 0) "$backlog 条（网络恢复后自动补发）⚠️" else "无 ✅"}"
        ).joinToString("\n")
    }
}
