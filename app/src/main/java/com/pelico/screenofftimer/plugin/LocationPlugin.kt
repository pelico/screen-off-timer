package com.pelico.screenofftimer.plugin

import android.Manifest
import android.app.Activity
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
import com.pelico.screenofftimer.core.Compat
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

        statusBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 6); bottomMargin = Ui.dp(context, 4) }
        }
        box.addView(statusBox)

        swEnable = Ui.toggleRow(
            context, box, "启用防丢", "周期采集并同步到 Traccar 地图，随时找回设备",
            checked = Prefs.getLocEnabled(context), bold = true
        ) { checked ->
            if (!suppressSwitch) onToggle(checked)
        }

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
            LocationQueue.clear(ctx)
            refreshStatus()
            Toast.makeText(ctx, "队列已清空", Toast.LENGTH_SHORT).show()
        }
        qRow.addView(btnDrain)
        qRow.addView(btnClear)
        cardQueue.addView(qRow)
        cardQueue.addView(Ui.hint(context, "断网时暂存，联网后按顺序同步；最多 5000 条，超过 7 天自动丢弃"))
        box.addView(cardQueue)

        // ── 同步通道（折叠）──
        Ui.collapsible(context, box, "同步通道") { card ->
            etServer = Ui.field(context, "http://100.100.1.5:5055", 1)
            etServer.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            card.addView(etServer)
            card.addView(Ui.hint(context, "填同步服务地址与端口，通常 5055；坐标直传"))

            etDeviceId = Ui.field(context, "设备唯一 ID，如 demo-phone-001", 1)
            card.addView(etDeviceId)
            card.addView(Ui.hint(context, "须与同步服务里「设备 → 唯一标识」一致"))

            etInterval = Ui.field(context, "同步间隔（秒，最小 60）", 1)
            etInterval.inputType = InputType.TYPE_CLASS_NUMBER
            card.addView(etInterval)

            etAccuracy = Ui.field(context, "精度上限（米，默认 100）", 1)
            etAccuracy.inputType = InputType.TYPE_CLASS_NUMBER
            card.addView(etAccuracy)

            etMinMeters = Ui.field(context, "最小移动距离（米，默认 15）", 1)
            etMinMeters.inputType = InputType.TYPE_CLASS_NUMBER
            card.addView(etMinMeters)

            swGps = Ui.toggleRow(context, card, "优先 GPS", "更准但更耗电，关闭时优先网络",
                checked = Prefs.getLocUseGps(context)) { on ->
                Prefs.setLocUseGps(context, on)
                DebugLog.i("loc use gps=$on")
            }
            swBattery = Ui.toggleRow(context, card, "附带电量", "随位置一并同步",
                checked = Prefs.getLocSendBattery(context)) { on ->
                Prefs.setLocSendBattery(context, on)
                DebugLog.i("loc send battery=$on")
            }
            swBackoff = Ui.toggleRow(context, card, "静止省电退避", "静止 30 分钟后降到 10 / 30 分钟，移动即恢复",
                checked = Prefs.getLocBackoffEnabled(context)) { on ->
                Prefs.setLocBackoffEnabled(context, on)
                if (Prefs.getLocEnabled(context) && LocationService.isRunning()) LocationService.start(context)
                DebugLog.i("loc backoff enabled=$on")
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
            btnSave.setOnClickListener { saveConfig() }
            btnTest.setOnClickListener { sendTest() }
            btnRow.addView(btnSave)
            btnRow.addView(btnTest)
            card.addView(btnRow)
        }

        Ui.collapsible(context, box, "同步服务怎么配") { c ->
            c.addView(Ui.body(context,
                "① 在 100.100.1.5:8082 打开同步服务（admin@admin.com）。\n" +
                        "② 左侧「设备」→ 添加，唯一标识填一个 ID（例如 demo-phone-001）。\n" +
                        "③ 把同一 ID 填到本页「设备唯一 ID」，服务器填 http://100.100.1.5:5055。\n" +
                        "④ 打开开关，点「立即同步」，地图出现设备即可；几天后可到 Reports → Route / Trips 按日期看轨迹与活动范围。"))
        }
        Ui.collapsible(context, box, "轨迹有缺口怎么办") { c ->
            c.addView(Ui.body(context,
                "① 到「设置 → 保活自检」把后台位置权限、忽略电池优化、自启动等项补齐，那里会实时显示各项状态。\n" +
                        "② 长时间无网时位置会先存本机，联网后自动同步，不要清空队列。\n" +
                        "③ 精度差时勾上「优先 GPS」并把精度上限调小，静止心跳周期建议 5~10 分钟。\n" +
                        "⑤ 开启「静止省电退避」后，同一位置静止 30 分钟会自动降到 10 分钟、60 分钟降到 30 分钟；" +
                        "一旦移动超过阈值会立刻恢复基础周期，省电不影响移动轨迹。"))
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
        Compat.hasPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ||
                Compat.hasPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun requestFine() {
        val ctx = activity ?: return
        // 4.4 安装即授予清单里的权限，不需要运行时请求
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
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
            Prefs.setLocEnabled(ctx, false)
            LocationService.stop(ctx)
            DebugLog.i("location reporting disabled")
            refreshStatus()
            return
        }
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

    private fun revertSwitch() {
        suppressSwitch = true
        swEnable.isChecked = false
        suppressSwitch = false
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
        val last = Prefs.getLocLastFixTime(ctx)
        val active = enabled && perm && okConfig

        statusBox.removeAllViews()
        val (head, color) = when {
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
                activity?.let { Compat.inputMethodManager(it) }
                    ?.showSoftInput(etServer, InputMethodManager.SHOW_IMPLICIT)
            }
        } else {
            actionText = null
            actionRun = null
        }
        val level = Prefs.getLocBackoffLevel(ctx)
        val intervalMin = LocationService.effectiveIntervalSec(ctx) / 60
        val baseMin = Prefs.getLocIntervalSec(ctx) / 60
        val cadence = if (Prefs.getLocBackoffEnabled(ctx) && level > 0) {
            "当前周期：$intervalMin 分钟（静止退避中，移动后恢复 $baseMin 分钟）"
        } else {
            "当前周期：$intervalMin 分钟 · 设备 ${Prefs.getLocDeviceId(ctx)}"
        }
        statusBox.addView(Ui.statusLine(ctx, head, color, actionText, onClick = actionRun))
        statusBox.addView(Ui.hint(ctx, when {
            !enabled -> "打开开关后按周期同步位置"
            !perm -> "缺少位置权限"
            !okConfig -> "还没填服务器地址或设备 ID"
            else -> cadence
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
        if (last > 0L) {
            val ago = (System.currentTimeMillis() - last) / 1000L
            statusBox.addView(Ui.hint(ctx, "上次采集位置：${if (ago < 60) "刚刚" else "${ago / 60} 分钟前"}").apply {
                setPadding(0, Ui.dp(ctx, 4), 0, 0)
            })
        }
        val sent = Prefs.getLocSentCount(ctx)
        val today = Prefs.getLocTodayCount(ctx)
        val todayFail = Prefs.getLocTodayFailCount(ctx)
        val lastSent = Prefs.getLocLastSentTime(ctx)
        val lastErr = Prefs.getLocLastError(ctx)
        statusBox.addView(Ui.hint(ctx, "累计同步成功 $sent 次 · 今日同步 $today 次 · 今日失败 $todayFail 次").apply {
            setPadding(0, Ui.dp(ctx, 6), 0, 0)
        })
        if (lastSent > 0L) {
            val ago = (System.currentTimeMillis() - lastSent) / 1000L
            statusBox.addView(Ui.hint(ctx, "上次同步成功：${if (ago < 60) "刚刚" else "${ago / 60} 分钟前"}").apply {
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
