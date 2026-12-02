package com.pelico.screenofftimer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

/**
 * 前台服务：持有 WakeLock 保持屏幕常亮，显示悬浮倒计时，
 * 到点后释放 WakeLock 并调用设备管理器熄屏。
 */
class TimerService : Service() {

    companion object {
        private const val ACTION_START = "com.pelico.screenofftimer.START"
        private const val EXTRA_END_TIME = "end_time"
        private const val CHANNEL_ID = "screen_off_timer"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context, endTime: Long) {
            val intent = Intent(context, TimerService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_END_TIME, endTime)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                @Suppress("DEPRECATION")
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, TimerService::class.java))
        }
    }

    private lateinit var wakeLock: PowerManager.WakeLock
    private var endTime: Long = 0L
    private var floatingView: TextView? = null
    private var windowManager: WindowManager? = null
    private val handler = Handler(Looper.getMainLooper())
    private var tickRunnable: Runnable? = null
    private var notificationManager: NotificationManager? = null
    private var stopping = false

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        createChannel()
        acquireWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val incoming = intent?.getLongExtra(EXTRA_END_TIME, 0L) ?: 0L
        if (incoming > 0L) {
            endTime = incoming
            Prefs.setEndTime(this, endTime)
        } else if (endTime <= 0L) {
            endTime = Prefs.getEndTime(this)
        }
        if (endTime <= System.currentTimeMillis()) {
            stopSelf()
            return START_NOT_STICKY
        }
        stopping = false
        startAsForeground()
        refreshFloatingWindow()
        startTicker()
        return START_STICKY
    }

    override fun onBind(intent: Intent?) = null

    override fun onDestroy() {
        tickRunnable?.let { handler.removeCallbacks(it) }
        removeFloatingWindow()
        releaseWakeLock()
        super.onDestroy()
    }

    // ---------- 屏幕常亮 ----------
    private fun acquireWakeLock() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        @Suppress("Deprecation")
        wakeLock = pm.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "ScreenOffTimer::keep_awake"
        )
        if (!wakeLock.isHeld) wakeLock.acquire()
    }

    private fun releaseWakeLock() {
        if (::wakeLock.isInitialized && wakeLock.isHeld) {
            wakeLock.release()
        }
    }

    // ---------- 倒计时 ----------
    private fun startTicker() {
        tickRunnable?.let { handler.removeCallbacks(it) }
        tickRunnable = object : Runnable {
            override fun run() {
                val remaining = endTime - System.currentTimeMillis()
                if (remaining <= 0L) {
                    onTimeUp()
                    return
                }
                updateFloatingTime(remaining)
                notify(remaining)
                QuickTileService.refresh(this@TimerService)
                handler.postDelayed(this, 1000L)
            }
        }
        handler.post(tickRunnable!!)
    }

    private fun onTimeUp() {
        if (stopping) return
        stopping = true
        releaseWakeLock()
        removeFloatingWindow()
        lockScreen()
        Prefs.clear(this)
        QuickTileService.refresh(this)
        stopSelf()
    }

    private fun lockScreen() {
        val dpm = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = ComponentName(this, ScreenOffAdmin::class.java)
        if (dpm.isAdminActive(admin)) {
            try {
                dpm.lockNow()
            } catch (e: SecurityException) {
                // 设备未设置安全锁屏时系统可能拒绝，忽略
            }
        }
    }

    // ---------- 悬浮窗 ----------
    private fun refreshFloatingWindow() {
        removeFloatingWindow()
        if (!Settings.canDrawOverlays(this)) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#C8000000"))
            setPadding(28, 16, 28, 16)
            gravity = Gravity.CENTER
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("Deprecation")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 160
        }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    if (moved) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        windowManager?.updateViewLayout(v, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        Prefs.clear(this@TimerService)
                        stopSelf()
                    }
                    true
                }
                else -> false
            }
        }

        try {
            windowManager?.addView(view, params)
            floatingView = view
            updateFloatingTime(endTime - System.currentTimeMillis())
        } catch (e: Exception) {
            // 权限被撤销等异常时降级为仅通知栏显示
        }
    }

    private fun updateFloatingTime(ms: Long) {
        floatingView?.text = "${formatTime(ms)} · 取消"
    }

    private fun removeFloatingWindow() {
        floatingView?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {
            }
        }
        floatingView = null
        windowManager = null
    }

    // ---------- 通知 ----------
    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "定时熄屏", NotificationManager.IMPORTANCE_LOW
            )
            notificationManager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(remaining: Long): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val pi = PendingIntent.getActivity(this, 0, intent, flags)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("Deprecation")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("定时熄屏运行中")
            .setContentText("剩余 ${formatTime(remaining)}")
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    private fun startAsForeground() {
        startForeground(NOTIFICATION_ID, buildNotification(endTime - System.currentTimeMillis()))
    }

    private fun notify(remaining: Long) {
        notificationManager?.notify(NOTIFICATION_ID, buildNotification(remaining))
    }

    private fun formatTime(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }
}
