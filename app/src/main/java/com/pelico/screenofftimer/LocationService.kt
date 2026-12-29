package com.pelico.screenofftimer

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.LocationQueue
import com.pelico.screenofftimer.core.OsmAndSender
import kotlin.concurrent.thread

/**
 * 防丢前台服务（foregroundServiceType="location"）：
 * 周期采集 WGS-84 位置 → 按 OsmAnd HTTP 协议发给 Traccar；
 * 断网时落盘到 LocationQueue，恢复后按先后顺序补发。
 * 只持短时 WakeLock，不常驻唤醒锁。
 */
class LocationService : Service() {

    companion object {
        private const val CHANNEL_ID = "location_report"
        private const val NOTIFICATION_ID = 1002
        private const val RC_BACKUP_TICK = 9101
        private const val BACKUP_TICK_DELAY_MS = 10L * 60 * 1000L
        private const val STATIONARY_MS = 30L * 60 * 1000L
        private const val ANCHOR_MOVE_MIN_METERS = 25

        @Volatile
        private var instance: LocationService? = null

        @Volatile
        private var lastFixLocation: Location? = null

        fun lastFix(): Location? = lastFixLocation

        fun isRunning(): Boolean = instance != null

        fun hasLocationPermission(context: Context): Boolean {
            val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
            val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
            return fine == PackageManager.PERMISSION_GRANTED ||
                    coarse == PackageManager.PERMISSION_GRANTED
        }

        fun hasBackgroundLocation(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                    context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED

        fun configured(context: Context): Boolean =
            Prefs.getLocServer(context).isNotBlank() && Prefs.getLocDeviceId(context).isNotBlank()

        /** 退避等级 0/1/2 对应的实际周期（默认 5/10/30 分钟；自定义周期不会变得更短）。 */
        fun intervalForLevel(context: Context, level: Int): Long {
            val base = Prefs.getLocIntervalSec(context)
            if (!Prefs.getLocBackoffEnabled(context)) return base
            return when (level) {
                1 -> maxOf(base, 600L)
                2 -> maxOf(base, 1800L)
                else -> base
            }
        }

        fun effectiveIntervalSec(context: Context): Long =
            intervalForLevel(context, Prefs.getLocBackoffLevel(context))

        private fun distanceMeters(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
            val dLat = (bLat - aLat) * 111_320.0
            val dLon = (bLon - aLon) * 111_320.0 * kotlin.math.cos(Math.toRadians(bLat))
            return kotlin.math.hypot(dLat, dLon)
        }

        fun start(context: Context) {
            if (!Prefs.getLocEnabled(context) || !hasLocationPermission(context) || !configured(context)) return
            val intent = Intent(context, LocationService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    @Suppress("DEPRECATION")
                    context.startService(intent)
                }
            } catch (e: Exception) {
                DebugLog.e("LocationService start failed", e)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LocationService::class.java))
        }

        /** 定时心跳：补发离线队列，并在系统定位回调停摆时用最近一次有效定位兜底。 */
        fun poll(context: Context) {
            if (!Prefs.getLocEnabled(context) || !hasLocationPermission(context)) return
            if (instance == null) {
                start(context)
            } else {
                instance?.onTick()
            }
        }

        /**
         * 自检拉活：进程被小工具刷新等时机拉起时调用。
         * 服务不在就重新拉起前台服务；再补一颗一次性的兜底心跳闹钟，
         * 即使这次 FGS 启动被系统拦下，闹钟触发时还有一次机会。
         */
        fun ensureAlive(context: Context) {
            if (!Prefs.getLocEnabled(context) || !configured(context) ||
                    !hasLocationPermission(context) || !hasBackgroundLocation(context)) return
            val app = context.applicationContext
            if (instance == null) {
                start(app)
            } else {
                // 服务活着时 poll 会走到 onTick（含网络补发），必须离开主线程
                thread(name = "loc_ensure") { poll(app) }
                return
            }
            armBackupTick(app)
        }

