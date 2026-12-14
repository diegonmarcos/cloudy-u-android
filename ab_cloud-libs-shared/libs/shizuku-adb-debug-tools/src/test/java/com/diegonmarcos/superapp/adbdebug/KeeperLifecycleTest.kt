package com.diegonmarcos.superapp.adbdebug

import com.diegonmarcos.superapp.adbdebug.KeeperLifecycle.Step
import com.diegonmarcos.superapp.adbdebug.WdKeeperCore.Action
import com.diegonmarcos.superapp.adbdebug.WdKeeperCore.Facts
import com.diegonmarcos.superapp.shellclient.AdbWifiWrite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2118 the lifecycle every ADB keeper follows under the ONE gate (parent service ON AND Keep alive ON), and one test per path that can
 * write adb_wifi_enabled=1: a network change (or boot, or a tick) with the gate off writes nothing.
 */
class KeeperLifecycleTest {
    /** Everything else in place for a re-arm: setting off, permission held, on Wi-Fi, leader, host may run in the background. */
    private val rearmable = Facts(armed = true, canWrite = true, settingOn = false, wifiConnected = true, leader = true)

    // ── the state machine ──────────────────────────────────────────────────────────────────────────────────────

    @Test fun `Keep alive OFF - no keeper runs`() {
        assertEquals(Step.STAY_STOPPED, KeeperLifecycle.step(running = false, parentOn = true, keepAliveOn = false))
    }

    @Test fun `Keep alive ON under a parent ON - the keeper starts and keeps running`() {
        assertEquals(Step.START, KeeperLifecycle.step(false, true, true))
        assertEquals(Step.STAY_RUNNING, KeeperLifecycle.step(true, true, true))
    }

    @Test fun `turning Keep alive OFF stops everything`() {
        assertEquals(Step.STOP, KeeperLifecycle.step(running = true, parentOn = true, keepAliveOn = false))
    }

    @Test fun `parent OFF plus Keep alive ON - nothing runs, and turning the parent OFF stops a running keeper`() {
        assertEquals(Step.STAY_STOPPED, KeeperLifecycle.step(false, parentOn = false, keepAliveOn = true))
        assertEquals(Step.STOP, KeeperLifecycle.step(true, parentOn = false, keepAliveOn = true))
        assertFalse(ChannelAutoArm.effective(parentOn = false, keepAliveOn = true))
        assertEquals("Server is off", ChannelAutoArm.disabledReason(false))
        assertEquals("", ChannelAutoArm.disabledReason(true))
    }

    // ── per path: a network change with the gate off produces no write ──────────────────────────────────────────

    /** WdKeeper (#1467): the Wi-Fi onAvailable callback -> evaluate -> HostShell.keepWirelessDebuggingOn. */
    @Test fun `WdKeeper - a new Wi-Fi network with Keep alive OFF writes nothing`() {
        val a = KeeperLifecycle.onNetworkChange(parentOn = true, keepAliveOn = false, facts = rearmable)
        assertEquals(Action.DISARMED, a)
        assertFalse(KeeperLifecycle.writes(a))
    }

    @Test fun `WdKeeper - a new Wi-Fi network with the parent OFF writes nothing whatever Keep alive says`() {
        assertFalse(KeeperLifecycle.writes(KeeperLifecycle.onNetworkChange(parentOn = false, keepAliveOn = true, facts = rearmable)))
    }

    @Test fun `WdKeeper - with the gate ON the same network change re-arms (the owner's explicit choice still works)`() {
        assertTrue(KeeperLifecycle.writes(KeeperLifecycle.onNetworkChange(true, true, rearmable)))
    }

    /** HostShell.keepWirelessDebuggingOn, PrivilegedPlaneWorker, WirelessDebugKeeper and the implicit connect run all write through
     *  AdbWifiWrite with Why.KEEPER and the gate as gateOn. */
    @Test fun `HostShell, PrivilegedPlaneWorker, implicit connect run - a keeper write with the gate off is refused`() {
        for ((parent, keep) in listOf(true to false, false to true, false to false)) {
            val gate = ChannelAutoArm.effective(parent, keep)
            assertFalse(AdbWifiWrite.allowed(true, AdbWifiWrite.Why.KEEPER, gate))
            assertNull(AdbWifiWrite.command(true, AdbWifiWrite.Why.KEEPER, gate))
        }
    }

    /** LocalServerAutoStart (#1709): app start, boot, a command, Wireless debugging coming on: none runs the chain with the gate off. */
    @Test fun `LocalServerAutoStart - no implicit trigger runs with the gate off`() {
        for (r in listOf("app-start", "boot", "command", "wireless-debugging-on")) assertFalse(r, LocalServerAutoStart.mayRun(r, keepAliveOn = false))
        assertTrue(LocalServerAutoStart.mayRun("button", keepAliveOn = false))
    }

    // ── the upgrade migration ─────────────────────────────────────────────────────────────────────────────────────

    @Test fun `upgrade - a stale armed pref goes OFF`() {
        assertEquals(false, ChannelAutoArm.migrated(alreadyDone = false, explicitAt = 0L, storedOn = true))
        assertEquals(false, ChannelAutoArm.migrated(false, 0L, null))
    }

    @Test fun `upgrade - an explicit ON set after the fix survives, and a migrated install is left alone`() {
        assertEquals(true, ChannelAutoArm.migrated(false, explicitAt = 1_765_000_000_000L, storedOn = true))
        assertEquals(false, ChannelAutoArm.migrated(false, explicitAt = 1_765_000_000_000L, storedOn = false))
        assertNull(ChannelAutoArm.migrated(alreadyDone = true, explicitAt = 0L, storedOn = true))
    }

    @Test fun `default OFF - an app that declares nothing never arms`() {
        assertFalse(ChannelAutoArm.declaredDefault(null))
        assertFalse(ChannelAutoArm.declaredDefault("{}"))
    }
}
