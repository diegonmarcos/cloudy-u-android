package com.diegonmarcos.cloudwebserver

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.diegonmarcos.superapp.core.BackgroundCards
import com.diegonmarcos.superapp.core.FleetNotify
import com.diegonmarcos.superapp.core.KeepAliveStatus

/**
 * The foreground service that keeps the Rust servers bound without the UI. #1502: it exists only while Server and Keep alive are
 * both ON ([PowerState.serviceAllowed]); any start request from elsewhere (boot, Cloud Browser, the SuperApp wake, an MCP phone
 * tool) while that is not so ends it at once with no restart (START_NOT_STICKY). It never schedules a wake, loops or polls: it
 * holds the process and one notification with a Stop action (Server OFF, ports released). Follows the #1487 KeepAlivePolicy.
 * The notification is the fleet's keep-alive badge (FleetNotify.keepAliveNotification): it shows the live state (which of
 * the app port and the sshd door answer, whether the mesh tunnel is up), probed once when the servers have started and
 * again at each start request, never on a timer.
 */
class KeepAliveService : Service() {
    private external fun nativeStart(): Boolean
    private external fun nativeStop()

    /** False once the service is stopping: a late status probe must not put the notification back. */
    @Volatile private var alive = true

    /** #1965 when the servers were started (the card's Uptime), 0 before. */
    @Volatile private var startedAt = 0L

    override fun onCreate() {
        super.onCreate()
        running = true
        instance = this
        // #1724 Required within 5 s of startForegroundService, even when the gate then refuses; onStartCommand does it again
        // for every later start request (the timeout applies to each one). Never throws.
        enterForeground(listOf("Server and Keep alive are ON", "Starting servers..."))
    }

    /**
     * startForeground with the declared type (specialUse, build.json / manifest PROPERTY_SPECIAL_USE_FGS_SUBTYPE); the channel is
     * created by FleetNotify before the notification is built. A refusal (ForegroundServiceStartNotAllowedException, SecurityException,
     * a notification that cannot be built) is caught, recorded as the real reason (Home > Keep-alive health) and answered false.
     */
    private fun enterForeground(lines: List<String>): Boolean {
        val ok = KeepAliveFlow.guarded(
            {
                FleetNotify.keepAliveChannel(this)   // the channel exists before any notification is built
                val n = runCatching { notification(lines) }.getOrElse { plainNotification() }
                FleetNotify.startKeepAlive(this, NOTIFICATION_ID, n)
                lastCard = com.diegonmarcos.superapp.core.BackgroundApps.fromNotification(n, NOTIFICATION_ID) ?: lastCard
            },
            { KeepAliveReason.set(this, it); Log.w(TAG, "foreground start refused: $it") },
        )
        if (ok) KeepAliveReason.clear(this)
        return ok
    }

    /** Last resort when the rich notification cannot be built: a minimal one on the same channel. */
    private fun plainNotification(): Notification =
        androidx.core.app.NotificationCompat.Builder(this, FleetNotify.keepAliveChannel(this))
            .setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("Cloud C3 WebServer").setOngoing(true).build()

