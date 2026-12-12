package com.diegonmarcos.cloudstore

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.diegonmarcos.superapp.core.BackgroundApps
import com.diegonmarcos.superapp.core.BackgroundCards
import com.diegonmarcos.superapp.core.FleetHost
import com.diegonmarcos.superapp.core.FleetNotify
import com.diegonmarcos.superapp.torrent.TorrentActivity
import com.diegonmarcos.superapp.torrent.TorrentEngine
import com.diegonmarcos.superapp.torrent.TorrentEngines
import com.diegonmarcos.superapp.torrent.TorrentFormat
import java.util.concurrent.Executors

/**
 * The torrent transfer service. #2101 NOT a foreground service and no notification of its own: the SuperApp hosts the process
 * (FleetHost) and shows the torrent card ([card]). ACTIVE-TRANSFER-SCOPED, never an always-on badge:
 *  - it starts when the USER adds or resumes a torrent (the engine's onDownloadStarted), never at a process start (#2039);
 *  - #2039 a transfer is a download, an opted-in seeding torrent, or a torrent waiting for unmetered Wi-Fi: each shows this
 *    notification, with Pause all and Stop. When the notification goes away for any reason other than "nothing left to do"
 *    (Stop, the foreground time budget, a start Android refused) the engine is halted: everything paused, the session closed.
 *    Nothing transfers without the notification;
 *  - #2039 on a metered network (mobile data, hotspot, metered Wi-Fi) or with no network the engine closes its session and the
 *    notification says it is waiting; the poll below re-reads the network every [TICK_MS] and the session reopens on unmetered Wi-Fi;
 *  - while it runs it keeps the process, and so the [TorrentEngines] singleton and its libtorrent session, alive after the Store UI closes;
 *  - every [TICK_MS] it reads [TorrentEngine.activity] and updates one ongoing notification ("N downloading · X% · rate · peers",
 *    Pause all / Stop actions);
 *  - the moment no torrent is downloading (all finished, paused, errored or removed) it calls stopForeground + stopSelf.
 * A partial WakeLock and a WifiLock are held only while bytes are actually moving ([TorrentActivity.transferring] > 0) and are released
 * as soon as that stops, and in onDestroy; nothing is held at idle. The engine logic stays in libs:torrent; this class owns no transfer state.
 */
