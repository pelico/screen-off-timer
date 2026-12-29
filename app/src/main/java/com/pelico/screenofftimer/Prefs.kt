package com.pelico.screenofftimer

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import java.util.Date
import java.util.Locale

object Prefs {
    private const val NAME = "screen_off_timer"
    private const val KEY_END_TIME = "end_time"
    private const val KEY_LAST_MINUTES = "last_minutes"
    private const val KEY_PAUSED = "paused"
    private const val KEY_REMAINING = "remaining"
    private const val KEY_FLOAT_X = "float_x"
    private const val KEY_FLOAT_Y = "float_y"
    private const val KEY_BUBBLE_HUE = "bubble_hue"
    private const val KEY_BUBBLE_ALPHA = "bubble_alpha"
    private const val KEY_BUBBLE_RADIUS = "bubble_radius"
    private const val KEY_SMS_ENABLED = "sms_enabled"
    private const val KEY_SMS_WEBHOOK = "sms_webhook"
    private const val KEY_SMS_SECRET = "sms_secret"
    private const val KEY_SMS_QUEUE = "sms_queue"
    private const val KEY_SMS_FILTER_NUMBERS = "sms_filter_numbers"
    private const val KEY_SMS_FILTER_KEYWORDS = "sms_filter_keywords"
    private const val KEY_SMS_META_BATTERY = "sms_meta_battery"
    private const val KEY_SMS_META_NETWORK = "sms_meta_network"
    private const val KEY_SMS_META_SCREEN = "sms_meta_screen"
    private const val KEY_LOC_ENABLED = "loc_enabled"
    private const val KEY_LOC_SERVER = "loc_server"
    private const val KEY_LOC_DEVICE_ID = "loc_device_id"
    private const val KEY_LOC_INTERVAL_SEC = "loc_interval_sec"
    private const val KEY_LOC_ACCURACY_MAX = "loc_accuracy_max"
    private const val KEY_LOC_MIN_METERS = "loc_min_meters"
    private const val KEY_LOC_USE_GPS = "loc_use_gps"
    private const val KEY_LOC_SEND_BATTERY = "loc_send_battery"
    private const val KEY_LOC_LAST_FIX_TIME = "loc_last_fix_time"
    private const val KEY_LOC_LAST_TICK_TIME = "loc_last_tick_time"
    private const val KEY_UI_DARK = "ui_dark"
    private const val KEY_LOC_LAST_LAT = "loc_last_lat"
    private const val KEY_LOC_LAST_LON = "loc_last_lon"
    private const val KEY_LOC_ANCHOR_LAT = "loc_anchor_lat"
    private const val KEY_LOC_ANCHOR_LON = "loc_anchor_lon"
    private const val KEY_LOC_ANCHOR_TIME = "loc_anchor_time"
    private const val KEY_LOC_BACKOFF_ENABLED = "loc_backoff_enabled"
    private const val KEY_LOC_BACKOFF_LEVEL = "loc_backoff_level"
    private const val KEY_LOC_SENT_COUNT = "loc_sent_count"
    private const val KEY_LOC_FAIL_COUNT = "loc_fail_count"
    private const val KEY_LOC_LAST_SENT_TIME = "loc_last_sent_time"
    private const val KEY_LOC_LAST_ERROR = "loc_last_error"
    private const val KEY_LOC_TODAY_COUNT = "loc_today_count"
    private const val KEY_LOC_TODAY_DATE = "loc_today_date"
    private const val KEY_LOC_TODAY_FAIL_COUNT = "loc_today_fail_count"
    private const val KEY_LOC_TODAY_FAIL_DATE = "loc_today_fail_date"
    private const val KEY_LOC_PW_HASH = "loc_password_hash"
    private const val KEY_LOC_PW_SALT = "loc_password_salt"

    private fun prefs(context: Context) = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun getEndTime(context: Context): Long = prefs(context).getLong(KEY_END_TIME, 0L)

    fun setEndTime(context: Context, endTime: Long) {
        prefs(context).edit().putLong(KEY_END_TIME, endTime).apply()
    }

    fun isPaused(context: Context): Boolean = prefs(context).getBoolean(KEY_PAUSED, false)

    /** 深色模式：手动切换，不跟随系统。 */
    fun getUiDark(context: Context): Boolean = prefs(context).getBoolean(KEY_UI_DARK, false)

    fun setUiDark(context: Context, dark: Boolean) {
        prefs(context).edit().putBoolean(KEY_UI_DARK, dark).apply()
    }

    fun getRemaining(context: Context): Long = prefs(context).getLong(KEY_REMAINING, 0L)