    private fun notification(lines: List<String>, up: Boolean? = null, ports: String = "", mesh: String = "", services: Map<String, String> = emptyMap()): Notification {
        val stop = PendingIntent.getService(
            this, 0, Intent(this, KeepAliveService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        // Tap opens this app: explicit component, new task (a service has no task to join).
        val open = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // #1965 the "Background Apps" card: state, URL, ports, mesh, clients, uptime; Stop and Open (the default card buttons).
        val now = System.currentTimeMillis()
        val since = if (startedAt > 0) java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(startedAt)) else ""
        val fields = BackgroundCards.webserverFields(
            up, "http://127.0.0.1:$PORT_APP", ports.ifEmpty { "not probed yet" }, mesh.ifEmpty { "not probed yet" },
            BackgroundCards.clientsOn(PORT_APP, listOf("/proc/net/tcp", "/proc/net/tcp6").map { runCatching { java.io.File(it).readText() }.getOrNull() }),
            if (startedAt > 0) now - startedAt else 0L, since, services,
        ) + com.diegonmarcos.superapp.core.BackgroundApps.freeFields(lines.filter { it != ports && it != mesh })   // rule 16: every line kept
        return FleetNotify.keepAliveNotification(this, R.mipmap.ic_launcher, "Cloud C3 WebServer", lines, stop, open,
            cardKind = BackgroundCards.WEBSERVER, cardFields = fields)
    }

    /** One-shot probe of the two doors and the tunnel, then one notification update. Waits for the app port a few seconds at most. */
    private fun refreshStatus() {
        for (i in 0 until 5) { if (KeepAliveStatus.portUp(PORT_APP)) break; Thread.sleep(1000) }
        val ports = linkedMapOf(PORT_APP to KeepAliveStatus.portUp(PORT_APP), PORT_SSHD to KeepAliveStatus.portUp(PORT_SSHD))
        val portsLine = KeepAliveStatus.portsLine("Ports", ports)
        val meshLine = KeepAliveStatus.meshLine(KeepAliveStatus.meshUp())
        val lines = listOf("Server and Keep alive are ON", portsLine, meshLine)
        // #2124 one line per service with its real status (the Home Summary rows), read once the servers answer
        val services = ServiceStatus.read(this)
        lastServices = services
        if (alive) {
            val n = notification(lines, ports[PORT_APP] == true, portsLine, meshLine, services)
            FleetNotify.post(this, NOTIFICATION_ID, n)
            lastCard = com.diegonmarcos.superapp.core.BackgroundApps.fromNotification(n, NOTIFICATION_ID) ?: lastCard
        }
    }

    override fun onDestroy() {
        alive = false
        running = false
        instance = null
        runCatching { FleetNotify.retractCard(this, NOTIFICATION_ID) }   // #1965 the Background Apps card goes with the service
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        // #1724 KeepAliveFlow.onStartCommand calls startForeground FIRST on every path (Stop action, gate refusal, normal start).
        KeepAliveFlow.onStartCommand(host, intent?.action)

    private val host = object : KeepAliveFlow.Host {
        override fun enterForeground(): Boolean = this@KeepAliveService.enterForeground(listOf("Server and Keep alive are ON", "Starting servers..."))
        override fun serviceAllowed(): Boolean = runCatching { PowerState.serviceAllowed(this@KeepAliveService) }.getOrDefault(false)
        override fun stopServers() {
            alive = false
            Thread { runCatching { System.loadLibrary("cloud_c3_webserver_lib"); nativeStop() } }.start()
        }
        override fun stopSelfNow() {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
        }
        override fun startServers() {
            // Off the main thread: loading the library and binding must not hold the 5 s foreground deadline.
            if (startedAt == 0L) startedAt = System.currentTimeMillis()
            Thread {
                runCatching {
                    System.loadLibrary("cloud_c3_webserver_lib")
                    nativeStart()
                }
                runCatching { refreshStatus() }
            }.start()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val NOTIFICATION_ID = 8002
        /** build.json::runtime.port (the app's loopback server) and the nix-on-droid mesh sshd door (mesh_sshd.port). */
        private const val PORT_APP = 8002
        private const val PORT_SSHD = 8024
        const val ACTION_STOP = KeepAliveFlow.ACTION_STOP
        private const val TAG = "C3KeepAlive"

        /** #2101 the service object exists in this process (the servers are held): the liveness the fleet door answers. */
        @Volatile var running = false
            private set
        /** #2124 the service lines of the newest card this service posted (what Android shows; the fleet door compares against it). */
        @Volatile var lastServices: Map<String, String> = emptyMap()
            private set
        @Volatile private var instance: KeepAliveService? = null

        /** #2124 the fleet door read different service lines than the card shows: probe and post the card again (off the main thread, no timer). */
        fun refresh(fresh: Map<String, String>) {
            val svc = instance ?: return
            if (fresh.isEmpty() || fresh == lastServices) return
            Thread { runCatching { svc.refreshStatus() } }.start()
        }

        /** #2101 the newest card this service published (its keep-alive's "Background Apps" card): what the door answers. */
        @Volatile var lastCard: com.diegonmarcos.superapp.core.BackgroundApps.Card? = null
            private set

        /**
         * #2101 `background/card` on the fleet door: the app's own word on whether its servers are held, with the same fields its shade
         * card carries. Without it the door answered "no status" and Notify > Cards > Background read "App not running" while it ran.
         */
        fun statusCard(pkg: String, now: Long): com.diegonmarcos.superapp.devtools.BackgroundStatus.Card {
            val c = lastCard
            return com.diegonmarcos.superapp.devtools.BackgroundStatus.Card(
                app = "Cloud C3 WebServer", pkg = pkg, id = NOTIFICATION_ID, running = running,
                state = if (running) "serving" else "stopped", title = c?.title ?: "Cloud C3 WebServer",
                fields = c?.fields.orEmpty().map { com.diegonmarcos.superapp.devtools.BackgroundStatus.Field(it.key, it.value) },
                actions = listOf(com.diegonmarcos.superapp.devtools.BackgroundStatus.Action("open", "open", "Open")),
                generated = now,
            )
        }
    }
}
