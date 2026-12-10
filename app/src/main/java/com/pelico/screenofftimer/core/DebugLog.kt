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

    private fun write(level: String, msg: String, t: Throwable?) {
        val line = "${fmt.format(Date())} $level/$TAG $msg"
        when (level) {
            "D" -> Log.d(TAG, msg, t)
            "I" -> Log.i(TAG, msg, t)
            "W" -> Log.w(TAG, msg, t)
            else -> Log.e(TAG, msg, t)
        }
        val file = logFile ?: return
        try {
            val detail = t?.let { "\n" + it.stackTraceToString() }.orEmpty()
            file.appendText(line + detail + "\n")
            if (file.length() > MAX_BYTES) {
                val kept = file.readText().takeLast(MAX_BYTES / 2)
                file.writeText(kept)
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

    fun clear() {
        try {
            logFile?.writeText("")
        } catch (_: Exception) {
        }
    }
}