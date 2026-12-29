package com.pelico.screenofftimer.core

import android.content.Context
import android.os.Handler
import android.os.Looper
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
    private const val MAX_BATCHES = 10
    private val lock = Any()
    private val draining = AtomicBoolean(false)
    @Volatile
    private var lastDrainError: String? = null

    fun lastError(): String? = lastDrainError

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

    /** 异步补发（UI 线程用），完成后回调补发条数与最近错误。 */
    fun drain(ctx: Context, onDone: ((Int, String?) -> Unit)? = null) {
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        thread {
            val sent = drainBlocking(app)
            val err = lastDrainError
            if (onDone != null) main.post { onDone(sent, err) }
        }
    }

    /** 阻塞补发，须在后台线程调用。 */
    fun drainBlocking(ctx: Context): Int {
        if (!draining.compareAndSet(false, true)) return 0
        lastDrainError = null
        var sent = 0
        try {
            val server = Prefs.getLocServer(ctx)
            if (server.isBlank()) return 0
            var batchesLeft = MAX_BATCHES
            while (batchesLeft-- > 0) {
                val nowSec = System.currentTimeMillis() / 1000L

                // 锁内只取快照 + 清掉过期点，锁外做网络请求
                val batch = synchronized(lock) {
                    val f = file(ctx)
                    if (!f.exists()) return@synchronized emptyList<String>()
                    val lines = try { f.readLines() } catch (_: Exception) { return@synchronized emptyList<String>() }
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
                if (batch.isEmpty()) break

                var batchSent = 0
                for (line in batch) {
                    val query = line.substringAfter('|')
                    if (query.isBlank()) {
                        batchSent++
                        continue
                    }
                    val error = OsmAndSender.send(server, query)
                    if (error == null) {
                        batchSent++
                        Prefs.recordLocSent(ctx)
                    } else if (error == "HTTP 400") {
                        // 400 是永久错误（如旧设备 ID 已不存在），丢弃该点，避免卡死整条队列；
                        // 属数据无效而非同步失败，不计入失败次数，仅保留错误供界面提示
                        batchSent++
                        lastDrainError = error
                        DebugLog.w("loc backlog dropped invalid point: $error")
                    } else {
                        lastDrainError = error
                        DebugLog.w("loc backlog retry failed: $error")
                        Prefs.recordLocFail(ctx, error)
                        break // 失败即停，保持先来先发
                    }
                }

                if (batchSent > 0) synchronized(lock) {
                    try {
                        val f = file(ctx)
                        val rest = f.readLines().drop(batchSent)
                        if (rest.isEmpty()) f.delete()
                        else f.writeText(rest.joinToString("\n", postfix = "\n"))
                    } catch (e: Exception) {
                        DebugLog.e("loc queue trim failed", e)
                    }
                }
                sent += batchSent
                if (batchSent < batch.size) break // 本批失败，停止后续批次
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
