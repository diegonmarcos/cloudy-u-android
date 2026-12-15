package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.Checks
import com.diegonmarcos.cloudc3.pages.Probes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2119 Obsv > Health > Probes (Ping URL | Ping IP | Probe service | Probe API) and Checks, the pure model over the repository's own
 * declarations: the four modes and Checks are declared under Health, the request each mode sends (and what it refuses before sending),
 * the answer and the target list parsed, the check table of the Tests suites parsed and ordered failed first.
 */
class ProbesModelTest {
    private val dir: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "build.json").isFile && File(it, "data/alert_channels.json").isFile }
    private val ops: JsonObject by lazy {
        val b = Json.parseToJsonElement(File(dir, "build.json").readText()) as JsonObject
        ((b["ui"] as JsonObject)["sections"] as JsonArray).map { it as JsonObject }.first { (it["id"] as JsonPrimitive).contentOrNull == "ops" }
    }
    private fun s(o: JsonObject, k: String) = (o[k] as JsonPrimitive).content

    @Test fun healthDeclaresProbesTheFourModesChecksAndMetrics() {
        val health = (ops["pages"] as JsonArray).map { it as JsonObject }.first { s(it, "id") == "ops_health" }
        val pages = (health["pages"] as JsonArray).map { it as JsonObject }
        assertEquals(listOf("ops_health_uptime", "ops_health_tests", "ops_health_health", "ops_health_probe_url", "ops_health_probe_ip", "ops_health_probe_svc",
            "ops_health_probe_api", "ops_health_checks", "ops_health_metrics"), pages.map { s(it, "id") })
        assertEquals("Probes", s(pages.first { s(it, "id") == "ops_health_health" }, "label"))
        // each mode page declares its mode, and the id ends with it (the dispatch reads the id)
        pages.filter { s(it, "id").startsWith("ops_health_probe_") }.forEach { assertEquals(mapOf("svc" to "service").getOrDefault(s(it, "id").removePrefix("ops_health_probe_"), s(it, "id").removePrefix("ops_health_probe_")), s(it, "probe")); assertTrue(s(it, "probe") in Probes.MODES) }
        assertEquals("/tests/checks", s(pages.first { s(it, "id") == "ops_health_checks" }, "source"))
    }

    @Test fun urlAndServiceRequests() {
        assertEquals("""{"kind":"url","target":"https://c3-pvt.diegonmarcos.com/health"}""", Probes.requestJson(Probes.URL, " https://c3-pvt.diegonmarcos.com/health ").first)
        assertEquals("""{"kind":"service","target":"app:cloud-c3"}""", Probes.requestJson(Probes.SERVICE, "app:cloud-c3").first)
        assertEquals("target", Probes.requestJson(Probes.URL, "   ").second)
        assertEquals("mode", Probes.requestJson("ftp", "x").second)
    }

    @Test fun ipRequestCarriesAPortAndRefusesABadOne() {
        assertEquals("""{"kind":"ip","target":"10.0.0.6","port":8090}""", Probes.requestJson(Probes.IP, "10.0.0.6", port = "8090").first)
        assertEquals("""{"kind":"ip","target":"10.0.0.6","port":22}""", Probes.requestJson(Probes.IP, "10.0.0.6").first)
        listOf("0", "65536", "x", "-1").forEach { assertEquals(it, "port", Probes.requestJson(Probes.IP, "10.0.0.6", port = it).second) }
    }

    @Test fun apiRequestCarriesMethodStatusAndTheJsonCheck() {
        assertEquals("""{"kind":"api","target":"https://c3-pvt.diegonmarcos.com/x","method":"POST","expect_status":201,"expect_json":{"path":"a.b","equals":true}}""",
            Probes.requestJson(Probes.API, "https://c3-pvt.diegonmarcos.com/x", method = "post", expectStatus = "201", jsonPath = "a.b", jsonEquals = "true").first)
        assertEquals("""{"kind":"api","target":"https://c3-pvt.diegonmarcos.com/x","method":"GET","expect_json":{"path":"ok","equals":"yes"}}""",
            Probes.requestJson(Probes.API, "https://c3-pvt.diegonmarcos.com/x", jsonPath = "ok", jsonEquals = "yes").first)
        assertEquals("""{"kind":"api","target":"https://c3-pvt.diegonmarcos.com/x","method":"GET","expect_json":{"path":"ok"}}""",
            Probes.requestJson(Probes.API, "https://c3-pvt.diegonmarcos.com/x", jsonPath = "ok").first)
        assertEquals("method", Probes.requestJson(Probes.API, "https://x", method = "TRACE").second)
        assertEquals("status", Probes.requestJson(Probes.API, "https://x", expectStatus = "99").second)
        // a quote in the target cannot break out of the JSON
        assertEquals("""{"kind":"url","target":"a\"b"}""", Probes.requestJson(Probes.URL, "a\"b").first)
    }

    @Test fun theAnswerIsParsedWithEveryField() {
        val r = Probes.parseResult("""{"kind":"url","target":"https://x","ok":false,"state":"down","reason":"HTTP 502","http":502,"latency_ms":41,"tls_days":12,"checked_at":1765706400000,
            "checks":[{"name":"http","ok":false,"value":"HTTP 502 in 41 ms"},{"name":"tls","ok":true,"value":"12 days left"},{"name":"x","ok":null,"value":"n/a"}]}""")
        assertEquals("down", r.state); assertEquals("HTTP 502", r.reason); assertEquals(502L, r.http); assertEquals(41L, r.latencyMs); assertEquals(12L, r.tlsDays)
        assertEquals(1765706400000L, r.checkedAt)
        assertEquals(listOf(false, true, null), r.checks.map { it.ok })
        assertEquals(Probes.RESULT_FIELDS.size, 7)
        assertEquals("unknown", Probes.parseResult("""{"kind":"ip","target":"10.0.0.6"}""").state)
    }

    @Test fun targetsFeedTheSuggestionsOfEachMode() {
        val t = Probes.parseTargets("""{"urls":[{"id":"app:cloud-c3","label":"Cloud C3","url":"https://c3-pvt.diegonmarcos.com/health"}],
            "ips":[{"id":"oci-apps","label":"oci-apps","ip":"10.0.0.6","port":22}],"services":[{"id":"app:cloud-c3","label":"Cloud C3","section":"apps","kind":"app","probes":3}]}""")
        assertEquals(listOf("Cloud C3 · https://c3-pvt.diegonmarcos.com/health" to "https://c3-pvt.diegonmarcos.com/health"), Probes.suggestions(Probes.URL, t))
        assertEquals(Probes.suggestions(Probes.URL, t), Probes.suggestions(Probes.API, t))
        assertEquals(listOf("oci-apps · 10.0.0.6:22" to "10.0.0.6"), Probes.suggestions(Probes.IP, t))
        assertEquals(listOf("Cloud C3 (apps, 3 probes)" to "app:cloud-c3"), Probes.suggestions(Probes.SERVICE, t))
    }

    @Test fun checksAreParsedAndOrderedFailedFirst() {
        val s = Checks.parse("""{"ran_at":1765706400000,"suites":["connectivity","dns"],"selected":["connectivity","dns"],"total":3,"passed":2,"failed":1,"time_ms":900,
            "checks":[{"id":"dns:0:a:b","suite":"dns","name":"dns-resolve","target":"x.com","passed":true,"time_ms":10,"details":"ok","error":null},
                      {"id":"connectivity:0:wg:vm","suite":"connectivity","name":"wg-ping","target":"vm-1","passed":false,"time_ms":3000,"details":"no reply","error":"timeout"},
                      {"id":"dns:1:c:d","suite":"dns","name":"dns-resolve","target":"y.com","passed":true,"time_ms":12,"details":"","error":null}]}""")
        assertEquals(3L, s.total); assertEquals(1L, s.failed)
        assertEquals(listOf("connectivity:0:wg:vm", "dns:0:a:b", "dns:1:c:d"), Checks.order(s.rows).map { it.id })
        assertEquals("timeout", s.rows[1].error); assertNull(s.rows[0].error)
        assertEquals(listOf(Triple("dns", 2, 0), Triple("connectivity", 0, 1)), Checks.bySuite(s.rows))
        assertEquals("/tests/checks", Checks.path(null)); assertEquals("/tests/checks", Checks.path("all")); assertEquals("/tests/checks?suite=dns", Checks.path("dns"))
        assertEquals(7, Checks.ROW_FIELDS.size)
        assertNotNull(s.ranAt)
    }
}
