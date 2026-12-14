package com.diegonmarcos.superapp.shellbroker

import android.content.Context
import com.diegonmarcos.superapp.adbdebug.ChannelAutoArm
import com.diegonmarcos.superapp.adbdebug.EmbeddedAdbChannel
import com.diegonmarcos.superapp.adbdebug.ShellChannels
import com.diegonmarcos.superapp.fleetdata.FleetData
import com.diegonmarcos.superapp.shellclient.ShellResult
import com.diegonmarcos.superapp.shellclient.ShellStatus
import com.diegonmarcos.superapp.shellclient.ShellWire
import java.io.File

/**
 * #1510 The SuperApp's one shell broker: [BrokerCore] over the embedded ADB / Shizuku ladder ([ShellChannels]) of
 * libs:shizuku-adb-debug-tools, with the allowlist served as fleet/shell-allowlist and an audit file in the app's files dir.
 * Entry points: [ShellBrokerProvider] and [ShellBrokerService] (other apps), and [exec] for the SuperApp's own features.
 */
object ShellBroker {
    const val SELF = "owner"
    /** #1566 the allowlist is a fleet-private served dataset (Cloud Account's private route), never an APK asset. */
    const val DATASET = "fleet/shell-allowlist"
    private const val SPOOL_DIR = "shell-stdin"
    private const val AUDIT_FILE = "shell-broker-audit.jsonl"
    private const val AUDIT_MAX_BYTES = 64 * 1024L
    private const val INTERNAL_TIMEOUT_MS = 60_000L
    private const val INTERNAL_MAX_BYTES = 8 * 1024 * 1024

    @Volatile private var core: BrokerCore? = null
    private val gate = ArmGate()

    @Volatile private var parsed: Pair<String, Allowlist>? = null

    /** #1566 DENY-ALL while the dataset is not served (nothing synced, provider absent, refused or unparseable copy with no earlier good one): never allow-all. */
    fun current(app: Context): Allowlist {
        val raw = runCatching { FleetData.get(app, DATASET) { it } }.getOrNull() ?: return DENY_ALL
        parsed?.let { if (it.first == raw) return it.second }
        val list = runCatching { Allowlist.parse(raw) }.getOrNull() ?: return parsed?.second ?: DENY_ALL
        parsed = raw to list
        return list
    }

    /** The served declaration text (callers + the terminal block) or null while not served; the ADB terminal parses its palette from it. */
    fun declaration(ctx: Context): String? = runCatching { FleetData.get(ctx.applicationContext, DATASET) { it } }.getOrNull()

    val DENY_ALL: Allowlist = Allowlist(emptyMap())

    private fun core(ctx: Context): BrokerCore = core ?: synchronized(this) {
        core ?: build(ctx.applicationContext).also { core = it }
    }

    private fun build(app: Context): BrokerCore {
        val list = { current(app) }
        val file = File(app.filesDir, AUDIT_FILE)
        val audit = AuditLog(sink = AuditLog.Sink { line ->
            if (file.length() > AUDIT_MAX_BYTES) file.writeText("")   // bounded: the ring in memory is the recent view
            file.appendText(line + "\n")
        })
        val channel = object : BrokerChannel {
            override fun name(): String = ShellChannels.active(app)?.name() ?: "none"
            override fun ready(): Boolean = ShellChannels.active(app) != null
            override fun whyDown(): String = runCatching {
                val f = com.diegonmarcos.superapp.adbdebug.ChannelReader.read(app)
                when {
                    f.wirelessDebug == false -> "wireless debugging is off"
                    !f.adbPaired -> "channel not paired (pair it on the ADB Shell page)"
                    else -> "connection refused: paired, but not connected"
                }
            }.getOrDefault("no privileged channel is armed")
            // #1550 the adb transport, read apart from the ladder: the local server and Shizuku outlive Wireless debugging.
            override fun adbFacts(): AdbFacts {
                fun global(k: String): Boolean? = runCatching { android.provider.Settings.Global.getInt(app.contentResolver, k) == 1 }.getOrNull()
                val emb = com.diegonmarcos.superapp.adbdebug.EmbeddedAdbChannel
                return AdbFacts(global("adb_enabled"), global("adb_wifi_enabled"), emb.everPaired(app),
                    runCatching { emb.isReady(app) }.getOrDefault(false), runCatching { emb.endpoint(app) }.getOrNull())
            }
            override fun sessionOptionalVia(): String? =
                if (runCatching { com.diegonmarcos.superapp.adbdebug.ChannelModePrefs.ownsServer() && com.diegonmarcos.superapp.adbdebug.ChannelModePrefs.current(app) == com.diegonmarcos.superapp.adbdebug.ChannelMode.LOCAL_SERVER }.getOrDefault(false))
                    com.diegonmarcos.superapp.adbdebug.ChannelSelector.LOCAL else null
            override fun adbRun(cmd: String): String? {
                val emb = com.diegonmarcos.superapp.adbdebug.EmbeddedAdbChannel
                return if (runCatching { emb.isReady(app) }.getOrDefault(false)) emb.exec(app, cmd) else null
            }
            override fun run(cmd: String, stdin: File?): String? {
                val ch = ShellChannels.active(app) ?: return null
                return if (stdin != null) ch.execWithStdin(app, cmd, stdin) else ch.exec(app, cmd)
            }
        }
        // One arm attempt per call at most, and only when the SuperApp's own switch allows it (ChannelAutoArm), gated by RetryBackoff.
        val arm = {
            val now = System.currentTimeMillis()
            if (!ChannelAutoArm.enabled(app) || !gate.mayTry(now)) false
            else EmbeddedAdbChannel.autoArm(app).first.also { ok -> if (ok) gate.succeeded() else gate.failed(now) }
        }
        return BrokerCore(list, channel, audit, tryArm = arm).also { c -> c.onChange = { onStatusChange?.invoke(it) } }
    }

