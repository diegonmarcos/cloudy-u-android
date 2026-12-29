package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.HealthHeadroom as H
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2248 the headroom model: figures are the source's own, an unread one is never zero or healthy, and the profiler's ranking follows share, change and overlap. */
class HealthHeadroomTest {
    private val t0 = 1_800_000_000L
    private val hostsBody = """{"at":"t","hosts":[
      {"vm":"oci-A1","alias":"oci-apps","reachable":true,"cores":4,"load1":20.2,"cpu_pct":93,"mem_used_mb":15770,"mem_total_mb":24576,"disk_used_bytes":142800000000,"disk_total_bytes":154000000000,"disk_floor_gb":12,
       "series":{"load":[[$t0,1.0],[${t0 + 900},18.0],[${t0 + 1800},20.2]]}},
      {"vm":"idle","alias":"idle","reachable":true,"series":{}}]}"""
    private val resourcesBody = """{"vms":[{"vm":"oci-A1","alias":"oci-apps","mem_total_bytes":25769803776,"containers":[
      {"name":"embeddings","run":"running","state":"running","cpu_pct":190,"mem_bytes":4000000000,"mem_limit_bytes":6000000000,"image_bytes":2000000000,"writable_bytes":0,"volume_bytes":0,"image":"e:1"},
      {"name":"dagu","run":"running","state":"running","cpu_pct":35,"mem_bytes":600000000,"mem_limit_bytes":25769803776,"image_bytes":1000000000,"writable_bytes":500000000,"volume_bytes":3000000000,"image":"d:1"},
      {"name":"stopped","run":"idle","state":"exited","image_bytes":4000000000,"writable_bytes":0,"volume_bytes":0,"image":"s:1"}]}]}"""
    private val hosts = H.parseHosts(hostsBody)!!
    private val apps = hosts[0]
    private val limits = H.Limits()

    @Test fun `a host past its floor and load limit is critical, an unread one is not read and crosses nothing`() {
        assertEquals(H.Level.CRIT, H.status(apps, limits))
        assertEquals(listOf("load", "disk_free_gb", "cpu"), H.crossings(apps, limits).map { it.metric })
        val disk = H.meters(apps, limits).first { it.label == "Disk" }
        assertTrue(disk.text, disk.text.startsWith("11.2 GB free") && disk.text.contains("floor 12"))
        assertEquals(H.Level.UNREAD, H.status(hosts[1], limits))
        assertTrue(H.crossings(hosts[1], limits).isEmpty())
        assertTrue(H.meters(hosts[1], limits).all { it.text == H.NOT_READ && it.level == H.Level.UNREAD })
    }

    @Test fun `the anomaly window is the last run beyond the limit`() {
        assertEquals((t0 + 900) * 1000 to (t0 + 1800) * 1000, H.window(apps.series.getValue("load"), 6.0, false))
        assertNull(H.window(apps.series.getValue("load"), 100.0, false))
    }

    @Test fun `the profiler ranks the biggest consumer with a change event first and shows its evidence`() {
        val rows = H.consumers(resourcesBody, null, setOf("embeddings"))!!
        assertNull("a limit at the VM's memory is no limit", rows.first { it.name == "dagu" }.limitMb)
        val events = H.events(null, """{"events":[{"ts":"2027-01-15T08:10:00Z","vm":"oci-A1","name":"embeddings","kind":"state","detail":"started"}]}""")
        val now = events.single().t + 60_000
        val load = H.crossings(apps, limits).first()
        val pr = H.profile(load, apps.copy(series = emptyMap()), rows, events, limits, now)
        assertEquals("embeddings", pr.suspects.first().name)
        assertTrue(pr.suspects.first().evidence.any { it.contains("declared on demand") })
        assertTrue(pr.suspects.first().evidence.any { it.contains("state") })
        assertTrue(pr.suspects.first().score > pr.suspects.first { it.name == "dagu" }.score)
        assertTrue(H.report(pr).contains("embeddings"))
    }

