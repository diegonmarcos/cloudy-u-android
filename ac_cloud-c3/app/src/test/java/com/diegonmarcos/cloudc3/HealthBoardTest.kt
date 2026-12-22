package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.ContainersModel
import com.diegonmarcos.cloudc3.pages.EnginesModel
import com.diegonmarcos.cloudc3.pages.HealthBoard
import com.diegonmarcos.cloudc3.pages.HealthBoard.Read
import com.diegonmarcos.cloudc3.pages.HealthBoard.Tone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2155 Obsv > Health, the model: every sub-page (Infra, Services, Containers, Engines, and Summary over them) reads the REAL state of its own
 * source. Each test feeds the answer text of a source and flips ONE field of it: the row's tone follows that field and nothing else, a source
 * that was not read is "not read" (never up, never down), and a kept copy is shown with the real error of the failed refresh.
 * The VMs and containers are this repository's own declaration (data/fleet_slice.json, data/containers_declared.json); live values are fake.
 */
class HealthBoardTest {
    private val dir = FleetFixtures.moduleDir()
    private val vms = FleetFixtures.slice().vms.filter { it.wgIp != null }
    private val entries = ContainersModel.parse(File(dir, "data/containers_declared.json").readText())!!.entries
    private val vm = vms.first { v -> entries.count { it.host == v.alias && it.role != "repo" } >= 2 }
    private val other = vms.first { it.id != vm.id }
    private val ctr = entries.filter { it.host == vm.alias && it.role != "repo" }.take(2).map { it.name }
    private val now = 1_800_000_000_000L

    private fun input(vararg reads: Pair<String, Read>) = HealthBoard.In(vms, entries, reads.toMap(), now)
    private fun ok(body: String, ageMs: Long = 60_000) = Read(body, now - ageMs)
    private fun row(rows: List<HealthBoard.Row>, id: String) = rows.first { it.id == id }

    // ── the answers, as the c3 API gives them ───────────────────────────────

    private fun snapshot(reachable: Boolean, memPct: Double = 40.0, error: String = "") =
        """{"snapshot":{"timestamp":"2026-12-17T10:00:00Z","vms":[{"vm":"${vm.id}","reachable":$reachable,"latency_ms":34,"mem":{"usedMb":400,"totalMb":1000,"percent":$memPct},"error":"$error","containers":[{"name":"${ctr[0]}","state":"running","cpu":1.5,"mem":12.5}]}]},"age_s":20}"""

    private fun wg(vararg peers: Pair<String, String>) = """[{"vm":"${vm.alias}","peers":[""" +
        peers.joinToString(",") { (ip, hs) -> """{"endpoint":"198.51.100.7:51820","allowedIps":"$ip/32","latestHandshake":"$hs","transfer":"1 KiB received, 2 KiB sent"}""" } + "]}]"

    private fun channel(id: String, section: String, status: String, reason: String? = null, since: Long? = null, tls: Long? = null, release: String? = null, crashes: Int? = null) =
        """{"id":"$id","section":"$section","kind":"app","name":"$id","label":"$id","group":"Apps","desc":"d","source":"s","status":"$status",""" +
            """"status_reason":${reason?.let { "\"$it\"" } ?: "null"},"status_since":${since ?: "null"},"last_check":${now - 30_000},"latency_ms":120,"http":200,"tls_days":${tls ?: "null"},"release_at":${release?.let { "\"$it\"" } ?: "null"},"crashes":${crashes ?: "null"},""" +
            """"probes":["http (backend:news) http://news.mesh.example.org:3019/health","release https://github.com/example/app/releases/download/latest/App.apk","crash_rate $id"],"count_7d":0,"times":[]}"""

    private fun channels(vararg rows: String) = """{"generated_at":"t","key_held":true,"last_probe_run":${now - 180_000},"last_report":null,"rows":[${rows.joinToString(",")}],"skipped":[]}"""

    private fun deployed(vararg boxes: Pair<String, String>) = """[{"vm":"${vm.id}","containers":[""" +
        boxes.joinToString(",") { (n, st) -> """{"name":"$n","status":"$st","image":"ghcr.io/example/$n:1"}""" } + "]}]"

    private fun workflowRuns(status: String, conclusion: String) =
        """{"workflow_runs":[{"id":7,"status":"$status","conclusion":"$conclusion","created_at":"2026-12-17T09:00:00Z","updated_at":"2026-12-17T09:01:30Z","event":"push"}]}"""

    // ── Infra ───────────────────────────────────────────────────────────────

    @Test fun `Infra - a VM row is the poller's own reading of that VM`() {
        fun vmRow(body: String) = row(HealthBoard.infraRows(input(HealthBoard.SNAPSHOT to ok(body))), "vm:${vm.id}")
        val up = vmRow(snapshot(true))
        assertEquals(Tone.UP, up.tone)
        assertTrue(up.reason, up.reason.contains("34 ms") && up.reason.contains("memory 40%"))
        val down = vmRow(snapshot(false, error = "ssh timeout"))
        assertEquals(Tone.DOWN, down.tone)
        assertEquals("unreachable: ssh timeout", down.reason)
        assertEquals("memory at the limit degrades a reachable VM", Tone.WARN, vmRow(snapshot(true, memPct = 95.0)).tone)
        assertEquals("a VM the snapshot does not list is not read, never up", Tone.UNKNOWN, row(HealthBoard.infraRows(input(HealthBoard.SNAPSHOT to ok(snapshot(true)))), "vm:${other.id}").tone)
    }

