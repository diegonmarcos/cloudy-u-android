package com.diegonmarcos.cloudaccount

import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract
import com.diegonmarcos.superapp.fleetendpoints.FleetEndpointsContract
import com.diegonmarcos.superapp.settings.AccountVault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * #2092/#2103 the push wake's topic reaches Cloud SI from Cloud Account (App credentials, filed from the vault's sealed delivery bundle),
 * never typed: seed v28 grants exactly `cred.ntfy.wake_topic` to Cloud SI and to no other package, once, revocably; the fleet catalogue
 * declares the ntfy service mesh first with its c3-pvt public route.
 */
@RunWith(RobolectricTestRunner::class)
class WakeTopicDefaultGrantTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val si = AppCredentialsContract.PKG_SUPERINTEL

    @Test fun `seed v28 grants Cloud SI the wake topic and nothing else`() {
        assertTrue(AccountVault.SEED_VERSION >= 28)
        assertEquals(mapOf(si to listOf("cred.ntfy.wake_topic")), AccountVault.DEFAULT_GRANTS_BY_VERSION.getValue(28))
        val e = AppCredentialsContract.entry("ntfy.wake_topic")!!
        assertTrue("a secret: hidden on the page", e.secret)
        assertEquals(listOf(si), e.packages)
        assertEquals("cred.ntfy.wake_topic", AppCredentialsContract.grant("ntfy.wake_topic"))
    }

    @Test fun `an install at v27 gets the grant once and a revoke sticks`() {
        val v = AccountVault(ctx)
        v.prefs.putText("grants_seeded", "27")
        v.seedDefaults()
        assertTrue(v.grants.allow(si, "cred.ntfy.wake_topic"))
        assertFalse("no other package", v.grants.allow("com.diegonmarcos.superapp", "cred.ntfy.wake_topic"))
        v.grants.revoke(si, "cred.ntfy.wake_topic"); v.seedDefaults()
        assertFalse("revoked stays revoked", v.grants.allow(si, "cred.ntfy.wake_topic"))
    }

    @Test fun `the catalogue declares ntfy mesh first with the c3-pvt public route`() {
        val txt = java.io.File("../build.json").takeIf { it.exists() } ?: java.io.File("build.json")
        val decl = org.json.JSONObject(txt.readText()).getJSONObject("fleet_endpoints").toString()
        val n = FleetEndpointsContract.parseDecl(decl).single { it.id == "ntfy" }
        assertEquals("ntfy.mesh.diegonmarcos.com", n.meshDns)
        assertEquals(FleetEndpointsContract.POLICY_MESH_FIRST, n.policy)
        assertTrue(n.hasPublic)
    }
}
