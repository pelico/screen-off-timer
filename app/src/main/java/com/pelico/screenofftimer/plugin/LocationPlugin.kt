package com.pelico.screenofftimer.plugin

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.pelico.screenofftimer.LocationService
import com.pelico.screenofftimer.MainActivity
import com.pelico.screenofftimer.Prefs
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.KeepAlive
import com.pelico.screenofftimer.core.LocationQueue
import com.pelico.screenofftimer.core.OsmAndSender
import com.pelico.screenofftimer.core.Plugin
import com.pelico.screenofftimer.core.Ui
import kotlin.concurrent.thread

/** 防丢插件：周期采集位置，经 Traccar OsmAnd HTTP 协议同步，断网落盘补发。 */
class LocationPlugin : Plugin {
    override val id = "location"
    override val title = "防丢"
    override val tabTitle = "防丢"
    override val tabIcon = "📍"

    private var activity: Activity? = null
    private lateinit var etServer: EditText
    private lateinit var etDeviceId: EditText
    private lateinit var etInterval: EditText
    private lateinit var etAccuracy: EditText
    private lateinit var etMinMeters: EditText
    private lateinit var swGps: Switch
    private lateinit var swBattery: Switch
    private lateinit var swBackoff: Switch
    private lateinit var swEnable: Switch
    private lateinit var statusBox: LinearLayout
    private lateinit var queueBox: LinearLayout
    private var suppressSwitch = false

