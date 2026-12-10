package com.pelico.screenofftimer.core

import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 钉钉群机器人 Webhook 推送，零依赖（HttpURLConnection + javax.crypto）。
 * 配合「自定义机器人」的安全设置选择「加签」时填写 secret。
 */
object DingTalk {

    /** 发送文本消息。返回 null 表示成功，否则为错误描述。 */
    fun send(webhook: String, secret: String, content: String): String? {
        val url = webhook.trim()
        if (!url.startsWith("https://") && !url.startsWith("http://")) return "webhook 地址无效"
        try {
            var target = url
            if (secret.isNotBlank()) {
                val ts = System.currentTimeMillis()
                val sign = sign(ts, secret.trim())
                val sep = if (target.contains('?')) "&" else "?"
                target = "$target${sep}timestamp=$ts&sign=$sign"
            }
            val payload = JSONObject()
                .put("msgtype", "text")
                .put("text", JSONObject().put("content", content))
                .toString().toByteArray(Charsets.UTF_8)

            val conn = URL(target).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.outputStream.use { it.write(payload) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) return "HTTP $code"
            val json = JSONObject(body)
            val errcode = json.optInt("errcode", -1)
            return if (errcode == 0) null
            else "errcode=$errcode ${json.optString("errmsg")}"
        } catch (e: Exception) {
            return e.message ?: e.javaClass.simpleName
        }
    }

    /** 钉钉加签：HMAC-SHA256(secret, "timestamp\nsecret") → Base64 → URL 编码。 */
    private fun sign(timestamp: Long, secret: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val raw = mac.doFinal("$timestamp\n$secret".toByteArray(Charsets.UTF_8))
        return URLEncoder.encode(
            Base64.encodeToString(raw, Base64.NO_WRAP), "UTF-8"
        )
    }
}
