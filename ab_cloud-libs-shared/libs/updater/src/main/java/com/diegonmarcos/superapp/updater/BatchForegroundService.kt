package com.diegonmarcos.superapp.updater

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import com.diegonmarcos.superapp.core.DataSyncBudget
import com.diegonmarcos.superapp.core.BackgroundApps
import com.diegonmarcos.superapp.core.BackgroundCards
import com.diegonmarcos.superapp.core.FleetNotify
import com.diegonmarcos.superapp.core.StoreNotifyGate
import java.util.concurrent.atomic.AtomicInteger

/**
 * #903 A running batch holds a `dataSync` foreground service.
 *
 * MEASURED (Android 14, One UI): "Download all → Install all" (23 apps,
 * ~1.1 GB) ran on a plain thread with no foreground service. The moment the
 * user left the Store, Android cached the process and Samsung's
 * FreecessController froze it (logcat FreecessHandler/handleLcdOnFreeze);
 * netpolicy blocked its network as well. The batch died mid-download
 * ("failed at downloading · DNS: cannot resolve …") and the loopback API
 * stopped answering. A foreground service is what Android AND Samsung exempt
 * from both the freeze and the background network restriction.
 *
 * [begin]/[end] are refcounted: every batch (downloadAll, updateAll, the auto
 * chain) and every single verb (a row's Install, `/api/store/<op>`) holds the
 * service for its duration; a verb inside a batch neither starts nor stops it.
 * The notification is the Store bar line — [text] is wired by StoreStages to
 * `StoreStages.progress()?.text`, exactly what `/api/store/progress` returns —
 * and is re-posted on progress no more than once a second ([THROTTLE_MS]).
 * [foregroundInfo] is the same notification for the CoroutineWorkers that
 * download or install — entered only for user-initiated runs within the
 * app's dataSync budget (core DataSyncBudget, [holdDataSync]); unattended
 * passes run as plain background work. The service handles onTimeout.
 *
 * Starting a foreground service from the background is refused on 12+
 * (ForegroundServiceStartNotAllowedException): that refusal is caught, the
 * batch goes on as before, and a worker's own setForeground covers that case.
 * POST_NOTIFICATIONS not granted only hides the notification; the service runs.
 */
object BatchForeground {
    private const val TAG = "BatchForeground"
    const val CHANNEL = "store_batch"
    const val ID = 0xB47C
    /** The badge's Stop action: cancels the running batch (it is persisted and resumes on its next trigger). */
    const val ACTION_STOP = "com.diegonmarcos.superapp.updater.BATCH_STOP"
    const val THROTTLE_MS = 1_000L

    /** The progress line. Null = no batch line to show; a generic one is drawn. */
    @Volatile var text: () -> String? = { null }
    /** The keep-alive badge's data lines (update state: what runs now, N pending, last check), wired by StoreStages. Default: the progress line. */
    @Volatile var statusLines: (Context) -> List<String> = { listOfNotNull(text()) }
    /** #1965 The "Background Apps" card fields (key, value), wired by StoreStages. Null = the lines as free fields. */
    @Volatile var cardFields: ((Context) -> List<Pair<String, String>>)? = null
    /** The host's small icon (AppStoreHost.notificationIcon via StoreStages). */
    @Volatile var icon: () -> Int = { android.R.drawable.stat_sys_download }
    /** What a tap opens. Null = no content intent. */
    @Volatile var launch: (Context) -> Intent? = { null }

    private val held = AtomicInteger(0)
    /** True once the service has called startForeground. Only then may [end] stop it: on 12+ a
     *  service stopped between startForegroundService() and its own startForeground() takes the
     *  whole process down (ForegroundServiceDidNotStartInTimeException) — every verb takes and
     *  releases the hold, so a batch hit that window hundreds of times and the Store crashed
     *  mid-import. A stop that comes too early is left to the service: it starts foreground,
     *  sees nothing [isHeld], and stops itself. */
    @Volatile internal var foreground = false
    fun isHeld(): Boolean = held.get() > 0
    @Volatile private var lastAt = 0L
    @Volatile private var appCtx: Context? = null

    private val observer: (UpdateProgress.State) -> Unit = {
        val ctx = appCtx
        val now = System.currentTimeMillis()
        if (ctx != null && held.get() > 0 && now - lastAt >= THROTTLE_MS) {
            lastAt = now
            runCatching { nm(ctx).notify(ID, notification(ctx)) }
        }
    }

    /** #894 Only Cloud Store (and the other fleet apps) hold this service: a foreground service
     *  cannot run without its notification, and the SuperApp posts no Store notification. */
    fun allowed(ctx: Context): Boolean = StoreNotifyGate.mayPost(ctx)

    fun begin(ctx: Context) {
        if (!allowed(ctx)) return
        if (held.incrementAndGet() != 1) return
        val app = ctx.applicationContext
        appCtx = app
        // #fgs-timeout: the batch goes on either way; past the app's dataSync budget it goes on
        // WITHOUT the service, rather than run into Android 15's 6 h cap and its crash.
        if (!DataSyncBudget.mayHold(app, userInitiated = true)) {
            Log.i(TAG, "dataSync budget spent (${DataSyncBudget.usedMs(app) / 60_000} min / 24 h): no foreground service")
            UpdateProgress.addObserver(observer)
            return
        }
        lastAt = 0L
        UpdateProgress.addObserver(observer)
        postSummary(app)
        runCatching { ContextCompat.startForegroundService(app, Intent(app, BatchForegroundService::class.java)) }
            .onFailure { Log.w(TAG, "foreground service not started: ${it.message}") }
    }

