package com.diegonmarcos.superapp.network.mesh

import com.diegonmarcos.superapp.network.WireGuardProfiles
import com.diegonmarcos.superapp.network.WireGuardProfiles.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #1996 The active profile comes from the RUNNING tunnel, not from the last tap. Robolectric: WireGuardProfiles decodes its baked blobs with android.util.Base64, which is a stub on a plain JVM (the lists would be empty). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ActiveProfileTest {
    private fun p(id: String) = Profile(id, id, "", "", "", emptyList())
    private val list = listOf(p("v4-split"), p("v4-full"), p("cloudflare-warp"), p("cloudflare-one"), p("proton-vpn"))
    private fun r(up: Boolean, running: String, applied: String) = ActiveProfile.resolve(up, running, applied, list)

    @Test fun `the running Cloudflare tunnel is the WARP row, full name shown despite the 15 char engine name`() {
        assertEquals(ActiveProfile.Result.Match("cloudflare-warp", "wg-cloudflare-warp"), r(true, "wg-cloudflare-w", "wg-cloudflare-warp"))
    }

    @Test fun `Cloudflare One and WARP are told apart`() {
        assertEquals("cloudflare-one", (r(true, "wg-cloudflare-o", "wg-cloudflare-one") as ActiveProfile.Result.Match).id)
    }

    @Test fun `a stored fleet profile matches by its file name`() {
        assertEquals("v4-split", (r(true, "config-v4-split", "mesh/config-v4-split") as ActiveProfile.Result.Match).id)
    }

    @Test fun `a down tunnel marks nothing even when the preference names a profile`() {
        assertEquals(ActiveProfile.Result.Down("wg-cloudflare-warp"), r(false, "", "wg-cloudflare-warp"))
    }

    @Test fun `the preference alone does not win over what is running`() {
        assertEquals(ActiveProfile.Result.Unlisted("wg-mesh"), r(true, "wg-mesh", "config-v4-split"))
    }

    @Test fun `a running tunnel in no list is surfaced`() {
        assertEquals(ActiveProfile.Result.Unlisted("wg-home"), r(true, "wg-home", "wg-home"))
    }

    @Test fun `the active row is pinned first and the order is otherwise kept`() {
        val m = r(true, "wg-proton-vpn", "wg-proton-vpn")
        assertEquals(listOf("proton-vpn", "v4-split", "v4-full", "cloudflare-warp", "cloudflare-one"), ActiveProfile.pinned(list, m).map { it.id })
        assertEquals(list, ActiveProfile.pinned(list, r(false, "", "")))
    }

    @Test fun `the snapshot's running tunnel drives it`() {
        val port = FakePort(up = true).apply { running = "wg-cloudflare-w"; applied = "wg-cloudflare-warp" }
        val store = MeshStore(port, MeshDecl.baked, FakeHost(), exec = { it.run() })
        store.poll()
        assertEquals("wg-cloudflare-w", store.snapshot!!.runningTunnel)
        assertEquals("cloudflare-warp", (ActiveProfile.of(store.snapshot) as ActiveProfile.Result.Match).id)
    }

    @Test fun `Cloudflare One is a declared template beside WARP and Proton`() {
        val ids = WireGuardProfiles.external.map { it.id }
        assertTrue(ids.toString(), ids.containsAll(listOf("cloudflare-warp", "cloudflare-one", "proton-vpn")))
        assertEquals("", WireGuardProfiles.byId("cloudflare-one")!!.peers.first().publicKey)
    }
}