    @Test fun `Infra - disk and uptime come from df and the uptime report`() {
        val disk = """[{"vm":"${vm.id}","alias":"${vm.alias}","resources":{"diskTotal":"45G","diskUsed":"43G","diskPercent":"96%"}}]"""
        val uptime = """{"windowHours":24,"vms":[{"vm":"${vm.id}","checks":10,"up":9,"down":1,"uptimePercent":90}]}"""
        val r = row(HealthBoard.infraRows(input(HealthBoard.SNAPSHOT to ok(snapshot(true)), HealthBoard.disk(vm.id) to ok(disk), HealthBoard.VM_UPTIME to ok(uptime))), "vm:${vm.id}")
        assertEquals("a full disk degrades the VM", Tone.WARN, r.tone)
        assertTrue(r.reason, r.reason.contains("disk 96%"))
        assertEquals("90% 24h", r.metric)
        assertTrue(r.facts.any { it.key == "Disk" && it.value == "43G / 45G (96%)" })
        assertTrue(r.facts.any { it.key == "Uptime 24 h" && it.value.contains("9 up, 1 down of 10 checks") })
        // without the two reads the row says so, it does not invent a number
        val bare = row(HealthBoard.infraRows(input(HealthBoard.SNAPSHOT to ok(snapshot(true)))), "vm:${vm.id}")
        assertEquals("", bare.metric)
        assertTrue(bare.facts.first { it.key == "Disk" }.value.startsWith("not read"))
    }

    @Test fun `Infra - with no snapshot every VM is not read, with the real error`() {
        val rows = HealthBoard.infraRows(input(HealthBoard.SNAPSHOT to Read(null, 0, "NETWORK: mesh unreachable")))
        vms.forEach { v ->
            val r = row(rows, "vm:${v.id}")
            assertEquals(Tone.UNKNOWN, r.tone)
            assertTrue(r.reason, r.reason.contains("NETWORK: mesh unreachable"))
        }
        val idle = """{"snapshot":null,"age_s":null,"reason":"the poller has not completed a tick since the API started"}"""
        assertTrue(row(HealthBoard.infraRows(input(HealthBoard.SNAPSHOT to ok(idle))), "vm:${vm.id}").reason.contains("has not completed a tick"))
    }

    @Test fun `Infra - the mesh row is wg show - a stale VM link degrades it, a sleeping device does not`() {
        val vmIp = other.wgIp!!
        val device = "192.0.2.77"
        fun mesh(vararg p: Pair<String, String>) = row(HealthBoard.meshRows(input(HealthBoard.WIREGUARD to ok(wg(*p)))), "mesh:${vm.alias}")
        assertEquals(Tone.UP, mesh(vmIp to "30 seconds ago", device to "2 days ago").tone)
        val stale = mesh(vmIp to "12 minutes ago", device to "10 seconds ago")
        assertEquals(Tone.WARN, stale.tone)
        assertEquals("stale link to $vmIp", stale.reason)
        assertEquals(Tone.DOWN, mesh(vmIp to "never", device to "3 hours ago").tone)
        assertEquals("no peers read is not read", Tone.UNKNOWN, mesh().tone)
        val none = HealthBoard.meshRows(input(HealthBoard.WIREGUARD to Read(null, 0, "TIMEOUT: no answer")))
        assertEquals(listOf(Tone.UNKNOWN), none.map { it.tone })
        assertTrue(none.single().reason.contains("TIMEOUT: no answer"))
    }

    // ── Services ────────────────────────────────────────────────────────────