class TorrentService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    @Volatile private var stopped = false
    private val tick = object : Runnable { override fun run() { poll(); if (!stopped) main.postDelayed(this, TICK_MS) } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // #2101 no foreground service, no notification of the Store's own: the SuperApp hosts this process (FleetHost, [HOST_KEY]) and
        // shows the torrent card ([card]); without the SuperApp the transfer runs while the Store is open.
        if (intent?.action != ACTION_STOP) {
            FleetHost.request(this, HOST_KEY)
            runCatching { FleetNotify.publishCard(this, NOTE_ID, card(TorrentActivity(0, 0, -1f, 0, 0))) }
        }
        val tor = engineOf(this)
        when (intent?.action) {
            ACTION_PAUSE_ALL -> worker.execute { tor.pauseAll(); main.post { poll() } }
            // Stop: every torrent paused and the session closed (finish() halts the engine)
            ACTION_STOP -> { main.post { finish() }; return START_NOT_STICKY }
        }
        // a start that arrives while a previous finish() is still unwinding revives this instance
        stopped = false; running = true
        main.removeCallbacks(tick)
        main.post(tick)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopped = true
        running = false
        main.removeCallbacks(tick)
        locks(false)
        worker.shutdown()
        super.onDestroy()
    }

    private fun poll() {
        if (stopped) return
        worker.execute {
            // #2039 the poll only READS: activity() re-reads the network and applies the rule; it never opens a session on its own
            val a = runCatching { engineOf(this).activity() }.getOrNull()
            main.post { if (!stopped) apply(a) }
        }
    }

    private fun apply(a: TorrentActivity?) {
        if (a == null || !a.keepAlive) { finish(); return }
        locks(a.transferring > 0 || a.seeding > 0)
        runCatching { FleetNotify.publishCard(this, NOTE_ID, card(a)) }
    }

    /** The notification goes, so the engine is HALTED first (#2039): whatever is still meant to run is paused and the session is
     *  closed. After "nothing left to do" that is a no-op; after Stop or the time budget it is what stops the transfers. */
    private fun finish() {
        if (stopped) return
        stopped = true
        running = false
        locks(false)
        val e = engineOf(this)
        worker.execute { runCatching { e.halt() } }
        runCatching { FleetNotify.retractCard(this, NOTE_ID) }
        runCatching { FleetHost.release(this, HOST_KEY) }
        stopSelf()
    }

    @SuppressLint("WakelockTimeout")
    private fun locks(on: Boolean) {
        if (on) {
            if (wake == null) wake = runCatching {
                getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cloudstore:torrent")
                    .apply { setReferenceCounted(false); acquire() }
            }.getOrNull()
            if (wifi == null) wifi = runCatching {
                @Suppress("DEPRECATION")
                applicationContext.getSystemService(WifiManager::class.java)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "cloudstore:torrent").apply { setReferenceCounted(false); acquire() }
            }.getOrNull()
        } else {
            wake?.let { if (it.isHeld) it.release() }; wake = null
            wifi?.let { if (it.isHeld) it.release() }; wifi = null
        }
    }

    /**
     * #2101 THE torrent card the SuperApp shows (it was this service's own foreground notification): title "Torrents", the collapsed
     * summary row then every row (downloads with count, percent, rate and peers; seeding; waiting for Wi-Fi), Pause all / Stop / Open,
     * a tap that opens the Store.
     */
    fun card(a: TorrentActivity): BackgroundApps.Card {
        val rows = rows(a)
        val fields = (listOf(text(a)) + rows).distinct().map { BackgroundApps.Field("", it) }
        val open = openApp(this)
        return FleetNotify.keepAliveCard(this, "Torrents", rows, action(ACTION_STOP), open,
            cardKind = BackgroundCards.STORE, cardFields = fields, cardApp = applicationInfo.loadLabel(packageManager).toString(),
            cardButtons = listOfNotNull(
                BackgroundApps.Button(BackgroundCards.OTHER, "Pause all", action(ACTION_PAUSE_ALL)),
                BackgroundApps.Button(BackgroundCards.STOP, "Stop", action(ACTION_STOP)),
                open?.let { BackgroundApps.Button(BackgroundCards.OPEN, "Open", it) },
            ), id = NOTE_ID)
    }

    /** What is really happening: downloads (count, percent, rate, peers), seeding (count, upload rate), and torrents waiting for unmetered Wi-Fi. */
    private fun text(a: TorrentActivity): String = rows(a).ifEmpty { listOf("Starting") }.joinToString(" · ")

    /** The card's rows (#2088): downloads, seeding, waiting; empty while nothing has started. */
    private fun rows(a: TorrentActivity): List<String> {
        val parts = ArrayList<String>()
        if (a.downloading > 0) parts += a.text
        if (a.seeding > 0) parts += getString(R.string.torrent_note_seeding, a.seeding, TorrentFormat.rate(a.upRate))
        if (a.waiting > 0) parts += getString(R.string.torrent_note_waiting, a.waiting)
        return parts
    }

    private fun action(a: String): PendingIntent =
        PendingIntent.getService(this, a.hashCode(), Intent(this, TorrentService::class.java).setAction(a), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        /** #2101 retired: the channel of the old torrent notification (deleted at the first start of this version). */
        const val LEGACY_CHANNEL = "torrent_downloads"
        /** #2101 the FleetHost key the SuperApp binds while a torrent transfers. */
        const val HOST_KEY = "store.torrent"
        const val NOTE_ID = 0x7077
        const val TICK_MS = 2_000L
        const val ACTION_PAUSE_ALL = "com.diegonmarcos.cloudstore.torrent.PAUSE_ALL"
        const val ACTION_STOP = "com.diegonmarcos.cloudstore.torrent.STOP"
        @Volatile var running = false; private set
        /** The process-wide engine; tests swap in one over a fake session. */
        @Volatile var engineOf: (Context) -> TorrentEngine = { TorrentEngines.get(it) }

        /** Starts the service when the engine has a download; does nothing at idle or while it already runs. */
        fun sync(ctx: Context, tor: TorrentEngine = engineOf(ctx)) {
            if (running || !tor.activity().keepAlive) return
            start(ctx)
        }

        /** Unconditional start, for a just-added or just-resumed torrent (the service stops itself if it turns out idle).
         *  #2039 when Android refuses the start there is no notification, so the engine is halted: nothing transfers unseen. */
        fun start(ctx: Context) {
            if (running) return
            runCatching { ctx.startService(Intent(ctx, TorrentService::class.java)) }
                .onFailure { runCatching { engineOf(ctx).halt() } }
        }

        private fun openApp(ctx: Context): PendingIntent? {
            val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return null
            return PendingIntent.getActivity(ctx, 1, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
