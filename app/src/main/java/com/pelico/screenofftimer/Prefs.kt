package com.pelico.screenofftimer

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue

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

    private fun prefs(context: Context) = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun getEndTime(context: Context): Long = prefs(context).getLong(KEY_END_TIME, 0L)

    fun setEndTime(context: Context, endTime: Long) {
        prefs(context).edit().putLong(KEY_END_TIME, endTime).apply()
    }

    fun isPaused(context: Context): Boolean = prefs(context).getBoolean(KEY_PAUSED, false)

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
        val radiusPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            Prefs.getBubbleRadius(context) * 0.6f,
            context.resources.displayMetrics
        )
        return GradientDrawable().apply {
            setColor(Color.argb(alpha, Color.red(base), Color.green(base), Color.blue(base)))
            cornerRadius = radiusPx
        }
    }
}