    @Test fun `Services - a row is the prober's state of that app or website, with the failing dependency`() {
        val why = "backend:news http://news.mesh.example.org:3019/health: connection refused"
        val body = channels(
            channel("app:up", "apps", "up"), channel("app:down", "apps", "down", why, since = now - 7_200_000), channel("web:new", "websites", "unknown"),
            channel("web:cert", "websites", "up", tls = 3), channel("infra:topic", "infra", "down", "a message topic"),
        )
        val rows = HealthBoard.serviceRows(input(HealthBoard.CHANNELS to ok(body)), HealthBoard.APPS) + HealthBoard.serviceRows(input(HealthBoard.CHANNELS to ok(body)), HealthBoard.WEBS)
        assertEquals("only apps and websites are services", listOf("svc:app:up", "svc:app:down", "svc:web:new", "svc:web:cert"), rows.map { it.id })
        assertEquals(Tone.UP, row(rows, "svc:app:up").tone)
        assertEquals("all backends up", row(rows, "svc:app:up").reason)
        val down = row(rows, "svc:app:down")
        assertEquals(Tone.DOWN, down.tone)
        assertEquals("the reason is the failing dependency the prober recorded", why, down.reason)
        assertEquals("2h", down.metric)
        assertEquals(now - 7_200_000, down.since)
        assertEquals(Tone.UNKNOWN, row(rows, "svc:web:new").tone)
        assertEquals("not probed yet", row(rows, "svc:web:new").reason)
        assertEquals("an expiring certificate degrades an up service", Tone.WARN, row(rows, "svc:web:cert").tone)
        assertEquals(listOf("Apps", "Apps", "Websites", "Websites"), rows.map { it.group })
        assertTrue(down.facts.any { it.key == "Backend news" && it.value == "http http://news.mesh.example.org:3019/health" })
        // flipping the one field flips the one row
        val healed = HealthBoard.serviceRows(input(HealthBoard.CHANNELS to ok(channels(channel("app:down", "apps", "up")))), HealthBoard.APPS)
        assertEquals(Tone.UP, healed.single().tone)
    }

    @Test fun `Services - every app carries its backend, release and crash status - the fields the Alerts pages listed, none lost`() {
        val why = "backend:news http://news.mesh.example.org:3019/health: connection refused"
        val body = channels(
            channel("app:ok", "apps", "up", release = "2026-12-14T10:00:00Z", crashes = 0),
            channel("app:bad", "apps", "down", why, since = now - 3_600_000, release = "2026-12-01T10:00:00Z", crashes = 7),
            channel("app:bare", "apps", "unknown"),
        )
        val rows = HealthBoard.serviceRows(input(HealthBoard.CHANNELS to ok(body)), HealthBoard.APPS)
        // parity: the per-app fields of the removed Alerts columns and detail (status, status_reason, status_since, last_check, latency_ms, http, tls_days, release_at, crashes, probes)
        assertEquals(listOf("status", "status_reason", "status_since", "last_check", "latency_ms", "http", "tls_days", "release_at", "crashes", "probes"), HealthBoard.SERVICE_FIELDS.map { it.first })
        rows.forEach { r -> HealthBoard.SERVICE_FIELDS.forEach { (field, fact) -> assertTrue("${r.id} lost $field ($fact)", r.facts.any { it.key == fact && it.value.isNotBlank() }) } }
        val ok = row(rows, "svc:app:ok")
        assertEquals(Tone.UP, ok.tone)
        assertTrue(ok.reason, ok.reason.startsWith("all backends up · release ") && ok.reason.endsWith(" · 0 crashes"))
        fun fact(r: HealthBoard.Row, k: String) = r.facts.first { it.key == k }.value
        assertEquals("Up (prober: up)", fact(ok, "State"))
        assertEquals("120 ms", fact(ok, "Latency"))
        assertEquals("200", fact(ok, "HTTP"))
        assertTrue(fact(ok, "Release"), fact(ok, "Release").startsWith("2026-12-14 ("))
        assertEquals("0", fact(ok, "Crashes 24 h"))
        assertEquals("3 declared, 1 backend", fact(ok, "Checks"))
        assertEquals("http http://news.mesh.example.org:3019/health", fact(ok, "Backend news"))
        assertTrue(fact(ok, "Check release").endsWith("/App.apk"))
        assertEquals("app:ok", fact(ok, "Check crash_rate"))
        assertTrue(ok.metric.isNotBlank())
        val bad = row(rows, "svc:app:bad")
        assertEquals(Tone.DOWN, bad.tone)
        assertTrue("the failing backend with its URL and the reason leads the line", bad.reason.startsWith(why))
        assertTrue(bad.reason, bad.reason.endsWith(" · 7 crashes") && bad.reason.contains(" · release "))
        assertEquals(why, fact(bad, "Reason"))
        assertEquals("7", fact(bad, "Crashes 24 h"))
        assertEquals("1h", bad.metric)
        val bare = row(rows, "svc:app:bare")
        assertEquals(Tone.UNKNOWN, bare.tone)
        assertEquals("a field the prober did not report says so, it is not dropped and not invented", HealthBoard.NOT_REPORTED, fact(bare, "Release"))
        assertEquals(HealthBoard.NOT_REPORTED, fact(bare, "Crashes 24 h"))
        assertEquals(HealthBoard.NOT_REPORTED, fact(bare, "In this state since"))
    }

