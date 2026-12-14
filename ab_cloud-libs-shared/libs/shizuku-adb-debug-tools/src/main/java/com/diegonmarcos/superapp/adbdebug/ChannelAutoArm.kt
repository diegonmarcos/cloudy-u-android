package com.diegonmarcos.superapp.adbdebug

import android.content.Context
import org.json.JSONObject

/**
 * The "keep the channel armed" switch: may this app connect the embedded adb client (and re-arm Wireless
 * debugging) by itself, at start, at boot or when a privileged tool finds no channel? The default is
 * DATA: build.json::privileged_channel.default_on of the consuming app (SuperApp false, Cloud Store true),
 * baked into BuildConfig.CHANNEL_NEEDS_B64. The user's explicit choice (stored) wins over it.
 *
 * Every implicit caller goes through [EmbeddedAdbChannel.autoArm], which asks here; only a tap on the ADB
 * Shell page (connect / pair / reconnect) calls [EmbeddedAdbChannel.autoConnect] directly.
 */
object ChannelAutoArm {
    private const val PREFS = "adb_shell"
    private const val KEY = "auto_arm"

    /** Said by every gated caller when the switch is off. */
    const val OFF_MSG = "auto-arm is off (enable it in the app's settings)"

    /** #2118 the explicit-choice marker: written only by [set] (a person flipping the switch), read by the upgrade migration. */
    private const val KEY_EXPLICIT_AT = "auto_arm_explicit_at"
    private const val KEY_MIGRATED = "auto_arm_migrated_2118"

    /**
     * #2118 the PARENT service of every keeper (Cloud C3 Webserver: its Server switch). Null = this host has no parent switch (on).
     * The effective gate is parent ON AND Keep alive ON: with the parent OFF nothing under it runs, whatever Keep alive says.
     */
    @Volatile var parentSwitch: ((Context) -> Boolean)? = null

    /** What the UI says while the parent is off ("Server is off"). */
    @Volatile var parentName: String = "Server"

    /**
     * #2118 the keeper lifecycle the switch drives: ON starts every keeper (service, callbacks, jobs), OFF stops and unregisters all of
     * them at once. libs:adb-shell-core installs WirelessDebugKeeper.sync here; without it [apply] brings [WdKeeper] in line itself.
     */
    @Volatile var lifecycle: ((Context) -> Unit)? = null

    /** Pure: the one effective answer every keeper asks. */
    fun effective(parentOn: Boolean, keepAliveOn: Boolean): Boolean = parentOn && keepAliveOn

    /** Pure: why the switch has no effect right now, or "" when it does. */
    fun disabledReason(parentOn: Boolean, parentName: String = "Server"): String = if (parentOn) "" else "$parentName is off"

    /**
     * #2118 Pure: the upgrade migration. Every armed store left by an older build (this gate's own auto_arm, WirelessDebugKeeper's
     * wd_keepalive/enabled, WdKeeper's wd_keeper/armed) goes OFF, unless the owner flipped this switch ON explicitly ([set] stamps
     * [KEY_EXPLICIT_AT]). Null = already migrated, nothing to do.
     */
    fun migrated(alreadyDone: Boolean, explicitAt: Long, storedOn: Boolean?): Boolean? =
        if (alreadyDone) null else explicitAt > 0L && storedOn == true

    /**
     * A host that already keeps the choice elsewhere (SuperApp: Configs > Keep Wireless debugging on) plugs
     * it in here from Application.onCreate, so there is ONE switch; null = this module's own stored choice.
     */
    @Volatile var hostSwitch: ((Context) -> Boolean)? = null

    /**
     * #1833 the write side of [hostSwitch]: with a host switch installed, [set] writes THAT switch, so the owner's own page (the
     * webserver's ADB keep-alive) and the fleet clients' keeper_set (SuperApp: Keep Wireless debugging on) flip one stored choice.
     * Before, the webserver as ADB owner had no host switch: its ChannelAutoArm defaulted ON (no privileged_channel block) while the
     * keep-alive clients saw and flipped was WirelessDebugKeeper's (OFF), so every implicit trigger ran the chain to the pairing prompt.
     */
    @Volatile var hostSet: ((Context, Boolean) -> Unit)? = null