    fun setPaused(context: Context, paused: Boolean, remaining: Long) {
        prefs(context).edit()
            .putBoolean(KEY_PAUSED, paused)
            .putLong(KEY_REMAINING, remaining)
            .apply()
    }

    fun clear(context: Context) {
        prefs(context).edit()
            .putLong(KEY_END_TIME, 0L)
            .putBoolean(KEY_PAUSED, false)
            .putLong(KEY_REMAINING, 0L)
            .apply()
    }

    fun getLastMinutes(context: Context): Long = prefs(context).getLong(KEY_LAST_MINUTES, 45L)

    fun setLastMinutes(context: Context, minutes: Long) {
        prefs(context).edit().putLong(KEY_LAST_MINUTES, minutes).apply()
    }

    // ---------- 悬浮窗位置（拖动后持久化，重建不回原位） ----------
    fun getFloatX(context: Context): Int = prefs(context).getInt(KEY_FLOAT_X, 40)

    fun getFloatY(context: Context): Int = prefs(context).getInt(KEY_FLOAT_Y, 160)

    fun setFloatPos(context: Context, x: Int, y: Int) {
        prefs(context).edit().putInt(KEY_FLOAT_X, x).putInt(KEY_FLOAT_Y, y).apply()
    }

    // ---------- 悬浮窗外观（0=默认黑；1..360=色相0..359） ----------
    fun getBubbleHue(context: Context): Int = prefs(context).getInt(KEY_BUBBLE_HUE, 0)

    fun setBubbleHue(context: Context, hue: Int) {
        prefs(context).edit().putInt(KEY_BUBBLE_HUE, hue).apply()
    }

    fun getBubbleAlpha(context: Context): Int = prefs(context).getInt(KEY_BUBBLE_ALPHA, 200)

    fun setBubbleAlpha(context: Context, alpha: Int) {
        prefs(context).edit().putInt(KEY_BUBBLE_ALPHA, alpha).apply()
    }

    fun getBubbleRadius(context: Context): Int = prefs(context).getInt(KEY_BUBBLE_RADIUS, 0)

    fun setBubbleRadius(context: Context, radius: Int) {
        prefs(context).edit().putInt(KEY_BUBBLE_RADIUS, radius).apply()
    }

