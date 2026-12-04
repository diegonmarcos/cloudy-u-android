package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.EnginesModel
import com.diegonmarcos.cloudc3.pages.FleetLive
import com.diegonmarcos.cloudc3.pages.XrayModel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #1978 The Engines tab carries the cloud-xray engine (cloudy-u-containers infra-obs_reports/src/src/cloud-xray): one card for X-ray C3 full
 * (cloud_xray_full) and one for the layer report (cloud_health_layers), both read through GET /reports/data/<family>; Run asks POST /reports/run for
 * xray-full, and the open card runs one VM (xray-vm) or one service (xray-service). The c3-report/v1 body becomes phases per layer with every field.
 */
class XrayEngineCardTest {
    private val dir = FleetFixtures.moduleDir()
    private val text = File(dir, "test/fixtures/cloud_xray_full-1978.json").readText()
    private val xray = EnginesModel.ENGINES.first { it.id == "xray" }
    private val layers = EnginesModel.ENGINES.first { it.id == "xray-layers" }

    @Test fun `the cloud-xray cards read the published families and run xray-full`() {
        assertEquals("cloud-xray", xray.dir); assertEquals("cloud_xray_full", xray.family); assertEquals("xray-full", xray.kind)
        assertEquals("cloud-xray", layers.dir); assertEquals("cloud_health_layers", layers.family); assertEquals("xray-full", layers.kind)
        assertTrue(xray.rust); assertEquals("rust", xray.tag); assertEquals("reports", xray.origin)
        assertEquals("/reports/data/cloud_xray_full", XrayModel.dataPath(xray.family!!))
        assertEquals("Run", EnginesModel.runLabel(xray)); assertEquals("Run", EnginesModel.runLabel(layers))
        // two cards of one folder are told apart by their title; every other card keeps its folder as the title
        assertTrue(xray.title != layers.title)
        EnginesModel.ENGINES.filter { it.dir != "cloud-xray" }.forEach { assertEquals(it.id, it.dir, it.title) }
        assertEquals(EnginesModel.ENGINES.size, EnginesModel.ENGINES.map { it.title }.toSet().size)
        // the X-ray tabs list the cloud-xray cards first among what feeds them
        assertEquals("xray", EnginesModel.FEEDS.getValue("full").first())
        assertTrue("xray" in EnginesModel.FEEDS.getValue("vms") && "xray" in EnginesModel.FEEDS.getValue("services"))
    }

    @Test fun `an X-ray run is allow-listed and carries a declared subject`() {
        assertEquals("xray-full" to "fleet", EnginesModel.xrayRun("xray-full", EnginesModel.XRAY_FULL_SUBJECT, emptyList()))
        assertEquals("xray-vm" to "oci-apps", EnginesModel.xrayRun("xray-vm", "oci-apps", listOf("oci-apps", "gcp-proxy")))
        assertEquals("xray-service" to "c3-api", EnginesModel.xrayRun("xray-service", "c3-api", listOf("c3-api")))
        assertNull(EnginesModel.xrayRun("xray-vm", "oci-apps", listOf("gcp-proxy")))
        assertNull(EnginesModel.xrayRun("xray-vm", "../x", listOf("../x")))
        assertNull(EnginesModel.xrayRun("xray-vm", EnginesModel.XRAY_FULL_SUBJECT, emptyList()))
        assertNull(EnginesModel.xrayRun("mail", "fleet", listOf("fleet")))
        assertNull(EnginesModel.xrayRun(null, "fleet", emptyList()))
        // the plain report body never carries an X-ray kind (RUN_KINDS stays the API's REPORT_KINDS)
        assertNull(EnginesModel.runBody("xray-full"))
        assertFalse("xray-full" in EnginesModel.RUN_KINDS)
        val lib = File(dir.parentFile.parentFile, "cloudy-u-containers/infra-api_cloudy-c3-api/src/code/shared/libs/reports-data.ts")
        if (lib.isFile) {
            val enum = Regex("XRAY_KINDS = \\[(.*?)\\]", RegexOption.DOT_MATCHES_ALL).find(lib.readText())!!.groupValues[1]
            assertEquals(Regex("\"([a-z-]+)\"").findAll(enum).map { it.groupValues[1] }.toSet(), XrayModel.KINDS.toSet())
        }
    }

