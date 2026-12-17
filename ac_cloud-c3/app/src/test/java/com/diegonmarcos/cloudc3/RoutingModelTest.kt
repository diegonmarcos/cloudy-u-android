package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.FleetEndpoints
import com.diegonmarcos.cloudc3.pages.NavViews
import com.diegonmarcos.cloudc3.pages.RoutingIo
import com.diegonmarcos.cloudc3.pages.RoutingModel
import com.diegonmarcos.cloudc3.pages.RoutingModel.Observed
import com.diegonmarcos.cloudc3.pages.RoutingModel.Raw
import com.diegonmarcos.cloudc3.pages.RoutingModel.Verdict
import com.diegonmarcos.cloudc3.pages.RoutingProbeStore
import com.diegonmarcos.cloudc3.pages.RoutingTopo
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2167 Routing > Public and > Private: Public Auth and Public Open are ONE table that loses no row, every endpoint is probed (none sampled, bounded
 * parallelism), and a result is read honestly (a gate, an open answer, a leak, a down row).
 */
class RoutingModelTest {
    private val app = FleetFixtures.moduleDir()
    private fun read(p: String) = Json.parseToJsonElement(File(app, p).readText())
    private val endpoints = FleetEndpoints.parse(File(app, "data/api_providers.json").readText())
    private val pub = read("data/services_public.json").jsonArray.map { it.jsonObject }.map { o ->
        fun s(k: String) = o[k]?.jsonPrimitive?.content.orEmpty()
        RoutingModel.PubIn(s("name"), s("service"), s("vm"), s("public_url"), s("auth"), s("private_dns"), s("category"))
    }
    private val priv = read("data/services_private.json").jsonArray.map { it.jsonObject }.map { o ->
        fun s(k: String) = o[k]?.jsonPrimitive?.content.orEmpty()
        RoutingModel.PrivIn(s("name"), s("service"), s("vm"), s("private_dns"), s("protocol"), s("category"), s("db_engine"))
    }
    private val opsMaps = read("data/ops_maps.json").jsonObject

    @Test
    fun `Public merges Public Auth and Public Open without losing a row`() {
        val rows = RoutingModel.publicRows(pub, endpoints)
        val pubPairs = pub.map { it.name to it.auth }
        val auth = NavViews.names(opsMaps, "net_public_auth", pubPairs, emptyList())
        val open = NavViews.names(opsMaps, "net_public_open", pubPairs, emptyList())
        assertTrue(auth.isNotEmpty() && open.isNotEmpty())
        val byName = rows.filter { it.key.startsWith("pub:") }.associateBy { it.name }
        assertTrue("every Public Auth row", auth.all { byName[it]?.gated == true })
        assertTrue("every Public Open row", open.all { byName[it]?.gated == false })
        assertEquals("one row per declared public service plus the c3 endpoints no row carries", true, rows.size >= pub.size)
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
        assertTrue("the auth column says auth or open", rows.filter { it.gated != null }.all { RoutingModel.authColumn(it) in setOf("auth", "open") })
        // every c3 endpoint with a public URL is a row or the detail of one
        endpoints.services.filter { it.publicUrl != null }.forEach { e ->
            assertTrue("${e.id} is on Public", rows.any { r -> r.name == e.id || r.details.any { it.first == "c3 endpoint" && it.second == e.id } })
        }
        // every field of the former Containers Table row is in the detail
        rows.filter { it.key.startsWith("pub:") }.forEach { r ->
            val keys = r.details.map { it.first }
            listOf("Public URL", "Declared auth tier", "Service", "VM", "Category", "Mesh name").forEach { k -> assertTrue("${r.name} lacks $k", k in keys) }
        }
    }

    @Test
    fun `Private lists every mesh-only service and every c3 endpoint with a mesh URL`() {
        val rows = RoutingModel.privateRows(priv, endpoints)
        priv.forEach { p -> assertTrue("${p.name} is on Private", rows.any { it.name == p.name }) }
        endpoints.services.filter { it.meshUrl != null }.forEach { e ->
            assertTrue("${e.id} is on Private", rows.any { r -> r.name == e.id || r.details.any { it.first == "c3 endpoint" && it.second == e.id } })
        }
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }

