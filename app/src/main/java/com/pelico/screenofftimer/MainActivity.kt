package com.pelico.screenofftimer

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var etMinutes: EditText
    private lateinit var tvStatus: TextView
    private lateinit var btnGrant: Button
    private lateinit var btnStart: Button
    private lateinit var btnCancel: Button
    private lateinit var sbHue: SeekBar
    private lateinit var sbAlpha: SeekBar
    private lateinit var sbRadius: SeekBar
    private lateinit var tvHueValue: TextView
    private lateinit var tvAlphaValue: TextView
    private lateinit var tvRadiusValue: TextView
    private lateinit var tvPreview: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etMinutes = findViewById(R.id.etMinutes)
        tvStatus = findViewById(R.id.tvStatus)
        btnGrant = findViewById(R.id.btnGrant)
        btnStart = findViewById(R.id.btnStart)
        btnCancel = findViewById(R.id.btnCancel)
        sbHue = findViewById(R.id.sbHue)
        sbAlpha = findViewById(R.id.sbAlpha)
        sbRadius = findViewById(R.id.sbRadius)
        tvHueValue = findViewById(R.id.tvHueValue)
        tvAlphaValue = findViewById(R.id.tvAlphaValue)
        tvRadiusValue = findViewById(R.id.tvRadiusValue)
        tvPreview = findViewById(R.id.tvPreview)

        etMinutes.setText(Prefs.getLastMinutes(this).toString())

        listOf(
            R.id.btn15 to 15,
            R.id.btn30 to 30,
            R.id.btn45 to 45,
            R.id.btn60 to 60
        ).forEach { (id, minutes) ->
            findViewById<Button>(id).setOnClickListener { etMinutes.setText(minutes.toString()) }
        }

        btnGrant.setOnClickListener { requestNextPermission() }
        btnStart.setOnClickListener { startTimer() }
        btnCancel.setOnClickListener { cancelTimer() }
        setupAppearance()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        val remaining = if (Prefs.isPaused(this)) {
            Prefs.getRemaining(this)
        } else {
            Prefs.getEndTime(this) - System.currentTimeMillis()
        }
        // Service 还活着时不要重复 start，否则悬浮窗会按固定坐标重建
        if (remaining > 0L && !TimerService.isRunning()) {
            if (Prefs.isPaused(this)) {
                TimerService.resume(this)
            } else {
                TimerService.start(this, Prefs.getEndTime(this))
            }
        }
    }

    // ---------- 悬浮窗外观 ----------
    private fun setupAppearance() {
        sbHue.progress = Prefs.getBubbleHue(this)
        sbAlpha.progress = Prefs.getBubbleAlpha(this)
        sbRadius.progress = Prefs.getBubbleRadius(this)

        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                when (seekBar?.id) {
                    R.id.sbHue -> Prefs.setBubbleHue(this@MainActivity, progress)
                    R.id.sbAlpha -> Prefs.setBubbleAlpha(this@MainActivity, progress)
                    R.id.sbRadius -> Prefs.setBubbleRadius(this@MainActivity, progress)
                }
                updateAppearanceLabels()
                TimerService.applyFloatingStyle()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }
        sbHue.setOnSeekBarChangeListener(listener)
        sbAlpha.setOnSeekBarChangeListener(listener)
        sbRadius.setOnSeekBarChangeListener(listener)
        updateAppearanceLabels()
    }

    private fun updateAppearanceLabels() {
        val hue = Prefs.getBubbleHue(this)
        tvHueValue.text = "颜色：${if (hue == 0) "默认黑" else "色相 ${hue - 1}"}"
        tvAlphaValue.text = "透明度：${Prefs.getBubbleAlpha(this) * 100 / 255}%"
        tvRadiusValue.text = "圆角：${Prefs.getBubbleRadius(this)}"
        tvPreview.background = BubbleStyle.drawable(this, false)
    }

    // ---------- 权限与计时 ----------
    private fun hasOverlay(): Boolean = Settings.canDrawOverlays(this)

    private fun isAdminActive(): Boolean {
        val dpm = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isAdminActive(ComponentName(this, ScreenOffAdmin::class.java))
    }

    private fun hasNotification(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    /** 每次点击授权一项，避免多个系统设置页面互相覆盖。 */
    private fun requestNextPermission() {
        when {
            !isAdminActive() -> {
                val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                    putExtra(
                        DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                        ComponentName(this@MainActivity, ScreenOffAdmin::class.java)
                    )
                    putExtra(
                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "需要设备管理器权限，才能在倒计时结束时自动熄屏"
                    )
                }
                startActivity(intent)
            }
            !hasOverlay() -> {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
            !hasNotification() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                requestPermissions(
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                    REQ_NOTIFICATION
                )
            }
            else -> Toast.makeText(this, "权限已全部就绪", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        updateStatus()
    }

    private fun startTimer() {
        val minutes = etMinutes.text.toString().toLongOrNull() ?: 45L
        if (minutes <= 0L) {
            Toast.makeText(this, "请输入大于 0 的分钟数", Toast.LENGTH_SHORT).show()
            return
        }
        val endTime = System.currentTimeMillis() + minutes * 60_000L
        Prefs.setLastMinutes(this, minutes)
        Prefs.setPaused(this, false, 0L)
        Prefs.setEndTime(this, endTime)
        TimerService.start(this, endTime)
        Toast.makeText(this, "已启动，${minutes} 分钟后熄屏", Toast.LENGTH_SHORT).show()
        updateStatus()
    }

    private fun cancelTimer() {
        Prefs.clear(this)
        TimerService.stop(this)
        Toast.makeText(this, "已取消", Toast.LENGTH_SHORT).show()
        updateStatus()
    }

    private fun updateStatus() {
        val adminOk = isAdminActive()
        val overlayOk = hasOverlay()
        val notifOk = hasNotification()
        val paused = Prefs.isPaused(this)
        val remaining = if (paused) Prefs.getRemaining(this)
                        else Prefs.getEndTime(this) - System.currentTimeMillis()
        val running = remaining > 0L
        val status = when {
            !running -> "未运行"
            paused -> "已暂停（剩余 ${format(remaining)}）"
            else -> "运行中（剩余 ${format(remaining)}）"
        }

        val lines = listOf(
            "设备管理器（熄屏必需）：${if (adminOk) "已授权 ✅" else "未授权 ❌"}",
            "悬浮窗（显示倒计时）：${if (overlayOk) "已授权 ✅" else "未授权 ❌"}",
            "通知（显示运行状态）：${if (notifOk) "已授权 ✅" else "未授权 ❌"}",
            "计时状态：$status"
        )
        tvStatus.text = lines.joinToString("\n")
        btnStart.isEnabled = adminOk
    }

    private fun format(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        return "%02d:%02d".format(total / 60, total % 60)
    }

    companion object {
        private const val REQ_NOTIFICATION = 101
    }
}
