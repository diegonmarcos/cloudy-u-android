package com.diegonmarcos.superapp.network

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2504 DNS Local Router > Summary: the ADB state from a round trip, and the declared URLs. */
class DnsSummaryTest {
    @Test fun adbIsOnOnlyWhenACommandCameBack() {
        assertEquals("on", DnsSummary.adbState(true, "uid=2000(shell) gid=2000(shell)"))
        assertEquals("armed", DnsSummary.adbState(true, null))
        assertEquals("armed", DnsSummary.adbState(true, "(refused)"))
        assertEquals("off", DnsSummary.adbState(false, "uid=2000(shell)"))
    }

    @Test fun aUrlIsReadWithItsAddress() {
        val u = DnsSummary.parse(JSONArray("""[{"label":"My public","name":"a.example","ip":"192.0.2.1","port":443,"tls":true}]""")).single()
        assertEquals(DnsSummary.Url("My public", "a.example", "192.0.2.1", 443, true), u)
        assertTrue("by name: x" in DnsSummary.block(u, "x", "y") && "by IP:   y" in DnsSummary.block(u, "x", "y"))
    }

    @Test fun aFleetUrlTakesItsHostFromTheDeclaredEndpoints() {
        val decl = """{"services":[{"id":"svc","mesh_dns":"svc.mesh.diegonmarcos.com","mesh_port":8081,"mesh_scheme":"http",
            "public_domain":"svc.invalid","public_scheme":"https"}]}"""
        val urls = DnsSummary.parse(JSONArray("""[{"label":"p","service":"svc","side":"public","ip":"192.0.2.1"},
            {"label":"m","service":"svc","side":"mesh","ip":"192.0.2.2"}]"""))
        assertEquals(listOf(Triple("svc.invalid", 443, true), Triple("svc.mesh.diegonmarcos.com", 8081, false)),
            DnsSummary.resolveHosts(urls, decl).map { Triple(it.name, it.port, it.tls) })
    }

    @Test(expected = IllegalArgumentException::class) fun aNameIsNotAnAddress() {
        DnsSummary.parse(JSONArray("""[{"label":"l","name":"a.example","ip":"a.example","port":443}]"""))
    }
}
