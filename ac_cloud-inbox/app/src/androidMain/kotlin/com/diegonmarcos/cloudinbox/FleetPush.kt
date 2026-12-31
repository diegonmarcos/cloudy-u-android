package com.diegonmarcos.cloudinbox

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.diegonmarcos.fleet.platform.SharedPreferencesStore
import com.diegonmarcos.superapp.core.BackgroundNet
import com.diegonmarcos.superapp.core.BackgroundNetHttp
import com.diegonmarcos.superapp.crash.SafeEncryptedPrefs
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement

private const val PREFS = "cloud_inbox_push"
private const val TAG = "cloudinbox-push"
private const val ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

/** One unguessable topic per install, in the shape the push relay accepts. */
internal fun pushTopic(context: Context): String {
    val prefs = prefs(context)
    prefs.getString("topic", null)?.let { return it }
    val random = SecureRandom()
    val topic = "up" + (1..40).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
    prefs.edit().putString("topic", topic).apply()
    return topic
}

class FleetPush(private val context: Context) : PushDoor {
    override val topic: String get() = pushTopic(context)
    override val pushKey: String get() = BuildConfig.PUSH_BASE_URL.trimEnd('/') + "/" + topic + "?up=1"
    override val gateway: String get() = BuildConfig.PUSH_GATEWAY_URL

    override fun listen(on: Boolean) {
        prefs(context).edit().putBoolean("on", on).apply()
        when {
            on && !PushService.running -> PushService.start(context)
            !on && PushService.running -> context.stopService(Intent(context, PushService::class.java))
        }
    }
}

/** Holds the ntfy stream of this install's topic and turns each message into a notification. */
class PushService : Service() {
    private var reader: Thread? = null
    @Volatile private var connection: HttpURLConnection? = null
    @Volatile private var stopped = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val shown = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(SERVICE_ID, connected(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(SERVICE_ID, connected())
            }
        }.onFailure { Log.w(TAG, "cannot run in the foreground", it) }.isSuccess
        if (!shown || !prefs(this).getBoolean("on", false)) {
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        if (reader == null) reader = Thread(::listen, "cloudinbox-push").apply { isDaemon = true; start() }
        return START_STICKY
    }

    override fun onDestroy() {
        stopped = true
        running = false
        connection?.disconnect()
        reader?.interrupt()
        super.onDestroy()
    }

    private fun listen() {
        var backoff = 1_000L
        val prefs = prefs(this)
        while (!stopped) {
            var http: BackgroundNetHttp? = null
            try {
                val since = prefs.getString("since", "").orEmpty()
                val url = BuildConfig.PUSH_STREAM_URL.trimEnd('/') + "/" + pushTopic(this) + "/json" + if (since.isEmpty()) "" else "?since=$since"
                // Refused (an IOException) when the fleet's background network policy says no.
                val counted = BackgroundNet.http(this, URL(url), JOB, false)
                http = counted
                val open = counted.connection
                connection = open
                open.instanceFollowRedirects = false
                open.connectTimeout = 10_000
                open.readTimeout = 100_000   // ntfy sends a keepalive every 45 s: a longer silence is a dead stream
                if (open.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${open.responseCode}")
                backoff = 1_000L
                counted.input().bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val (id, content) = ntfyMessage(line) ?: return@forEach
                        prefs.edit().putString("since", id).apply()
                        pushNote(content)?.let { show(it) }
                    }
                }
            } catch (e: IOException) {
                Log.d(TAG, "stream lost: ${e.message}")
            } finally {
                http?.close()
            }
            if (stopped) return
            try {
                Thread.sleep(backoff)
            } catch (_: InterruptedException) {
                return
            }
            backoff = (backoff * 2).coerceAtMost(60_000L)
        }
    }

    private fun show(note: PushNote) {
        if (note.roomId.isNotEmpty()) Handler(Looper.getMainLooper()).post { wake?.invoke() }
        val manager = NotificationManagerCompat.from(this)
        val id = note.key.hashCode()
        if (note.clear) return manager.cancel(id)
        manager.createNotificationChannel(NotificationChannelCompat.Builder(MESSAGES, NotificationManagerCompat.IMPORTANCE_HIGH).setName("Messages").build())
        val n = matrixEvent(note) ?: note
        val built = NotificationCompat.Builder(this, MESSAGES)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle(n.title)
            .setContentText(n.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(n.text))
            .setContentIntent(open())
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(id, built)
        } catch (e: SecurityException) {
            Log.w(TAG, "notifications are not allowed", e)
        }
    }

    /** The Matrix gateway carries ids only: the sender and text are read with the account's own token; null keeps the plain note. */
    private fun matrixEvent(note: PushNote): PushNote? {
        if (note.eventId.isEmpty()) return null
        val accounts = SafeEncryptedPrefs.prefs(this, "cloud_inbox_accounts")
        val server = accounts.getString("matrix.server", null) ?: return null
        val token = accounts.getString("matrix.token", null) ?: return null
        val url = server.trimEnd('/') + "/_matrix/client/v3/rooms/" + encode(note.roomId) + "/event/" + encode(note.eventId)
        val event = parseJson(runBlocking { transfer(url, token, null, "") }?.decodeToString() ?: return null)
        val sender = event["sender"].str.removePrefix("@").substringBefore(':')
        if (event["type"].str == "m.call.invite" || sealedCall(accounts, note.roomId, event)) {
            return note.copy(title = "Incoming call", text = sender)
        }
        val body = event["content"]["body"].str.ifEmpty { return null }
        return note.copy(title = sender, text = body)
    }

    /** Whether an encrypted event is a call invite, when this phone already holds its key. */
    private fun sealedCall(accounts: SharedPreferences, room: String, event: JsonElement): Boolean {
        if (event["type"].str != "m.room.encrypted") return false
        val user = accounts.getString("matrix.user", null) ?: return false
        val device = accounts.getString("matrix.device", null) ?: return false
        return try {
            val engine = OlmDoor(this, SharedPreferencesStore(accounts)).open(user, device)
            val clear = runBlocking { engine.decrypt(room, event.toString()) } ?: return false
            parseJson(clear)["type"].str == "m.call.invite"
        } catch (e: ApiError) {
            Log.d(TAG, "not read: ${e.message}")
            false
        }
    }

    private fun open(): PendingIntent =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun connected(): Notification {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CONNECTION, NotificationManagerCompat.IMPORTANCE_MIN).setName("Push connection").build(),
        )
        return NotificationCompat.Builder(this, CONNECTION)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle("Listening for messages")
            .setContentIntent(open())
            .setOngoing(true)
            .build()
    }

    companion object {
        @Volatile var running = false
            private set
        /** Told on the main thread when a push names a room: an incoming call is looked for at once. */
        var wake: (() -> Unit)? = null
        private const val SERVICE_ID = 0x2498
        /** BackgroundNet job id, declared in build.json::background_network.jobs. */
        private const val JOB = "push-stream"
        private const val CONNECTION = "push_connection"
        private const val MESSAGES = "messages"

        /** A start from the background can be refused; the next app start or reboot retries. */
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, PushService::class.java)) }
                .onFailure { Log.w(TAG, "service not started", it) }
        }
    }
}

class PushBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (prefs(context).getBoolean("on", false)) PushService.start(context)
    }
}