    override fun createView(context: Context): View {
        activity = context as? Activity
        val (scroll, box) = Ui.scrollable(context)
        box.addView(Ui.title(context, "防丢"))

        // ── 状态 + 主开关（合并进一张卡，不再裸露在背景上）──
        val cardTop = Ui.card(context)
        statusBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        cardTop.addView(statusBox)
        swEnable = Ui.toggleRow(
            context, cardTop, "启用防丢", "周期上报位置到地图，随时找回设备",
            checked = Prefs.getLocEnabled(context), bold = true
        ) { checked ->
            if (!suppressSwitch) onToggle(checked)
        }
        box.addView(cardTop)

        // ── 离线队列 ──
        val cardQueue = Ui.card(context)
        cardQueue.addView(Ui.section(context, "离线队列"))
        queueBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        cardQueue.addView(queueBox)
        val qRow = Ui.row(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 8) }
        }
        val btnDrain = Ui.btn(context, "同步积压").apply {
            layoutParams = LinearLayout.LayoutParams(0, Ui.dp(context, 38), 1f).apply { marginEnd = Ui.dp(context, 5) }
        }
        val btnClear = Ui.btn(context, "清空队列").apply {
            layoutParams = LinearLayout.LayoutParams(0, Ui.dp(context, 38), 1f).apply { marginStart = Ui.dp(context, 5) }
        }
        btnDrain.setOnClickListener {
            val ctx = activity ?: return@setOnClickListener
            LocationQueue.drain(ctx) { count, err ->
                refreshStatus()
                when {
                    count > 0 -> toastIfVisible("已同步 $count 条")
                    err != null -> toastIfVisible("同步失败：$err（检查设备 ID）", Toast.LENGTH_LONG)
                    else -> toastIfVisible("没有待同步的记录")
                }
            }
        }
        btnClear.setOnClickListener {
            val ctx = activity ?: return@setOnClickListener
            gatePassword(onOk = {
                LocationQueue.clear(ctx)
                refreshStatus()
                Toast.makeText(ctx, "队列已清空", Toast.LENGTH_SHORT).show()
            })
        }
        qRow.addView(btnDrain)
        qRow.addView(btnClear)
        cardQueue.addView(qRow)
        cardQueue.addView(Ui.hint(context, "断网暂存，联网自动补发；上限 5000 条"))
        box.addView(cardQueue)

        // ── 配置与帮助（合并成一张折叠卡，内部用分隔线分段）──
        Ui.collapsible(context, box, "配置与帮助") { c ->
            c.addView(Ui.section(context, "同步通道"))
            etServer = Ui.labeledField(context, c, "服务器地址", "http://100.100.1.5:5055", 1).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            }
            c.addView(Ui.hint(context, "同步服务地址与端口，通常 5055"))

            etDeviceId = Ui.labeledField(context, c, "设备 ID", "设备唯一 ID，如 demo-phone-001", 1)
            c.addView(Ui.hint(context, "与服务端设备的唯一标识一致"))

            etInterval = Ui.labeledField(context, c, "同步间隔（秒，最小 60）", "如 300", 1).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
            }
            etAccuracy = Ui.labeledField(context, c, "精度上限（米，默认 100）", "如 100", 1).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
            }
            etMinMeters = Ui.labeledField(context, c, "最小移动距离（米，默认 15）", "如 15", 1).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
            }

            swGps = Ui.toggleRow(context, c, "优先 GPS", "更准但更耗电，关闭时优先网络",
                checked = Prefs.getLocUseGps(context)) { on ->
                if (suppressSwitch) return@toggleRow
                gatePassword(onOk = {
                    Prefs.setLocUseGps(context, on)
                    DebugLog.i("loc use gps=$on")
                }, onCancel = { setSwitchSilently(swGps, !on) })
            }
            swBattery = Ui.toggleRow(context, c, "附带电量", "随位置一并同步",
                checked = Prefs.getLocSendBattery(context)) { on ->
                if (suppressSwitch) return@toggleRow
                gatePassword(onOk = {
                    Prefs.setLocSendBattery(context, on)
                    DebugLog.i("loc send battery=$on")
                }, onCancel = { setSwitchSilently(swBattery, !on) })
            }
            swBackoff = Ui.toggleRow(context, c, "静止省电退避", "静止 30 分钟后降到 10 / 30 分钟，移动即恢复",
                checked = Prefs.getLocBackoffEnabled(context)) { on ->
                if (suppressSwitch) return@toggleRow
                gatePassword(onOk = {
                    Prefs.setLocBackoffEnabled(context, on)
                    if (Prefs.getLocEnabled(context) && LocationService.isRunning()) LocationService.start(context)
                    DebugLog.i("loc backoff enabled=$on")
                }, onCancel = { setSwitchSilently(swBackoff, !on) })
            }

            val btnRow = Ui.row(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Ui.dp(context, 12) }
            }
            val btnSave = Ui.btn(context, "保存配置").apply {
                layoutParams = LinearLayout.LayoutParams(0, Ui.dp(context, 40), 1f).apply { marginEnd = Ui.dp(context, 5) }
            }
            val btnTest = Ui.btn(context, "立即同步").apply {
                layoutParams = LinearLayout.LayoutParams(0, Ui.dp(context, 40), 1f).apply { marginStart = Ui.dp(context, 5) }
            }
            btnSave.setOnClickListener { gatePassword(onOk = { saveConfig() }) }
            // 立即同步内部会 saveConfig，不加密码等于绕过「保存配置」的密码门槛
            btnTest.setOnClickListener { gatePassword(onOk = { sendTest() }) }
            btnRow.addView(btnSave)
            btnRow.addView(btnTest)
            c.addView(btnRow)

            c.addView(Ui.divider(context))
            c.addView(Ui.section(context, "同步服务怎么配"))
            c.addView(Ui.body(context,
                "① 打开 100.100.1.5:8082，「设备」→ 添加，唯一标识填一个 ID。\n" +
                        "② 本页服务器填 http://100.100.1.5:5055，设备 ID 填同一个，打开开关即可。\n" +
                        "③ 轨迹回放：Reports → Route / Trips 按日期看。"))

            c.addView(Ui.divider(context))
            c.addView(Ui.section(context, "轨迹有缺口怎么办"))
            c.addView(Ui.body(context,
                "① 到「设置 → 保活自检」补齐后台位置、电池白名单、自启动。\n" +
                        "② 断网时位置先存本机，联网自动补发。\n" +
                        "③ 精度差就勾「优先 GPS」并调小精度上限；静止时开「省电退避」可降周期，移动自动恢复。"))
        }

        loadConfig()
        refreshStatus()
        return scroll
    }

    override fun onResume() {
        refreshStatus()
        activity?.let { ctx -> LocationQueue.drain(ctx) { _, _ -> refreshStatus() } }
    }

    override fun onPermissionsResult(requestCode: Int, grantResults: IntArray) {
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (granted && Prefs.getLocEnabled(activity ?: return)) {
            LocationService.start(activity ?: return)
        }
        refreshStatus()
    }

    private fun hasFine(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun requestFine() {
        val ctx = activity ?: return
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += Manifest.permission.POST_NOTIFICATIONS
        }
        ctx.requestPermissions(perms.toTypedArray(), 201)
    }

    private fun keepAliveHint(ctx: Context, text: String) {
        val row = Ui.row(ctx).apply { setPadding(0, Ui.dp(ctx, 4), 0, 0) }
        row.addView(Ui.hint(ctx, text).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setTextColor(Ui.WARN)
        })
        row.addView(TextView(ctx).apply {
            this.text = "去设置 ›"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Ui.ACCENT)
            setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4))
            setOnClickListener { (activity as? MainActivity)?.openSettingsTab() }
        })
        statusBox.addView(row)
    }

    private fun onToggle(checked: Boolean) {
        val ctx = activity ?: return
        if (!checked) {
            // 停用需要密码，防止随手关闭
            gatePassword(onOk = {
                Prefs.setLocEnabled(ctx, false)
                LocationService.stop(ctx)
                DebugLog.i("location reporting disabled")
                refreshStatus()
            }, onCancel = { revertSwitch() })
            return
        }
        // 第一次启用：先设置防丢密码（之后停用/改配置都要它）
        if (!Prefs.hasLocPassword(ctx)) {
            askSetPassword(onOk = {
                enableNow(ctx)
            }, onCancel = { revertSwitch() })
            return
        }
        enableNow(ctx)
    }

    private fun enableNow(ctx: Context) {
        if (!hasFine(ctx)) {
            revertSwitch()
            requestFine()
            Toast.makeText(ctx, "需要位置权限才能同步", Toast.LENGTH_SHORT).show()
            return
        }
        if (etServer.text.isBlank() || etDeviceId.text.isBlank()) {
            revertSwitch()
            Toast.makeText(ctx, "请先填写服务器地址和设备 ID 并保存", Toast.LENGTH_SHORT).show()
            return
        }
        saveConfig(silent = true)
        Prefs.setLocEnabled(ctx, true)
        LocationService.start(ctx)
        DebugLog.i("location reporting enabled")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !LocationService.hasBackgroundLocation(ctx)) {
            Toast.makeText(ctx, "建议到「设置 → 保活自检」开启后台位置权限，息屏后持续同步", Toast.LENGTH_LONG).show()
        }
        if (!KeepAlive.isIgnoringBatteryOptimizations(ctx)) {
            Toast.makeText(ctx, "建议开启「电池白名单」，省电模式下更稳定", Toast.LENGTH_LONG).show()
        }
        refreshStatus()
    }

    /** 静默回拨开关：不触发 onChange，避免「回拨 → 再弹密码框」的循环。 */
    private fun setSwitchSilently(sw: Switch, value: Boolean) {
        suppressSwitch = true
        sw.isChecked = value
        suppressSwitch = false
    }

    /** 开关回弹到实际持久化状态：停用被取消时不能停在「关」（否则显示与真实状态相反）。 */
    private fun revertSwitch() {
        setSwitchSilently(swEnable, Prefs.getLocEnabled(activity ?: return))
    }

    /**
     * 密码门槛：已设密码时弹输入框，校验通过才执行 onOk。
     * 没设过密码直接放行（首次启用时另行引导设置）。
     */
    private fun gatePassword(onOk: () -> Unit, onCancel: (() -> Unit)? = null) {
        val ctx = activity ?: return
        if (!Prefs.hasLocPassword(ctx)) {
            onOk()
            return
        }
        // 弹窗内容必须用 dialogContext 创建，否则深色下 EditText 是浅色主题的黑字，配深灰底看不见
        val dctx = Ui.dialogContext(ctx)
        val input = EditText(dctx).apply {
            hint = "输入防丢密码"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val box = LinearLayout(dctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 8), Ui.dp(ctx, 20), 0)
            addView(input)
        }
        AlertDialog.Builder(dctx)
            .setTitle("需要密码")
            .setView(box)
            .setPositiveButton("确定") { _, _ ->
                if (Prefs.verifyLocPassword(ctx, input.text.toString())) onOk()
                else {
                    Toast.makeText(ctx, "密码错误", Toast.LENGTH_SHORT).show()
                    onCancel?.invoke()
                }
            }
            .setNegativeButton("取消") { _, _ -> onCancel?.invoke() }
            // 按返回键 / 点对话框外部也会走到这里，否则开关会停在错误状态
            .setOnCancelListener { onCancel?.invoke() }
            .show()
    }

    /** 首次启用防丢时的设置密码弹窗：两次输入一致才保存。 */
    private fun askSetPassword(onOk: () -> Unit, onCancel: (() -> Unit)? = null) {
        val ctx = activity ?: return
        val dctx = Ui.dialogContext(ctx)
        fun pwField(hint: String) = EditText(dctx).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val et1 = pwField("设置密码（停用/改配置时需要）")
        val et2 = pwField("确认密码")
        val box = LinearLayout(dctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 8), Ui.dp(ctx, 20), 0)
            addView(et1)
            addView(et2)
        }
        AlertDialog.Builder(dctx)
            .setTitle("设置防丢密码")
            .setView(box)
            .setCancelable(false)
            .setPositiveButton("确定") { _, _ ->
                val pw = et1.text.toString()
                when {
                    pw.isBlank() -> {
                        Toast.makeText(ctx, "密码不能为空", Toast.LENGTH_SHORT).show()
                        onCancel?.invoke()
                    }
                    pw != et2.text.toString() -> {
                        Toast.makeText(ctx, "两次输入不一致", Toast.LENGTH_SHORT).show()
                        onCancel?.invoke()
                    }
                    else -> {
                        Prefs.setLocPassword(ctx, pw)
                        DebugLog.i("loc password set")
                        onOk()
                    }
                }
            }
            .setNegativeButton("取消") { _, _ -> onCancel?.invoke() }
            .show()
    }

    private fun saveConfig(silent: Boolean = false) {
        val ctx = activity ?: return
        val interval = etInterval.text.toString().toLongOrNull() ?: 300L
        val accuracy = etAccuracy.text.toString().toIntOrNull() ?: 100
        val minMeters = etMinMeters.text.toString().toIntOrNull() ?: 15
        Prefs.setLocServer(ctx, etServer.text.toString())
        Prefs.setLocDeviceId(ctx, etDeviceId.text.toString())
        Prefs.setLocIntervalSec(ctx, interval)
        Prefs.setLocAccuracyMax(ctx, accuracy)
        Prefs.setLocMinMeters(ctx, minMeters)
        Prefs.setLocUseGps(ctx, swGps.isChecked)
        Prefs.setLocSendBattery(ctx, swBattery.isChecked)
        Prefs.setLocBackoffEnabled(ctx, swBackoff.isChecked)
        // 服务已在运行时重新投递 onStartCommand，刷新采样周期
        if (Prefs.getLocEnabled(ctx) && LocationService.isRunning()) LocationService.start(ctx)
        DebugLog.i("loc config saved")
        if (!silent) {
            Toast.makeText(ctx, "已保存", Toast.LENGTH_SHORT).show()
            refreshStatus()
        }
    }

    private fun freshFix(ctx: Context): Location? {
        val now = System.currentTimeMillis()
        fun isFresh(l: Location?) = l != null && now - l.time in -60_000L..300_000L
        LocationService.lastFix()?.let { if (isFresh(it)) return it }
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val candidates = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).mapNotNull { p ->
            try { lm.getLastKnownLocation(p) } catch (_: Exception) { null }
        }
        return candidates.filter { isFresh(it) }.maxByOrNull { it.time }
    }

    private fun sendTest() {
        val ctx = activity ?: return
        saveConfig(silent = true)
        val server = Prefs.getLocServer(ctx)
        val deviceId = Prefs.getLocDeviceId(ctx)
        if (server.isBlank() || deviceId.isBlank()) {
            Toast.makeText(ctx, "请先填写服务器地址和设备 ID", Toast.LENGTH_SHORT).show()
            return
        }
        freshFix(ctx)?.let { doSendTest(ctx, server, deviceId, it); return }

        // 没有新鲜位置时主动请求一次，不拿旧缓存挡路
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = mutableListOf<String>()
        if (Prefs.getLocUseGps(ctx)) providers += LocationManager.GPS_PROVIDER
        providers += LocationManager.NETWORK_PROVIDER
        providers += LocationManager.GPS_PROVIDER
        val provider = providers.firstOrNull { p ->
            try { lm.isProviderEnabled(p) } catch (_: Exception) { false }
        }
        if (provider == null) {
            Toast.makeText(ctx, "系统位置服务未开启，请打开后再试", Toast.LENGTH_LONG).show()
            return
        }
        val handler = Handler(Looper.getMainLooper())
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                handler.removeCallbacksAndMessages(null)
                try { lm.removeUpdates(this) } catch (_: Exception) {}
                doSendTest(ctx, server, deviceId, location)
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        try {
            lm.requestSingleUpdate(provider, listener, handler.looper)
        } catch (e: SecurityException) {
            Toast.makeText(ctx, "缺少位置权限", Toast.LENGTH_SHORT).show()
            return
        }
        handler.postDelayed({
            try { lm.removeUpdates(listener) } catch (_: Exception) {}
            toastIfVisible("获取当前位置超时，请到室外或打开系统位置服务后再试", Toast.LENGTH_LONG)
        }, 20_000L)
    }

    /** Toast 是系统级气泡，后台也会盖在其他 App 上；异步回调只在页面可见时提示。 */
    private fun toastIfVisible(text: String, duration: Int = Toast.LENGTH_SHORT) {
        val act = activity
        if (act != null && !act.isFinishing && act.hasWindowFocus()) {
            Toast.makeText(act, text, duration).show()
        }
    }

    private fun doSendTest(ctx: Context, server: String, deviceId: String, location: Location) {
        val battery = if (Prefs.getLocSendBattery(ctx)) OsmAndSender.batteryPct(ctx) else null
        val query = OsmAndSender.buildQuery(deviceId, location, battery)
        val act = activity
        thread {
            val error = OsmAndSender.send(server, query)
            if (error == null) Prefs.recordLocSent(ctx)
            else {
                Prefs.recordLocFail(ctx, error)
                LocationQueue.enqueue(ctx, System.currentTimeMillis() / 1000L, query)
            }
            act?.runOnUiThread {
            if (error == null) {
                Prefs.setLocLastFixTime(ctx, location.time)
                Prefs.setLocLastPos(ctx, location.latitude.toFloat(), location.longitude.toFloat())
                DebugLog.i("loc test sent ok")
            } else {
                    DebugLog.e("loc test failed: $error")
                    toastIfVisible("同步失败：$error，已加入待同步队列", Toast.LENGTH_LONG)
                }
                refreshStatus()
            }
        }
    }

    private fun loadConfig() {
        val ctx = activity ?: return
        etServer.setText(Prefs.getLocServer(ctx))
        etDeviceId.setText(Prefs.getLocDeviceId(ctx))
        etInterval.setText(Prefs.getLocIntervalSec(ctx).toString())
        etAccuracy.setText(Prefs.getLocAccuracyMax(ctx).toString())
        etMinMeters.setText(Prefs.getLocMinMeters(ctx).toString())
        suppressSwitch = true
        swGps.isChecked = Prefs.getLocUseGps(ctx)
        swBattery.isChecked = Prefs.getLocSendBattery(ctx)
        swBackoff.isChecked = Prefs.getLocBackoffEnabled(ctx)
        swEnable.isChecked = Prefs.getLocEnabled(ctx)
        suppressSwitch = false
    }

    private fun refreshStatus() {
        val ctx = activity ?: return
        val enabled = Prefs.getLocEnabled(ctx)
        val perm = hasFine(ctx)
        val okConfig = LocationService.configured(ctx)
        val backlog = LocationQueue.size(ctx)
        val active = enabled && perm && okConfig

        statusBox.removeAllViews()
        // 长时间没同步成功就是异常：绿点「同步中」配 4 天前的上次同步会自相矛盾
        val staleMs = maxOf(LocationService.effectiveIntervalSec(ctx) * 3, 1800L) * 1000L
        val lastSent = Prefs.getLocLastSentTime(ctx)
        val stale = active && lastSent > 0L && System.currentTimeMillis() - lastSent > staleMs
        val (head, color) = when {
            active && stale -> "同步异常" to Ui.WARN
            active -> "同步中" to Ui.OK
            enabled -> "未生效" to Ui.WARN
            else -> "已关闭" to Ui.OFF
        }
        val actionText: String?
        val actionRun: (() -> Unit)?
        if (enabled && !perm) {
            actionText = "去授权"
            actionRun = { requestFine() }
        } else if (enabled && !okConfig) {
            actionText = "去填写"
            actionRun = {
                etServer.requestFocus()
                activity?.getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(etServer, InputMethodManager.SHOW_IMPLICIT)
            }
        } else {
            actionText = null
            actionRun = null
        }
        val intervalMin = LocationService.effectiveIntervalSec(ctx) / 60
        statusBox.addView(Ui.statusLine(ctx, head, color, actionText, onClick = actionRun))
        statusBox.addView(Ui.hint(ctx, when {
            !enabled -> "打开开关后按周期同步位置"
            !perm -> "缺少位置权限"
            !okConfig -> "还没填服务器地址或设备 ID"
            stale -> "超过 ${staleMs / 60000} 分钟没同步成功，检查网络与保活"
            else -> "当前周期：$intervalMin 分钟"
        }))

        if (active) {
            val missing = mutableListOf<String>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                !LocationService.hasBackgroundLocation(ctx)) missing += "后台位置权限"
            if (!KeepAlive.isIgnoringBatteryOptimizations(ctx)) missing += "电池白名单"
            if (missing.isNotEmpty()) {
                keepAliveHint(ctx, "保活待完善：${missing.joinToString("、")}（设置 → 保活自检）")
            }
        }
        val lastErr = Prefs.getLocLastError(ctx)
        if (lastSent > 0L) {
            val ago = (System.currentTimeMillis() - lastSent) / 1000L
            statusBox.addView(Ui.hint(ctx, "上次同步：${if (ago < 60) "刚刚" else "${ago / 60} 分钟前"}").apply {
                setPadding(0, Ui.dp(ctx, 4), 0, 0)
            })
        }
        if (lastErr.isNotBlank()) {
            statusBox.addView(Ui.hint(ctx, "最近错误：$lastErr").apply {
                setTextColor(Ui.WARN)
                setPadding(0, Ui.dp(ctx, 4), 0, 0)
            })
        }

        queueBox.removeAllViews()
        queueBox.addView(Ui.statusLine(
            ctx,
            if (backlog == 0) "无待同步" else "待同步 $backlog 条",
            if (backlog == 0) Ui.OK else Ui.WARN
        ))
    }
}
