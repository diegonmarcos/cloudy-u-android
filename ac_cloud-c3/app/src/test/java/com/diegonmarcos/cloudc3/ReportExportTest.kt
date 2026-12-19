package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.ContainersModel
import com.diegonmarcos.cloudc3.pages.DeclEdit
import com.diegonmarcos.cloudc3.pages.FleetEndpoints
import com.diegonmarcos.cloudc3.pages.HealthBoard
import com.diegonmarcos.cloudc3.pages.HealthBoard.Read
import com.diegonmarcos.cloudc3.pages.HealthBoard.Tone
import com.diegonmarcos.cloudc3.pages.HealthReport
import com.diegonmarcos.cloudc3.pages.NetLive
import com.diegonmarcos.cloudc3.pages.ReportController
import com.diegonmarcos.cloudc3.pages.ReportMd
import com.diegonmarcos.cloudc3.pages.RoutingModel
import com.diegonmarcos.cloudc3.pages.RoutingReport
import com.diegonmarcos.cloudc3.pages.VpnFramework
import com.diegonmarcos.cloudc3.pages.VpnModel
import com.diegonmarcos.cloudc3.pages.VpnPeers
import com.diegonmarcos.cloudc3.pages.VpnReport
import java.io.File
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Markdown reports (#2155 Health, #2167 VPN and Routing), all built through the ONE helper [ReportMd]. A report reads exactly what its pages read, so
 * these tests build the pages' own boards and rows from the same inputs and demand that every row and every detail field is in the report; a source that
 * gave no answer is "Not read" and never up or down; no key material beyond the displayed fingerprints leaves the phone; every declared mesh peer is
 * named under its hub and an undeclared one by its key prefix.
 */
class ReportExportTest {
    private val dir = FleetFixtures.moduleDir()
    private val vms = FleetFixtures.slice().vms.filter { it.wgIp != null }
    private val entries = ContainersModel.parse(File(dir, "data/containers_declared.json").readText())!!.entries
    private val peers = VpnPeers.parse(File(dir, "data/mesh_peers.json").readText())
    private val now = 1_800_000_000_000L
    private val utc = TimeZone.getTimeZone("UTC")

    private fun input(vararg reads: Pair<String, Read>) = HealthBoard.In(vms, entries, reads.toMap(), now, peers)
    private fun ok(body: String, ageMs: Long = 60_000) = Read(body, now - ageMs)

    private val vm = vms.first()
    private fun snapshot() =
        """{"snapshot":{"timestamp":"2026-12-17T10:00:00Z","vms":[{"vm":"${vm.id}","reachable":true,"latency_ms":34,"mem":{"usedMb":400,"totalMb":1000,"percent":40.0},"error":"","containers":[]}]},"age_s":20}"""

    private fun wgPeer(ip: String, hs: String, fp: String, endpoint: String = "198.51.100.7:51820") =
        """{"endpoint":"$endpoint","allowedIps":"$ip/32","latestHandshake":"$hs","transfer":"1 KiB received, 2 KiB sent","public_key_fp":"$fp"}"""

    private fun hubRead(vararg p: String) = """[{"vm":"oci-analytics","peers":[${p.joinToString(",")}]}]"""

    private fun peerRows(read: Read?): List<HealthBoard.Row> = HealthBoard.infraRows(input(*listOfNotNull(read?.let { HealthBoard.WIREGUARD to it }).toTypedArray())).filter { it.id.startsWith("peer:") }

    // ── the helper itself ──

    @Test
    fun `file names are kind-report-yyyyMMdd-HHmm dot md and the time is the local minute`() {
        assertEquals("health-report-20270115-0800.md", ReportMd.fileName("health", now, utc))
        assertEquals("vpn-report-20270115-0800.md", ReportMd.fileName("vpn", now, utc))
        assertEquals("routing-report-20270115-0800.md", ReportMd.fileName("routing", now, utc))
        assertTrue(Regex("health-report-\\d{8}-\\d{4}\\.md").matches(ReportMd.fileName("health", now)))
    }

    @Test
    fun `the last lock masks a full key and a key form but leaves the fingerprints`() {
        val key = "QGsfrpC4acH0YRSyO5y1SiU+Du26glI9B3V8KwkTuz8="
        val doc = ReportMd.Doc("t").fact("held", "peer $key and QGsfr\u2026uz8= and private key = abcdefgh").render()
        assertFalse(doc, doc.contains(key))
        assertTrue(doc, doc.contains("QGsfr\u2026uz8="))
        assertTrue(doc, doc.contains("[redacted]"))
    }

    @Test
    fun `a cell keeps to its column and a value keeps to its line`() {
        assertEquals("a \\| b c", ReportMd.cell("a | b\nc"))
        assertEquals("-", ReportMd.one("  "))
        val t = ReportMd.Doc("x").table(listOf("A", "B"), listOf(listOf("1|2", "3"))).render()
        assertTrue(t, t.contains("| 1\\|2 | 3 |"))
    }

    // ── Health ──

    @Test
    fun `Health - title, as-of, verdict, the sources and one section per page in order`() {
        val r = HealthReport.build(input())
        assertTrue(r.startsWith("# Cloud C3 Health report\n"))
        assertTrue(r, r.contains("- **As of:** ") && r.contains("- **Verdict:** Not read"))
        assertTrue(r.contains("\n## Sources\n"))
        val at = HealthBoard.PAGES.map { r.indexOf("\n## ${HealthBoard.label(it)}\n") }
        assertTrue(at.toString(), at.all { it > 0 } && at == at.sorted())
    }

    @Test
    fun `Health - nothing read - every source says Not read and no row is up or down`() {
        val r = HealthReport.build(input())
        HealthBoard.sources(HealthBoard.SUMMARY, vms.map { it.id }).forEach { (_, path) ->
            assertTrue("$path", r.lines().any { it.startsWith("| ") && it.contains(path) && it.contains("Not read: not loaded") })
        }
        val verdicts = Regex("^- \\*\\*.*\\*\\*: (Up|Down|Degraded)$")
        assertEquals(r.lines().filter { verdicts.matches(it) }.toString(), 0, r.lines().count { verdicts.matches(it) })
    }

    @Test
    fun `Health - parity - every row and every detail field of every page is in the report`() {
        val reads = arrayOf(
            HealthBoard.SNAPSHOT to ok(snapshot()),
            HealthBoard.WIREGUARD to ok(hubRead(wgPeer("10.0.0.10", "30 seconds ago", "QGsfr\u2026uz8="), wgPeer("10.0.0.99", "2 days ago", "ABCDE\u2026xyz="))),
        )
        val report = HealthReport.build(input(*reads))
        val filled = HealthBoard.In(vms, entries, HealthReport.filled(reads.toMap(), HealthBoard.sources(HealthBoard.SUMMARY, vms.map { it.id }).map { it.second }), now, peers)
        HealthBoard.PAGES.forEach { page ->
            val b = HealthBoard.build(page, filled)
            assertTrue("$page has rows", b.rows.isNotEmpty())
            b.rows.forEach { row ->
                assertTrue("$page ${row.title}", report.contains("- **${ReportMd.one(row.title)}**: ${row.stateWord}\n"))
                assertTrue("$page ${row.title} reason", report.contains("- **Reason:** ${ReportMd.one(row.reason)}\n"))
                row.facts.forEach { f -> assertTrue("$page ${row.title} ${f.key}", report.contains("- **${ReportMd.one(f.key)}:** ${ReportMd.one(f.value)}\n")) }
            }
            assertTrue("$page headline", report.contains("- **Headline:** ${ReportMd.one(b.headline)}\n"))
        }
    }

    @Test
    fun `Health - a failed source prints its real error and a kept copy is marked with its as-of`() {
        val r = HealthReport.build(input(HealthBoard.SNAPSHOT to Read(null, 0, "TIMEOUT: no answer"), HealthBoard.WIREGUARD to Read(hubRead(), now - 600_000, "NETWORK: mesh unreachable")))
        assertTrue(r, r.contains("Not read: TIMEOUT: no answer"))
        assertTrue(r, r.contains("Kept copy as of ") && r.contains("refresh failed: NETWORK: mesh unreachable"))
        assertTrue(r, r.contains("- **Refresh failed:** VM poller: TIMEOUT: no answer"))
    }

    // ── Health > Infra > the mesh peers by name, under their hub ──

    @Test
    fun `Infra - every declared peer is under its hub, by name, in every mesh it is a member of`() {
        val rows = peerRows(ok(hubRead(wgPeer("10.0.0.10", "30 seconds ago", "QGsfr\u2026uz8="))))
        assertTrue(rows.isNotEmpty())
        peers.meshes.forEach { m ->
            peers.peers.filter { it.meshes.containsKey(m.id) && it.id != m.hub }.forEach { p ->
                val row = rows.firstOrNull { it.id == "peer:${m.id}:${p.id}" }
                assertNotNull("${p.id} is under ${m.hub} in ${m.id}", row)
                assertTrue("${p.id} group ${row!!.group}", row.group.startsWith("${m.hub} \u00B7 "))
                assertEquals(p.id, row.title)
            }
        }
        listOf("samsung-a37", "surface-pro8", "termux").forEach { n -> assertTrue("$n", rows.any { it.title == n }) }
        assertTrue("samsung-s21 is named beside termux", rows.first { it.title == "termux" }.reason.contains("samsung-s21"))
    }

    @Test
    fun `Infra - fresh, stale and never are read from the handshake, with endpoint and rx tx`() {
        val rows = peerRows(ok(hubRead(wgPeer("10.0.0.10", "30 seconds ago", "QGsfr\u2026uz8="), wgPeer("10.0.0.3", "12 minutes ago", "8Fqo4\u2026kQs="), wgPeer("10.0.0.6", "never", ""))))
        fun row(id: String) = rows.first { it.id == "peer:wg0:$id" }
        val a37 = row("samsung-a37")
        assertEquals(Tone.UP, a37.tone)
        assertTrue(a37.reason, a37.reason.startsWith("fresh") && a37.reason.contains("198.51.100.7:51820") && a37.reason.contains("1 KiB received, 2 KiB sent"))
        assertEquals("30s", a37.metric)
        assertTrue(a37.facts.any { it.key == "Handshake state" && it.value == "fresh" })
        val mail = row("oci-mail")
        assertEquals(Tone.WARN, mail.tone)
        assertTrue(mail.reason, mail.reason.startsWith("stale"))
        assertEquals(Tone.DOWN, row("oci-apps").tone)
        assertTrue(row("oci-apps").facts.any { it.key == "Handshake state" && it.value == "never" })
        // a sleeping device is Idle (never a fault), a device the hub does not hold is flagged, a declared VM the hub does not hold is down
        val idle = row("surface-pro8")
        assertEquals(Tone.WARN, idle.tone)
        assertEquals("Absent", idle.stateWord)
    }

    @Test
    fun `Infra - a device with no handshake is Idle, not a fault and not up`() {
        val rows = peerRows(ok(hubRead(wgPeer("10.0.0.10", "never", "QGsfr\u2026uz8="))))
        val a37 = rows.first { it.id == "peer:wg0:samsung-a37" }
        assertEquals(Tone.UNKNOWN, a37.tone)
        assertEquals("Idle", a37.stateWord)
        assertTrue(a37.reason, a37.reason.startsWith("never"))
    }

    @Test
    fun `Infra - an undeclared peer is named by its key prefix and degrades`() {
        val rows = peerRows(ok(hubRead(wgPeer("10.0.0.99", "20 seconds ago", "ZYXWV\u2026abc="))))
        val u = rows.single { it.title.startsWith("undeclared") }
        assertEquals("undeclared ZYXWV", u.title)
        assertEquals(Tone.WARN, u.tone)
        assertEquals("Undeclared", u.stateWord)
        assertTrue(u.facts.any { it.key == "Key prefix" && it.value == "ZYXWV" })
        assertTrue(u.group.startsWith("oci-analytics \u00B7 "))
    }

    @Test
    fun `Infra - a retired peer is never shown as live, and is a fault only if the hub still holds it`() {
        val quiet = peerRows(ok(hubRead(wgPeer("10.0.0.10", "30 seconds ago", "QGsfr\u2026uz8="))))
        val retired = peers.peers.filter { it.status == "retired" }
        assertTrue(retired.isNotEmpty())
        retired.forEach { p ->
            quiet.filter { it.title == p.id }.also { assertTrue("${p.id} listed", it.isNotEmpty()) }.forEach {
                assertEquals(Tone.UNKNOWN, it.tone)
                assertEquals("Retired", it.stateWord)
                assertEquals("oci-analytics \u00B7 retired", it.group)
            }
        }
        val ip = peers.peers.first { it.id == "vault-backup" }.meshes.getValue("wg0").ip4
        val held = peerRows(ok(hubRead(wgPeer(ip, "10 seconds ago", "fHaza\u2026DE0="))))
        val v = held.first { it.id == "peer:wg0:vault-backup" }
        assertEquals(Tone.WARN, v.tone)
        assertTrue(v.reason, v.reason.contains("retired but the hub still holds it"))
        assertTrue(held.none { it.title.startsWith("undeclared") })
    }

    @Test
    fun `Infra - a hub that was not read leaves every peer Not read, never up or down`() {
        listOf(Read(null, 0, "TIMEOUT: no answer"), null).forEach { read ->
            val rows = peerRows(read).filter { it.group != "oci-analytics \u00B7 retired" && it.stateWord != "Standby" }
            assertTrue(rows.isNotEmpty())
            rows.forEach { assertEquals(it.id, Tone.UNKNOWN, it.tone); assertEquals("Not read", it.stateWord); assertTrue(it.reason, it.reason.contains("not read")) }
        }
        assertTrue(peerRows(Read(null, 0, "TIMEOUT: no answer")).first { it.stateWord == "Not read" }.reason.contains("TIMEOUT: no answer"))
    }

    @Test
    fun `Infra - with no SoT the mesh rows are the old ones and no peer row is invented`() {
        val body = hubRead(wgPeer("10.0.0.10", "30 seconds ago", "QGsfr\u2026uz8="))
        val rows = HealthBoard.meshRows(HealthBoard.In(vms, entries, mapOf(HealthBoard.WIREGUARD to ok(body)), now))
        assertTrue(rows.none { it.id.startsWith("peer:") })
        assertTrue(rows.single().facts.any { it.key == "10.0.0.10/32" })
    }

    @Test
    fun `Infra - the hub row names the peers it holds, a stranger by its key prefix`() {
        val row = HealthBoard.meshRows(input(HealthBoard.WIREGUARD to ok(hubRead(wgPeer("10.0.0.10", "30 seconds ago", "QGsfr\u2026uz8="), wgPeer("10.0.0.99", "20 seconds ago", "ZYXWV\u2026abc="))))).first { it.id == "mesh:oci-analytics" }
        assertTrue(row.facts.any { it.key == "samsung-a37" })
        assertTrue(row.facts.any { it.key == "undeclared ZYXWV" })
    }

    // ── VPN ──

    private fun read(p: String) = Json.parseToJsonElement(File(dir, p).readText()).jsonObject
    private val fw = VpnFramework.parse(read("data/vpn_framework.json"))
    private val meshJson = read("data/mesh.json")
    private val cfg = VpnModel.cfg(read("data/ops_maps.json"))
    private fun wgPeerM(ip: String, hs: String, endpoint: String) = NetLive.WgPeer(endpoint, listOf("$ip/32"), hs, "1 KiB")
    private val wg = listOf(NetLive.WgVm("oci-analytics", listOf(wgPeerM("10.0.0.9", "12 seconds ago", "203.0.113.7:40000"), wgPeerM("10.0.0.3", "20 seconds ago", "203.0.113.9:51820"), wgPeerM("10.1.0.9", "12 seconds ago", "203.0.113.7:40000"))))
    private val probes = listOf(VpnModel.Probe("relay", true, 40, "TLS-443 trusted"), VpnModel.Probe("cloudflare", false, 80, "gateway=off"))
    private val link = VpnFramework.Link(true, true, listOf("10.0.0.9", "10.1.0.9"), listOf("10.0.0.0/24", "10.1.0.0/24"), 1380, now)
    private val readings = VpnFramework.Readings(wg, "", now, probes, now, link, "", null, "the tunnel app is not installed", now)

    private fun vpn(r: VpnFramework.Readings = readings, recon: VpnPeers.Recon? = null, why: String = "not read yet") =
        VpnReport.build(VpnReport.In(fw, r, "", null, meshJson, cfg, peers, recon, why))

    @Test
    fun `VPN - the report has title, as-of, verdict and a section for every VPN page`() {
        val r = vpn()
        assertTrue(r.startsWith("# Cloud C3 VPN report\n"))
        assertTrue(r.contains("- **As of:** ") && r.contains("- **Verdict:** "))
        val at = listOf("Health", "Health > Probes", "Topo", "Tiers", "Peers", "Keys").map { r.indexOf("\n## $it\n") }
        assertTrue(at.toString(), at.all { it > 0 } && at == at.sorted())
        assertTrue(r.contains("\n## Console report"))
        // both meshes
        fw.meshes.forEach { m -> assertTrue(m.id, r.contains("Peers of ${m.id} (")) }
    }

    @Test
    fun `VPN - parity - every peer row and every field of its sheet is in the report, every declared peer is named`() {
        val r = vpn()
        val rows = VpnFramework.peers(fw, meshJson, readings, VpnFramework.BOTH, null)
        assertTrue(rows.isNotEmpty())
        rows.forEach { x ->
            assertTrue(x.name, r.contains("**${x.name}**"))
            VpnPeers.sheet(x, peers).forEach { (k, v) -> assertTrue("${x.name} $k", r.contains("- **${ReportMd.one(k)}:** ${ReportMd.one(v)}\n")) }
        }
        peers.peers.filter { it.status != "standby" }.forEach { p -> assertTrue("${p.id} is in the report", r.contains(p.id)) }
        peers.peers.filter { it.status == "standby" }.forEach { assertTrue(r.contains("Standby, not a peer: ${it.id}")) }
        // the pages' own verdicts, tiers and keys
        val cells = VpnFramework.evaluate(fw, readings)
        fw.meshes.forEach { m -> assertTrue(r.contains(VpnFramework.verdict(fw, cells, m.id).text)) }
        VpnFramework.tierCards(fw, cells, readings).forEach { k -> assertTrue(k.tier.id, r.contains("**${k.tier.id} ${k.tier.label}**: ${k.state}")) }
        VpnFramework.keys(fw, meshJson, cells, readings).forEach { k -> assertTrue(k.id, r.contains("**${ReportMd.one(k.label)}**")) }
        // the older export text is reused verbatim (its own public-address masking)
        assertTrue(r.contains(VpnFramework.text(fw, cells, readings, VpnFramework.BOTH, "").lines().first()))
    }

    @Test
    fun `VPN - nothing read - Not read with the error, never a verdict of up`() {
        val r = vpn(VpnFramework.Readings(nowMs = now))
        assertTrue(r, r.contains("| hub read (GET /security/wireguard) | Not read: not read yet |"))
        assertTrue(r, r.contains("- **Present on the hub:** Not read"))
        assertTrue(r, r.contains("Reconciler:** Not read: not read yet"))
        assertFalse(r, Regex("- \\*\\*Present on the hub:\\*\\* (yes|NO)").containsMatchIn(r))
    }

    @Test
    fun `no report holds a key beyond the fingerprints`() {
        val full = Regex("[A-Za-z0-9+/]{43}=")
        val keys = (File(dir, "data/mesh_peers.json").readText() + File(dir, "data/mesh.json").readText()).let { t -> full.findAll(t).map { it.value }.toSet() }
        assertTrue("the SoT mirrors do hold public keys, so this test means something", keys.isNotEmpty())
        val vpnText = vpn()
        val health = HealthReport.build(input(HealthBoard.WIREGUARD to ok(hubRead(wgPeer("10.0.0.10", "30 seconds ago", "QGsfr\u2026uz8=")))))
        val routing = RoutingReport.build(routingIn())
        listOf(vpnText, health, routing).forEach { text ->
            keys.forEach { k -> assertFalse(text.contains(k)) }
            assertFalse(full.containsMatchIn(text))
        }
        assertTrue("the displayed fingerprints stay", vpnText.contains("8Fqo4\u2026kQs="))
        assertTrue(health.contains("QGsfr\u2026uz8="))
    }

    // ── Routing ──

    private val decl = DeclEdit.parse(File(dir, "data/routing_decl.json").readText())
    private val endpoints = FleetEndpoints.parse(File(dir, "data/api_providers.json").readText())

    private fun routingRows(file: String): List<Map<String, String>> =
        Json.parseToJsonElement(File(dir, file).readText()).jsonArray.map { it.jsonObject }.map { o -> o.mapValues { (_, v) -> runCatching { v.jsonPrimitive.content }.getOrDefault("") } }

    private val pubRows = RoutingModel.publicRows(routingRows("data/services_public.json").map { s ->
        RoutingModel.PubIn(s["name"].orEmpty(), s["service"].orEmpty(), s["vm"].orEmpty(), s["public_url"].orEmpty(), s["auth"].orEmpty(), s["private_dns"].orEmpty(), s["category"].orEmpty())
    }, endpoints)
    private val privRows = RoutingModel.privateRows(routingRows("data/services_private.json").map { s ->
        RoutingModel.PrivIn(s["name"].orEmpty(), s["service"].orEmpty(), s["vm"].orEmpty(), s["private_dns"].orEmpty(), s["protocol"].orEmpty(), s["category"].orEmpty(), s["db_engine"].orEmpty())
    }, endpoints)

    private fun result(status: Int?, observed: RoutingModel.Observed) = RoutingModel.Result(status, 42, 30, observed, "", now - 5_000)

    private fun routingIn(probed: Boolean = false): RoutingReport.In {
        val res = if (probed) pubRows.take(3).associate { it.key to result(200, RoutingModel.Observed.OPEN) } else emptyMap()
        return RoutingReport.In(
            now, decl, fw, pubRows, res, if (probed) now - 5_000 else 0L, privRows, emptyMap(), 0L,
            if (probed) mapOf(decl.dns.records.first().id to listOf("192.0.2.1")) else emptyMap(), emptyMap(), if (probed) now - 5_000 else 0L, "",
            RoutingReport.caddyRows(decl.caddy), emptyMap(), 0L,
        )
    }

    @Test
    fun `Routing - title, as-of, verdict and one section per page`() {
        val r = RoutingReport.build(routingIn())
        assertTrue(r.startsWith("# Cloud C3 Routing report\n"))
        assertTrue(r.contains("- **As of:** ") && r.contains("- **Verdict:** "))
        val at = listOf("Public", "Private", "DNS", "Caddy").map { r.indexOf("\n## $it\n") }
        assertTrue(at.toString(), at.all { it > 0 } && at == at.sorted())
    }

    @Test
    fun `Routing - parity - every endpoint, record and route is in the report with every field of its sheet`() {
        val probed = routingIn(probed = true)
        val r = RoutingReport.build(probed)
        pubRows.forEach { row ->
            assertTrue(row.name, r.contains("**${ReportMd.one(row.name)}**: ${RoutingReport.probeLine(RoutingModel.Kind.PUBLIC, row, probed.publicResults[row.key], now)}"))
            RoutingReport.probeSheet(row, probed.publicResults[row.key], now).forEach { s -> s.facts.forEach { f -> assertTrue("${row.name} ${f.key}", r.contains("- **${ReportMd.one(f.key)}:** ${ReportMd.one(f.value)}\n")) } }
        }
        privRows.forEach { row -> assertTrue(row.name, r.contains("**${ReportMd.one(row.name)}**: ${RoutingReport.probeLine(RoutingModel.Kind.PRIVATE, row, null, now)}")) }
        val drifts = RoutingReport.drifts(decl.dns, probed.answers)
        decl.dns.records.forEach { rec ->
            val z = decl.dns.zones.firstOrNull { it.id == rec.zone }
            assertTrue(rec.id, r.contains("**${ReportMd.one(rec.name)}  ${rec.type}**: ${rec.value}"))
            RoutingReport.recordSheet(rec, z, drifts.getValue(rec.id), probed.answers[rec.id], probed.why[rec.id]).forEach { s -> s.facts.forEach { f -> assertTrue("${rec.id} ${f.key}", r.contains("- **${ReportMd.one(f.key)}:** ${ReportMd.one(f.value)}\n")) } }
        }
        decl.dns.settings.forEach { assertTrue(it.id, r.contains("**${ReportMd.one(it.label)}**: ${it.value}")) }
        decl.caddy.routes.forEach { route ->
            assertTrue(route.id, r.contains("**${ReportMd.one(route.host + route.basePath)}**"))
            RoutingReport.routeSheet(route, null).forEach { s -> s.facts.forEach { f -> assertTrue("${route.id} ${f.key}", r.contains("- **${ReportMd.one(f.key)}:** ${ReportMd.one(f.value)}\n")) } }
        }
        decl.caddy.gates.forEach { assertTrue(it.id, r.contains("**${ReportMd.one(it.host)}  ${it.scope}**")) }
    }

    @Test
    fun `Routing - nothing probed or read is Not read, never up or down`() {
        val r = RoutingReport.build(routingIn())
        assertTrue(r, r.contains("- **Probe run:** Not read: not run yet"))
        assertTrue(r, r.contains("- **Live answers:** Not read: not run yet"))
        assertTrue(r, r.contains("- **Live status:** Not read: not run yet"))
        val row = pubRows.first()
        assertTrue(r.contains("not probed"))
        assertTrue(r.contains("- **Gate observed:** not probed"))
        assertTrue(r.contains("- **Live answer:** Not read: not read yet"))
        assertFalse(r, r.lines().any { it.contains("**${ReportMd.one(row.name)}**") && it.contains("observed open") })
    }

    // ── the actions ──

    @Test
    fun `the actions - Copy puts the report on the clipboard, Export names the file and hands it to the file picker`() {
        val copied = ArrayList<String>()
        val saved = ArrayList<Pair<String, String>>()
        val c = ReportController(CoroutineScope(Dispatchers.Unconfined), "health", { "# T\nbody\n" }, { copied += it; true }, { n, t -> saved += n to t }, { now })
        c.copy()
        assertEquals(listOf("# T\nbody\n"), copied)
        assertTrue(c.note, c.note.startsWith("report copied"))
        assertFalse(c.busy)
        c.export()
        assertEquals(1, saved.size)
        assertEquals(ReportMd.fileName("health", now), saved.single().first)
        assertEquals("# T\nbody\n", saved.single().second)
        assertTrue(c.note, c.note.contains(saved.single().first))
    }

    @Test
    fun `the actions - a report that cannot be built says why and does nothing else`() {
        val copied = ArrayList<String>()
        val c = ReportController(CoroutineScope(Dispatchers.Unconfined), "vpn", { throw IllegalStateException("no hub") }, { copied += it; true }, { _, _ -> }, { now })
        c.copy()
        assertTrue(copied.isEmpty())
        assertTrue(c.note, c.note.startsWith("report failed: IllegalStateException: no hub"))
        assertFalse(c.busy)
    }

    @Test
    fun `the actions are wired in the three places the report is offered`() {
        val pages = File(dir, "app/src/main/java/com/diegonmarcos/cloudc3/pages")
        fun src(n: String) = File(pages, n).readText()
        assertTrue(src("HealthPages.kt").contains("rememberReport(HealthReport.KIND)") && src("HealthPages.kt").contains("ReportBar(report"))
        assertTrue(src("HealthPages.kt").contains("b.page == HealthBoard.SUMMARY && report != null"))
        assertTrue(src("VpnPages.kt").contains("rememberReport(VpnReport.KIND)") && src("VpnPages.kt").contains("ReportBar(report"))
        assertTrue(src("RoutingPages.kt").contains("rememberReport(RoutingReport.KIND)") && src("RoutingPages.kt").contains("ReportBar(report"))
        // the three reports are built only through the one helper
        listOf("HealthMdReport.kt", "VpnReport.kt", "RoutingReport.kt").forEach { assertTrue(it, src(it).contains("ReportMd.Doc(")) }
    }
}
