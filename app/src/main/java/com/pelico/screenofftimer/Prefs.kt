package com.pelico.screenofftimer

import android.content.Context

object Prefs {
    private const val NAME = "screen_off_timer"
    private const val KEY_END_TIME = "end_time"
    private const val KEY_LAST_MINUTES = "last_minutes"

    fun getEndTime(context: Context): Long =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getLong(KEY_END_TIME, 0L)

    fun setEndTime(context: Context, endTime: Long) {
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_END_TIME, endTime).apply()
    }

    fun clear(context: Context) = setEndTime(context, 0L)

    fun getLastMinutes(context: Context): Long =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getLong(KEY_LAST_MINUTES, 45L)

    fun setLastMinutes(context: Context, minutes: Long) {
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_MINUTES, minutes).apply()
    }
}