    @Test
    fun `an observed answer is read honestly`() {
        assertEquals(Observed.GATED, RoutingModel.classify(401))
        assertEquals(Observed.GATED, RoutingModel.classify(403))
        assertEquals(Observed.GATED, RoutingModel.classify(302, "https://auth.example.org/?rd=x"))
        assertEquals(Observed.REDIRECT, RoutingModel.classify(301, "https://www.example.org/"))
        assertEquals(Observed.OPEN, RoutingModel.classify(200))
        assertEquals(Observed.OPEN, RoutingModel.classify(404))
        assertEquals(Observed.DOWN, RoutingModel.classify(502))
        assertEquals(Observed.DOWN, RoutingModel.classify(null))
        assertEquals(3, RoutingModel.tlsDays(3L * 86_400_000L + 5, 0))
        assertEquals("expired 2d ago", RoutingModel.tlsText(-2))
    }

    private fun row(gated: Boolean?) = RoutingModel.Row("k", "n", "https://x", "x", "t", gated, "", "", "https", "", emptyList(), emptyList())

    @Test
    fun `declared against observed - a gate that was passed is a leak`() {
        fun res(o: Int?) = RoutingModel.result(Raw(o, ms = 10), 0)
        assertEquals(Verdict.MATCH, RoutingModel.verdict(row(true), res(401)))
        assertEquals(Verdict.LEAK, RoutingModel.verdict(row(true), res(200)))
        assertEquals(Verdict.MATCH, RoutingModel.verdict(row(false), res(200)))
        assertEquals(Verdict.STRICTER, RoutingModel.verdict(row(false), res(401)))
        assertEquals(Verdict.UNKNOWN, RoutingModel.verdict(row(null), res(200)))
        assertEquals(Verdict.UNKNOWN, RoutingModel.verdict(row(true), res(502)))
        assertEquals(Verdict.NOT_RUN, RoutingModel.verdict(row(true), null))
    }

    @Test
    fun `a run probes every row, none sampled, within the parallelism bound, with progress and the real error per row`() = runBlocking {
        val rows = RoutingModel.publicRows(pub, endpoints)
        val inFlight = AtomicInteger(0); val peak = AtomicInteger(0)
        val io = object : RoutingIo {
            override suspend fun probe(row: RoutingModel.Row, timeoutMs: Int): Raw {
                val n = inFlight.incrementAndGet()
                peak.updateAndGet { maxOf(it, n) }
                delay(5)
                inFlight.decrementAndGet()
                return if (row.name.hashCode() % 7 == 0) Raw(null, ms = 5, error = "SocketTimeoutException: timed out") else Raw(if (row.gated == true) 401 else 200, ms = 5, tlsNotAfterMs = 40L * 86_400_000L)
            }
        }
        val store = RoutingProbeStore()
        store.run(rows, io, parallelism = 4, now = { 1_000L })
        assertEquals(rows.size, store.results.size)
        assertEquals(rows.size, store.done.value)
        assertEquals(rows.size, store.total.value)
        assertTrue("parallelism is bounded (peak ${peak.get()})", peak.get() in 2..4)
        assertEquals(1_000L, store.asOfMs.value)
        assertFalse(store.running.value)
        assertTrue(store.results.values.any { it.error.contains("timed out") })
        assertTrue(store.results.values.any { it.tlsDays == 39 || it.tlsDays == 40 })
        val t = RoutingModel.tally(rows, store.results.toMap())
        assertEquals(rows.size, t.probed)
        assertEquals(0, t.leak)
    }

    @Test
    fun `each page draws its own topology from its own rows`() {
        val rows = RoutingModel.publicRows(pub, endpoints)
        val p = RoutingTopo.publicTopology(rows, emptyMap(), "1.2.3.4")
        assertEquals(listOf("Internet", "Edge", "Caddy", "Gates", "Services"), p.map { it.title })
        assertTrue(p.first { it.title == "Gates" }.nodes.any { it.label == "two_factor" })
        val q = RoutingTopo.privateTopology(RoutingModel.privateRows(priv, endpoints), emptyMap(), "hub", listOf("wg0"))
        assertEquals(listOf("Device", "Mesh", "Hub", "VMs", "Services"), q.map { it.title })
        val d = DeclEditFixtures.decl()
        assertEquals(listOf("Clients", "Resolvers", "Zones", "Records", "Targets"), RoutingTopo.dnsTopology(d.dns).map { it.title })
        assertEquals(listOf("Hosts", "Routes", "Gates", "Upstreams"), RoutingTopo.caddyTopology(d.caddy).map { it.title })
    }
}

object DeclEditFixtures {
    fun decl() = com.diegonmarcos.cloudc3.pages.DeclEdit.parse(File(FleetFixtures.moduleDir(), "data/routing_decl.json").readText())
}
