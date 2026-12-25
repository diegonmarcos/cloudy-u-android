package com.diegonmarcos.superapp.updater

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.diegonmarcos.superapp.core.BackgroundApps
import com.diegonmarcos.superapp.core.BackgroundCards
import com.diegonmarcos.superapp.core.FleetHost
import com.diegonmarcos.superapp.core.FleetNotify
import com.diegonmarcos.superapp.core.StoreNotifyGate
import java.util.concurrent.atomic.AtomicInteger

/**
 * #903 A running batch keeps the Store's process alive; #2101 WITHOUT a foreground service or any notification of the Store's own.
 *
 * MEASURED (Android 14, One UI): "Download all → Install all" ran on a plain thread; the moment the user left the Store, Android cached
 * the process and Samsung's FreecessController froze it, and netpolicy blocked its network. #903 answered with a dataSync foreground
 * service, but Android draws a card for EVERY foreground service (a NONE / MIN channel is raised to LOW by NotificationManagerService),
 * so the Store's own "Cloud Store / Auto ▸ 2/4 download all" card sat beside the SuperApp's Store card (#2101).
 *
 * Now: [begin] asks the SuperApp to BIND this process ([FleetHost], key [HOST_KEY]); a process bound by the SuperApp (held at foreground
 * level by its notification listener) takes its priority, so it is neither frozen nor cut off the network, and the SuperApp's hub card
 * ([card], published on every progress change, at most once a second, [THROTTLE_MS]) is the only card. [end] lets the binding go and
 * publishes the idle card. No SuperApp: the batch runs while the Store's UI is open, and WorkManager carries queued items.
 *
 * [begin]/[end] are refcounted: every batch (downloadAll, updateAll, the auto chain) and every single verb (a row's Install,
 * `/api/store/<op>`) holds it for its duration; a verb inside a batch neither starts nor stops it.
 */
object BatchForeground {
    private const val TAG = "BatchForeground"
    /** #2101 retired: the channel the old foreground notification rode (deleted at the first start of this version). */
    const val CHANNEL = "store_batch"
    const val ID = 0xB47C
    /** #2101 the FleetHost key the SuperApp binds while a batch runs. */
    const val HOST_KEY = "store.batch"
    /** The card's Stop action: cancels the running batch (it is persisted and resumes on its next trigger). */
    const val ACTION_STOP = "com.diegonmarcos.superapp.updater.BATCH_STOP"
    const val THROTTLE_MS = 1_000L

    /** The progress line. Null = no batch line to show; a generic one is drawn. */
    @Volatile var text: () -> String? = { null }
    /** The card's data lines (update state: what runs now, N pending, last check), wired by StoreStages. Default: the progress line. */
    @Volatile var statusLines: (Context) -> List<String> = { listOfNotNull(text()) }
    /** #2337 The card's per-queue Pause / Resume buttons (id to label), wired by StoreStages; [queueAction] runs a tap. */
    @Volatile var queueButtons: ((Context) -> List<Pair<String, String>>)? = null
    @Volatile var queueAction: (Context, String) -> Unit = { _, _ -> }
    const val ACTION_QUEUE = "com.diegonmarcos.superapp.updater.BATCH_QUEUE"
    const val EXTRA_QUEUE_ID = "queue_id"
    /** #1965 The "Background Apps" card fields (key, value), wired by StoreStages. Null = the lines as free fields. */
    @Volatile var cardFields: ((Context) -> List<Pair<String, String>>)? = null
    /** The host's small icon (AppStoreHost.notificationIcon via StoreStages). Unused since #2101 (the hub draws the icons); kept for the wiring. */
    @Volatile var icon: () -> Int = { android.R.drawable.stat_sys_download }
    /** What a tap opens. Null = the package's launcher activity. */
    @Volatile var launch: (Context) -> Intent? = { null }

    private val held = AtomicInteger(0)
    fun isHeld(): Boolean = held.get() > 0
    /** #2101 whether the SuperApp was asked to host the running batch (false = no SuperApp: the fallback). */
    @Volatile var hostRequested = false
        private set
    @Volatile private var lastAt = 0L
    @Volatile private var appCtx: Context? = null

    private val observer: (UpdateProgress.State) -> Unit = {
        val ctx = appCtx
        val now = System.currentTimeMillis()
        if (ctx != null && held.get() > 0 && now - lastAt >= THROTTLE_MS) {
            lastAt = now
            runCatching { FleetNotify.publishCard(ctx, ID, card(ctx)) }
        }
    }

    /** #894 Only Cloud Store (and the other Store-posting fleet apps) have a Store card; the SuperApp shows no Store card of its own. */
    fun allowed(ctx: Context): Boolean = StoreNotifyGate.mayPost(ctx)

