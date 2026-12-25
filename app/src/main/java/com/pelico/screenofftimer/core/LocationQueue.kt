package com.pelico.screenofftimer.core

import android.content.Context
import com.pelico.screenofftimer.Prefs
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * 定位点离线队列：按行存 NDJSON 文件（每行 "<秒级时间戳>|<OsmAnd 查询串>"），
 * 上传失败时落盘，联网后按先后顺序补发。
 *
 * 定位点数量远大于短信，不能照搬 SmsQueue 的 SharedPreferences 字符串；
 * 另外网络请求必须在锁外执行，且失败即停，避免乱序入库影响 Traccar 的里程/行程统计。
 */
object LocationQueue {
    private const val FILE_NAME = "loc_queue.ndjson"
    private const val MAX = 5_000
    private const val MAX_AGE_SEC = 7L * 24 * 3600
    private const val DRAIN_BATCH = 30
    private val lock = Any()
    private val draining = AtomicBoolean(false)

    private fun file(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    fun size(ctx: Context): Int = synchronized(lock) {
        val f = file(ctx)
        if (!f.exists()) 0 else try {
            f.readLines().size
        } catch (_: Exception) {
            0
        }
    }

    fun enqueue(ctx: Context, timestampSec: Long, query: String) {
        synchronized(lock) {
            val f = file(ctx)
            try {
                f.appendText("$timestampSec|$query\n")
                val lines = f.readLines()
                if (lines.size > MAX) {
                    f.writeText(lines.takeLast(MAX).joinToString("\n", postfix = "\n"))
                }
            } catch (e: Exception) {
                DebugLog.e("loc queue enqueue failed", e)
            }
        }
    }

    /** 异步补发（UI 线程用）。 */
    fun drain(ctx: Context) {
        val app = ctx.applicationContext
        thread { drainBlocking(app) }
    }

    /** 阻塞补发，须在后台线程调用。 */
    fun drainBlocking(ctx: Context): Int {
        if (!draining.compareAndSet(false, true)) return 0
        var sent = 0
        try {
            val server = Prefs.getLocServer(ctx)
            if (server.isBlank() || !Prefs.getLocEnabled(ctx)) return 0
            val nowSec = System.currentTimeMillis() / 1000L

            // 锁内只取快照 + 清掉过期点，锁外做网络请求
            val batch = synchronized(lock) {
                val f = file(ctx)
                if (!f.exists()) return@synchronized emptyList<String>()
                val lines = try { f.readLines() } catch (_: Exception) { return@synchronized emptyList() }
                val keep = mutableListOf<String>()
                val due = mutableListOf<String>()
                for (line in lines) {
                    val ts = line.substringBefore('|').toLongOrNull() ?: 0L
                    if (nowSec - ts > MAX_AGE_SEC) continue // 过期点丢弃，不补发
                    keep += line
                    if (due.size < DRAIN_BATCH) due += line
                }
                if (keep.size != lines.size) {
                    try { f.writeText(keep.joinToString("\n", postfix = "\n")) } catch (_: Exception) {}
                }
                due
            }
            if (batch.isEmpty()) return 0

            for (line in batch) {
                val query = line.substringAfter('|')
                if (query.isBlank()) {
                    sent++
                    continue
                }
                val error = OsmAndSender.send(server, query)
                if (error == null) {
                    sent++
                    Prefs.recordLocSent(ctx)
                } else {
                    DebugLog.w("loc backlog retry failed: $error")
                    Prefs.recordLocFail(ctx, error)
                    break // 失败即停，保持先来先发
                }
            }

            if (sent > 0) synchronized(lock) {
                try {
                    val f = file(ctx)
                    val rest = f.readLines().drop(sent)
                    if (rest.isEmpty()) f.delete()
                    else f.writeText(rest.joinToString("\n", postfix = "\n"))
                } catch (e: Exception) {
                    DebugLog.e("loc queue trim failed", e)
                }
            }
            if (sent > 0) DebugLog.i("loc backlog resent $sent")
            return sent
        } finally {
            draining.set(false)
        }
    }

    fun clear(ctx: Context) {
        synchronized(lock) {
            try { file(ctx).delete() } catch (_: Exception) {}
        }
    }
}
