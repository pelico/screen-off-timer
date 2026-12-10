package com.pelico.screenofftimer.core

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 轻量文件日志：无依赖，滚动保留最近若干行，供导出排查。 */
object DebugLog {
    private const val TAG = "ScreenOffTimer"
    private const val MAX_BYTES = 256 * 1024
    private var logFile: File? = null
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.getDefault())

    fun init(context: Context) {
        logFile = File(context.filesDir, "debug.log")
    }

    fun d(msg: String) = write("D", msg, null)

    fun i(msg: String) = write("I", msg, null)

    fun w(msg: String) = write("W", msg, null)

    fun e(msg: String, throwable: Throwable? = null) = write("E", msg, throwable)

    private fun write(level: String, msg: String, t: Throwable?): Unit = synchronized(this) {
        val line = "${fmt.format(Date())} $level/$TAG $msg"
        when (level) {
            "D" -> Log.d(TAG, msg, t)
            "I" -> Log.i(TAG, msg, t)
            "W" -> Log.w(TAG, msg, t)
            else -> Log.e(TAG, msg, t)
        }
        val file = logFile ?: return@synchronized
        try {
            val detail = t?.let { "\n" + it.stackTraceToString() }.orEmpty()
            file.appendText(line + detail + "\n")
            if (file.length() > MAX_BYTES) {
                // 按行截断，保留后半段完整行，避免切出半个字符/半行
                val lines = file.readLines()
                if (lines.size > 2) {
                    val kept = lines.takeLast(lines.size / 2)
                    file.writeText(kept.joinToString("\n", postfix = "\n"))
                }
            }
        } catch (_: Exception) {
        }
    }

    /** 返回全部日志文本，供页面复制/分享。 */
    fun readAll(): String = try {
        logFile?.readText().orEmpty()
    } catch (_: Exception) {
        ""
    }

    /** 日志字节数，用于界面轻量展示（不读文件内容）。 */
    fun sizeBytes(): Long = try {
        logFile?.length() ?: 0L
    } catch (_: Exception) {
        0L
    }

    fun clear() {
        try {
            logFile?.writeText("")
        } catch (_: Exception) {
        }
    }
}
