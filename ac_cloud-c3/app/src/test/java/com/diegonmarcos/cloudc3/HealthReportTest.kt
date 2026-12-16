package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.Checks
import com.diegonmarcos.cloudc3.pages.HealthModel
import com.diegonmarcos.cloudc3.pages.HealthReport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2152 The Health report model: the c3 API answers parsed (the object /v2/health/uptime answers, not only the old array), the declared
 * services joined to what the API observed, the suites as checks of the one model, the header, the declared tests, and the DATA parity of the
 * removed Obsv pages (every route they owned is still owned by a page that exists).
 */
class HealthReportTest {
    private val dir: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "build.json").isFile && File(it, "data/tests_declared.json").isFile }

    @Test fun vmUptimeReadsTheObjectAndTheOldArray() {
        val obj = """{"windowHours":24,"vms":[{"vm":"a","checks":34,"up":0,"down":34,"uptimePercent":0},{"vm":"b","checks":10,"up":9,"down":1,"uptimePercent":90}]}"""
        val r = HealthReport.parseVmUptime(obj)!!
        assertEquals(listOf("a", "b"), r.map { it.vm })
        assertEquals(34, r[0].down)
        assertEquals(listOf("a"), HealthReport.parseVmUptime("""[{"vm":"a","checks":1,"up":1,"down":0,"uptimePercent":100}]""")!!.map { it.vm })
        assertNull(HealthReport.parseVmUptime("<html>"))
    }

    @Test fun declaredServicesJoinToWhatWasObserved() {
        val seen = HealthReport.parseSvcUptime("""{"services":[{"vm":"oci-apps","name":"authelia","uptime_pct":99.5,"running_s":1,"observed_s":2,"state":"running","restarts":1,"ooms":0,"last_event":"t"},{"vm":"oci-apps","name":"caddy","uptime_pct":40.0,"observed_s":2,"state":"exited","restarts":0,"ooms":1,"last_event":"t"}]}""")!!
        val rows = HealthReport.serviceRows(listOf("authelia" to "oci-apps", "caddy" to "oci-apps", "ghost" to "oci-apps"), seen)
        assertEquals("a stopped service first, a running one next, an unobserved one last (never a made-up percent)", listOf("caddy", "authelia", "ghost"), rows.map { it.first })
        assertNull(rows.last().third)
    }

    @Test fun suitesBecomeChecksOfTheOneModel() {
        val snap = Checks.parse("""{"ran_at":1797411533301,"suites":["tls","dns"],"total":2,"passed":1,"failed":1,"time_ms":50,"checks":[
            {"id":"tls:a","suite":"tls","name":"cert a","target":"https://a.example.org/x","passed":false,"time_ms":12,"details":"","error":"expired"},
            {"id":"dns:a","suite":"dns","name":"a record","target":"a.example.org","passed":true,"time_ms":3,"details":"ok"}]}""")
        val cs = HealthReport.suiteChecks(snap, mapOf("tls:a" to "✓✗"), mapOf("tls:a" to 1000L))
        assertEquals(listOf("certs", "edge"), cs.map { it.layer })
        assertEquals(HealthModel.St.DOWN, cs[0].status); assertEquals("expired", cs[0].details); assertEquals(12L, cs[0].durationMs)
        assertTrue(cs[0].facts.contains("host" to "a.example.org")); assertTrue(cs[0].facts.any { it.first == "history" && it.second == "✓✗" }); assertTrue(cs[0].facts.any { it.first == "since" })
        assertTrue("every layer a suite maps to is a declared layer", cs.all { c -> HealthModel.LAYERS.any { it.id == c.layer } })
        listOf("connectivity", "dns", "tls", "routes", "containers", "wireguard", "deploy", "other").forEach { s -> assertTrue(HealthModel.LAYERS.any { it.id == HealthReport.suiteLayer(s) }) }
    }

    @Test fun theHeaderIsRealStateNeverAProxy() {
        assertEquals("NOTHING READ", HealthReport.header(emptyList(), null, "").overall)
        val ok = HealthModel.Check("a", "edge", "a", HealthModel.St.OK)
        val down = HealthModel.Check("b", "edge", "b", HealthModel.St.DOWN)
        val blind = HealthModel.Check("c", "edge", "c", HealthModel.St.BLIND)
        assertEquals("OK", HealthReport.header(listOf(ok), null, "x").overall)
        assertEquals("DOWN", HealthReport.header(listOf(ok, down, blind), null, "x").overall)
        assertEquals("NOTHING MEASURED", HealthReport.header(listOf(blind), null, "x").overall)
        assertEquals("1 ok · 0 degraded · 1 down · 1 not read", HealthReport.header(listOf(ok, down, blind), null, "").counts)
        assertEquals("not run yet", HealthReport.header(listOf(ok), null, "").lastRun)
    }

    @Test fun aStaleCopyIsShownWithItsRealError() {
        val now = 10_000_000L
        assertTrue(HealthReport.asOf(HealthReport.Read("{}", now - 120_000, "NETWORK: mesh unreachable", true), now).contains("stale"))
        assertTrue(HealthReport.asOf(HealthReport.Read("{}", now - 120_000, "NETWORK: mesh unreachable", true), now).contains("mesh unreachable"))
        assertEquals("not read: 403", HealthReport.asOf(HealthReport.Read(null, 0, "403", false), now))
        assertTrue(HealthReport.asOf(HealthReport.Read("{}", now - 5_000, null, false), now).startsWith("as of"))
    }

    @Test fun declaredTestsListEveryKindWithAPathAndWhatItCovers() {
        val decl = HealthReport.parseTests(Json.parseToJsonElement(File(dir, "data/tests_declared.json").readText()) as JsonObject)
        assertTrue(decl.tests.size > 100)
        assertEquals(setOf("script", "workflow", "api-suite"), decl.tests.map { it.kind }.toSet())
        assertTrue(decl.tests.all { it.path.isNotBlank() && it.name.isNotBlank() })
        assertNotNull(decl.tests.firstOrNull { it.id == "workflow:health_mail_full.yml" })
        assertNotNull(decl.tests.firstOrNull { it.id == "workflow:alerts-synthetic-check.yml" })
        assertEquals(setOf("connectivity", "dns", "tls", "routes", "containers", "wireguard", "deploy"), decl.tests.filter { it.kind == "api-suite" }.map { it.name.removePrefix("tests/") }.toSet())
        val mail = decl.tests.first { it.id == "workflow:health_mail_full.yml" }
        assertEquals("health_mail_full.yml", HealthReport.runWorkflow(mail))
        assertTrue("every workflow a test names is declared with its name", decl.tests.flatMap { it.workflows }.all { it in decl.workflowNames })
    }

    @Test fun theFailingStepOfARedRunIsFound() {
        val f = HealthReport.parseFailing("""{"jobs":[{"name":"ok","conclusion":"success","steps":[]},{"name":"mail","conclusion":"failure","steps":[{"name":"setup","conclusion":"success"},{"name":"round trip","conclusion":"failure"}]}]}""")!!
        assertEquals("mail", f.job); assertEquals("round trip", f.step)
        assertNull(HealthReport.parseFailing("""{"jobs":[]}"""))
    }

    /** DATA parity of the removed pages (owner order #2152): every API route the removed nodes owned is still owned by a node that exists. */
    @Test fun routesOfTheRemovedPagesAreStillOwned() {
        val h = Json.parseToJsonElement(File(dir, "data/c3_hierarchy.json").readText()).toString()
        listOf("/tests/probe/run", "/tests/probe/targets", "/tests/checks", "/alerts/channels").forEach { assertTrue("$it is owned", h.contains("\"$it")) }
        val nodes = Json.parseToJsonElement(File(dir, "data/c3_hierarchy_map.json").readText()).let { (it as JsonObject)["nodes"] as JsonObject }
        listOf("ops/alerts/alerts", "ops/alerts/notify", "ops/alerts/stack", "ops/ops_health/probe_url", "ops/ops_health/probe_ip", "ops/ops_health/probe_svc", "ops/ops_health/probe_api").forEach { assertFalse("$it is gone", nodes.containsKey(it)) }
        val infra = (nodes["ops/alerts/infra"] as JsonObject)["api"] as JsonArray
        assertTrue(infra.any { (it as JsonPrimitive).content.startsWith("/alerts") })
        val health = (nodes["ops/ops_health/health"] as JsonObject)["api"] as JsonArray
        assertTrue(health.any { (it as JsonPrimitive).content == "/tests/probe/run" })
    }
}