    fun begin(ctx: Context) {
        if (!allowed(ctx)) return
        if (held.incrementAndGet() != 1) return
        val app = ctx.applicationContext
        appCtx = app
        lastAt = 0L
        UpdateProgress.addObserver(observer)
        hostRequested = FleetHost.request(app, HOST_KEY)
        if (!hostRequested) Log.i(TAG, "no SuperApp to host the batch: it runs while the Store is open, WorkManager carries the queue")
        runCatching { FleetNotify.publishCard(app, ID, card(app)) }
    }

    fun end(ctx: Context) {
        if (held.get() <= 0 || held.decrementAndGet() != 0) return
        UpdateProgress.removeObserver(observer)
        val app = ctx.applicationContext
        runCatching { FleetHost.release(app, HOST_KEY) }
        hostRequested = false
        // #2101 the Store's card is not only a running batch: idle (all up to date, N pending, last check, errors) it stays on the hub
        runCatching { publishIdle(app) }
        appCtx = null
    }

    /** [begin] for [body]'s duration (when [on]); ends on every exit. */
    inline fun <T> hold(ctx: Context, on: Boolean = true, body: () -> T): T {
        if (on) begin(ctx)
        try { return body() } finally { if (on) end(ctx) }
    }

    /**
     * #2101 THE Store card the SuperApp shows (shade and Notify > Cards), the same fields and buttons the old keep-alive notification
     * carried: the update-state lines ([statusLines]), the declared fields ([cardFields]: per-app progress, speed, state, failures),
     * Stop and Open, a tap that opens the Store.
     */
    fun card(ctx: Context): BackgroundApps.Card {
        val lines = runCatching { statusLines(ctx) }.getOrNull()?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
            ?: listOf(runCatching { text() }.getOrNull() ?: "working…")
        val stop = PendingIntent.getService(ctx, ID, Intent(ctx, BatchForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // The host's launch target, else the package's launcher activity: a tap always opens the app.
        val open = (runCatching { launch(ctx) }.getOrNull() ?: ctx.packageManager.getLaunchIntentForPackage(ctx.packageName))?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let {
            PendingIntent.getActivity(ctx, ID, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val fields = runCatching { cardFields?.invoke(ctx) }.getOrNull()?.map { BackgroundApps.Field(it.first, it.second) }
        // #2337 the two queues' buttons first: a shade draws only the first three, and Open is the card's tap anyway.
        val queues = runCatching { queueButtons?.invoke(ctx) }.getOrNull().orEmpty().mapIndexed { n, (id, label) ->
            BackgroundApps.Button(BackgroundCards.PAUSE, label, PendingIntent.getService(ctx, ID + 1 + n,
                Intent(ctx, BatchForegroundService::class.java).setAction(ACTION_QUEUE).setData(android.net.Uri.parse("store-queue:$id")).putExtra(EXTRA_QUEUE_ID, id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        val buttons = queues + listOfNotNull(BackgroundApps.Button(BackgroundCards.STOP, FleetNotify.STOP_LABEL, stop),
            open?.let { BackgroundApps.Button(BackgroundCards.OPEN, "Open", it) })
        return FleetNotify.keepAliveCard(ctx, ctx.applicationInfo.loadLabel(ctx.packageManager).toString(), lines, stop, open,
            cardKind = BackgroundCards.STORE, cardFields = fields, cardButtons = buttons, id = ID)
    }

    /**
     * #2101 Publish the Store's card to the hub with its idle state (the same builder as the running card): the SuperApp's notification
     * centre shows the Store's status at all times, not only while a batch runs. Call at process start and when a batch ends.
     */
    fun publishIdle(ctx: Context) {
        if (!allowed(ctx) || isHeld()) return
        FleetNotify.publishCard(ctx, ID, card(ctx))
    }
}

/**
 * The service behind the card's Stop button. #2101 never a foreground service and never a notification: Stop cancels the batch.
 * (The name is kept: every host manifest declares it.)
 */
class BatchForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (BatchForeground.allowed(this) && intent?.action == BatchForeground.ACTION_STOP) UpdateProgress.requestCancel()
        val id = intent?.takeIf { it.action == BatchForeground.ACTION_QUEUE }?.getStringExtra(BatchForeground.EXTRA_QUEUE_ID)
        if (BatchForeground.allowed(this) && id != null) {
            val app = applicationContext
            // off the main thread: the action reads the persisted queues and may wait on the engine
            Thread({ runCatching { BatchForeground.queueAction(app, id); BatchForeground.publishIdle(app) } }, "store-queue-card").start()
        }
        stopSelf()
        return START_NOT_STICKY
    }
}