    fun end(ctx: Context) {
        if (held.get() <= 0 || held.decrementAndGet() != 0) return
        UpdateProgress.removeObserver(observer)
        val app = ctx.applicationContext
        if (foreground) runCatching { app.stopService(Intent(app, BatchForegroundService::class.java)) }
        runCatching { nm(app).cancel(ID) }
        runCatching { FleetNotify.cancelBackgroundSummary(app) }   // #1944 the card and its group summary go together
        // #2101 the Store's card is not only a running batch: idle (all up to date, N pending, last check, errors) it stays on the hub
        runCatching { publishIdle(app) }
        appCtx = null
    }

    /** [begin] for [body]'s duration (when [on]); ends on every exit. */
    inline fun <T> hold(ctx: Context, on: Boolean = true, body: () -> T): T {
        if (on) begin(ctx)
        try { return body() } finally { if (on) end(ctx) }
    }

    private fun nm(ctx: Context) = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /**
     * The Store's keep-alive badge (FleetNotify.keepAliveNotification): ongoing, an update-state body ([statusLines]) and a
     * Stop action, on the fleet's "Running / Keep-alive" channel (low importance, no sound).
     */
    fun notification(ctx: Context): Notification {
        val lines = runCatching { statusLines(ctx) }.getOrNull()?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
            ?: listOf(runCatching { text() }.getOrNull() ?: "working…")
        val stop = PendingIntent.getService(ctx, ID, Intent(ctx, BatchForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // The host's launch target, else the package's launcher activity: a tap always opens the app.
        val open = (runCatching { launch(ctx) }.getOrNull() ?: ctx.packageManager.getLaunchIntentForPackage(ctx.packageName))?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let {
            PendingIntent.getActivity(ctx, ID, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val fields = runCatching { cardFields?.invoke(ctx) }.getOrNull()?.map { BackgroundApps.Field(it.first, it.second) }
        return FleetNotify.keepAliveNotification(ctx, icon(), ctx.applicationInfo.loadLabel(ctx.packageManager).toString(), lines, stop, open,
            groupKey = FleetNotify.GROUP_RUNNING,   // #1944 one "running in the background" group
            cardKind = BackgroundCards.STORE, cardFields = fields,   // #1965 the Background Apps card: Stop, Open, the declared fields
            hidden = true)   // #2101 the SuperApp's notification centre shows the Store card; this foreground notification is not drawn beside it
    }

    /**
     * #2101 Publish the Store's card to the hub with its idle state (the same builder as the running card): the SuperApp's notification
     * centre shows the Store's status at all times, not only while a batch holds the service. Call at process start and when a batch ends.
     */
    fun publishIdle(ctx: Context) {
        if (!allowed(ctx) || isHeld()) return
        BackgroundApps.fromNotification(notification(ctx), ID)?.let { BackgroundApps.publish(ctx, it) }
    }

    /** #1944 The group summary card, up while the Store runs in the background. */
    private fun postSummary(ctx: Context) = runCatching {
        FleetNotify.postBackgroundSummary(ctx, icon(), ctx.applicationInfo.loadLabel(ctx.packageManager).toString(),
            listOf("Updates running"), hidden = true)
    }

    /** For a CoroutineWorker's setForeground / getForegroundInfo. */
    fun foregroundInfo(ctx: Context): ForegroundInfo =
        if (!allowed(ctx)) throw IllegalStateException("Store notifications are Cloud Store's; this package posts none")
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ForegroundInfo(ID, notification(ctx), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(ID, notification(ctx))
}

/** The service [BatchForeground] holds. Declared by every host (type dataSync). */
class BatchForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Not a Store-posting package (the SuperApp): begin() never startForegroundService()s it
        // there, so stopping at once cannot hit the not-foreground-in-time crash.
        if (!BatchForeground.allowed(this)) { stopSelf(); return START_NOT_STICKY }
        // The badge's Stop: cancel the batch, and end this service unless a batch still holds it. No startForeground owed:
        // this is a plain start of a service that is either already foreground or about to end.
        if (intent?.action == BatchForeground.ACTION_STOP) {
            UpdateProgress.requestCancel()
            if (!BatchForeground.isHeld()) stopSelf()
            return START_NOT_STICKY
        }
        // Otherwise startForeground FIRST: a started-foreground service that stops before it is
        // foreground crashes the process, whatever the reason it has to stop.
        runCatching {
            FleetNotify.startKeepAlive(this, BatchForeground.ID, BatchForeground.notification(this), FleetNotify.dataSyncType())
            BatchForeground.foreground = true
            if (budgetToken == 0L) budgetToken = DataSyncBudget.begin(this)
        }.onFailure {
            Log.w("BatchForeground", "startForeground refused: ${it.message}")
            stopSelf(); return START_NOT_STICKY
        }
        // The batch may have ended while this start was in flight ([BatchForeground.end] left the stop to us).
        if (!BatchForeground.isHeld()) stopSelf()
        return START_NOT_STICKY
    }

    /** Budget token of this service's hold ([DataSyncBudget.begin]); 0 = none open. */
    private var budgetToken = 0L

    /**
     * #fgs-timeout Android 15+: the dataSync time limit ran out. Stop NOW: a foreground service still
     * running a few seconds after this call crashes the app (ForegroundServiceDidNotStopInTimeException).
     * The batch carries on as background work; the chain is persisted and resumes on its next trigger.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w("BatchForeground", "dataSync time limit reached (type $fgsType): stopping the foreground service")
        BatchForeground.foreground = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        DataSyncBudget.end(this, budgetToken); budgetToken = 0L
        BatchForeground.foreground = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (!BatchForeground.isHeld()) runCatching { FleetNotify.cancelBackgroundSummary(this) }   // #1944
        super.onDestroy()
    }
}
