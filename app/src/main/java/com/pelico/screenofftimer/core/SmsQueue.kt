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
    private val draining = java.util.concurrent.atomic.AtomicBoolean(false)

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
        // 单飞：两个线程同时补发会取到同一批、各删一次队首，把没发的也删掉
        if (!draining.compareAndSet(false, true)) return
        try {
            drainLocked(webhook, secret, ctx)
        } finally {
            draining.set(false)
        }
    }

    private fun drainLocked(webhook: String, secret: String, ctx: Context) {

        // 锁内只取快照、不动队列：发成功之后才移除，
        // 中途进程被杀最多重发（钉钉重复一条），不会丢消息
        val batch: List<String> = synchronized(lock) {
            val arr = read(ctx)
            if (arr.length() == 0) return
            val n = minOf(arr.length(), DRAIN_BATCH)
            (0 until n).map { arr.optString(it) }
        }

        val failed = mutableListOf<Int>()
        batch.forEachIndexed { i, content ->
            val error = DingTalk.send(webhook, secret, content)
            if (error == null) {
                DebugLog.i("sms backlog resent #$i")
            } else {
                failed += i
                DebugLog.e("sms backlog retry failed #$i: $error")
            }
        }

        // 从队列头部移除本批发送过的条目，失败的放回队首保持「先来先发」；
        // 发送期间新入队的消息只会追加到尾部，不受影响
        if (failed.size < batch.size) synchronized(lock) {
            val arr = read(ctx)
            val merged = JSONArray()
            failed.forEach { merged.put(batch[it]) }
            for (i in batch.size until arr.length()) merged.put(arr.get(i))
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
