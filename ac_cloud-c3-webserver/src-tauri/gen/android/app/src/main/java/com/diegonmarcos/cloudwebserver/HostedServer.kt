package com.diegonmarcos.cloudwebserver

import android.content.Context
import android.util.Log
import com.diegonmarcos.superapp.core.BackgroundApps
import com.diegonmarcos.superapp.core.BackgroundCards
import com.diegonmarcos.superapp.core.FleetHost
import com.diegonmarcos.superapp.devtools.BackgroundStatus
import android.app.PendingIntent
import android.content.Intent

/**
 * #2109 THE WEBSERVER HOSTED BY THE SUPERAPP. With Keep alive OFF (#2081: it also stopped the ADB Wireless debugging trust prompt) the
 * [KeepAliveService] and its boot receiver never run, so nothing brought the servers up and the phone refused the fleet's doors. The
 * SuperApp, whose process is held at foreground level, now binds this app's FleetHost HostService (libs:fleet-notify, #2101) with
 * [KEY]: the binding holds this process at the SuperApp's level, with no foreground service and no notification of this app.
 *
 *  - Owner rules: Server OFF = everything under it OFF; every ADB keeper runs only with Server ON AND Keep alive ON; the binding is
 *    effective only when Server is ON AND Keep alive is ON (#2125: parent off = everything off, the binding lets itself go) and never
 *    starts, arms or re-arms ADB or Wireless debugging.
 *  - [onHosted]: the binding arrived. When this app's own Server switch is ON ([PowerState.serverOn], default ON when never set) the
 *    HTTP server comes up as the app's window brings it up (the drive, the diagnostics page, the mesh API and its routes, the private
 *    DNS; the Server's own sshd under its own switch). No door supervisor pass, no keep-alive service. Server OFF: nothing starts.
 *  - [onReleased]: the binding went; the servers stay while this process lives (the card stops saying hosted).
 *  - It NEVER touches ADB: no ChannelAutoArm, no Wireless debugging, no keeper, no KeepAliveStarter (HostedServerTest proves it, and that
 *    this file and the core's hosted entry name none of them).
 *  - [statusCard]: the Notify card (`background/card`) while hosted: running, "serving" or "starting" (BackgroundCards.webserverFields).
 *
 * The SuperApp side is aa_cloud-superapp WebserverHosting (same [KEY]); its binding is made again after either app's update and when
 * this process dies (FleetHost.Hub).
 */
object HostedServer {
    /** The FleetHost key the SuperApp binds (aa_cloud-superapp fleethost/WebserverHosting.KEY says the same, guarded by its test). */
    const val KEY = "webserver.serve"
    private const val TAG = "C3Hosted"
    private const val PORT_APP = 8002
    private const val PORT_NIX_SSHD = 8024

    /** What brings the HTTP server up: the Rust core in the app, a recording fake in the tests. */
    fun interface Engine {
        fun start(ctx: Context): Boolean
    }

    private external fun nativeHostStart(ctx: Context): Boolean

    private val native = Engine { ctx ->
        System.loadLibrary("cloud_c3_webserver_lib")
        nativeHostStart(ctx)
    }

    @Volatile var engine: Engine = native
    /** Where the engine runs: off the binder's main-thread callback (loading the library and binding take time). Tests run it inline. */
    @Volatile var exec: (Runnable) -> Unit = { Thread(it, "c3-hosted").start() }

    /** The SuperApp's binding is here (this process). */
    @Volatile var hosted = false
        private set
    /** The servers were started for the hosting (Server was ON when it arrived). */
    @Volatile var started = false
        private set
    /** When they were started (the card's Uptime), 0 before. */
    @Volatile var startedAt = 0L
        private set

    /** WebserverApp.onCreate: this app's answer to the SuperApp's binding (FleetHost calls these from the HostService). */
    fun install() {
        FleetHost.onHosted = { c, k -> onHosted(c, k) }
        FleetHost.onReleased = { c, k -> onReleased(c, k) }
    }

    /** The binding arrived. True when the servers were asked to come up; false for another key or with Server OFF. Never throws. */
    fun onHosted(ctx: Context, key: String): Boolean {
        if (key != KEY) return false
        hosted = true
        // #2125 effective only with Server ON AND Keep alive ON; otherwise nothing starts and the SuperApp is told to let the binding go
        if (!runCatching { PowerState.serviceAllowed(ctx) }.getOrDefault(false)) {
            Log.i(TAG, "hosted by the SuperApp; Server or Keep alive is OFF: nothing started, binding released")
            runCatching { FleetHost.release(ctx, KEY) }
            return false
        }
        if (startedAt == 0L) startedAt = System.currentTimeMillis()
        started = true
        val app = ctx.applicationContext ?: ctx
        startPublisher(app)   // #2156 the one Webserver card, published to the hub from here (no foreground service, no notification of this app)
        exec(Runnable {
            runCatching { engine.start(app) }
                .onSuccess { Log.i(TAG, "hosted by the SuperApp: servers " + (if (it) "up" else "not reporting up")) }
                .onFailure { Log.w(TAG, "hosted start failed: ${it.javaClass.simpleName}") }
        })
        return true
    }

    /** The binding went. The servers stay while this process lives; the card stops saying hosted. */
    fun onReleased(ctx: Context, key: String) {
        if (key != KEY) return
        hosted = false
        started = false
    }

