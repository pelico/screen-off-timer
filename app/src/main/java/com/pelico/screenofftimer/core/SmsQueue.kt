package com.pelico.screenofftimer.core

import android.content.Context
import com.pelico.screenofftimer.Prefs
import org.json.JSONArray
import kotlin.concurrent.thread

/**
 * 短信转发失败重试队列：钉钉发送失败的消息先落盘，
 * 之后任一时机（下一条短信 / 开机 / 打开 App）自动补发。
 * 上限 30 条，超出丢最旧的，防止无限膨胀。
 */
object SmsQueue {
    private const val MAX = 30
    private val lock = Any()

    /** 当前积压条数。 */
    fun size(ctx: Context): Int = synchronized(lock) { read(ctx).length() }

    /** 发送失败的消息入队。 */
    fun enqueue(ctx: Context, content: String) {
        synchronized(lock) {
            val arr = read(ctx)
            arr.put(content)
            while (arr.length() > MAX) arr.remove(0)
            write(ctx, arr)
        }
        DebugLog.i("sms queued, backlog=${size(ctx)}")
    }

    /** 异步补发（UI 线程用）。 */
    fun drain(ctx: Context) {
        val app = ctx.applicationContext
        thread { drainBlocking(app) }
    }

    /** 阻塞补发，须在后台线程调用（Receiver 的 goAsync / 短信接收线程）。 */
    fun drainBlocking(ctx: Context) {
        val webhook = Prefs.getSmsWebhook(ctx)
        val secret = Prefs.getSmsSecret(ctx)
        if (webhook.isBlank() || !Prefs.getSmsEnabled(ctx)) return
        synchronized(lock) {
            val arr = read(ctx)
            if (arr.length() == 0) return
            val remaining = JSONArray()
            for (i in 0 until arr.length()) {
                val content = arr.optString(i)
                val error = DingTalk.send(webhook, secret, content)
                if (error == null) {
                    DebugLog.i("sms backlog resent #$i")
                } else {
                    remaining.put(content)
                    DebugLog.e("sms backlog retry failed #$i: $error")
                }
            }
            write(ctx, remaining)
        }
    }

    private fun read(ctx: Context): JSONArray = try {
        JSONArray(Prefs.getSmsQueue(ctx))
    } catch (_: Exception) {
        JSONArray()
    }

    private fun write(ctx: Context, arr: JSONArray) {
        Prefs.setSmsQueue(ctx, arr.toString())
    }
}