    @Test fun `an app with a down backend is red on Services and on Summary, and the counts include it`() {
        val why = "backend:news http://news.mesh.example.org:3019/health: connection refused"
        val i = input(HealthBoard.CHANNELS to ok(channels(channel("app:bad", "apps", "down", why, since = now - 60_000), channel("app:ok", "apps", "up"))))
        val services = HealthBoard.build(HealthBoard.APPS, i)
        assertEquals(Tone.DOWN, services.tone)
        assertEquals(1, services.counts[Tone.DOWN])
        assertEquals(Tone.DOWN, services.rows.first { it.id == "svc:app:bad" }.tone)
        val summary = HealthBoard.build(HealthBoard.SUMMARY, i)
        assertEquals(Tone.DOWN, summary.tone)
        assertEquals("Down", summary.headline)
        assertEquals(1, summary.counts[Tone.DOWN])
        assertEquals(Tone.DOWN, summary.rows.first { it.id == HealthBoard.areaRowId(HealthBoard.APPS) }.tone)
        val problem = summary.rows.first { it.id == "svc:app:bad" }
        assertEquals(Tone.DOWN, problem.tone)
        assertEquals(HealthBoard.APPS, problem.page)
        assertTrue(problem.reason, problem.reason.startsWith(why))
        // the backend answers again: nothing is red any more
        val healed = input(HealthBoard.CHANNELS to ok(channels(channel("app:bad", "apps", "up"), channel("app:ok", "apps", "up"))))
        assertEquals(0, HealthBoard.build(HealthBoard.SUMMARY, healed).counts[Tone.DOWN])
        assertEquals(Tone.UP, HealthBoard.build(HealthBoard.APPS, healed).tone)
    }

    @Test fun `Services - not read is one row that says why, and the probe line names the run and its source`() {
        val none = HealthBoard.serviceRows(input(HealthBoard.CHANNELS to Read(null, 0, "NETWORK: mesh unreachable")), HealthBoard.APPS)
        assertEquals(listOf(Tone.UNKNOWN), none.map { it.tone })
        assertTrue(none.single().reason.contains("NETWORK: mesh unreachable"))
        assertEquals("", HealthBoard.probeLine(input()))
        val line = HealthBoard.probeLine(input(HealthBoard.CHANNELS to ok(channels(channel("a", "apps", "up"), channel("b", "apps", "down", "x"), channel("c", "websites", "up")))))
        assertTrue(line, line.startsWith("Last probe run ") && line.contains("(3m ago) by the c3 API prober"))
        assertTrue(line, line.endsWith("apps 1 up, 1 down · websites 1 up, 0 down"))
    }

    // ── Containers ──────────────────────────────────────────────────────────

    private fun ctrRow(vararg reads: Pair<String, Read>, name: String = ctr[0]) = row(HealthBoard.containerRows(input(*reads)), "ctr:${vm.id}/$name")

    @Test fun `Containers - a row is docker ps of its VM for that declared container`() {
        val path = HealthBoard.deployed(vm.id)
        assertEquals(Tone.UP, ctrRow(path to ok(deployed(ctr[0] to "Up 3 days (healthy)"))).tone)
        assertEquals("Up 3 days (healthy)", ctrRow(path to ok(deployed(ctr[0] to "Up 3 days (healthy)"))).reason)
        assertEquals(Tone.DOWN, ctrRow(path to ok(deployed(ctr[0] to "Up 2 hours (unhealthy)"))).tone)
        assertEquals(Tone.DOWN, ctrRow(path to ok(deployed(ctr[0] to "Exited (1) 5 minutes ago"))).tone)
        assertEquals(Tone.DOWN, ctrRow(path to ok(deployed(ctr[0] to "Restarting (1) 3 seconds ago"))).tone)
        assertEquals(Tone.WARN, ctrRow(path to ok(deployed(ctr[0] to "Up 5 seconds (health: starting)"))).tone)
        val missing = ctrRow(path to ok(deployed(ctr[0] to "Up 3 days")), name = ctr[1])
        assertEquals(Tone.DOWN, missing.tone)
        assertEquals("declared, not running", missing.reason)
    }

    @Test fun `Containers - an unreadable VM is not read, restarts degrade, an undeclared container is listed`() {
        val path = HealthBoard.deployed(vm.id)
        val blind = ctrRow(path to ok("""[{"vm":"${vm.id}","error":"ssh: connect timed out"}]"""))
        assertEquals(Tone.UNKNOWN, blind.tone)
        assertEquals("VM not read: ssh: connect timed out", blind.reason)
        val failed = ctrRow(path to Read(null, 0, "NETWORK: mesh unreachable"))
        assertEquals(Tone.UNKNOWN, failed.tone)
        assertTrue(failed.reason, failed.reason.contains("NETWORK: mesh unreachable"))
        assertEquals("a VM whose docker ps was not asked yet is not read", Tone.UNKNOWN, ctrRow().tone)
        val flapping = """{"services":[{"vm":"${vm.id}","name":"${ctr[0]}","uptime_pct":97.5,"state":"running","restarts":4,"ooms":0,"observed_s":86400,"last_event":"t"}]}"""
        val r = ctrRow(path to ok(deployed(ctr[0] to "Up 2 hours (healthy)")), HealthBoard.SVC_UPTIME to ok(flapping))
        assertEquals(Tone.WARN, r.tone)
        assertTrue(r.reason, r.reason.contains("4 restarts"))
        assertTrue(r.facts.any { it.key == "Restarts 24 h" && it.value == "4" })
        assertTrue(r.facts.any { it.key == "Health" && it.value == "healthy" })
        val stats = ctrRow(path to ok(deployed(ctr[0] to "Up 2 hours")), HealthBoard.SNAPSHOT to ok(snapshot(true)))
        assertEquals("mem 12.5%", stats.metric)
        val extra = ctrRow(path to ok(deployed("zz-not-declared" to "Up 1 hour")), name = "zz-not-declared")
        assertEquals(Tone.UP, extra.tone)
        assertEquals("Up 1 hour · not declared", extra.reason)
        assertEquals(vm.alias, extra.group)
    }

