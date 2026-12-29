package com.pelico.screenofftimer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Telephony
import com.pelico.screenofftimer.core.DebugLog
import com.pelico.screenofftimer.core.DeviceMeta
import com.pelico.screenofftimer.core.DingTalk
import com.pelico.screenofftimer.core.SmsFilter
import com.pelico.screenofftimer.core.SmsQueue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * 短信转发：SMS_RECEIVED 是 Android 8+ 隐式广播豁免，静态注册即可被系统唤醒。
 * 收到后取短暂 WakeLock 完成 webhook 上报，发完即释放，不常驻。
 * 发送失败自动入 SmsQueue，等下一条短信 / 开机 / 打开 App 时补发。
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        DebugLog.init(context.applicationContext)
        // 短信广播把进程拉起的时机顺带自检防丢：服务被杀就拉活，多一个免费的唤醒源
        try { LocationService.ensureAlive(context.applicationContext) } catch (_: Exception) {}
        if (!Prefs.getSmsEnabled(context)) {
            DebugLog.d("sms received, plugin disabled, skip")
            return
        }
        val webhook = Prefs.getSmsWebhook(context)
        if (webhook.isBlank()) {
            DebugLog.w("sms received but webhook empty, skip")
            return
        }
        val secret = Prefs.getSmsSecret(context)
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isEmpty()) {
            DebugLog.w("sms received but no messages parsed")
            return
        }
        // 同一条长短信会拆成多个 pdu，拼接后作为一条转发
        val sender = messages.first().originatingAddress ?: "unknown"
        val body = messages.joinToString("") { it.displayMessageBody.orEmpty() }
        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val meta = DeviceMeta.line(context)
        val content = buildString {
            append("📩 新短信")
            // 用户在设置页勾选的设备状态（电量 / 网络 / 屏幕）紧跟标题，钉钉通知预览里一行就能看到
            if (meta.isNotEmpty()) append("\n$meta")
            append("\n来自：$sender\n时间：$time\n\n$body")
        }

        DebugLog.d("sms from $sender, len=${body.length}")

        // 过滤规则：号码白名单 / 内容关键词，留空不过滤，都填须同时满足
        if (!SmsFilter.matches(sender, body,
                Prefs.getSmsFilterNumbers(context), Prefs.getSmsFilterKeywords(context))) {
            DebugLog.i("sms filtered out: sender=$sender, len=${body.length}")
            return
        }
        DebugLog.i("sms accepted: sender=$sender, forwarding")

        val pending = goAsync()
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ScreenOffTimer:sms")
        wl.acquire(30_000L)
        thread {
            try {
                val error = DingTalk.send(webhook, secret, content)
                if (error == null) {
                    DebugLog.i("sms forwarded: sender=$sender")
                    // 顺手补发之前积压的失败消息
                    SmsQueue.drainBlocking(context)
                } else {
                    DebugLog.e("sms forward failed: $error")
                    SmsQueue.enqueue(context, content)
                }
            } catch (t: Throwable) {
                DebugLog.e("sms forward crashed", t)
                SmsQueue.enqueue(context, content)
            } finally {
                try { wl.release() } catch (_: Exception) {}
                pending.finish()
            }
        }
    }
}
