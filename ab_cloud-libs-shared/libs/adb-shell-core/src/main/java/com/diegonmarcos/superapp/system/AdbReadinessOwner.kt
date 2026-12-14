package com.diegonmarcos.superapp.system

import com.diegonmarcos.superapp.adbdebug.ShellChannels
import com.diegonmarcos.superapp.shellbroker.ShellBroker

/**
 * #1682 P3 step 5: the OWNER half of [AdbReadiness]. The readiness object itself is client-safe (libs:adb-readiness, over
 * ShellClient.status); the process that owns the ADB channel adds the two things only it can do: take the broker's in-process
 * change callback so a flip is pushed to [AdbReadiness.state] / its listeners, and answer [AdbReadiness.usableNow] from the live
 * channel lookup (a pure read). The owner's Application calls [install] once at process start.
 */
object AdbReadinessOwner {
    @Synchronized fun install() {
        wireKeepAlive()
        AdbReadiness.ownerInstall = { ShellBroker.onStatusChange = { st -> AdbReadiness.publish(st) } }
        AdbReadiness.ownerUsableNow = { ctx -> ShellChannels.active(ctx) != null }
        // the owner's keep-alive switch for fleet clients (the broker provider's keeper_get / keeper_set; allowlist entry flag `keeper`)
        ShellBroker.keeperHook = { ctx, set ->
            if (set != null) WirelessDebugKeeper.Prefs.setEnabled(ctx, set)
            WirelessDebugKeeper.Prefs.enabled(ctx)
        }
        ShellBroker.keeperDetail = { ctx -> keeperDetailJson(ctx) }
        AdbReadiness.install()
    }

    /**
     * #1833 ONE ADB keep-alive switch in the owner process, whichever app is the owner: the lib's implicit-trigger gate
     * (ChannelAutoArm: app start, boot, a command finding the channel down, Wireless debugging coming on, the broker's re-arm) reads
     * and writes [WirelessDebugKeeper.Prefs], the switch the broker's keeper_get / keeper_set serve to the fleet clients (SuperApp
     * Configs > Keep Wireless debugging on). The SuperApp did this in its own owner facade; the webserver owner did not, so its gate
     * followed an undeclared default (ON) while every client showed the keeper OFF, and the pairing notification kept coming.
     */
    /**
     * #2081 process start of the owner (its Application, before any receiver, service, worker or provider call runs): [install], then
     * copy the keep-alive's current value over the gate's legacy store, so the two can never disagree in any process of the owner.
     */
    @Synchronized fun installAtProcessStart(ctx: android.content.Context) {
        install()
        // #2118 the stale armed prefs go OFF once (ChannelAutoArm.migrate), then every keeper follows the ONE gate in this process.
        runCatching { com.diegonmarcos.superapp.adbdebug.ChannelAutoArm.migrate(ctx) }
        runCatching { com.diegonmarcos.superapp.adbdebug.ChannelAutoArm.apply(ctx) }
    }

    /**
     * #2118 ONE store: ChannelAutoArm's own. No host switch / host set any more (WirelessDebugKeeper.Prefs reads and writes that store),
     * and the gate drives the keeper lifecycle: every flip (owner page, keeper_set from a client, the parent switch) runs sync().
     */
    /** #2118 the toggle's real state for every app's Configs row: parent, effective gate, keepers running, last re-arm and who. */
    fun keeperDetailJson(ctx: android.content.Context): String {
        val arm = com.diegonmarcos.superapp.adbdebug.ChannelAutoArm
        val last = runCatching { com.diegonmarcos.superapp.adbdebug.WdKeeper.audit(ctx).lastRearm() }.getOrNull()
        return org.json.JSONObject()
            .put("parent_on", arm.parentOn(ctx)).put("parent", arm.parentName)
            .put("effective", arm.enabled(ctx))
            .put("disabled_reason", arm.disabledReason(arm.parentOn(ctx), arm.parentName))
            .put("running", WirelessDebugKeeper.running() || com.diegonmarcos.superapp.adbdebug.WdKeeper.running())
            .put("last_rearm_at", last?.at ?: 0L).put("last_rearm_by", last?.by ?: "")
            .toString()
    }

    fun wireKeepAlive() {
        com.diegonmarcos.superapp.adbdebug.ChannelAutoArm.hostSwitch = null
        com.diegonmarcos.superapp.adbdebug.ChannelAutoArm.hostSet = null
        com.diegonmarcos.superapp.adbdebug.ChannelAutoArm.lifecycle = { c -> WirelessDebugKeeper.sync(c, WirelessDebugKeepAlive.Trigger.SWITCHED_ON) }
    }
}
