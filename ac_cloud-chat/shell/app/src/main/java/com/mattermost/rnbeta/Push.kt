package com.mattermost.rnbeta

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Base64
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import io.jsonwebtoken.Jwts
import org.json.JSONObject
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec

/** Mattermost push, as the React Native app took it: the same device id, signature check, delivery receipt and reply. */
object Notifications {
    const val CHANNEL = "channel_01"
    const val REPLY = "CAN_REPLY"

    fun channel(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Messages", NotificationManager.IMPORTANCE_HIGH))
    }

    /** Files this phone's token on the signed-in session. Blocking. */
    fun register(ctx: Context, server: String, token: String) {
        Api.prefs(ctx).edit().putString("fcm", token).apply()
        if (Api.signedIn(server)) {
            runCatching { Api.call(server, "PUT", "/users/sessions/device", JSONObject().put("device_id", ShellRules.deviceId(token)).toString()) }
            // a push names its server by this id
            runCatching {
                val id = JSONObject(Api.call(server, "GET", "/config/client?format=old")).getString("DiagnosticId")
                Api.prefs(ctx).edit().putString("sid.$id", server).apply()
            }
        }
    }

    fun registerCurrent(ctx: Context, server: String) {
        runCatching {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { t -> Thread { register(ctx.applicationContext, server, t) }.start() }
        }
    }

    /** A signed push is shown only when the server's key signed it for this message and this phone. */
    fun verified(ctx: Context, server: String, data: Map<String, String>): Boolean {
        val signature = data["signature"] ?: return true   // older push proxies send none
        return runCatching {
            val config = JSONObject(Api.call(server, "GET", "/config/client?format=old"))
            val key = KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(Base64.decode(config.getString("AsymmetricSigningPublicKey"), Base64.DEFAULT)))
            Jwts.parser().require("ack_id", data["ack_id"].orEmpty()).require("device_id", Api.prefs(ctx).getString("fcm", "").orEmpty())
                .verifyWith(key).build().parseSignedClaims(signature)
            true
        }.getOrDefault(false)
    }

    fun show(ctx: Context, server: String, data: Map<String, String>) {
        val key = ShellRules.notificationKey(data)
        val id = key.hashCode()
        val open = PendingIntent.getActivity(
            ctx, id,
            Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_URL, ShellRules.pushLink(server, data)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = data["channel_name"]?.takeIf { it.isNotEmpty() } ?: data["sender_name"] ?: "Cloud Chat"
        val builder = Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_stat_chat).setContentTitle(title)
            .setContentText(data["message"]).setStyle(Notification.BigTextStyle().bigText(data["message"])).setAutoCancel(true).setContentIntent(open)
        if (data["category"] == REPLY && !data["post_id"].isNullOrEmpty()) {
            val reply = Intent(ctx, NotificationActionReceiver::class.java).setAction(REPLY).putExtra("server", server).putExtra("channel_id", data["channel_id"])
                .putExtra("root_id", data["root_id"]?.takeIf { it.isNotEmpty() } ?: data["post_id"]).putExtra("id", id)
            val pending = PendingIntent.getBroadcast(
                ctx, id, reply, PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
            )
            builder.addAction(Notification.Action.Builder(null, "Reply", pending).addRemoteInput(RemoteInput.Builder(REPLY).setLabel("Reply").build()).build())
        }
        ctx.getSystemService(NotificationManager::class.java).notify(key, 0, builder.build())
    }

    fun clear(ctx: Context, data: Map<String, String>) {
        ctx.getSystemService(NotificationManager::class.java).cancel(ShellRules.notificationKey(data), 0)
    }
}

class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) = Api.servers(this).flatMap { it.urls() }.forEach { Notifications.register(this, it, token) }

    override fun onMessageReceived(message: RemoteMessage) {
        var data: Map<String, String> = message.data
        val known = Api.prefs(this).getString("sid.${data["server_id"]}", null)
        val record = Api.servers(this).firstOrNull { it.has(known) } ?: Api.current(this)
        if (!record.notify) return
        val server = Api.resolve(this, record) ?: known ?: Api.server(this)
        // the delivery receipt; with "id loaded" pushes it is also where the message text comes from
        data["ack_id"]?.let { ack ->
            val body = JSONObject().put("id", ack).put("received_at", System.currentTimeMillis()).put("platform", "android")
                .put("type", data["type"]).put("post_id", data["post_id"]).put("is_id_loaded", data["id_loaded"] == "true")
            val answer = runCatching { JSONObject(Api.call(server, "POST", "/notifications/ack", body.toString())) }.getOrNull()
            if (data["id_loaded"] == "true" && answer != null) data = data + answer.keys().asSequence().associateWith { answer.optString(it) }
        }
        when (ShellRules.pushAction(data)) {
            ShellRules.Push.SHOW -> if (Notifications.verified(this, server, data)) Notifications.show(this, server, data)
            ShellRules.Push.CLEAR -> Notifications.clear(this, data)
            ShellRules.Push.IGNORE -> Unit
        }
    }
}

/** A reply typed in the notification shade. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifications.REPLY)?.toString() ?: return
        val server = intent.getStringExtra("server") ?: return
        val channel = intent.getStringExtra("channel_id") ?: return
        val id = intent.getIntExtra("id", 0)
        val pending = goAsync()
        Thread {
            val sent = runCatching {
                Api.call(server, "POST", "/posts?set_online=false", ShellRules.postBody(channel, text, intent.getStringExtra("root_id").orEmpty()).toString())
            }.isSuccess
            val done = Notification.Builder(context, Notifications.CHANNEL).setSmallIcon(R.drawable.ic_stat_chat)
                .setContentTitle(if (sent) "Reply sent" else "Message failed to send.").setContentText(text).setOnlyAlertOnce(true).setTimeoutAfter(10_000).build()
            val manager = context.getSystemService(NotificationManager::class.java)
            val tag = manager.activeNotifications.firstOrNull { (it.tag?.hashCode() ?: 0) == id }?.tag
            manager.notify(tag, 0, done)
            pending.finish()
        }.start()
    }
}
