package com.diegonmarcos.cloudme

import android.app.Application
import org.robolectric.RuntimeEnvironment
import com.diegonmarcos.cloudaccount.alerts.AlertDecl
import com.diegonmarcos.cloudaccount.alerts.AlertDrain
import com.diegonmarcos.cloudaccount.alerts.AlertTransport
import com.diegonmarcos.superapp.fleetendpoints.FleetEndpointsContract
import com.diegonmarcos.superapp.profile.FleetTokenImport
import com.diegonmarcos.superapp.profile.SyncEngine.Lane
import com.diegonmarcos.superapp.profile.SyncEngine.Row
import com.diegonmarcos.superapp.profile.SyncEngine.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2080 R3 phone side: Cloud Me's Drift and Sync now queue the closed-set owner alerts and drain the outbox. Every code Cloud Me produces is
 * in the server's closed set; each failure maps to its own code; a report lands in the persisted outbox (AlertDrain.report), and the drain URL
 * comes from the entries Cloud Account publishes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SyncAlerts2080Test {
    private fun row(lane: Lane, state: State) = Row("p/${lane.name}/${state.name}", "app", lane, state)

    @Test fun everyCodeCloudMeProducesIsInTheClosedSet() {
        val mine = listOf(SyncAlerts.BUNDLE_STALE, SyncAlerts.WRITE_BACK_NEEDED, SyncAlerts.TOKEN_MISMATCH, SyncAlerts.SYNC_FAILED, SyncAlerts.DRIVE_UNREACHABLE, SyncAlerts.VAULT_UNREADABLE)
        assertTrue(AlertDecl.declared.codes.containsAll(mine))
        assertEquals("every code of the set has a producer", AlertDecl.declared.codes, mine.toSet())
    }

    @Test fun aSecretNewerOnTheDeviceMakesTheBundleStale() {
        assertEquals(listOf(SyncAlerts.BUNDLE_STALE), SyncAlerts.rowCodes(listOf(row(Lane.SECRETS, State.NEWER_ON_DEVICE), row(Lane.CONFIGS, State.IN_SYNC))))
        // a configs value newer on the device is synced both ways by itself, a drifted secret is moved by Sync now: neither alerts on its own
        assertTrue(SyncAlerts.rowCodes(listOf(row(Lane.CONFIGS, State.NEWER_ON_DEVICE), row(Lane.SECRETS, State.DRIFTED), row(Lane.SECRETS, State.IN_SYNC))).isEmpty())
    }

    @Test fun afterSyncASecretThatDidNotMoveFailsAndARefusedWriteBackNeedsTheOwner() {
        assertEquals(listOf(SyncAlerts.SYNC_FAILED), SyncAlerts.afterSyncCodes(listOf(row(Lane.SECRETS, State.DRIFTED)), false))
        assertEquals(listOf(SyncAlerts.SYNC_FAILED), SyncAlerts.afterSyncCodes(listOf(row(Lane.SECRETS, State.MISSING)), false))
        assertEquals(listOf(SyncAlerts.WRITE_BACK_NEEDED), SyncAlerts.afterSyncCodes(listOf(row(Lane.SECRETS, State.IN_SYNC)), true))
        assertTrue(SyncAlerts.afterSyncCodes(listOf(row(Lane.SECRETS, State.IN_SYNC), row(Lane.CONFIGS, State.IN_SYNC)), false).isEmpty())
    }

    @Test fun aTokenTheStoreCannotUseIsAMismatchAndAFiledOneIsNot() {
        assertEquals(SyncAlerts.TOKEN_MISMATCH, SyncAlerts.tokenCode(FleetTokenImport.Outcome.INVALID))
        assertEquals(SyncAlerts.TOKEN_MISMATCH, SyncAlerts.tokenCode(FleetTokenImport.Outcome.REFUSED))
        for (o in listOf(FleetTokenImport.Outcome.FILED, FleetTokenImport.Outcome.REPLACED, FleetTokenImport.Outcome.UNCHANGED, FleetTokenImport.Outcome.PENDING, FleetTokenImport.Outcome.NOT_DECLARED))
            assertNull(o.name, SyncAlerts.tokenCode(o))
    }

    @Test fun aFailedReadMapsToDriveOrVault() {
        assertEquals(SyncAlerts.DRIVE_UNREACHABLE, SyncAlerts.fetchCode("✗ Cloud Drive holds no repository r: clone it in Connect > Repos"))
        assertEquals(SyncAlerts.DRIVE_UNREACHABLE, SyncAlerts.fetchCode("✗ the door refused r/f: x"))
        assertEquals(SyncAlerts.VAULT_UNREADABLE, SyncAlerts.fetchCode("✗ r/f is not a JSON document"))
        assertEquals(SyncAlerts.VAULT_UNREADABLE, SyncAlerts.fetchCode("✗ r/f has an unknown schema version 9: nothing landed"))
        assertNull(SyncAlerts.fetchCode("✓ r/f read through Cloud Drive (fleet token: filed)"))
    }

    @Test fun aReportLandsInThePersistedOutboxOnceAndAnUnknownCodeIsRefused() {
        val ctx = RuntimeEnvironment.getApplication()
        java.io.File(ctx.filesDir, AlertDrain.FILE).delete()
        assertTrue(SyncAlerts.report(ctx, SyncAlerts.DRIVE_UNREACHABLE))
        assertTrue(SyncAlerts.report(ctx, SyncAlerts.DRIVE_UNREACHABLE))
        assertFalse(SyncAlerts.report(ctx, "free_text"))
        assertEquals(listOf(SyncAlerts.DRIVE_UNREACHABLE), AlertDrain.box(ctx).pending().map { it.code })
    }

    @Test fun theDrainUrlComesFromThePublishedEntries() {
        fun e(service: String, mesh: String, pub: String) = FleetEndpointsContract.Entry(service, "api", mesh, pub, "mesh_first", "/health")
        val d = AlertDecl.declared
        assertEquals("https://c3.example/fleet/alert", AlertTransport.targetFromEntries(listOf(e("other", "http://m", "https://o"), e(d.service, "http://mesh", "https://c3.example/")), d))
        assertEquals("http://mesh/fleet/alert", AlertTransport.targetFromEntries(listOf(e(d.service, "http://mesh", "")), d))
        assertNull(AlertTransport.targetFromEntries(listOf(e("other", "http://m", "https://o")), d))
        assertNull(AlertTransport.targetFromEntries(listOf(e(d.service, "", "")), d))
    }
}