    // ── Engines ─────────────────────────────────────────────────────────────

    @Test fun `Engines - a row is the engine's own report or its workflow's last run`() {
        val mail = EnginesModel.ENGINES.first { it.id == "mail" }
        val body = File(dir, "test/fixtures/cloud_mail_full.json").readText()
        val r = row(HealthBoard.engineRows(input(HealthBoard.report(mail.family!!) to ok(body))), "engine:mail")
        assertEquals("the real mail report fails 8 checks", Tone.DOWN, r.tone)
        assertEquals("FAIL · pass 48 · warn 21 · fail 8", r.reason)
        assertEquals("Run", r.action)
        assertTrue(r.facts.any { it.key == "Phase path_checks" })
        assertTrue("failing checks are listed with their evidence", r.facts.any { it.key.startsWith("FAIL ") || it.key.startsWith("WARN ") })
        val gone = row(HealthBoard.engineRows(input(HealthBoard.report(mail.family!!) to Read(null, 0, "NOT_FOUND: no such route"))), "engine:mail")
        assertEquals(Tone.UNKNOWN, gone.tone)
        assertTrue(gone.reason, gone.reason.startsWith("no verdict: "))
        val wf = EnginesModel.ENGINES.first { it.id == "leak-scan" }
        fun leak(status: String, conclusion: String) = row(HealthBoard.engineRows(input(HealthBoard.github(wf.workflow!!) to ok(workflowRuns(status, conclusion)))), "engine:leak-scan")
        assertEquals(Tone.UP, leak("completed", "success").tone)
        assertEquals(Tone.DOWN, leak("completed", "failure").tone)
        assertEquals("a run in flight has no verdict yet", Tone.UNKNOWN, leak("in_progress", "").tone)
        assertTrue(leak("completed", "failure").facts.any { it.key == "Run" && it.value.contains("#7") })
        val quota = row(HealthBoard.engineRows(input(HealthBoard.github(wf.workflow!!) to Read(null, 0, "RATE_LIMITED: GitHub was not read from this phone"))), "engine:leak-scan")
        assertEquals(Tone.UNKNOWN, quota.tone)
        assertTrue(quota.reason, quota.reason.contains("quota"))
        val analytics = row(HealthBoard.engineRows(input()), "engine:analytics")
        assertEquals("an engine with no report has no verdict and no action", Tone.UNKNOWN, analytics.tone)
        assertEquals("", analytics.action)
        assertEquals(EnginesModel.ENGINES.map { "engine:${it.id}" }, HealthBoard.engineRows(input()).map { it.id })
    }

    // ── no proxy, kept copies, the stamp ────────────────────────────────────

    @Test fun `no page reads a state it was not given - with nothing read no row is up, degraded or down`() {
        HealthBoard.AREAS.forEach { a ->
            val rows = HealthBoard.areaRows(a, input())
            assertTrue("$a lists rows", rows.isNotEmpty())
            assertEquals("$a with no source read", emptyList<String>(), rows.filter { it.tone != Tone.UNKNOWN }.map { it.id })
        }
        val s = HealthBoard.build(HealthBoard.SUMMARY, input())
        assertEquals(Tone.UNKNOWN, s.tone)
        assertEquals("Not read", s.headline)
        assertEquals(0, (s.counts[Tone.UP] ?: 0) + (s.counts[Tone.DOWN] ?: 0) + (s.counts[Tone.WARN] ?: 0))
    }

    @Test fun `a kept copy is shown with the real error of the failed refresh`() {
        val i = input(HealthBoard.SNAPSHOT to Read(snapshot(true), now - 600_000, "NETWORK: mesh unreachable"))
        assertEquals("the kept answer still draws the row", Tone.UP, row(HealthBoard.infraRows(i), "vm:${vm.id}").tone)
        val st = HealthBoard.stamp(HealthBoard.INFRA, i)
        assertEquals(now - 600_000, st.asOf)
        assertEquals(listOf("VM poller: NETWORK: mesh unreachable"), st.errors)
        assertTrue("the other sources are still being read", st.pending)
        assertTrue(HealthBoard.stampText(st, now), HealthBoard.stampText(st, now).startsWith("as of ") && HealthBoard.stampText(st, now).contains("(10m ago)"))
    }

