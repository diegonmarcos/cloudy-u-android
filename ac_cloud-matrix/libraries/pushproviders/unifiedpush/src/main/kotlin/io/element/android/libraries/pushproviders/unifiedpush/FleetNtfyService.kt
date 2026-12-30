/*
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.unifiedpush

import android.app.Notification
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.diegonmarcos.superapp.core.BackgroundNet
import com.diegonmarcos.superapp.core.BackgroundNetHttp
import dev.zacsweers.metro.Inject
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.di.annotations.AppCoroutineScope
import io.element.android.libraries.push.api.push.FetchPushForegroundServiceManager
import io.element.android.libraries.pushproviders.api.PushHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * #2498 holds the ntfy subscription of the embedded distributor and feeds each message to the same push handling a distributor app
 * would. It stops itself when no session uses the embedded distributor.
 */
class FleetNtfyService : Service() {
    @Inject lateinit var pushParser: UnifiedPushParser
    @Inject lateinit var pushHandler: PushHandler
    @Inject lateinit var fetchPushForegroundServiceManager: FetchPushForegroundServiceManager

    @AppCoroutineScope
    @Inject lateinit var coroutineScope: CoroutineScope

    private var reader: Thread? = null
    private var connection: HttpURLConnection? = null

    /** Bumped on every change of the subscriptions: an older reader sees it and leaves. */
    @Volatile private var generation = 0

    override fun onCreate() {
        super.onCreate()
        bindings<VectorUnifiedPushMessagingReceiverBindings>().inject(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val shown = runCatchingExceptions {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification())
            }
        }.onFailure { Timber.w(it, "Fleet ntfy: cannot run in the foreground") }.isSuccess
        val subscriptions = FleetNtfy.subscriptions(this)
        generation++
        connection?.disconnect()
        reader?.interrupt()
        if (!shown || subscriptions.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val mine = generation
        reader = Thread({ listen(mine, subscriptions) }, "fleet-ntfy").apply {
            isDaemon = true
            start()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        generation++
        connection?.disconnect()
        reader?.interrupt()
        super.onDestroy()
    }

    private fun listen(mine: Int, subscriptions: Map<String, String>) {
        var backoff = 1_000L
        val prefs = FleetNtfy.prefs(this)
        while (mine == generation) {
            var http: BackgroundNetHttp? = null
            try {
                val url = FleetNtfy.streamUrl(subscriptions.keys, prefs.getString(FleetNtfy.SINCE, "").orEmpty())
                // Refused (an IOException) when the fleet's background network policy says no.
                val counted = BackgroundNet.http(this, URL(url), JOB, false)
                http = counted
                val open = counted.connection
                connection = open
                open.instanceFollowRedirects = false
                open.connectTimeout = CONNECT_TIMEOUT_MS
                open.readTimeout = READ_TIMEOUT_MS
                if (open.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${open.responseCode}")
                backoff = 1_000L
                counted.input().bufferedReader().useLines { lines ->
                    lines.mapNotNull { FleetNtfy.parse(it) }.forEach { message ->
                        val clientSecret = subscriptions[message.topic] ?: return@forEach
                        prefs.edit().putString(FleetNtfy.SINCE, message.id).apply()
                        deliver(message.content, clientSecret)
                    }
                }
            } catch (e: IOException) {
                Timber.d("Fleet ntfy: stream lost (${e.message})")
            } finally {
                http?.close()
            }
            if (mine != generation) return
            try {
                Thread.sleep(backoff)
            } catch (_: InterruptedException) {
                return
            }
            backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
    }

    private fun deliver(content: ByteArray, clientSecret: String) {
        fetchPushForegroundServiceManager.start()
        coroutineScope.launch {
            val pushData = pushParser.parse(content, clientSecret)
            val providerInfo = "${UnifiedPushConfig.NAME} - $clientSecret"
            val handled = if (pushData == null) {
                pushHandler.handleInvalid(providerInfo = providerInfo, data = String(content))
                false
            } else {
                pushHandler.handle(pushData = pushData, providerInfo = providerInfo)
            }
            if (!handled) fetchPushForegroundServiceManager.stop()
        }
    }

    private fun notification(): Notification {
        val channel = NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_MIN).setName("Push connection").build()
        NotificationManagerCompat.from(this).createNotificationChannel(channel)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle("Listening for messages")
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 0x2498
        /** BackgroundNet job id, declared in build.json::background_network.jobs. */
        private const val JOB = "push-stream"
        private const val CHANNEL = "fleet_ntfy"
        private const val CONNECT_TIMEOUT_MS = 10_000
        // ntfy sends a keepalive every 45 s: a longer silence is a dead stream.
        private const val READ_TIMEOUT_MS = 100_000
        private const val MAX_BACKOFF_MS = 60_000L

        /** Starts or re-subscribes. A start from the background can be refused; the next app start or reboot retries. */
        fun start(context: Context) {
            runCatchingExceptions { ContextCompat.startForegroundService(context, Intent(context, FleetNtfyService::class.java)) }
                .onFailure { Timber.w(it, "Fleet ntfy: service not started") }
        }
    }
}

class FleetNtfyBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (FleetNtfy.subscriptions(context).isNotEmpty()) FleetNtfyService.start(context)
    }
}
