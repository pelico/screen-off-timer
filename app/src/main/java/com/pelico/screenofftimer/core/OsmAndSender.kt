package com.pelico.screenofftimer.core

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Location
import android.os.BatteryManager
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Traccar OsmAnd HTTP 上报协议，零依赖（HttpURLConnection）。
 * 经本机 Traccar 实测：query 的 speed 按节(kn)原样入库，Android Location.speed 为 m/s 需换算；
 * timestamp 为秒级 Unix 时间，坐标系为 WGS-84（与 Android LocationManager 一致，无需转换）。
 */
object OsmAndSender {
    private const val MPS_TO_KNOTS = 3600f / 1852f

    /** 拼好可直接跟在「/?」后面的查询串；失败入队时原样保存。 */
    fun buildQuery(deviceId: String, location: Location, batteryPct: Int?): String {
        // 缓存定位或设备时钟异常时，fixTime 可能远早于当前时间；Traccar 会丢弃旧于设备最新定位的点
        val nowSec = System.currentTimeMillis() / 1000L
        val fixSec = location.time / 1000L
        val timestampSec = if (fixSec in (nowSec - 600L)..nowSec) fixSec else nowSec
        val params = linkedMapOf(
            "id" to deviceId,
            "lat" to String.format(Locale.US, "%.6f", location.latitude),
            "lon" to String.format(Locale.US, "%.6f", location.longitude),
            "timestamp" to timestampSec.toString(),
            "speed" to String.format(Locale.US, "%.2f", location.speed.coerceAtLeast(0f) * MPS_TO_KNOTS),
            "bearing" to location.bearing.toInt().toString(),
            "accuracy" to location.accuracy.toInt().toString()
        )
        if (batteryPct != null && batteryPct in 0..100) params["batt"] = batteryPct.toString()
        return params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
    }

    fun batteryPct(context: Context): Int? = try {
        val bm = context.getSystemService(BatteryManager::class.java)
        val prop = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
        prop ?: run {
            // 部分国产 ROM 上 BATTERY_PROPERTY_CAPACITY 返回 -1，改用粘性电量广播
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
        }
    } catch (_: Exception) {
        null
    }

    /** 发送一条已拼好的查询串。返回 null 表示成功，否则为错误描述。 */
    fun send(server: String, query: String): String? {
        val base = server.trim().trimEnd('/')
        if (!base.startsWith("http://") && !base.startsWith("https://")) return "服务器地址无效"
        var conn: HttpURLConnection? = null
        return try {
            conn = URL("$base/?$query").openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.instanceFollowRedirects = false
            val code = conn.responseCode
            // 读空响应体，复用连接时避免残留；非 2xx 也读错误流
            (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }
            if (code in 200..299) null else "HTTP $code"
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        } finally {
            conn?.disconnect()
        }
    }
}
