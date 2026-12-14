package com.diegonmarcos.cloudsuperintel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.diegonmarcos.superapp.chat.NtfyWake
import com.diegonmarcos.superapp.core.BackgroundNet
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient

/**
 * #2092 / #2103 the push wake's holder: ONE foreground service (a quiet, low-importance notification, as every always-on fleet engine)
 * that keeps libs:chat [NtfyWake.Client] subscribed to this device's ntfy topic. A wake runs the existing receive at once ([TopicsReceiveWorker]
 * as one-time work while this service keeps the process in the foreground, no long-poll wait: the wake says there is something new), which notifies like before. Started when the
 * topic credential is delivered (app start and phone restart, [TopicsWakeBoot]); without a topic it stops itself and the 15-minute
 * worker stays the only receive. BackgroundNet job [JOB] (build.json::background_network.jobs).
 */
class TopicsWakeService : Service() {
    private var client: NtfyWake.Client? = null
    private var thread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        runCatching {
            ServiceCompat.startForeground(this, NOTE_ID, note(this), if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        }.onFailure { stopSelf(); return START_NOT_STICKY }
        if (thread?.isAlive == true) return START_STICKY
        val app = applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val c = NtfyWake.Client(
            BuildConfig.WAKE_MESH_URL, BuildConfig.WAKE_PUBLIC_URL,
            topic = { topicOf(app) }, bearer = { AccountClient.credential(app, FeedBackend.BEARER_ID, "The fleet bearer").value },
            since = { prefs.getString(K_SINCE, "").orEmpty() }, saveSince = { prefs.edit().putString(K_SINCE, it).apply() },
            onWake = { wake(app) },
        )
        client = c
        thread = Thread({
            runCatching { c.run() }
            // no topic (or it was revoked): nothing to hold, the 15-minute worker stays the receive
            if (!c.stop.get()) runCatching { stopSelf() }
        }, "si-topics-wake").also { it.isDaemon = true; it.start() }
        return START_STICKY
    }

    override fun onDestroy() {
        client?.stop?.set(true); thread?.interrupt()
        super.onDestroy()
    }

    companion object {
        const val NOTE_ID = 0x51_70_1D
        const val CHANNEL = "si_wake"
        const val PREFS = "si_topics_wake"
        const val K_SINCE = "since"
        /** BackgroundNet job id, declared in build.json::background_network.jobs. */
        const val JOB = "topics-wake"
        const val WAKE_WORK = "cloud-superintel-topics-wake"

        /** The delivered topic, or "" (never logged, never shown). */
        fun topicOf(ctx: Context): String = runCatching { AccountClient.credential(ctx, NtfyWake.TOPIC_ID, "The push wake topic").value.trim() }
            .getOrDefault("").takeIf { NtfyWake.TOPIC.matches(it) }.orEmpty()

        private fun note(ctx: Context): Notification {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26) nm?.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.topics_wake_channel), NotificationManager.IMPORTANCE_MIN))
            return NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(ctx.applicationInfo.icon).setContentTitle(ctx.getString(R.string.topics_wake_note))
                .setOngoing(true).setPriority(NotificationCompat.PRIORITY_MIN).setCategory(NotificationCompat.CATEGORY_SERVICE).build()
        }

        /** A wake: the existing receive runs now (no wait); wakes that arrive while one runs are chained, never dropped. */
        fun wake(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<TopicsReceiveWorker>()
                .setInputData(workDataOf(TopicsReceiveWorker.K_WAIT_S to 0))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.valueOf(BackgroundNet.workNetworkType(TopicsReceiveWorker.JOB))).build())
                .build()
            WorkManager.getInstance(ctx.applicationContext).enqueueUniqueWork(WAKE_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }

        /** Starts the holder when the build has a wake address and the topic is delivered; BLOCKS on the credential read (call off the main thread). */
        fun startIfDelivered(ctx: Context) {
            if (BuildConfig.WAKE_MESH_URL.isBlank() && BuildConfig.WAKE_PUBLIC_URL.isBlank()) return
            if (topicOf(ctx).isEmpty()) return
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, TopicsWakeService::class.java)) }
        }
    }
}

/** #2103 the wake holder comes back after a phone restart (a boot broadcast may start a foreground service). */
class TopicsWakeBoot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val p = goAsync()
        Thread({ try { TopicsWakeService.startIfDelivered(context.applicationContext) } finally { p.finish() } }, "si-wake-boot").start()
    }
}
