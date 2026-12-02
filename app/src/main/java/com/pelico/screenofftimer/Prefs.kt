package com.pelico.screenofftimer

import android.content.Context

object Prefs {
    private const val NAME = "screen_off_timer"
    private const val KEY_END_TIME = "end_time"
    private const val KEY_LAST_MINUTES = "last_minutes"
    private const val KEY_PAUSED = "paused"
    private const val KEY_REMAINING = "remaining"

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
}