    // ---------- 短信转发 ----------
    fun getSmsEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_SMS_ENABLED, false)

    fun setSmsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SMS_ENABLED, enabled).apply()
    }

    fun getSmsWebhook(context: Context): String = prefs(context).getString(KEY_SMS_WEBHOOK, "").orEmpty()

    fun setSmsWebhook(context: Context, webhook: String) {
        prefs(context).edit().putString(KEY_SMS_WEBHOOK, webhook.trim()).apply()
    }

    fun getSmsSecret(context: Context): String = prefs(context).getString(KEY_SMS_SECRET, "").orEmpty()

    fun setSmsSecret(context: Context, secret: String) {
        prefs(context).edit().putString(KEY_SMS_SECRET, secret.trim()).apply()
    }

    // ---------- 短信转发失败重试队列（JSON 数组字符串） ----------
    fun getSmsQueue(context: Context): String = prefs(context).getString(KEY_SMS_QUEUE, "[]").orEmpty()

    fun setSmsQueue(context: Context, queue: String) {
        prefs(context).edit().putString(KEY_SMS_QUEUE, queue).apply()
    }

    // ---------- 短信转发过滤规则（留空=不过滤） ----------
    fun getSmsFilterNumbers(context: Context): String = prefs(context).getString(KEY_SMS_FILTER_NUMBERS, "").orEmpty()

    fun setSmsFilterNumbers(context: Context, numbers: String) {
        prefs(context).edit().putString(KEY_SMS_FILTER_NUMBERS, numbers.trim()).apply()
    }

    fun getSmsFilterKeywords(context: Context): String = prefs(context).getString(KEY_SMS_FILTER_KEYWORDS, "").orEmpty()

    fun setSmsFilterKeywords(context: Context, keywords: String) {
        prefs(context).edit().putString(KEY_SMS_FILTER_KEYWORDS, keywords.trim()).apply()
    }

    // ---------- 消息附加信息（随短信一起推送，逐项开关） ----------
    fun getSmsMetaBattery(context: Context): Boolean = prefs(context).getBoolean(KEY_SMS_META_BATTERY, true)

    fun setSmsMetaBattery(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_SMS_META_BATTERY, on).apply()
    }

    fun getSmsMetaNetwork(context: Context): Boolean = prefs(context).getBoolean(KEY_SMS_META_NETWORK, true)

    fun setSmsMetaNetwork(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_SMS_META_NETWORK, on).apply()
    }

    fun getSmsMetaScreen(context: Context): Boolean = prefs(context).getBoolean(KEY_SMS_META_SCREEN, false)

    fun setSmsMetaScreen(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_SMS_META_SCREEN, on).apply()
    }

    // ---------- 防丢（Traccar / OsmAnd HTTP） ----------
    fun getLocEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_LOC_ENABLED, false)

    fun setLocEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LOC_ENABLED, enabled).apply()
    }

    fun getLocServer(context: Context): String =
        prefs(context).getString(KEY_LOC_SERVER, "http://100.100.1.5:5055").orEmpty()

    fun setLocServer(context: Context, server: String) {
        prefs(context).edit().putString(KEY_LOC_SERVER, server.trim().trimEnd('/')).apply()
    }

    fun getLocDeviceId(context: Context): String =
        prefs(context).getString(KEY_LOC_DEVICE_ID, "demo-phone-001").orEmpty()

    fun setLocDeviceId(context: Context, deviceId: String) {
        prefs(context).edit().putString(KEY_LOC_DEVICE_ID, deviceId.trim()).apply()
    }

    fun getLocIntervalSec(context: Context): Long =
        prefs(context).getLong(KEY_LOC_INTERVAL_SEC, 300L).coerceIn(60L, 86_400L)

    fun setLocIntervalSec(context: Context, seconds: Long) {
        prefs(context).edit().putLong(KEY_LOC_INTERVAL_SEC, seconds.coerceIn(60L, 86_400L)).apply()
    }

    fun getLocAccuracyMax(context: Context): Int =
        prefs(context).getInt(KEY_LOC_ACCURACY_MAX, 100).coerceIn(10, 2000)

    fun setLocAccuracyMax(context: Context, meters: Int) {
        prefs(context).edit().putInt(KEY_LOC_ACCURACY_MAX, meters.coerceIn(10, 2000)).apply()
    }

    fun getLocMinMeters(context: Context): Int =
        prefs(context).getInt(KEY_LOC_MIN_METERS, 15).coerceIn(0, 1000)

    fun setLocMinMeters(context: Context, meters: Int) {
        prefs(context).edit().putInt(KEY_LOC_MIN_METERS, meters.coerceIn(0, 1000)).apply()
    }

    fun getLocUseGps(context: Context): Boolean = prefs(context).getBoolean(KEY_LOC_USE_GPS, false)

    fun setLocUseGps(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_LOC_USE_GPS, on).apply()
    }

    fun getLocSendBattery(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LOC_SEND_BATTERY, true)

    fun setLocSendBattery(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_LOC_SEND_BATTERY, on).apply()
    }

    fun getLocLastFixTime(context: Context): Long =
        prefs(context).getLong(KEY_LOC_LAST_FIX_TIME, 0L)

    fun setLocLastFixTime(context: Context, time: Long) {
        prefs(context).edit().putLong(KEY_LOC_LAST_FIX_TIME, time).apply()
    }

    /** 上次心跳尝试时间：取不到点时用它兜住重试节奏，避免每分钟空转。 */
    fun getLocLastTickTime(context: Context): Long =
        prefs(context).getLong(KEY_LOC_LAST_TICK_TIME, 0L)

    fun setLocLastTickTime(context: Context, time: Long) {
        prefs(context).edit().putLong(KEY_LOC_LAST_TICK_TIME, time).apply()
    }

    fun getLocLastLat(context: Context): Float = prefs(context).getFloat(KEY_LOC_LAST_LAT, 0f)

    fun getLocLastLon(context: Context): Float = prefs(context).getFloat(KEY_LOC_LAST_LON, 0f)

    fun setLocLastPos(context: Context, lat: Float, lon: Float) {
        prefs(context).edit().putFloat(KEY_LOC_LAST_LAT, lat).putFloat(KEY_LOC_LAST_LON, lon).apply()
    }

    /** 静止判定锚点：最近一次真正移动的位置与时间。 */
    fun getLocAnchor(context: Context): Triple<Float, Float, Long> {
        val p = prefs(context)
        return Triple(p.getFloat(KEY_LOC_ANCHOR_LAT, 0f), p.getFloat(KEY_LOC_ANCHOR_LON, 0f),
            p.getLong(KEY_LOC_ANCHOR_TIME, 0L))
    }

    fun setLocAnchor(context: Context, lat: Float, lon: Float, time: Long) {
        prefs(context).edit()
            .putFloat(KEY_LOC_ANCHOR_LAT, lat)
            .putFloat(KEY_LOC_ANCHOR_LON, lon)
            .putLong(KEY_LOC_ANCHOR_TIME, time)
            .apply()
    }

    fun getLocBackoffEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LOC_BACKOFF_ENABLED, true)

    fun setLocBackoffEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_LOC_BACKOFF_ENABLED, on).apply()
    }

    fun getLocBackoffLevel(context: Context): Int =
        prefs(context).getInt(KEY_LOC_BACKOFF_LEVEL, 0).coerceIn(0, 2)

    fun setLocBackoffLevel(context: Context, level: Int) {
        prefs(context).edit().putInt(KEY_LOC_BACKOFF_LEVEL, level.coerceIn(0, 2)).apply()
    }

    // ── 防丢密码：只存 SHA-256(salt+password)，不存明文 ──
    fun hasLocPassword(context: Context): Boolean =
        prefs(context).getString(KEY_LOC_PW_HASH, "").orEmpty().isNotBlank()

    fun setLocPassword(context: Context, plain: String) {
        val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        prefs(context).edit()
            .putString(KEY_LOC_PW_SALT, salt)
            .putString(KEY_LOC_PW_HASH, locSha256(salt + plain))
            .apply()
    }

    fun verifyLocPassword(context: Context, plain: String): Boolean {
        val p = prefs(context)
        val salt = p.getString(KEY_LOC_PW_SALT, "").orEmpty()
        val hash = p.getString(KEY_LOC_PW_HASH, "").orEmpty()
        return hash.isNotEmpty() && locSha256(salt + plain) == hash
    }

    fun clearLocPassword(context: Context) {
        prefs(context).edit().remove(KEY_LOC_PW_HASH).remove(KEY_LOC_PW_SALT).apply()
    }

    private fun locSha256(s: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun getLocSentCount(context: Context): Long = prefs(context).getLong(KEY_LOC_SENT_COUNT, 0L)
    fun getLocFailCount(context: Context): Long = prefs(context).getLong(KEY_LOC_FAIL_COUNT, 0L)

    fun getLocTodayFailCount(context: Context): Long {
        val p = prefs(context)
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        return if (p.getString(KEY_LOC_TODAY_FAIL_DATE, "") == today)
            p.getLong(KEY_LOC_TODAY_FAIL_COUNT, 0L) else 0L
    }
    fun getLocLastSentTime(context: Context): Long = prefs(context).getLong(KEY_LOC_LAST_SENT_TIME, 0L)
    fun getLocLastError(context: Context): String =
        prefs(context).getString(KEY_LOC_LAST_ERROR, "").orEmpty()
    fun getLocTodayCount(context: Context): Long {
        val p = prefs(context)
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        return if (p.getString(KEY_LOC_TODAY_DATE, "") == today)
            p.getLong(KEY_LOC_TODAY_COUNT, 0L) else 0L
    }

    fun recordLocSent(context: Context) {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val todayCount = getLocTodayCount(context) + 1
        prefs(context).edit()
            .putLong(KEY_LOC_SENT_COUNT, getLocSentCount(context) + 1)
            .putLong(KEY_LOC_LAST_SENT_TIME, System.currentTimeMillis())
            .putString(KEY_LOC_LAST_ERROR, "")
            .putString(KEY_LOC_TODAY_DATE, today)
            .putLong(KEY_LOC_TODAY_COUNT, todayCount)
            .apply()
    }

    fun recordLocFail(context: Context, error: String) {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val todayCount = getLocTodayFailCount(context) + 1
        prefs(context).edit()
            .putLong(KEY_LOC_FAIL_COUNT, getLocFailCount(context) + 1)
            .putString(KEY_LOC_LAST_ERROR, error.take(120))
            .putString(KEY_LOC_TODAY_FAIL_DATE, today)
            .putLong(KEY_LOC_TODAY_FAIL_COUNT, todayCount)
            .apply()
    }
}

/** 悬浮窗背景，Service 与设置页预览共用一套规则。 */
object BubbleStyle {
    fun drawable(context: Context, paused: Boolean): GradientDrawable {
        val hue = Prefs.getBubbleHue(context)
        val base = if (paused) {
            Color.parseColor("#8D6E00")
        } else if (hue == 0) {
            Color.parseColor("#000000")
        } else {
            Color.HSVToColor(floatArrayOf((hue - 1).toFloat(), 0.78f, 0.58f))
        }
        val alpha = Prefs.getBubbleAlpha(context)
        // 圆角 0 会变成直角黑块，观感生硬；0 视为「默认圆角」24dp
        val radiusSetting = Prefs.getBubbleRadius(context)
        val radiusDp = if (radiusSetting <= 0) 24f else radiusSetting * 0.6f
        val radiusPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            radiusDp,
            context.resources.displayMetrics
        )
        return GradientDrawable().apply {
            setColor(Color.argb(alpha, Color.red(base), Color.green(base), Color.blue(base)))
            cornerRadius = radiusPx
        }
    }
}
