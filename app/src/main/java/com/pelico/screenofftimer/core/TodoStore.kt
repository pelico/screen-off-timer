package com.pelico.screenofftimer.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 待办清单：本地 SharedPreferences + 系统自带 org.json，零第三方依赖。 */
object TodoStore {

    data class Item(
        val id: Long,
        val text: String,
        val done: Boolean,
        val createdAt: Long,
        val remindAt: Long = 0L,
        val notified: Boolean = false
    )

    private const val PREFS = "screen_off_timer"
    private const val KEY = "todos"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(context: Context): List<Item> = try {
        val arr = JSONArray(prefs(context).getString(KEY, "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val text = o.optString("text")
            if (text.isBlank()) null else Item(
                id = o.optLong("id"),
                text = text,
                done = o.optBoolean("done", false),
                createdAt = o.optLong("createdAt"),
                remindAt = o.optLong("remindAt", 0L),
                notified = o.optBoolean("notified", false)
            )
        }.sortedBy { it.createdAt }
    } catch (_: Exception) {
        emptyList()
    }

    fun pending(context: Context): List<Item> = list(context).filter { !it.done }

    /** 最新一条未完成待办（创建时间最晚）。 */
    fun latestPending(context: Context): Item? = pending(context).maxByOrNull { it.createdAt }

    fun add(context: Context, text: String, remindAt: Long = 0L): Item {
        val now = System.currentTimeMillis()
        val item = Item(now, text.trim(), false, now, remindAt)
        save(context, list(context) + item)
        return item
    }

    fun setDone(context: Context, id: Long, done: Boolean) {
        save(context, list(context).map { if (it.id == id) it.copy(done = done) else it })
    }

    fun setRemind(context: Context, id: Long, remindAt: Long) {
        save(context, list(context).map {
            if (it.id == id) it.copy(remindAt = remindAt, notified = false) else it
        })
    }

    fun markNotified(context: Context, id: Long) {
        save(context, list(context).map { if (it.id == id) it.copy(notified = true) else it })
    }

    fun remove(context: Context, id: Long) {
        save(context, list(context).filterNot { it.id == id })
    }

    private fun save(context: Context, items: List<Item>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("text", it.text)
                    .put("done", it.done)
                    .put("createdAt", it.createdAt)
                    .put("remindAt", it.remindAt)
                    .put("notified", it.notified)
            )
        }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }
}
