package com.pelico.screenofftimer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import com.pelico.screenofftimer.core.DebugLog
import kotlin.math.abs

/**
 * 前台服务：倒计时期间保持屏幕常亮，悬浮窗只显示时间。
 * 悬浮窗单击暂停/继续，双击取消。
 * 省电：按屏幕状态 + 系统灭屏超时退避刷新，灭屏时降到 60s 一次。
 */
class TimerService : Service() {

    companion object {
        @Volatile
        private var instance: TimerService? = null

        fun isRunning(): Boolean = instance != null

        /** 设置页改动外观后实时刷新悬浮窗。 */
        fun applyFloatingStyle() {
            instance?.applyFloatingStyleInternal()
        }

        private const val ACTION_START = "com.pelico.screenofftimer.START"
        private const val EXTRA_END_TIME = "end_time"
        private const val CHANNEL_ID = "screen_off_timer"
        private const val NOTIFICATION_ID = 1001
        private const val DOUBLE_TAP_MS = 350L
        private const val ACTIVE_REFRESH_MAX = 10_000L
        private const val IDLE_REFRESH_MIN = 60_000L

        @Volatile
        private var crashHandlerInstalled = false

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

        /** 从 Prefs 恢复（含暂停状态），不覆盖已有的暂停信息。 */
        fun resume(context: Context) {
            val intent = Intent(context, TimerService::class.java).apply { action = ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                @Suppress("DEPRECATION")
                context.startService(intent)
            }
        }
    }

