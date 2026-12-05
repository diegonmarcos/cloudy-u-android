package com.diegonmarcos.superapp.network.mesh

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2051 The Prober's private rows dial each mesh name where it is served. stalwart.mesh and c3-infra-api.mesh are mesh-direct
 * names (oci-apps 10.0.0.6, #1104 canonical address http://<name>.mesh.diegonmarcos.com:<port>); nothing there listens on 443,
 * so the https default reported ECONNREFUSED on a healthy fleet. The declared URLs (prober.private_names[mail].url,
 * reach_urls) carry the served ports, and no row was dropped on the way (rule 16).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MeshProber2051Test {

    private val decl = MeshDecl.baked
    private fun priv(d: MeshDecl.Decl = decl) = MeshProber.plan(d.prober, MeshProber.ctxOf(null, null, null, d)).filter { it.group == "private" }

    @Test fun meshDirectNamesAreNeverProbedOn443() {
        for (h in listOf("stalwart.mesh.diegonmarcos.com", "c3-infra-api.mesh.diegonmarcos.com")) {
            val rows = priv().filter { it.host == h }
            assertTrue("$h has a Prober row", rows.isNotEmpty())
            for (s in rows) assertTrue("$h is probed on :${s.port} (${s.url}); oci-apps serves no 443", s.port != 443)
        }
    }

    @Test fun mailAndC3InfraApiUseTheirServedPorts() {
        val mail = priv().first { it.id == "mail" }
        assertEquals("http://stalwart.mesh.diegonmarcos.com:2080/", mail.url)
        assertEquals(2080, mail.port)
        val api = priv().first { it.id == "c3-infra-api" }
        assertEquals("http://c3-infra-api.mesh.diegonmarcos.com:8081/health", api.url)
        assertEquals(8081, api.port)
    }

    @Test fun noRowIsLost() {
        val rows = priv()
        val hosts = rows.map { it.host }.toSet()
        for (h in decl.reachHosts) assertTrue("reach host $h keeps its row", h in hosts)
        for (n in decl.prober.privateNames) assertTrue("private name ${n.id} keeps its row", rows.any { it.id == n.id })
        for (m in decl.meshes.filter { it.serviceUrl.isNotBlank() }) assertTrue("svc-${m.id} keeps its row", rows.any { it.id == "svc-${m.id}" })
    }

    @Test fun aHostWithoutADeclaredUrlKeepsTheHttpsDefault() {
        val api = priv(decl.copy(reachUrls = emptyMap())).first { it.id == "c3-infra-api" }
        assertEquals("https://c3-infra-api.mesh.diegonmarcos.com/", api.url)
        assertEquals(443, api.port)
    }
}