    /** Pure: the host switch when it answers, else the stored choice, else the declared default. */
    fun resolveWithHost(host: Boolean?, stored: Boolean?, json: String?): Boolean = host ?: resolve(stored, json)

    /** Pure: the declared default of a `privileged_channel` block. #2118 default OFF: a block without it (or no block) never arms. */
    fun declaredDefault(json: String?): Boolean =
        if (json.isNullOrBlank()) false
        else runCatching { JSONObject(json).optBoolean("default_on", false) }.getOrDefault(false)

    /** Pure: the stored choice, else the declared default. */
    fun resolve(stored: Boolean?, json: String?): Boolean = stored ?: declaredDefault(json)

    /** This build's declared default (BuildConfig.CHANNEL_NEEDS_B64). */
    fun defaultOn(): Boolean = declaredDefault(DeclaredNeeds.decode(BuildConfig.CHANNEL_NEEDS_B64))

    /** #2118 the parent service: on when this host declares none; a parent that cannot be read counts as off. */
    fun parentOn(ctx: Context): Boolean = parentSwitch?.let { h -> runCatching { h(ctx) }.getOrDefault(false) } ?: true

    /** The Keep alive switch's own position (the ONE store; no keeper keeps another). Not the gate: see [enabled]. */
    fun keepAlive(ctx: Context): Boolean {
        migrate(ctx)
        val host = hostSwitch?.let { h -> runCatching { h(ctx) }.getOrNull() }
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return runCatching { resolveWithHost(host, if (p.contains(KEY)) p.getBoolean(KEY, false) else null,
            DeclaredNeeds.decode(BuildConfig.CHANNEL_NEEDS_B64)) }.getOrDefault(host ?: defaultOn())
    }

    /** THE gate of every implicit ADB action and every keeper: parent service ON AND Keep alive ON. */
    fun enabled(ctx: Context): Boolean = effective(parentOn(ctx), keepAlive(ctx))

    @Volatile private var migratedHere = false

    /** #2118 once per install, before the first read: see [migrated]. Deletes the other keepers' own armed prefs. */
    fun migrate(ctx: Context) {
        if (migratedHere) return
        runCatching {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val to = migrated(p.getBoolean(KEY_MIGRATED, false), p.getLong(KEY_EXPLICIT_AT, 0L), if (p.contains(KEY)) p.getBoolean(KEY, false) else null)
            if (to != null) {
                p.edit().putBoolean(KEY, to).putBoolean(KEY_MIGRATED, true).commit()
                ctx.getSharedPreferences("wd_keepalive", Context.MODE_PRIVATE).edit().remove("enabled").commit()
                ctx.getSharedPreferences("wd_keeper", Context.MODE_PRIVATE).edit().remove("armed").commit()
                android.util.Log.i("ChannelAutoArm", "#2118 migrated the stale armed prefs: keep-alive " + (if (to) "ON (explicit)" else "OFF"))
            }
            migratedHere = true
        }
    }

    /** #2118 bring every keeper in line with the gate now (the switch, the parent switch, boot, package replaced). */
    fun apply(ctx: Context) {
        val app = ctx.applicationContext
        lifecycle?.let { l -> runCatching { l(app) }; return }
        runCatching { WdKeeper.start(app) }
    }

    /**
     * #2081 write THIS module's own stored choice, whatever host is plugged in. The owner mirrors its keep-alive here on every write
     * and at process start, so a process that runs before (or without) the host wiring — a broker call from another app, a WorkManager
     * tick, the keeper service, boot — reads the same OFF instead of a legacy ON left from before #1833.
     */
    fun storeOwn(ctx: Context, on: Boolean) {
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).commit() }
    }

    /** The owner flipped Keep alive: the one store, the explicit-choice stamp, then every keeper follows ([apply]). */
    fun set(ctx: Context, on: Boolean) {
        migrate(ctx)
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on)
            .putLong(KEY_EXPLICIT_AT, System.currentTimeMillis()).commit() }
        hostSet?.let { h -> runCatching { h(ctx, on) } }
        apply(ctx)
    }
}