        /** 投递一颗一次性兜底心跳：拉活失败或服务被杀后，保证还有下一次重试机会。 */
        fun armBackupTick(context: Context, delayMs: Long = BACKUP_TICK_DELAY_MS) {
            try {
                val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
                val pi = PendingIntent.getBroadcast(
                    context, RC_BACKUP_TICK,
                    Intent(context, LocationTickReceiver::class.java).setAction(LocationTickReceiver.ACTION_TICK),
                    flags
                )
                val trigger = SystemClock.elapsedRealtime() + delayMs
                val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
                if (canExact) {
                    am.setExactAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pi
                    )
                } else {
                    am.setWindow(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger,
                        10L * 60 * 1000L, pi
                    )
                }
                DebugLog.i("loc ensureAlive: backup tick scheduled")
            } catch (e: Exception) {
                DebugLog.e("loc ensureAlive backup failed", e)
            }
        }

        /** 处理一条定位：过滤精度与频次 → 入队 → 异步补发；心跳主动取的点用 3/4 周期门槛，避免间隔翻倍。 */
        fun handleLocation(context: Context, location: Location, forced: Boolean = false) {
            if (!Prefs.getLocEnabled(context) || !hasLocationPermission(context) || !configured(context)) return
            val accuracy = location.accuracy
            val maxAccuracy = Prefs.getLocAccuracyMax(context).toFloat()
            if (accuracy > maxAccuracy && accuracy > 0f) {
                DebugLog.d("loc ignored: accuracy=${accuracy.toInt()}m > $maxAccuracy")
                return
            }
            val now = System.currentTimeMillis()
            if (now - location.time > 600_000L) {
                DebugLog.d("loc ignored: stale fix ${(now - location.time) / 1000}s old")
                return
            }
            val baseMs = Prefs.getLocIntervalSec(context) * 1000L
            val last = Prefs.getLocLastFixTime(context)

            // 静止锚点：记录最近一次真正移动的位置与时间；GPS 漂移不应重置退避
            val anchor = Prefs.getLocAnchor(context)
            // 阈值至少覆盖定位精度：精度差（如 50m）时小的位移可能只是漂移
            val moveThreshold = maxOf(
                Prefs.getLocMinMeters(context).coerceAtLeast(ANCHOR_MOVE_MIN_METERS),
                if (location.accuracy > 0f) location.accuracy.toInt() else 0
            )
            val moved = anchor.third > 0L && anchor.first != 0f && anchor.second != 0f &&
                    distanceMeters(
                        anchor.first.toDouble(), anchor.second.toDouble(),
                        location.latitude, location.longitude
                    ) >= moveThreshold
            val stationaryMs = if (anchor.third > 0L) now - anchor.third else 0L
            val level = if (!Prefs.getLocBackoffEnabled(context) || moved || stationaryMs < STATIONARY_MS) {
                0
            } else if (stationaryMs >= STATIONARY_MS * 2) {
                2
            } else {
                1
            }
            val intervalMs = intervalForLevel(context, level) * 1000L

            if (last > 0L) {
                val wasBackoff = Prefs.getLocBackoffLevel(context) > 0
                // 从退避中恢复：立即上报一次；移动中按 3/4 基础周期；静止按当前退避周期；
                // 心跳主动取的点放宽到 3/4，否则闹钟稍早到达时这个点被丢，要再等一整个周期
                val minGap = when {
                    moved && wasBackoff -> 60_000L
                    moved -> baseMs * 3 / 4
                    forced -> intervalMs * 3 / 4
                    else -> intervalMs
                }
                if (now - last < minGap) return
            }

            val battery = if (Prefs.getLocSendBattery(context)) OsmAndSender.batteryPct(context) else null
            val query = OsmAndSender.buildQuery(Prefs.getLocDeviceId(context), location, battery)
            lastFixLocation = location
            LocationQueue.enqueue(context, now / 1000L, query)
            Prefs.setLocLastFixTime(context, location.time)
            Prefs.setLocLastPos(context, location.latitude.toFloat(), location.longitude.toFloat())
            if (moved || anchor.third == 0L) {
                Prefs.setLocAnchor(context, location.latitude.toFloat(), location.longitude.toFloat(), now)
            }
            if (level != Prefs.getLocBackoffLevel(context)) {
                Prefs.setLocBackoffLevel(context, level)
                instance?.reschedule()
                DebugLog.i("loc backoff level=$level interval=${intervalMs / 1000}s")
            }
            instance?.refreshNotification()
            DebugLog.i("loc fixed: ${location.latitude},${location.longitude} acc=${accuracy.toInt()}m level=$level")

            withWakeLock(context) { LocationQueue.drainBlocking(context) }
        }

        /** 短时 WakeLock 包裹一次补发，避免后台线程被 Doze 挂起。 */
        private fun withWakeLock(context: Context, block: () -> Unit) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScreenOffTimer::loc_drain")
            wl.acquire(60_000L)
            try {
                block()
            } catch (e: Exception) {
                DebugLog.e("loc drain crashed", e)
            } finally {
                try { wl.release() } catch (_: Exception) {}
            }
        }
    }

    private lateinit var locationManager: LocationManager
    private lateinit var alarmManager: AlarmManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var tickPi: PendingIntent
    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null
    private var scheduled = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = handleLocation(this@LocationService, location)
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
        override fun onProviderEnabled(provider: String) {
            // GPS 关掉再打开后，currentProvider 可能从网络切回 GPS，重新调度切换定位源
            reschedule()
        }
        override fun onProviderDisabled(provider: String) { schedule() }
    }

    /** 被动定位：别的 App 或系统拿到定位时顺带收到，不额外唤醒 GPS，用于尽早发现移动。 */
    private val passiveListener = object : LocationListener {
        override fun onLocationChanged(location: Location) = handleLocation(this@LocationService, location)
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    /**
     * 系统定位源开关变化：GPS 关掉期间监听只挂在网络定位上，收不到
     * LocationListener 的 onProviderEnabled，必须靠这个广播重新调度切回。
     */
    private val providerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == LocationManager.PROVIDERS_CHANGED_ACTION) reschedule()
        }
    }

    override fun onCreate() {
        super.onCreate()
        DebugLog.init(applicationContext)
        instance = this
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        alarmManager = getSystemService(ALARM_SERVICE) as AlarmManager
        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        createChannel()
        try {
            registerReceiver(
                providerReceiver,
                IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION)
            )
        } catch (_: Exception) {}
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        tickPi = PendingIntent.getBroadcast(
            this, 0, Intent(this, LocationTickReceiver::class.java).setAction(LocationTickReceiver.ACTION_TICK), flags
        )
        val ht = HandlerThread("ScreenOffTimer:loc").apply { start() }
        handlerThread = ht
        handler = Handler(ht.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService 后必须先调用 startForeground，否则系统判定 FGS 启动失败
        startForeground(NOTIFICATION_ID, buildNotification())
        handler?.post { schedule() }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        cancelSchedule()
        try { unregisterReceiver(providerReceiver) } catch (_: Exception) {}
        handlerThread?.quitSafely()
        handlerThread = null
        handler = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun currentProvider(): String {
        val gps = LocationManager.GPS_PROVIDER
        val net = LocationManager.NETWORK_PROVIDER
        return when {
            Prefs.getLocUseGps(this) && locationManager.isProviderEnabled(gps) -> gps
            locationManager.isProviderEnabled(net) -> net
            locationManager.isProviderEnabled(gps) -> gps
            else -> net
        }
    }

    private fun schedule() {
        if (!Prefs.getLocEnabled(this) || !hasLocationPermission(this)) {
            stopSelf()
            return
        }
        cancelSchedule()
        val intervalMs = effectiveIntervalSec(this) * 1000L
        try {
            locationManager.requestLocationUpdates(
                currentProvider(), intervalMs, 0f, listener, handler!!.looper
            )
            try {
                locationManager.requestLocationUpdates(
                    LocationManager.PASSIVE_PROVIDER, 0L, 0f, passiveListener, handler!!.looper
                )
            } catch (_: Exception) {}
            armTick()
            scheduled = true
            DebugLog.i("loc schedule ok, interval=${intervalMs / 1000}s level=${Prefs.getLocBackoffLevel(this)}")
        } catch (e: SecurityException) {
            DebugLog.e("loc permission revoked", e)
            stopSelf()
        }
    }

    /**
     * 投递下一次心跳。用精确闹钟（一次性，onTick 末尾重新投递），
     * 避免 setInexactRepeating 被系统合并推迟，把 30 分钟退避的到达间隔漂移压到 ±1 分钟。
     * 触发点以「上次定位 / 上次尝试中较新的那个 + 周期」为基准：
     * - 只按上次定位算：取不到点时基准停在过去，会被 60s 下限拖着每分钟空转；
     * - 只按当前时刻算：小工具/短信唤醒触发的 poll 会把心跳不断往后推。
     */
    private fun armTick() {
        val intervalMs = effectiveIntervalSec(this) * 1000L
        val base = maxOf(
            Prefs.getLocLastFixTime(this),
            Prefs.getLocLastTickTime(this)
        )
        val remainingMs = if (base > 0L) {
            (intervalMs - (System.currentTimeMillis() - base)).coerceIn(60_000L, intervalMs)
        } else {
            intervalMs
        }
        val trigger = SystemClock.elapsedRealtime() + remainingMs
        try {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, tickPi
                )
            } else {
                alarmManager.setWindow(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, 10L * 60 * 1000L, tickPi
                )
            }
        } catch (_: SecurityException) {
            alarmManager.setWindow(
                AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, 10L * 60 * 1000L, tickPi
            )
        }
    }

    /** 退避等级或配置变化时重新投递采样与心跳周期。 */
    private fun reschedule() {
        handler?.post { schedule() }
    }

    private fun cancelSchedule() {
        if (!scheduled) return
        try { locationManager.removeUpdates(listener) } catch (_: Exception) {}
        try { locationManager.removeUpdates(passiveListener) } catch (_: Exception) {}
        alarmManager.cancel(tickPi)
        scheduled = false
    }

    private fun onTick() {
        if (!Prefs.getLocEnabled(this) || !hasLocationPermission(this)) {
            stopSelf()
            return
        }
        withWakeLock(this) {
            LocationQueue.drainBlocking(this)
            val now = System.currentTimeMillis()
            val intervalMs = effectiveIntervalSec(this) * 1000L
            val last = Prefs.getLocLastFixTime(this)
            if (last > 0L && now - last < intervalMs * 3 / 4) {
                armTick() // 本次没产出新点，也要续上下一次心跳
                return@withWakeLock
            }
            // 心跳主动请求一次定位：被动回调可能被 ROM 限制，缓存超过 10 分钟也不可信；
            // 记录尝试时间（无论成败），取不到点时下一次心跳也不会缩到每分钟一次；
            // 没取到新点时退回系统缓存兜底
            Prefs.setLocLastTickTime(this, now)
            val fresh = requestFreshFix()
            val cached = if (fresh == null) {
                try { locationManager.getLastKnownLocation(currentProvider()) } catch (_: Exception) { null }
            } else null
            val fix = fresh ?: cached?.takeIf { now - it.time < 600_000L }
            if (fix != null) {
                handleLocation(this, fix, forced = true)
            }
            armTick()
        }
        refreshNotification()
    }

    /**
     * 心跳时主动请求一次定位（最长等 20 秒，在后台线程调用），
     * 不依赖被动回调，避免后台定位回调被 ROM 限制后心跳发不出任何点。
     *
     * 定位源按「优先 GPS」开关选择，GPS 比网络定位费电得多，不该默认都开：
     * - 关闭：只用网络定位，网络不可用才退到 GPS；
     * - 开启：GPS 与网络双源同开，精度达标的点先到先用。
     *
     * 结束等待的条件是「精度达标」而不是「谁先出点」：超上限的点会被
     * handleLocation 丢弃，白跑一次心跳——不达标的点先记着当兜底，
     * 继续等更准的点直到超时。
     */
    private fun requestFreshFix(): Location? {
        val lm = locationManager
        val gpsOk = try { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) } catch (_: Exception) { false }
        val netOk = try { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) } catch (_: Exception) { false }
        val providers = mutableListOf<String>()
        if (Prefs.getLocUseGps(this)) {
            if (gpsOk) providers += LocationManager.GPS_PROVIDER
            if (netOk) providers += LocationManager.NETWORK_PROVIDER
        } else {
            if (netOk) providers += LocationManager.NETWORK_PROVIDER
            if (providers.isEmpty() && gpsOk) providers += LocationManager.GPS_PROVIDER
        }
        if (providers.isEmpty()) return null

        val maxAcc = Prefs.getLocAccuracyMax(this).toFloat()
        val lock = Any()
        var best: Location? = null
        var bestAcc = Float.MAX_VALUE
        var accurate: Location? = null
        val latch = java.util.concurrent.CountDownLatch(1)
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val acc = location.accuracy
                synchronized(lock) {
                    if (acc < bestAcc) {
                        best = location
                        bestAcc = acc
                    }
                    if (acc <= maxAcc && accurate == null) {
                        accurate = location
                        latch.countDown()
                    }
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        val started = SystemClock.elapsedRealtime()
        for (p in providers) {
            try { lm.requestLocationUpdates(p, 0L, 0f, l, handler!!.looper) } catch (_: Exception) {}
        }
        try {
            latch.await(20, java.util.concurrent.TimeUnit.SECONDS)
        } catch (_: InterruptedException) {}
        for (p in providers) {
            try { lm.removeUpdates(l) } catch (_: Exception) {}
        }
        val qualified = accurate
        val fallback = best
        val fix = qualified ?: fallback
        // 事后排查用：用了哪些源、等了多久、是达标还是超时兜底还是没拿到点
        val outcome = when {
            qualified != null -> "达标(${qualified.provider}, acc=${qualified.accuracy.toInt()}m)"
            fallback != null -> "超时兜底(${fallback.provider}, acc=${fallback.accuracy.toInt()}m)"
            else -> "无点"
        }
        DebugLog.i("loc fresh fix: src=${providers.joinToString("+")}, " +
                "wait=${(SystemClock.elapsedRealtime() - started) / 1000}s, $outcome")
        return fix
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "防丢", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        )
        val lastSent = Prefs.getLocLastSentTime(this)
        val title = if (lastSent > 0L) {
            val ago = (System.currentTimeMillis() - lastSent) / 1000L
            when {
                ago < 60 -> "最近同步：刚刚"
                ago < 3600 -> "最近同步：${ago / 60} 分钟前"
                ago < 86400 -> "最近同步：${ago / 3600} 小时前"
                else -> "最近同步：${ago / 86400} 天前"
            }
        } else {
            "最近同步：等待首次同步"
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("Deprecation")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    private fun refreshNotification() {
        notificationManager.notify(NOTIFICATION_ID, buildNotification())
    }
}