    private lateinit var powerManager: PowerManager
    private lateinit var wakeLock: PowerManager.WakeLock
    private var endTime: Long = 0L
    private var paused = false
    private var remainingOnPause: Long = 0L
    private var floatingView: TextView? = null
    private var windowManager: WindowManager? = null
    private val handler = Handler(Looper.getMainLooper())
    private var tickRunnable: Runnable? = null
    private var notificationManager: NotificationManager? = null
    private var stopping = false
    private var lastTapAt = 0L
    private var singleTapRunnable: Runnable? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // 屏幕亮/灭时立即刷新一次并按新状态应用退避间隔
            if (!paused) startTicker()
            updateFloatingTime()
        }
    }

    override fun onCreate() {
        super.onCreate()
        DebugLog.init(applicationContext)
        DebugLog.i("TimerService onCreate, overlay=${Settings.canDrawOverlays(this)}")
        installCrashLogger()
        instance = this
        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        powerManager = getSystemService(POWER_SERVICE) as PowerManager
        createChannel()
        // 暂停状态恢复（如开机恢复）不拿常亮锁，否则暂停期间屏幕一直亮着耗电
        if (!Prefs.isPaused(this)) acquireWakeLock()
        try {
            registerReceiver(screenReceiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            })
        } catch (e: Exception) {
            DebugLog.e("register screen receiver failed", e)
        }
    }

    /** 任何未捕获异常先落日志再交给系统，导出日志即可定位崩溃真因。 */
    private fun installCrashLogger() {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            DebugLog.e("uncaught exception in ${thread.name}", e)
            prev?.uncaughtException(thread, e)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            handleStart(intent)
        } catch (e: Exception) {
            DebugLog.e("onStartCommand crashed", e)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun handleStart(intent: Intent?) {
        val incoming = intent?.getLongExtra(EXTRA_END_TIME, 0L) ?: 0L
        if (incoming > 0L) {
            endTime = incoming
            Prefs.setEndTime(this, endTime)
            paused = false
            remainingOnPause = 0L
            Prefs.setPaused(this, false, 0L)
        } else if (endTime <= 0L) {
            endTime = Prefs.getEndTime(this)
            paused = Prefs.isPaused(this)
            remainingOnPause = Prefs.getRemaining(this)
        }

        val remaining = if (paused) remainingOnPause else endTime - System.currentTimeMillis()

        // startForegroundService 启动后必须先调 startForeground 再 stopSelf，
        // 否则系统判定 FGS 未按时启动，直接崩进程
        stopping = false
        startAsForeground()
        if (remaining <= 0L) {
            DebugLog.i("start with expired remaining, stop self")
            stopSelf()
            return
        }

        refreshFloatingWindow()
        if (!paused) {
            // 服务还活着但之前处于暂停（唤醒锁已释放），恢复运行要重新拿回常亮锁
            acquireWakeLock()
            startTicker()
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onDestroy() {
        tickRunnable?.let { handler.removeCallbacks(it) }
        singleTapRunnable?.let { handler.removeCallbacks(it) }
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        removeFloatingWindow()
        releaseWakeLock()
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ---------- 屏幕常亮 ----------
    private fun acquireWakeLock() {
        // 不用 ACQUIRE_CAUSES_WAKEUP：不主动把已灭的屏幕点亮，避免额外唤醒开销
        @Suppress("Deprecation")
        if (::wakeLock.isInitialized) {
            // 幂等：暂停后继续时可能再次调用，重复 acquire 会叠加引用计数
            if (!wakeLock.isHeld) wakeLock.acquire()
            return
        }
        wakeLock = powerManager.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK,
            "ScreenOffTimer::keep_awake"
        )
        wakeLock.acquire()
    }

    private fun releaseWakeLock() {
        if (::wakeLock.isInitialized && wakeLock.isHeld) {
            wakeLock.release()
        }
    }

    // ---------- 省电：退避刷新 ----------
    /** 读取系统「休眠/灭屏时间」设置，读不到时按 30s 算。 */
    private fun screenOffTimeoutMs(): Long = try {
        Settings.System.getInt(
            contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 30_000
        ).toLong()
    } catch (e: Settings.SettingNotFoundException) {
        30_000L
    }

    /**
     * 亮屏时按系统灭屏时间的一半刷新（5~10s）；
     * 灭屏时退避到至少 60s——屏幕不可见，没必要让主线程和通知频繁动。
     */
    private fun nextRefreshDelay(): Long {
        val timeout = screenOffTimeoutMs()
        return if (powerManager.isInteractive) {
            minOf(ACTIVE_REFRESH_MAX, maxOf(5_000L, timeout / 2))
        } else {
            maxOf(IDLE_REFRESH_MIN, timeout)
        }
    }

    private fun startTicker() {
        tickRunnable?.let { handler.removeCallbacks(it) }
        tickRunnable = object : Runnable {
            override fun run() {
                if (paused) return
                try {
                    val remaining = endTime - System.currentTimeMillis()
                    if (remaining <= 0L) {
                        onTimeUp()
                        return
                    }
                    updateFloatingTime()
                    notify(remaining)
                    QuickTileService.refresh(this@TimerService)
                    handler.postDelayed(this, nextRefreshDelay())
                } catch (e: Exception) {
                    DebugLog.e("tick crashed, stop retry", e)
                }
            }
        }
        handler.post(tickRunnable!!)
    }

    private fun onTimeUp() {
        if (stopping) return
        stopping = true
        DebugLog.i("timer time up, locking screen")
        releaseWakeLock()
        removeFloatingWindow()
        // 亮屏状态下到点才主动锁屏：
        // - 灭屏休眠期间设备本来就锁着，再 lockNow 会导致亮屏瞬间又被锁；
        // - 到点超过 90 秒说明 ticker 被推迟过，用户可能已经在正常用手机，只结束不锁
        val overdue = System.currentTimeMillis() - endTime
        if (powerManager.isInteractive && overdue in 0..90_000L) lockScreen()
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
        if (!Settings.canDrawOverlays(this)) {
            DebugLog.w("overlay permission missing, floating window skipped (notify bar only)")
            return
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            // 暂停时换颜色提示，文字始终只有时间；外观由设置页滑块决定
            background = BubbleStyle.drawable(this@TimerService, paused)
            setPadding(18, 10, 18, 10)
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
            val dm = resources.displayMetrics
            x = Prefs.getFloatX(this@TimerService).coerceIn(0, (dm.widthPixels - 64).coerceAtLeast(0))
            y = Prefs.getFloatY(this@TimerService).coerceIn(0, (dm.heightPixels - 64).coerceAtLeast(0))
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
                        onFloatingTap()
                    } else {
                        Prefs.setFloatPos(this@TimerService, params.x, params.y)
                    }
                    true
                }
                else -> false
            }
        }

        try {
            windowManager?.addView(view, params)
            floatingView = view
            updateFloatingTime()
        } catch (e: Exception) {
            // 权限被撤销等异常时降级为仅通知栏显示
        }
    }

    /** 单击（延迟判定）暂停/继续，双击取消。 */
    private fun onFloatingTap() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTapAt < DOUBLE_TAP_MS) {
            singleTapRunnable?.let { handler.removeCallbacks(it) }
            singleTapRunnable = null
            lastTapAt = 0L
            cancelTimer()
        } else {
            lastTapAt = now
            val r = Runnable { togglePause() }
            singleTapRunnable = r
            handler.postDelayed(r, DOUBLE_TAP_MS)
        }
    }

    private fun togglePause() {
        val remaining = if (paused) {
            remainingOnPause
        } else {
            (endTime - System.currentTimeMillis()).coerceAtLeast(0L)
        }
        if (remaining <= 0L) {
            cancelTimer()
            return
        }
        paused = !paused
        remainingOnPause = remaining
        if (paused) {
            tickRunnable?.let { handler.removeCallbacks(it) }
            releaseWakeLock() // 暂停不释放的话屏幕会一直常亮，忘点继续就白白耗电
            Prefs.setPaused(this, true, remaining)
        } else {
            endTime = System.currentTimeMillis() + remaining
            Prefs.setEndTime(this, endTime)
            Prefs.setPaused(this, false, 0L)
            acquireWakeLock()
            startTicker()
        }
        refreshFloatingWindow()
        notify(remaining)
        QuickTileService.refresh(this)
    }

    private fun cancelTimer() {
        Prefs.clear(this)
        stopSelf()
    }

    private fun currentRemaining(): Long =
        if (paused) remainingOnPause else endTime - System.currentTimeMillis()

    private fun updateFloatingTime() {
        floatingView?.text = formatTime(currentRemaining())
    }

    private fun applyFloatingStyleInternal() {
        floatingView?.background = BubbleStyle.drawable(this, paused)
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
            .setContentTitle(if (paused) "定时熄屏已暂停" else "定时熄屏运行中")
            .setContentText("剩余 ${formatTime(remaining)}")
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    private fun startAsForeground() {
        startForeground(NOTIFICATION_ID, buildNotification(currentRemaining()))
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