    @Test fun `disk by owner adds up to the used disk and names stopped images as reclaimable`() {
        val owners = H.diskByOwner(apps, H.consumers(resourcesBody, null, emptySet())!!)
        assertEquals(142.8, owners.sumOf { it.gb }, 0.01)
        assertEquals(4.0, owners.single { it.reclaimable }.gb, 0.01)
    }

    @Test fun `deploy events within fifteen minutes are one wave`() {
        fun e(t: Long) = H.Event(t, "deploy", "", "a", "x", "events")
        assertEquals(listOf(0L to 600_000L, 3_000_000L to 3_000_000L), H.waves(listOf(e(0), e(600_000), e(3_000_000))))
    }

    @Test fun `a lost path is marked, an unread one is a question mark, and a gateway error stops the trace at the edge`() {
        val p = H.parsePaths("""{"at":"t","sources":[{"vm":"a","reachable":true,"peers":[{"to":"b","family":"v6","loss_pct":100,"rtt_ms":null},{"to":"b","family":"v4","loss_pct":0,"rtt_ms":3.4}],"public_http":502}]}""")!!
        val s = p.sources.single()
        assertEquals("\u2715", H.cell(s, "b", "v6").text)
        assertEquals(H.Level.OK, H.cell(s, "b", "v4").level)
        assertEquals("?", H.cell(s, "c", "v4").text)
        assertEquals(H.Level.CRIT, H.publicCell(s).level)
        val hops = H.cutAfterFailure(listOf(H.Hop("DNS", "", 1, true)) + H.httpHops(502, "", 3))
        assertEquals(listOf(true, false, null), hops.map { it.ok })
        assertTrue(hops[1].detail.contains("502"))
    }

    @Test fun `every layer without its source says not read`() {
        val layers = H.layers(null, null, null, null, null)
        assertEquals(7, layers.size)
        assertTrue(layers.all { it.level == H.Level.UNREAD && it.value == H.NOT_READ })
    }

    @Test fun `edge codes, probed devices and runner events are read, and nothing is invented without them`() {
        val edge = """{"at":"x","status":{"window_s":900,"total":100,"s2xx":70,"s3xx":0,"s4xx":5,"s5xx":25,"hosts":[{"host":"a.example","s5xx":25}]}}"""
        val layer = H.layers(null, null, null, null, null, edge).first { it.name.startsWith("Edge") }
        assertEquals(H.Level.CRIT, layer.level)
        assertEquals("25 5xx and 5 4xx of 100 requests in 15 min, most 5xx a.example (25)", layer.detail)
        assertEquals(null, H.parseEdge("""{"at":null,"status":null}"""))
        val paths = H.parsePaths("""{"at":"x","sources":[],"devices":[{"id":"phone","from":"hub","loss_pct":100,"rtt_ms":null},{"id":"pc","from":"hub","loss_pct":0,"rtt_ms":12.5}]}""")!!
        assertEquals(listOf("no answer", "12.5 ms"), paths.devices.map { H.deviceText(it) })
        assertTrue("a silent device is no broken path", H.brokenPaths(paths) { it }.isEmpty())
        val run = H.events("""{"events":[{"type":"runner","ts":"2026-12-29T10:00:00Z","summary":"Deploy on r","detail":{"vm":"oci-apps"}}]}""", null).single()
        assertEquals("oci-apps", run.vm)
    }

    @Test fun `the limits and the remedies are build_json's, and no remedy is a host command`() {
        val sections = Json.parseToJsonElement(File(FleetFixtures.moduleDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject["sections"]
        assertEquals(H.Limits(1.5, 85.0, 90.0, 20.0), H.limits(sections))
        val remedies = H.remedies(sections)
        assertTrue(remedies.isNotEmpty())
        assertTrue(remedies.all { it.url.startsWith("https://github.com/") })
    }
}