    @Test fun `the stamp is the oldest answer shown, reading while nothing answered, not read when everything failed`() {
        assertEquals("reading...", HealthBoard.stampText(HealthBoard.stamp(HealthBoard.APPS, input()), now))
        val failed = HealthBoard.stamp(HealthBoard.APPS, input(HealthBoard.CHANNELS to Read(null, 0, "403")))
        assertEquals("not read", HealthBoard.stampText(failed, now))
        assertEquals(listOf("prober: 403"), failed.errors)
        val two = HealthBoard.stamp(HealthBoard.CONTAINERS, input(HealthBoard.SNAPSHOT to ok("{}", 30_000), HealthBoard.SVC_UPTIME to ok("{}", 900_000)))
        assertEquals(now - 900_000, two.asOf)
        assertEquals("just now", HealthBoard.ago(now, now - 5_000))
        assertEquals("3h ago", HealthBoard.ago(now, now - 3 * 3_600_000L))
        assertEquals("2 down · 1 up", HealthBoard.countsText(mapOf(Tone.DOWN to 2, Tone.WARN to 0, Tone.UNKNOWN to 0, Tone.UP to 1)))
    }

    // ── Summary ─────────────────────────────────────────────────────────────

    @Test fun `Summary - the verdict and counts are the four areas, problems most fundamental first, each keeping its own page and id`() {
        val i = input(
            HealthBoard.SNAPSHOT to ok(snapshot(false, error = "ssh timeout")),
            HealthBoard.CHANNELS to ok(channels(channel("app:down", "apps", "down", "backend: connection refused", since = now - 60_000), channel("app:up", "apps", "up"))),
            // every declared container of the VM runs, one of them unhealthy
            HealthBoard.deployed(vm.id) to ok(deployed(*entries.filter { it.host == vm.alias && it.role != "repo" }.map { it.name to (if (it.name == ctr[0]) "Up 2 hours (unhealthy)" else "Up 2 hours") }.toTypedArray())),
        )
        val s = HealthBoard.build(HealthBoard.SUMMARY, i)
        assertEquals(Tone.DOWN, s.tone)
        assertEquals("Down", s.headline)
        assertEquals(HealthBoard.AREAS.map { HealthBoard.areaRowId(it) }, s.rows.take(HealthBoard.AREAS.size).map { it.id })
        assertEquals(HealthBoard.AREAS, s.rows.take(HealthBoard.AREAS.size).map { it.page })
        val all = HealthBoard.AREAS.flatMap { HealthBoard.areaRows(it, i) }
        assertEquals("the header counts every row of the four areas", HealthBoard.counts(all), s.counts)
        assertEquals(Tone.DOWN, s.rows.first { it.id == HealthBoard.areaRowId(HealthBoard.INFRA) }.tone)
        assertEquals("nothing was read for Engines", Tone.UNKNOWN, s.rows.first { it.id == HealthBoard.areaRowId(HealthBoard.ENGINES) }.tone)
        val problems = s.rows.drop(HealthBoard.AREAS.size)
        assertEquals("the VM, its unhealthy container, the app", 3, problems.size)
        assertTrue("only what is down or degraded now", problems.all { it.tone == Tone.DOWN || it.tone == Tone.WARN })
        assertEquals("the VM comes before its containers and the service", "vm:${vm.id}", problems.first().id)
        assertEquals(HealthBoard.INFRA, problems.first().page)
        assertEquals("Infra · ${vm.alias}", problems.first().title)
        val order = problems.filter { it.tone == Tone.DOWN }.map { HealthBoard.AREAS.indexOf(it.page) }
        assertEquals(order.sorted(), order)
        assertTrue(problems.any { it.id == "svc:app:down" && it.page == HealthBoard.APPS && it.since == now - 60_000 })
        assertTrue(s.probe, s.probe.contains("apps 1 up, 1 down"))
        // the one down VM heals: the verdict is whatever is still down, not a fixed word
        val healed = HealthBoard.build(HealthBoard.SUMMARY, input(HealthBoard.SNAPSHOT to ok(snapshot(true))))
        assertEquals(Tone.UP, healed.tone)
        assertEquals("up, but not all of it was read: the headline does not claim more than was measured", "Up", healed.headline)
        assertEquals("All up", HealthBoard.verdictWord(Tone.UP, 0))
    }

    // ── declaration ─────────────────────────────────────────────────────────