    @Test fun `a c3-report body is phases per layer with every field, the counts and the envelope`() {
        val r = EnginesModel.parse(xray, text)!!
        assertEquals(listOf("vms", "mesh", "resources", "containers"), r.phases.map { it.id })
        assertEquals(5, r.phases.sumOf { it.checks.size })
        assertEquals(Triple(1, 1, 2), Triple(r.pass, r.warn, r.fail))
        assertEquals("FAIL", r.verdict)
        assertEquals("2026-12-04T06:01:30Z", r.generated)
        assertEquals(90_000L, r.durationMs)
        val vms = r.phases.first { it.id == "vms" }
        assertEquals(listOf("pass", "fail"), vms.checks.map { it.status })
        val gated = r.phases.first { it.id == "containers" }.checks.single()
        assertEquals("info", gated.status)
        assertTrue(gated.fields.contains("status" to "gated"))
        assertTrue(gated.fields.contains("explained_by" to "vm.oci-apps"))
        assertTrue(gated.fields.contains("needs" to "[vm.oci-apps]"))
        val ok = vms.checks.first()
        assertEquals("oci-mail reachable (tcp 10.0.0.3:22)", ok.name)
        listOf("id" to "vm.oci-mail", "entity" to "oci-mail", "kind" to "vm", "details" to "tcp answered", "duration_ms" to "41", "evidence" to "[tcp 10.0.0.3:22]", "confidence" to "measured", "vantage" to "fleet")
            .forEach { assertTrue("$it in ${ok.fields}", ok.fields.contains(it)) }
        val extra = r.extra.toMap()
        assertEquals("status down · engine cloud-xray 0.1.0 · run 47300000001 · gha · fleet · fleet:fleet", extra["report"])
        assertEquals("vm.oci-apps", extra["roots"])
        assertTrue(extra.getValue("summary").contains("gated 1"))
        assertTrue(extra.getValue("finding 1").contains("(root, explains 2)"))
        assertTrue(extra.getValue("missing x8").startsWith("not served"))
        assertEquals("x1 ok  x6 down", extra["sections"])
        // a body that is not c3-report/v1 keeps the engine's own parser
        assertEquals(9, EnginesModel.parse(EnginesModel.ENGINES.first { it.id == "mail" }, File(dir, "test/fixtures/cloud_mail_full.json").readText())!!.phases.size)
    }

    @Test fun `ok warn down map to pass warn fail and every other status carries no verdict`() {
        val st = com.diegonmarcos.cloudc3.pages.HealthModel.St.values().associateWith { EnginesModel.cardStatus(it) }
        assertEquals("pass", st[com.diegonmarcos.cloudc3.pages.HealthModel.St.OK])
        assertEquals("warn", st[com.diegonmarcos.cloudc3.pages.HealthModel.St.WARN])
        assertEquals("fail", st[com.diegonmarcos.cloudc3.pages.HealthModel.St.DOWN])
        assertEquals(setOf("info"), st.filterKeys { it.id !in setOf("ok", "warn", "down") }.values.toSet())
    }

    @Test fun `a family the route serves but no run published says so, a missing route keeps its own reason`() {
        val api404 = "HTTP 404 — the API knows no such VM/container for this path. Check the vm and name recorded in data/services_*.json.\n{\"error\":\"NOT_FOUND: cloud_xray_full is not published yet\"}"
        val why = EnginesModel.failureWhy("NOT_FOUND", api404)
        assertTrue(why.startsWith("NOT_FOUND: HTTP 404"))
        assertTrue(EnginesModel.notPublished(why))
        assertEquals(EnginesModel.Body.Why(EnginesModel.NOT_PUBLISHED), EnginesModel.classify(xray, FleetLive.Result.Failed(why)))
        assertEquals(XrayModel.State.NotServed(EnginesModel.NOT_PUBLISHED), XrayModel.classify(FleetLive.Result.Failed(why)))
        // a 404 without the API's mark is a route that is not served: the old reason, unchanged
        val plain = EnginesModel.failureWhy("NOT_FOUND", "HTTP 404 — the API knows no such VM/container for this path.\n<html>Not Found</html>")
        assertEquals("NOT_FOUND: HTTP 404 — the API knows no such VM/container for this path.", plain)
        assertFalse(EnginesModel.notPublished(plain))
        assertEquals(EnginesModel.Body.Why(EnginesModel.BODY_GAP), EnginesModel.classify(xray, FleetLive.Result.Failed(plain)))
        assertEquals(XrayModel.State.NotServed(com.diegonmarcos.cloudc3.pages.HealthModel.NOT_SERVED_ROUTE), XrayModel.classify(FleetLive.Result.Failed(plain)))
        // the mark only counts on a 404
        assertFalse(EnginesModel.notPublished(EnginesModel.failureWhy("SERVER", "HTTP 502.\nNOT_FOUND: x is not published yet")))
        assertEquals("SERVER: HTTP 502.", EnginesModel.failureWhy("SERVER", "HTTP 502.\nNOT_FOUND: x is not published yet"))
        // a published body is the report
        assertTrue(EnginesModel.classify(xray, FleetLive.Result.Body(text)) is EnginesModel.Body.Got)
    }
}
