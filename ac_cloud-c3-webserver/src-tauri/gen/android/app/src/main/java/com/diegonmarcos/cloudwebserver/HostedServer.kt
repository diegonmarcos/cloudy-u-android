package com.diegonmarcos.cloudwebserver

import android.content.Context
import android.util.Log
import com.diegonmarcos.superapp.core.BackgroundApps
import com.diegonmarcos.superapp.core.BackgroundCards
import com.diegonmarcos.superapp.core.FleetHost
import com.diegonmarcos.superapp.devtools.BackgroundStatus

/**
 * #2109 THE WEBSERVER HOSTED BY THE SUPERAPP. With Keep alive OFF (#2081: it also stopped the ADB Wireless debugging trust prompt) the
 * [KeepAliveService] and its boot receiver never run, so nothing brought the servers up and the phone refused the fleet's doors. The
 * SuperApp, whose process is held at foreground level, now binds this app's FleetHost HostService (libs:fleet-notify, #2101) with
 * [KEY]: the binding holds this process at the SuperApp's level, with no foreground service and no notification of this app.
 *
 *  - [onHosted]: the binding arrived. When this app's own Server switch is ON ([PowerState.serverOn], default ON when never set) the
 *    servers come up exactly as the keep-alive service brings them up (the drive, the diagnostics page, the mesh API and its routes, the
 *    embedded sshd and the supervised sshd door, whose rule counts the hosting as Keep alive: door::wanted_hosted). Server OFF: nothing.
 *  - [onReleased]: the binding went; the door stops counting the hosting.
 *  - It NEVER arms ADB: no ChannelAutoArm, no Wireless debugging, no keeper, no KeepAliveStarter. The #2081 gate and the ADB keep-alive
 *    the owner set stay as they are (HostedServerTest proves it, and that this file names none of them).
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
    private const val PORT_DOOR = 8024

    /** What brings the servers up and lets the hosting go: the Rust core in the app, a recording fake in the tests. */
    interface Engine {
        fun start(ctx: Context): Boolean
        fun release()
    }

    private external fun nativeHostStart(ctx: Context): Boolean
    private external fun nativeHostRelease()

    private val native = object : Engine {
        override fun start(ctx: Context): Boolean {
            System.loadLibrary("cloud_c3_webserver_lib")
            return nativeHostStart(ctx)
        }
        override fun release() {
            System.loadLibrary("cloud_c3_webserver_lib")
            nativeHostRelease()
        }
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
        if (!runCatching { PowerState.serverOn(ctx) }.getOrDefault(false)) {
            Log.i(TAG, "hosted by the SuperApp; Server is OFF: nothing started")
            return false
        }
        if (startedAt == 0L) startedAt = System.currentTimeMillis()
        started = true
        val app = ctx.applicationContext ?: ctx
        exec(Runnable {
            runCatching { engine.start(app) }
                .onSuccess { Log.i(TAG, "hosted by the SuperApp: servers " + (if (it) "up" else "not reporting up")) }
                .onFailure { Log.w(TAG, "hosted start failed: ${it.javaClass.simpleName}") }
        })
        return true
    }

    /** The binding went. The servers stay while this process lives; only the door's rule stops counting the hosting. */
    fun onReleased(ctx: Context, key: String) {
        if (key != KEY) return
        hosted = false
        if (!started) return
        started = false
        exec(Runnable { runCatching { engine.release() } })
    }

    /**
     * The card for the SuperApp's Notify page while hosted (null when not hosted: the keep-alive service's own card answers). Pure:
     * [serverOn] the live Server switch, [up] the app port answers, [ports] / [mesh] the status lines, [clients] connected clients.
     */
    fun card(pkg: String, now: Long, hosted: Boolean, serverOn: Boolean, up: Boolean, ports: String, mesh: String, clients: Int?,
             startedAt: Long): BackgroundStatus.Card? {
        if (!hosted) return null
        val running = serverOn
        val since = if (startedAt > 0) java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(startedAt)) else ""
        val fields = if (!running) BackgroundApps.freeFields(listOf("Hosted by Cloud SuperApp", "Server is OFF: nothing served"))
        else BackgroundCards.webserverFields(up, "http://127.0.0.1:$PORT_APP", ports, mesh, clients, if (startedAt > 0) now - startedAt else 0L, since) +
            BackgroundApps.freeFields(listOf("Hosted by Cloud SuperApp (Keep alive OFF: no keep-alive service)"))
        return BackgroundStatus.Card(
            app = "Cloud C3 WebServer", pkg = pkg, id = KeepAliveService.NOTIFICATION_ID, running = running,
            state = when { !running -> "stopped"; up -> "serving"; else -> "starting" }, title = "Cloud C3 WebServer",
            fields = fields.map { BackgroundStatus.Field(it.key, it.value) },
            actions = listOf(BackgroundStatus.Action("open", "open", "Open")),
            generated = now,
        )
    }

    /** [card] from the live facts (the fleet door's thread, off the main thread: probes loopback ports). */
    fun statusCard(ctx: Context, now: Long): BackgroundStatus.Card? {
        if (!hosted) return null
        val ks = com.diegonmarcos.superapp.core.KeepAliveStatus
        val ports = linkedMapOf(PORT_APP to ks.portUp(PORT_APP), PORT_DOOR to ks.portUp(PORT_DOOR))
        return card(ctx.packageName, now, hosted, runCatching { PowerState.serverOn(ctx) }.getOrDefault(false), ports[PORT_APP] == true,
            ks.portsLine("Ports", ports), ks.meshLine(ks.meshUp()),
            BackgroundCards.clientsOn(PORT_APP, listOf("/proc/net/tcp", "/proc/net/tcp6").map { runCatching { java.io.File(it).readText() }.getOrNull() }),
            startedAt)
    }
}