    /** The five status words of the newest read (the publisher's cadence and the door's card both set it). */
    @Volatile private var lastWords: Map<String, String> = emptyMap()
    @Volatile private var publisher: Thread? = null
    /** #2156 the buttons of the card under Cloud SuperApp: Stop (the door's `act` and the published card's PendingIntent) and Open. */
    private val ACTIONS = listOf(BackgroundStatus.Action("stop", "stop", "Stop"), BackgroundStatus.Action("open", "open", "Open"))
    fun statusCardActions(): List<String> = ACTIONS.map { it.id }
    const val ACTION_STOP = "com.diegonmarcos.cloudwebserver.HOSTED_STOP"

    /**
     * #2156 the card under Cloud SuperApp is published from here while the SuperApp hosts this process: one probe round (CardProbe, five
     * real probes with their own timeouts), one [BackgroundApps.publish] to the hub, then a wait on [CardProbe.nextDelayMs]. It ends when the
     * binding goes, and retracts the card (also when Server is OFF: the card is the running server's).
     */
    @Synchronized
    private fun startPublisher(ctx: Context) {
        if (publisher?.isAlive == true) return
        publisher = Thread({
            var round = 0
            while (hosted) {
                runCatching { publishOnce(ctx) }
                runCatching { Thread.sleep(CardProbe.nextDelayMs(round++, CardProbe.allUp(lastWords))) }
            }
            runCatching { BackgroundApps.retract(ctx, KeepAliveService.NOTIFICATION_ID) }
        }, "c3-hosted-card").apply { isDaemon = true; start() }
    }

    /** One probe round and one publish (or a retract while Server is OFF). Blocking: off the main thread. */
    fun publishOnce(ctx: Context) {
        val st = statusCard(ctx, System.currentTimeMillis()) ?: return
        if (!st.running) { BackgroundApps.retract(ctx, st.id); return }
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, HostActionReceiver::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        BackgroundApps.publish(ctx, BackgroundApps.Card(ctx.packageName, st.id, BackgroundCards.WEBSERVER, st.app, st.title, st.fields.map { BackgroundApps.Field(it.key, it.value) },
            listOf(BackgroundApps.Button(BackgroundCards.STOP, "Stop", stop), BackgroundApps.Button(BackgroundCards.OPEN, "Open", open)), open))
    }

    /** The Stop action (the card's button, or the door's `act`): Server OFF through the app's own admin route, then the binding is let go. Blocking. */
    fun stop(ctx: Context) {
        runCatching { kotlinx.coroutines.runBlocking { Api.post(Api.POWER, com.diegonmarcos.cloudwebserver.json.JSONObject().put("server", false)) } }
        runCatching { FleetHost.release(ctx, KEY) }
        runCatching { BackgroundApps.retract(ctx, KeepAliveService.NOTIFICATION_ID) }
    }

    /**
     * The card for the SuperApp's Notify page while hosted (null when not hosted: the keep-alive service's own card answers). Pure:
     * [serverOn] the live Server switch, [up] the app port answers, [ports] / [mesh] the status lines, [clients] connected clients.
     */
    fun card(pkg: String, now: Long, hosted: Boolean, serverOn: Boolean, up: Boolean, ports: String, mesh: String, clients: Int?,
             startedAt: Long, services: Map<String, String> = emptyMap()): BackgroundStatus.Card? {
        if (!hosted) return null
        val running = serverOn
        val since = if (startedAt > 0) java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(startedAt)) else ""
        val fields = if (!running) BackgroundApps.freeFields(listOf("Hosted by Cloud SuperApp", "Server or Keep alive is OFF: nothing served")) +
            listOf(BackgroundApps.Field(BackgroundCards.Webserver.STATUS, BackgroundCards.statusDots(BackgroundCards.Webserver.SERVICES.associateWith { services[it] ?: "down: stopped (parent off)" })))
        else BackgroundCards.webserverFields(up, "http://127.0.0.1:$PORT_APP", ports, mesh, clients, if (startedAt > 0) now - startedAt else 0L, since, services) +
            BackgroundApps.freeFields(listOf("Hosted by Cloud SuperApp (Keep alive OFF: no keep-alive service)"))
        return BackgroundStatus.Card(
            app = "Cloud C3 WebServer", pkg = pkg, id = KeepAliveService.NOTIFICATION_ID, running = running,
            state = when { !running -> "stopped"; up -> "serving"; else -> "starting" }, title = "Cloud C3 WebServer",
            fields = fields.map { BackgroundStatus.Field(it.key, it.value) },
            actions = ACTIONS,
            generated = now,
        )
    }

    /** [card] from the live facts (the fleet door's thread, off the main thread: probes loopback ports). */
    fun statusCard(ctx: Context, now: Long): BackgroundStatus.Card? {
        if (!hosted) return null
        val ks = com.diegonmarcos.superapp.core.KeepAliveStatus
        val ports = linkedMapOf(PORT_APP to ks.portUp(PORT_APP), PORT_NIX_SSHD to ks.portUp(PORT_NIX_SSHD))
        return card(ctx.packageName, now, hosted, runCatching { PowerState.serviceAllowed(ctx) }.getOrDefault(false), ports[PORT_APP] == true,
            ks.portsLine("Ports", ports), ks.meshLine(ks.meshUp()),
            BackgroundCards.clientsOn(PORT_APP, listOf("/proc/net/tcp", "/proc/net/tcp6").map { runCatching { java.io.File(it).readText() }.getOrNull() }),
            startedAt, ServiceStatus.read(ctx).also { lastWords = it })
    }
}
