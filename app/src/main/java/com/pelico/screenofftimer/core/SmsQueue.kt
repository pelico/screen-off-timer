package com.pelico.screenofftimer.core

import android.content.Context
import com.pelico.screenofftimer.Prefs
import org.json.JSONArray
import kotlin.concurrent.thread

/**
 * 短信转发失败重试队列：钉钉发送失败的消息先落盘，
 * 之后任一时机（下一条短信 / 开机 / 打开 App）自动补发。
 * 上限 30 条，超出丢最旧的，防止无限膨胀。
 *
 * 注意：网络请求必须在锁外执行——否则 UI 线程读 size() 会被长时间阻塞。
 */
object SmsQueue {
    private const val MAX = 30

    /** 每轮最多补发几条：Receiver 的 goAsync 窗口只有几十秒，不能一次打满。 */
    private const val DRAIN_BATCH = 5
    private val lock = Any()

    /** 当前积压条数。 */
    fun size(ctx: Context): Int = synchronized(lock) { read(ctx).length() }

    /** 发送失败的消息入队。 */
    fun enqueue(ctx: Context, content: String) {
        val backlog = synchronized(lock) {
            val arr = read(ctx)
            arr.put(content)
            while (arr.length() > MAX) arr.remove(0)
            write(ctx, arr)
            arr.length()
        }
        DebugLog.i("sms queued, backlog=$backlog")
    }

    /** 异步补发（UI 线程用）。 */
    fun drain(ctx: Context) {
        val app = ctx.applicationContext
        thread { drainBlocking(app) }
    }

    /** 阻塞补发，每轮最多 DRAIN_BATCH 条，须在后台线程调用。 */
    fun drainBlocking(ctx: Context) {
        val webhook = Prefs.getSmsWebhook(ctx)
        val secret = Prefs.getSmsSecret(ctx)
        if (webhook.isBlank() || !Prefs.getSmsEnabled(ctx)) return

        // 锁内只取快照：先把本批移出队列（失败的稍后放回），锁外发网络
        val batch: List<String> = synchronized(lock) {
            val arr = read(ctx)
            if (arr.length() == 0) return
            val n = minOf(arr.length(), DRAIN_BATCH)
            val items = (0 until n).map { arr.optString(it) }
            val rest = JSONArray()
            for (i in n until arr.length()) rest.put(arr.get(i))
            write(ctx, rest)
            items
        }

        val failed = mutableListOf<String>()
        batch.forEachIndexed { i, content ->
            val error = DingTalk.send(webhook, secret, content)
            if (error == null) {
                DebugLog.i("sms backlog resent #$i")
            } else {
                failed += content
                DebugLog.e("sms backlog retry failed #$i: $error")
            }
        }

        if (failed.isNotEmpty()) synchronized(lock) {
            // 失败项放回队首，保持「先来先发」
            val arr = read(ctx)
            val merged = JSONArray()
            failed.forEach { merged.put(it) }
            for (i in 0 until arr.length()) merged.put(arr.get(i))
            while (merged.length() > MAX) merged.remove(merged.length() - 1)
            write(ctx, merged)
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
