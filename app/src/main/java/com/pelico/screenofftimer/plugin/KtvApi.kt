package com.pelico.screenofftimer.plugin

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.pelico.screenofftimer.Prefs
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 曲库服务的一首歌（/api/songs 的元素）。 */
data class KtvSong(
    val id: String,
    val title: String,
    val artist: String,
    val tracks: Int,
    val cat: String,
    val dur: Int
)

/** 已点队列里的条目（/api/queue 的元素）。 */
data class KtvQueueItem(
    val queueId: String,
    val songId: String,
    val title: String,
    val artist: String,
    val nickname: String,
    val status: String,
    val duration: Int
)

/** 一个可扩展的 JSON 取值小工具：服务端字段类型可能是数字或字符串，统一转成字符串。 */
private fun JSONObject.str(vararg keys: String): String {
    for (k in keys) {
        if (!has(k) || isNull(k)) continue
        val v = opt(k)
        if (v != null && v !== JSONObject.NULL) {
            val s = v.toString()
            if (s.isNotEmpty() && s != "null") return s
        }
    }
    return ""
}

private fun JSONObject.int(vararg keys: String): Int {
    for (k in keys) {
        if (!has(k) || isNull(k)) continue
        optInt(k, -1).let { if (it >= 0) return it }
        val s = str(k)
        if (s.isNotEmpty()) s.toDoubleOrNull()?.let { return it.toInt() }
    }
    return 0
}

/**
 * 家悦K歌服务端的原生客户端：/api/songs、/api/queue、/api/voice/switch 走 OkHttp；
 * 队列与远程控制走 /ws WebSocket（消息格式与 web/tv 页面完全一致）。
 * 所有回调都切回主线程，界面层可以直接改 View。
 */
class KtvApi(private val ctx: Context) {

    companion object {
        private const val TAG = "KtvApi"
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }

    private val main = Handler(Looper.getMainLooper())

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** ExoPlayer 用的客户端：关掉 HTTP/2（老 TV 上 OkHttp 的 h2 协商经常卡住），带 BASIC 头。 */
    val mediaClient: OkHttpClient by lazy {
        val b = http.newBuilder()
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
        val u = Prefs.getKtvUser(ctx)
        val p = Prefs.getKtvPass(ctx)
        if (u.isNotEmpty()) {
            val token = Credentials.basic(u, p)
            b.addInterceptor { chain ->
                val rq = chain.request().newBuilder().header("Authorization", token).build()
                chain.proceed(rq)
            }
        }
        b.build()
    }

    private var ws: WebSocket? = null
    @Volatile
    private var wsClosedByUs = false
    private var wsRetry = 0

    var onQueue: ((List<KtvQueueItem>) -> Unit)? = null
    var onControl: ((String, JSONObject) -> Unit)? = null
    var onEffect: ((String, String) -> Unit)? = null
    var onConn: ((Boolean) -> Unit)? = null

    // ---------- 基础请求 ----------
    private fun baseUrl(path: String): String = Prefs.getKtvServer(ctx) + path

    private fun newRequest(path: String): Request.Builder {
        val b = Request.Builder().url(baseUrl(path))
        val u = Prefs.getKtvUser(ctx)
        val p = Prefs.getKtvPass(ctx)
        if (u.isNotEmpty()) b.header("Authorization", Credentials.basic(u, p))
        return b
    }