    private val build: JsonObject by lazy { Json.parseToJsonElement(File(dir, "build.json").readText()).jsonObject }
    private fun opsPages(): List<JsonObject> = build["ui"]!!.jsonObject["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "ops" }["pages"]!!.jsonArray.map { it.jsonObject }

    @Test fun `each page reads the routes build_json declares for it, Summary only the four areas'`() {
        val health = opsPages().first { it["id"]!!.jsonPrimitive.content == HealthBoard.PARENT }["pages"]!!.jsonArray.map { it.jsonObject }
        // #2219 Apps by Proj and Apps by Host (the former Containers rows) are the last two Health pages: they host AppsFragment and are no health board
        assertEquals(HealthBoard.PAGES.map { HealthBoard.pageId(it) }, health.map { it["id"]!!.jsonPrimitive.content }.filter { !it.startsWith("ops_health_apps_") })
        HealthBoard.AREAS.forEach { a ->
            val declared = health.first { it["id"]!!.jsonPrimitive.content == HealthBoard.pageId(a) }["sources"]!!.jsonArray.map { it.jsonPrimitive.content }
            assertEquals("the sources of $a", declared, HealthBoard.declaredSources(a))
        }
        assertNull("Summary declares no source of its own", health.first()["sources"])
        val ids = vms.map { it.id }
        assertEquals(HealthBoard.AREAS.flatMap { HealthBoard.sources(it, ids) }.map { it.second }.toSet(), HealthBoard.sources(HealthBoard.SUMMARY, ids).map { it.second }.toSet())
        assertEquals("Services reads the route the Alerts page declares (the states only: posts=0)", opsPages().first { it["id"]!!.jsonPrimitive.content == "alerts" }["source"]!!.jsonPrimitive.content + "?posts=0", HealthBoard.CHANNELS)
    }

    /** DATA parity of the deleted pages: every API route their hierarchy nodes owned is owned by one of the five pages, and the old nodes are gone. */
    @Test fun `the routes of the deleted Health pages are still owned by the five`() {
        val nodes = Json.parseToJsonElement(File(dir, "data/c3_hierarchy_map.json").readText()).jsonObject["nodes"]!!.jsonObject
        val mine = nodes.filterKeys { it.startsWith("ops/${HealthBoard.PARENT}/") && !it.startsWith("ops/${HealthBoard.PARENT}/apps_") }
        assertEquals(HealthBoard.PAGES.map { "ops/${HealthBoard.PARENT}/$it" }.toSet(), mine.keys)
        val api = mine.values.flatMap { (it as JsonObject)["api"]!!.jsonArray.map { a -> (a as JsonPrimitive).content } }
        listOf("/health", "/health/tier3/:", "/stream/health", "/up/:", "/v2/*", "/slo", "/profiling/*", "/metrics/*", "/tests/checks", "/tests/probe/run", "/tests/probe/targets", "/tests/*")
            .forEach { assertTrue("$it is still owned", it in api) }
        val mcp = mine.values.flatMap { (it as JsonObject)["mcp"]!!.jsonArray.map { a -> (a as JsonPrimitive).content } }
        listOf("obs.health.cloud*", "obs.health.*", "obs.debug.metrics", "obs.debug.test").forEach { assertTrue("$it is still owned", it in mcp) }
        assertFalse((Json.parseToJsonElement(File(dir, "data/c3_hierarchy_map.json").readText()).jsonObject["catalog_pages"] as JsonArray).any { (it as JsonPrimitive).content.startsWith("ops/${HealthBoard.PARENT}") })
    }

    // ── #2206 the nine pages ─────────────────────────────────────────────────

    @Test fun `#2206 Services parity - every app and website row of the old Services page is on Apps or on Webs, once`() {
        val i = input(HealthBoard.CHANNELS to ok(channels(channel("app:a", "apps", "up"), channel("app:b", "apps", "down", "x"), channel("web:c", "websites", "up"))))
        assertEquals(listOf("svc:app:a", "svc:app:b"), HealthBoard.areaRows(HealthBoard.APPS, i).map { it.id })
        assertEquals(listOf("svc:web:c"), HealthBoard.areaRows(HealthBoard.WEBS, i).map { it.id })
        assertTrue(HealthBoard.areaRows(HealthBoard.APPS, i).all { it.page == HealthBoard.APPS } && HealthBoard.areaRows(HealthBoard.WEBS, i).all { it.page == HealthBoard.WEBS })
    }

    @Test fun `#2206 Infra is the peer hosts only and the WireGuard mesh rows are on Network`() {
        assertTrue(HealthBoard.areaRows(HealthBoard.INFRA, input()).all { it.page == HealthBoard.INFRA && !it.id.startsWith("mesh") })
        assertTrue(HealthBoard.areaRows(HealthBoard.NETWORK, input()).any { it.id == "mesh" && it.page == HealthBoard.NETWORK })
    }

    @Test fun `#2206 a check with no state route is listed per alert channel as not read, never up or down`() {
        val i = input().copy(channels = listOf(
            HealthBoard.PostChannel("health_dns", "network", ""), HealthBoard.PostChannel("c3_obsv_sec_tls", "obsv", "Sec"),
            HealthBoard.PostChannel("c3_obsv_health", "obsv", "Health"), HealthBoard.PostChannel("ci_gha", "stores", "ci")))
        assertEquals(listOf("chan:health_dns"), HealthBoard.areaRows(HealthBoard.NETWORK, i).filter { it.id.startsWith("chan:") }.map { it.id })
        assertEquals(listOf("chan:c3_obsv_sec_tls"), HealthBoard.areaRows(HealthBoard.SEC, i).map { it.id })   // without the open-alert answer every row says why it is not read
        assertTrue(HealthBoard.areaRows(HealthBoard.STORES, i).any { it.id == "chan:ci_gha" })
        listOf(HealthBoard.NETWORK, HealthBoard.SEC, HealthBoard.STORES).forEach { p ->
            assertTrue("$p never claims a state it was not given", HealthBoard.areaRows(p, i).filter { it.id.startsWith("chan:") }.all { it.tone == Tone.UNKNOWN })
        }
        assertEquals("a Sec page with no declared channel still says so", listOf("sec"), HealthBoard.areaRows(HealthBoard.SEC, input()).map { it.id })
    }

    @Test fun `#2206 Stores reads the Ship pipeline and says why when it cannot`() {
        assertEquals(listOf(Tone.UNKNOWN), HealthBoard.storesRows(input(HealthBoard.SHIP to Read(null, 0, "403"))).map { it.tone })
        assertEquals(listOf("Ship progress" to HealthBoard.SHIP, "open alerts" to HealthBoard.OPEN), HealthBoard.sources(HealthBoard.STORES, emptyList()))
    }

    private val openAnswer = """{"generated_at":1800000000,"window":"168h","read_error":"","topics_read":4,"messages_read":10,"counts":{"channels":4,"open":2,"clean":1,"unread":1,"open_items":3},"channels":[
        {"channel":"c3_network_dns","id":"c3:c3_network_dns","group":"Network","label":"dns","status":"open","reason":"2 open","open_count":2,"since":1799990000,"last_event":1799999000,"severity":"error",
         "items":[{"key":"dns:a","title":"resolver 10.0.0.1 timeout","host":"oci-apps","severity":"error","since":1799990000,"last_event":1799999000,"count":3,"topic":"health_dns"},
                  {"key":"dns:b","title":"zone stale","host":"","severity":"warning","since":1799995000,"last_event":1799999000,"count":1,"topic":"health_dns"}]},
        {"channel":"c3_network_mesh","id":"c3:c3_network_mesh","group":"Network","label":"mesh","status":"clean","reason":"","open_count":0,"since":null,"last_event":null,"severity":null,"items":[]},
        {"channel":"c3_obsv_sec_tls","id":"c3:c3_obsv_sec_tls","group":"Obsv-Sec","label":"tls","status":"open","reason":"1 open","open_count":1,"since":1799999000,"last_event":1799999000,"severity":"warning",
         "items":[{"key":"tls:x","title":"cert expires in 5 days","host":"web","severity":"warning","since":1799999000,"last_event":1799999000,"count":1,"topic":"sec_tls"}]},
        {"channel":"c3_obsv_sec_audit","id":"c3:c3_obsv_sec_audit","group":"Obsv-Sec","label":"audit","status":"unread","reason":"ntfy could not be read","open_count":0,"since":null,"last_event":null,"severity":null,"items":[]}]}"""

    @Test fun `#2206 the open-alert answer decides each check - open is red, clean is up, unread and absent are not read`() {
        val chans = listOf(
            HealthBoard.PostChannel("c3_network_dns", "network", "Network"), HealthBoard.PostChannel("c3_network_mesh", "network", "Network"), HealthBoard.PostChannel("c3_network_edge", "network", "Network"),
            HealthBoard.PostChannel("c3_obsv_sec_tls", "obsv", "Sec"), HealthBoard.PostChannel("c3_obsv_sec_audit", "obsv", "Sec"))
        val i = input(HealthBoard.OPEN to ok(openAnswer)).copy(channels = chans)
        val net = HealthBoard.areaRows(HealthBoard.NETWORK, i).filter { it.id.startsWith("chan:") }.associateBy { it.id }
        assertEquals(Tone.DOWN, net.getValue("chan:c3_network_dns").tone)
        assertTrue(net.getValue("chan:c3_network_dns").reason, net.getValue("chan:c3_network_dns").reason.startsWith("2 open - resolver 10.0.0.1 timeout"))
        assertTrue("every open item is a fact", net.getValue("chan:c3_network_dns").facts.count { it.key.startsWith("Open ") } == 2)
        assertEquals(Tone.UP, net.getValue("chan:c3_network_mesh").tone)
        assertEquals("a channel the answer does not name is not read", Tone.UNKNOWN, net.getValue("chan:c3_network_edge").tone)
        val sec = HealthBoard.areaRows(HealthBoard.SEC, i).associateBy { it.id }
        assertEquals("a warning is degraded", Tone.WARN, sec.getValue("chan:c3_obsv_sec_tls").tone)
        assertEquals("unread is never clean", Tone.UNKNOWN, sec.getValue("chan:c3_obsv_sec_audit").tone)
        assertTrue(sec.getValue("chan:c3_obsv_sec_audit").reason.contains("not read"))
        assertEquals("red equals open: one down, one degraded in the three open items' channels", listOf("chan:c3_network_dns"), net.values.filter { it.tone == Tone.DOWN }.map { it.id })
        val parsed = HealthBoard.parseOpen(openAnswer)!!
        assertEquals(4, parsed.channels.size)
        assertEquals(null, HealthBoard.parseOpen("{\"x\":1}"))
        assertTrue("the page reads GET /alerts/open", HealthBoard.sources(HealthBoard.SEC, emptyList()).any { it.second.startsWith("/alerts/open") })
    }
}