    /** For the SuperApp's own features and the provider: [caller] is the resolved package. Blocking. */
    fun exec(ctx: Context, caller: String, cmd: String, timeoutMs: Long = ShellWire.DEFAULT_TIMEOUT_MS,
             maxBytes: Int = ShellWire.EXEC_MAX_BYTES, stdin: File? = null): ShellResult =
        core(ctx).also { it.reapIfIdle() }.exec(caller, cmd, timeoutMs, maxBytes, stdin)

    /** #1682 The output door ([BrokerCore.execOut]): the caller's own cap; the provider writes the stdout to the client's pipe. */
    fun execOut(ctx: Context, caller: String, cmd: String, timeoutMs: Long = ShellWire.DEFAULT_TIMEOUT_MS): ShellResult =
        core(ctx).also { it.reapIfIdle() }.execOut(caller, cmd, timeoutMs)

    fun mayAudit(ctx: Context, caller: String): Boolean = core(ctx).mayAudit(caller)
    fun mayKeeper(ctx: Context, caller: String): Boolean = core(ctx).mayKeeper(caller)

    /** #1682 the owner's keep-alive switch as the provider's keeper_get / keeper_set reach it: [set] null = read; returns the switch now. Installed by the owner side. */
    @Volatile var keeperHook: ((Context, Boolean?) -> Boolean)? = null

    /** #2118 the keep-alive's real state beside the switch (JSON object: parent_on, parent, effective, running, last_rearm_at,
     *  last_rearm_by), merged into the keeper_get / keeper_set reply; `keeper` stays the switch position for older clients. */
    @Volatile var keeperDetail: ((Context) -> String)? = null

    /** #1512 The stdin door ([BrokerCore.execStdin]): [input] is the client's descriptor, read for at most [size] bytes into the cache spool. */
    fun execStdin(ctx: Context, caller: String, cmd: String, input: java.io.InputStream, size: Long,
                  timeoutMs: Long = ShellWire.STDIN_DEFAULT_TIMEOUT_MS): ShellResult =
        core(ctx).also { it.reapIfIdle() }.execStdin(caller, cmd, input, size, timeoutMs, File(ctx.cacheDir, SPOOL_DIR))

    /**
     * The SuperApp's own features (X-Ray, Background policy, Super Saving): the command's output under the SuperApp's entry, or null
     * when it was refused, timed out or no channel is armed (the shape the old direct channel call had). Long budget: a batterystats dump.
     */
    fun execText(ctx: Context, cmd: String): String? =
        (exec(ctx, SELF, cmd, INTERNAL_TIMEOUT_MS, INTERNAL_MAX_BYTES) as? ShellResult.Ok)?.stdout

    /** An unenforced legacy caller (fleet IPC `adb/exec`): audited under the caller "legacy-ipc" until it moves to the client. */
    fun recordLegacy(ctx: Context, cmd: String, ok: Boolean, ms: Long, source: String) =
        core(ctx).note("legacy-ipc", cmd, if (ok) "legacy" else "legacy-fail", if (ok) 0 else -1, ms, source)

    /** The broker's change callback: called when a live check flips the verdict (up <-> down). Set by the home status strip. */
    @Volatile var onStatusChange: ((ShellStatus) -> Unit)? = null

    fun status(ctx: Context): ShellStatus = core(ctx).status()

    /** #1550 A Wireless debugging / adb setting changed (or the page resumed): the next [status] re-checks instead of the cache. */
    fun invalidate(ctx: Context) = core(ctx).invalidate()

    fun auditEntries(ctx: Context): List<AuditLog.Entry> = core(ctx).auditEntries()

    fun callerSummaries(ctx: Context): List<Pair<String, String>> = core(ctx).callerSummaries()

    /** Called by the service when it is unbound: drop the workers if idle. */
    fun reapIfIdle() { core?.reapIfIdle() }
}