    private fun enqueue(req: Request, cb: (Boolean, String?, String?) -> Unit) {
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Log.w(TAG, "fail ${req.url}: ${e.message}")
                main.post { cb(false, null, e.message ?: e.javaClass.simpleName) }
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string().orEmpty()
                response.close()
                val ok = response.isSuccessful
                main.post { cb(ok, if (ok) body else null, if (ok) null else "HTTP ${response.code}") }
            }
        })
    }

    private fun get(path: String, cb: (Boolean, String?, String?) -> Unit) = enqueue(newRequest(path).get().build(), cb)
    private fun post(path: String, json: String?, cb: (Boolean, String?, String?) -> Unit = { _, _, _ -> }) {
        val body = (json ?: "").toRequestBody(JSON)
        enqueue(newRequest(path).post(body).build(), cb)
    }
    private fun delete(path: String, cb: (Boolean, String?, String?) -> Unit = { _, _, _ -> }) = enqueue(newRequest(path).delete().build(), cb)

    // ---------- 曲库 / 队列 ----------
    fun fetchSongs(cb: (List<KtvSong>) -> Unit) {
        get("/api/songs") { ok, body, _ ->
            if (!ok || body == null) { cb(emptyList()); return@get }
            cb(parseSongs(body))
        }
    }

    fun fetchQueue(cb: ((List<KtvQueueItem>) -> Unit)? = null) {
        get("/api/queue") { ok, body, _ ->
            if (!ok || body == null) return@get
            val list = parseQueue(body)
            if (cb != null) cb(list) else onQueue?.invoke(list)
        }
    }

    /** 点歌：POST /api/queue {song_id, nickname}。 */
    fun enqueueSong(songId: String, nickname: String, cb: (Boolean, String?) -> Unit) {
        val j = JSONObject().put("song_id", songId).put("nickname", nickname)
        post("/api/queue", j.toString()) { ok, _, err -> cb(ok, err) }
    }

    fun queueTop(queueId: String) = post("/api/queue/$queueId/top", null)
    fun queueDel(queueId: String) = delete("/api/queue/$queueId")
    fun queueNext(cb: (Boolean) -> Unit = {}) = post("/api/queue/next", null) { ok, _, _ -> cb(ok) }

    /** 切音轨：/api/voice/switch {song_id, mode:"tracks", to:"original"|"accompaniment"}。 */
    fun switchVoice(songId: String, to: String) {
        val j = JSONObject().put("song_id", songId).put("mode", "tracks").put("to", to)
        post("/api/voice/switch", j.toString())
    }

    // ---------- WebSocket ----------
    fun connect() {
        disconnectWs()
        wsClosedByUs = false
        wsRetry = 0
        openWs()
    }

    private fun openWs() {
        val server = Prefs.getKtvServer(ctx)
        val url = if (server.startsWith("https://")) {
            "wss://" + server.removePrefix("https://") + "/ws"
        } else {
            "ws://" + server.removePrefix("http://") + "/ws"
        }
        val b = Request.Builder().url(url)
        val u = Prefs.getKtvUser(ctx)
        val p = Prefs.getKtvPass(ctx)
        if (u.isNotEmpty()) b.header("Authorization", Credentials.basic(u, p))
        ws = http.newWebSocket(b.build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                wsRetry = 0
                connUp = true
                main.post { onConn?.invoke(true) }
                // 连上就先拉一次队列，避免错过连接期间的广播
                fetchQueue()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val msg = JSONObject(text)
                    when (msg.optString("type")) {
                        "queue" -> {
                            val data = msg.optJSONArray("data") ?: return
                            val list = parseQueue(data.toString())
                            main.post {
                                connUp = true
                                onQueue?.invoke(list)
                            }
                        }
                        "control" -> main.post { onControl?.invoke(msg.optString("action"), msg) }
                        "effect" -> main.post { onEffect?.invoke(msg.optString("effect"), msg.optString("nickname").ifEmpty { "匿名歌手" }) }
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "ws parse: ${t.message}")
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connUp = false
                main.post { onConn?.invoke(false) }
                scheduleReconnect()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "ws fail: ${t.message}")
                connUp = false
                main.post { onConn?.invoke(false) }
                scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        if (wsClosedByUs) return
        wsRetry++
        val delay = (1500L * wsRetry).coerceAtMost(8000L)
        main.postDelayed({ if (!wsClosedByUs) openWs() }, delay)
    }

    fun disconnectWs() {
        wsClosedByUs = true
        try { ws?.close(1000, "bye") } catch (_: Throwable) {}
        ws = null
    }

    /** 状态上报（手机/PAD 端显示用）：{type:"state", paused, voice}。 */
    fun sendState(paused: Boolean, voice: String) {
        try {
            ws?.send(JSONObject().put("type", "state").put("paused", paused).put("voice", voice).toString())
        } catch (_: Throwable) {}
    }

    /** 进度上报（手机端进度条用）：{type:"progress", queueId, currentTime, duration, paused}。 */
    fun sendProgress(queueId: String, positionMs: Long, durationMs: Long, paused: Boolean) {
        if (queueId.isEmpty()) return
        try {
            ws?.send(
                JSONObject().put("type", "progress").put("queueId", queueId)
                    .put("currentTime", positionMs / 1000.0)
                    .put("duration", if (durationMs > 0) durationMs / 1000.0 else JSONObject.NULL)
                    .put("paused", paused).toString()
            )
        } catch (_: Throwable) {}
    }

    /** 是否连上了服务（WS 已连或 queue 广播已收到）。 */
    var connUp: Boolean = false
        private set

    // ---------- 解析 ----------
    private fun parseSongs(body: String): List<KtvSong> {
        val arr = try {
            val t = body.trim()
            if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("data") ?: JSONArray()
        } catch (_: Throwable) { return emptyList() }
        val out = ArrayList<KtvSong>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.str("id", "song_id")
            if (id.isEmpty()) continue
            out.add(KtvSong(
                id = id,
                title = o.str("title", "name").ifEmpty { "未命名" },
                artist = o.str("artist", "singer"),
                tracks = o.int("tracks", "track_count", "audio_tracks").let { if (it <= 0) 1 else it },
                cat = o.str("cat", "category", "tag", "genre"),
                dur = o.int("dur", "duration")
            ))
        }
        return out
    }

    private fun parseQueue(body: String): List<KtvQueueItem> {
        val arr = try {
            val t = body.trim()
            if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("data") ?: JSONArray()
        } catch (_: Throwable) { return emptyList() }
        val out = ArrayList<KtvQueueItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val qid = o.str("queue_id", "id")
            val sid = o.str("song_id", "id")
            out.add(KtvQueueItem(
                queueId = qid,
                songId = sid,
                title = o.str("title", "name").ifEmpty { "未命名" },
                artist = o.str("artist", "singer"),
                nickname = o.str("nickname", "nick"),
                status = o.str("status").ifEmpty { "waiting" },
                duration = o.int("duration", "dur")
            ))
        }
        return out
    }
}
