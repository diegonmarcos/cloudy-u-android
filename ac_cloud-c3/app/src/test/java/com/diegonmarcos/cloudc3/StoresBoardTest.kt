package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.ActionTaxonomy
import com.diegonmarcos.cloudc3.pages.OrchFlow
import com.diegonmarcos.cloudc3.pages.ShipProgress
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.cloud.FleetDown
import com.diegonmarcos.cloudc3.pages.StoresPipeline
import com.diegonmarcos.cloudc3.pages.StoresStore
import com.diegonmarcos.cloudc3.pages.StoresBoard.Read
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2168 the pure half of the Stores boards: the build history is never empty for a feed that has build jobs (the root cause of the empty history is covered both ways: a
 * fixture of REAL Ship runs whose job logs were unreadable, and the same run with a parsed log), the merged Workflows page lists GitHub and Dagu items with a state, the
 * Containers status logic (building / queued / failed / built), and the cache-first rule (as-of stamp, kept cache on a failed refresh).
 */
class StoresBoardTest {
    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private fun fixture(n: String) = File(appDir(), "test/fixtures/$n").readText()
    private val noLogs by lazy { ShipProgress.parse(fixture("stores-ship-progress-real.json"))!! }
    private val withLogs by lazy { ShipProgress.parse(fixture("stores-ship-progress-real-logs.json"))!! }
    private val now = 1_797_507_000_000L   // 2026-12-17 11:30 UTC, the moment of the fixture

    // ── the empty history ───────────────────────────────────────────────────

    @Test
    fun `root cause - without job logs the old per-service rows are empty while the feed has build jobs`() {
        val jobs = noLogs.runs.flatMap { r -> r.jobs.filter { it.kind == "build" } }
        assertTrue("the fixture has real build jobs", jobs.size >= 4)
        assertTrue("every job log is null: the c3 API has no GitHub token", jobs.all { it.log == null })
        assertEquals("this is the old '0 of 0 services'", emptyList<ShipProgress.BuildRow>(), ShipProgress.buildRows(noLogs))
    }

    @Test
    fun `the history is not empty without job logs - one job-level entry per Build job with status, duration, sha and time`() {
        val ev = StoresBoard.buildEvents(noLogs)
        val jobs = noLogs.runs.flatMap { r -> r.jobs.filter { it.kind == "build" } }
        assertEquals(jobs.size, ev.size)
        assertTrue(ev.all { it.jobLevel && it.atS > 0 && it.sha.length == 40 && it.runNumber > 0 })
        assertEquals(setOf("failed", "pushed"), ev.map { it.state }.toSet())
        assertTrue("a finished job has its duration", ev.filter { it.state != "building" && it.state != "queued" }.all { it.durationS != null })
        assertEquals("newest first", ev.map { it.atS }.sortedDescending(), ev.map { it.atS })
        assertTrue("the cause is named", StoresBoard.logCause(noLogs).contains("could not read the job logs"))
        val b = StoresBoard.buildsBoard(noLogs, Read(fixture("stores-ship-progress-real.json"), now), "api:/ship/progress?limit=6", null, now, false, 6)
        assertEquals(ev.size, b.rows.size)
        assertTrue(b.rows.isNotEmpty() && b.note.isNotBlank())
        assertEquals("Failed " + ev.count { it.state == "failed" }, b.states.first { it.first == "failed" }.second + " " + b.count("failed"))
    }

    @Test
    fun `with a parsed log the history is per service, and the skipped and failed states are entries`() {
        val ev = StoresBoard.buildEvents(withLogs)
        val svc = ev.filter { !it.jobLevel }
        assertEquals(setOf("cloud-me-api", "hickory-dns", "cloudy-drive-git-proxy-api", "unbound-dns64"), svc.map { it.service }.toSet())
        assertTrue(svc.all { it.state == "pushed" && it.durationS != null && it.sha.isNotBlank() })
        assertEquals("", StoresBoard.logCause(withLogs))
    }

    @Test
    fun `load more - older runs come from the run list and never overlap the feed`() {
        val body = """{"workflow_runs":[{"id":1,"run_number":5300,"name":"Ship","display_title":"old","status":"completed","conclusion":"failure","event":"push","head_sha":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","html_url":"u","run_started_at":"2026-12-16T10:00:00Z","updated_at":"2026-12-16T10:20:00Z","path":".github/workflows/ship.yml"},
            {"id":2,"run_number":5389,"name":"Ship","display_title":"in feed","status":"completed","conclusion":"success","event":"push","head_sha":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","html_url":"u","run_started_at":"2026-12-17T10:00:00Z","updated_at":"2026-12-17T10:20:00Z","path":".github/workflows/ship.yml"}]}"""
        val older = StoresBoard.olderRuns(noLogs, body)
        assertEquals(listOf(5300L), older.map { it.runNumber })
        assertEquals("failed", older.single().state)
        assertEquals(1200L, older.single().durationS)
        val more = StoresBoard.buildsBoard(noLogs, Read("x", now), "k", null, now, false, 20)
        assertTrue("at the server's cap the older runs are offered", more.more)
        assertFalse(StoresBoard.buildsBoard(noLogs, Read("x", now), "k", null, now, true, 20).more)
    }

    // ── Containers: building / queued / failed / built ──────────────────────

    private fun ev(service: String, state: String, at: Long, run: Long, sha: String, jobLevel: Boolean = false, vm: String = "oci-apps") =
        StoresBoard.BuildEvent("$run/$service", service, vm, "Build -> $vm", state, at, 60L, 5L, run, sha, "", "", "", "", emptyList(), jobLevel, "push")
    private val cat = StoresBoard.Cat("alerts-api", "alerts-api", "oci-apps", "ghcr.io/x/alerts-api", "api")

    @Test
    fun `Containers status - building, queued, failed when newer than the last success, built, not seen`() {
        val ok = ev("alerts-api", "pushed", 1000, 10, "a".repeat(40))
        assertEquals("built", StoresBoard.containerStatus(cat, listOf(ok), emptyMap()).state)
        assertEquals("building", StoresBoard.containerStatus(cat, listOf(ev("alerts-api", "building", 2000, 11, "b".repeat(40)), ok), emptyMap()).state)
        assertEquals("queued", StoresBoard.containerStatus(cat, listOf(ev("alerts-api", "queued", 2000, 11, "b".repeat(40)), ok), emptyMap()).state)
        val bad = ev("alerts-api", "failed", 2000, 11, "b".repeat(40))
        val newerFail = StoresBoard.containerStatus(cat, listOf(bad, ok), emptyMap())
        assertEquals("failed", newerFail.state); assertEquals(ok.atS, newerFail.success!!.atS); assertEquals(bad.atS, newerFail.failed!!.atS)
        assertEquals("an older failure does not hide a newer success", "built", StoresBoard.containerStatus(cat, listOf(ev("alerts-api", "pushed", 3000, 12, "c".repeat(40)), bad), emptyMap()).state)
        assertEquals("not seen", StoresBoard.containerStatus(cat, emptyList(), emptyMap()).state)
        val lb = mapOf("alerts-api" to ShipProgress.LastBuild("alerts-api", "oci-apps", 1, 9, "d".repeat(40), 500, 30, 2, 0))
        assertEquals("the feed's last successful build counts when the run is outside the window", "built", StoresBoard.containerStatus(cat, emptyList(), lb).state)
        assertEquals(9L, StoresBoard.containerStatus(cat, emptyList(), lb).success!!.runNumber)
    }

    @Test
    fun `Containers status falls back to the VM job when the service log was not read, and says so`() {
        val job = ev("", "pushed", 1000, 10, "e".repeat(40), jobLevel = true)
        val s = StoresBoard.containerStatus(cat, listOf(job), emptyMap())
        assertEquals("built", s.state); assertFalse(s.serviceLevel)
        val other = StoresBoard.containerStatus(cat, listOf(ev("", "pushed", 1000, 10, "e".repeat(40), jobLevel = true, vm = "gcp-proxy")), emptyMap())
        assertEquals("another VM's job says nothing about this container", "not seen", other.state)
        val b = StoresBoard.containersBoard(listOf(cat), noLogs, Read("x", now), "k", now)
        assertEquals(1, b.rows.size)
        assertTrue(b.rows.single().facts.any { it.key == "Evidence" && it.value.contains("not read") })
    }

    // ── Workflows: GitHub + Dagu merged ─────────────────────────────────────

    private val ghRuns = """{"workflow_runs":[
        {"id":11,"run_number":7,"name":"Ship Cloud C3","display_title":"build","status":"in_progress","conclusion":null,"event":"push","head_sha":"1111111111111111111111111111111111111111","html_url":"https://x/1","run_started_at":"2026-12-17T11:00:00Z","updated_at":"2026-12-17T11:10:00Z","path":".github/workflows/ship-cloud-c3.yml"},
        {"id":10,"run_number":6,"name":"Ship Cloud C3","display_title":"older","status":"completed","conclusion":"success","event":"push","head_sha":"2222222222222222222222222222222222222222","html_url":"https://x/0","run_started_at":"2026-12-17T09:00:00Z","updated_at":"2026-12-17T09:30:00Z","path":".github/workflows/ship-cloud-c3.yml"},
        {"id":12,"run_number":3,"name":"Guard","display_title":"guard","status":"completed","conclusion":"failure","event":"schedule","head_sha":"3333333333333333333333333333333333333333","html_url":"https://x/2","run_started_at":"2026-12-17T08:00:00Z","updated_at":"2026-12-17T08:05:00Z","path":".github/workflows/guard.yml"}]}"""
    private val dagu = """{"dags":[{"name":"ops_git-sync","file":"ops_git-sync.yaml","schedule":"*/5 * * * *","description":"sync","status":4,"startedMs":1797505000000,"finishedMs":1797505060000},
        {"name":"backup","file":"backup.yaml","schedule":"","description":"","status":1,"startedMs":1797506000000,"finishedMs":0},{"name":"never","file":"never.yaml","schedule":"","description":""}],
        "runs":[{"name":"ops_git-sync","status":4,"startedMs":1797505000000,"finishedMs":1797505060000}]}"""
    private fun wfIn(signed: Boolean = true) = StoresBoard.WorkflowsIn(listOf("cloudy-u-android"), OrchFlow.parse("""{"stages":[],"pipelines":[]}"""), emptyList(), signed)

    @Test
    fun `the merged Workflows page lists GitHub workflows and Dagu DAGs, each with its state, last run and duration`() {
        val reads = mapOf(StoresBoard.ghRuns("cloudy-u-android") to Read(ghRuns, now), StoresBoard.DAGU to Read(dagu, now))
        val b = StoresBoard.workflows(wfIn(), reads, now)
        val gha = b.rows.filter { it.id.startsWith("gha:") }
        val dg = b.rows.filter { it.id.startsWith("dagu:") }
        assertEquals(setOf("Ship Cloud C3", "Guard"), gha.map { it.title }.toSet())
        assertEquals("running", gha.first { it.title == "Ship Cloud C3" }.state)
        assertEquals("failed", gha.first { it.title == "Guard" }.state)
        assertEquals(setOf("success", "running", "idle"), dg.map { it.state }.toSet())
        assertTrue("a GitHub row has its recent runs and a link", gha.first { it.title == "Ship Cloud C3" }.let { r -> r.sections.single().lines.size == 2 && r.url.isNotBlank() })
        assertTrue("a Dagu row can be run", dg.all { it.action == "Run now" })
        assertTrue(gha.first { it.title == "Ship Cloud C3" }.facts.any { it.key == "Duration" && it.value != "-" })
        assertEquals("grouped by repo or source, the group with the most recent run first (the Dagu backup run is newer than the Actions run)", listOf("Dagu", "cloudy-u-android"), b.rows.filter { it.state != "info" }.map { it.group }.distinct())
        assertEquals(1, b.count("failed")); assertEquals(2, b.count("running")); assertEquals(1, b.count("success"))
    }

    @Test
    fun `Dagu not signed in is one row that says so and offers the sign-in, the GitHub rows still show`() {
        val b = StoresBoard.workflows(wfIn(signed = false), mapOf(StoresBoard.ghRuns("cloudy-u-android") to Read(ghRuns, now), StoresBoard.DAGU to Read(null, 0L, "Dagu: not signed in")), now)
        val d = b.rows.single { it.id == "dagu:-" }
        assertEquals("Sign in to Dagu", d.action); assertTrue(d.reason, d.reason.contains("not signed in"))
        assertEquals(2, b.rows.count { it.id.startsWith("gha:") })
    }

    @Test
    fun `a red push run on a commit main has moved past is not a failure`() {
        fun run(id: Long, sha: String, event: String = "push", conclusion: String = "failure") =
            StoresBoard.GhRun(id, id, "Verify", "t", "completed", conclusion, event, sha, "", id, id, "v.yml", "main")
        val old = run(1, "aaa"); val newer = run(2, "bbb", conclusion = "success"); val head = StoresBoard.headSha(listOf(newer, old))
        assertEquals("bbb", head)
        assertEquals("idle", StoresBoard.currentState(old, head))
        assertEquals("superseded", StoresBoard.toFeedRun(old, head).conclusion)
        assertEquals("red on head stays red", "failed", StoresBoard.currentState(run(3, "bbb"), head))
        assertEquals("a scheduled failure stays red", "failed", StoresBoard.currentState(run(4, "aaa", "schedule"), head))
        assertEquals("unknown head hides nothing", "failed", StoresBoard.currentState(old, ""))
    }

    // ── cache first ─────────────────────────────────────────────────────────

    @Test
    fun `cache first - a fresh answer replaces the copy, a failed refresh keeps the copy and its time beside the real error`() {
        val first = StoresBoard.keep(null, "body-1", null, 1000L)
        assertEquals(Read("body-1", 1000L), first)
        val failed = StoresBoard.keep(first, null, "HTTP 502", 2000L)
        assertEquals("body-1", failed.body); assertEquals("the copy keeps the time it was taken", 1000L, failed.at); assertEquals("HTTP 502", failed.error)
        val stale = StoresBoard.keep(first, "body-1-stale", "GitHub rate limit, showing the last answer", 3000L)
        assertEquals(1000L, stale.at); assertNotNull(stale.error)
        val recovered = StoresBoard.keep(failed, "body-2", null, 4000L)
        assertEquals(Read("body-2", 4000L), recovered)
        assertEquals("nothing to keep and nothing read: the error stays", Read(null, 0L, "boom"), StoresBoard.keep(null, null, "boom", 5000L))
    }

    @Test
    fun `the stamp prints as of HH mm for the oldest answer, the refresh errors, and reading while a source is pending`() {
        val at = java.util.GregorianCalendar(2026, 11, 17, 14, 3).timeInMillis
        val reads = mapOf("a" to Read("x", at), "b" to Read("y", at + 600_000, "HTTP 500"))
        val st = StoresBoard.stamp(listOf("A" to "a", "B" to "b", "C" to "c"), reads)
        assertEquals(at, st.asOf); assertEquals(listOf("B: HTTP 500"), st.errors); assertTrue(st.pending)
        assertEquals("as of 14:03 (5m ago), reading...", StoresBoard.stampText(st, at + 5 * 60_000))
        assertEquals("not read", StoresBoard.stampText(StoresBoard.Stamp(0L, emptyList(), false), at))
        assertEquals("reading...", StoresBoard.stampText(StoresBoard.Stamp(0L, emptyList(), true), at))
        val board = StoresBoard.queuesBoard(noLogs, Read("x", at), at, "k")
        assertTrue(board.stamp.asOf == at)
    }

    // ── #2208 Actions and Bin ───────────────────────────────────────────────

    private val declared = """{"total_count":3,"workflows":[
        {"id":1,"name":"Ship Cloud C3","path":".github/workflows/ship-cloud-c3.yml","state":"active"},
        {"id":2,"name":"Guard","path":".github/workflows/guard.yml","state":"active"},
        {"id":3,"name":"Never run","path":".github/workflows/never.yml","state":"active"},
        {"id":4,"name":"Off","path":".github/workflows/off.yml","state":"disabled_manually"}]}"""

    @Test
    fun `Actions lists every DECLARED workflow per repo with the status of its last run, a never-run one and a disabled one say so`() {
        val reads = mapOf(StoresBoard.ghWorkflows("cloudy-u-android") to Read(declared, now), StoresBoard.ghRuns("cloudy-u-android") to Read(ghRuns, now), StoresBoard.DAGU to Read(dagu, now))
        val b = StoresBoard.actionsBoard(wfIn(), reads, now)
        val gha = b.rows.filter { it.id.startsWith("action:") }
        assertEquals(listOf("ship-cloud-c3.yml", "guard.yml", "never.yml", "off.yml").toSet(), gha.map { it.id.substringAfterLast(':') }.toSet())
        assertEquals("running", gha.first { it.title == "Ship Cloud C3" }.state)
        assertEquals("failed", gha.first { it.title == "Guard" }.state)
        assertEquals("declared, never run", gha.first { it.title == "Never run" }.reason)
        assertTrue(gha.first { it.title == "Off" }.reason.startsWith("disabled"))
        assertTrue("grouped by repo, then group and category", gha.all { it.group.startsWith("cloudy-u-android  >  ") })
        assertTrue("the Dagu DAGs follow, as declared", b.rows.any { it.id.startsWith("dagu:") })
        assertTrue("sources are the declaration, the runs and Dagu", StoresBoard.actionSources(wfIn()).map { it.second }.containsAll(listOf(StoresBoard.ghWorkflows("cloudy-u-android"), StoresBoard.ghRuns("cloudy-u-android"), StoresBoard.DAGU)))
    }

    @Test
    fun `Actions with the declaration not read lists the files that ran and says why`() {
        val b = StoresBoard.actionsBoard(wfIn(), mapOf(StoresBoard.ghWorkflows("cloudy-u-android") to Read(null, 0L, "HTTP 403"), StoresBoard.ghRuns("cloudy-u-android") to Read(ghRuns, now)), now)
        val r = b.rows.first { it.id.startsWith("action:") }
        assertTrue(r.facts.any { it.key == "Declaration" && it.value.contains("HTTP 403") })
    }

    @Test
    fun `Bin groups by name, one line per kind with every architecture, and no sidecar is an artifact`() {
        assertEquals("apk", StoresBoard.artifactKind("Cloud-Mail-arm64-v8a.apk"))
        assertEquals("wasm", StoresBoard.artifactKind("Cloud-Calc.wasm.zip"))
        assertEquals("so", StoresBoard.artifactKind("libqalc.so"))
        assertEquals("tar.gz", StoresBoard.artifactKind("tool-1.2.tar.gz"))
        assertEquals("file", StoresBoard.artifactKind("LICENSE"))
        assertEquals(null, StoresBoard.artifactKind("Cloud-Calc.wasm.zip.sha256"))
        assertEquals(null, StoresBoard.artifactKind("Cloud-Calc.wasm.zip.source"))
        assertEquals("arm64", StoresBoard.artifactArch("Cloud-Mail-arm64-v8a.apk"))
        assertEquals("x86_64", StoresBoard.artifactArch("Cloud-Mail-x86_64.apk"))
        assertEquals("any", StoresBoard.artifactArch("Cloud-Calc.wasm.zip"))
        assertEquals("Cloud-Mail", StoresBoard.artifactName("Cloud-Mail-arm64-v8a.apk"))
        assertEquals("Cloud-Calc", StoresBoard.artifactName("Cloud-Calc.wasm.zip"))
        assertEquals("libqalc", StoresBoard.artifactName("libqalc.so"))
        val rel = """[{"tag_name":"latest","name":"latest","body":"","prerelease":false,"draft":false,"published_at":"2026-12-17T10:00:00Z","html_url":"https://x","assets":[
            {"name":"Cloud-Mail-arm64-v8a.apk","size":100,"updated_at":"2026-12-17T10:00:00Z","browser_download_url":"https://x/a"},
            {"name":"Cloud-Mail-x86_64.apk","size":110,"updated_at":"2026-12-17T10:00:00Z","browser_download_url":"https://x/b"},
            {"name":"Cloud-Mail-arm64-v8a.apk.sha256","size":1,"updated_at":"2026-12-17T10:00:00Z","browser_download_url":"https://x/c"},
            {"name":"Cloud-Calc.wasm.zip","size":5,"updated_at":"2026-12-17T10:00:00Z","browser_download_url":"https://x/d"}]}]"""
        val b = StoresBoard.binBoard(listOf("r"), mapOf(StoresBoard.releasesAll("r") to Read(rel, now)), now)
        assertEquals(listOf("Cloud-Calc", "Cloud-Mail"), b.rows.map { it.title })
        assertEquals("APK  arm64 x86_64", b.rows.first { it.title == "Cloud-Mail" }.reason)
        assertEquals(2, b.rows.first { it.title == "Cloud-Mail" }.sections.single().lines.size)
        assertEquals("Wasm  any", b.rows.first { it.title == "Cloud-Calc" }.reason)
        assertEquals(listOf("apk", "wasm"), b.states.map { it.first })
    }

    @Test
    fun `an asset says the commit it was built from once its source sidecar is read, and says so when none is published`() {
        val rel = """[{"tag_name":"latest","name":"latest","body":"","prerelease":false,"draft":false,"published_at":"2026-12-17T10:00:00Z","html_url":"https://x","assets":[
            {"name":"Cloud-Mail-arm64-v8a.apk","size":100,"updated_at":"2026-12-17T10:00:00Z","browser_download_url":"https://x/a"},
            {"name":"Cloud-Mail-arm64-v8a.apk.source","size":1,"updated_at":"2026-12-17T10:00:00Z","browser_download_url":"https://x/a.source"},
            {"name":"Cloud-Calc.wasm.zip","size":5,"updated_at":"2026-12-17T10:00:00Z","browser_download_url":"https://x/d"}]}]"""
        val sha = "0123456789abcdef0123456789abcdef01234567"
        fun board(reads: Map<String, Read>) = StoresBoard.binBoard(listOf("r"), mapOf(StoresBoard.releasesAll("r") to Read(rel, now)) + reads, now)
        fun line(b: StoresBoard.Board, t: String) = b.rows.first { it.title == t }.sections.single().lines.single().text
        assertEquals("https://x/a.source", board(emptyMap()).rows.first { it.title == "Cloud-Mail" }.meta["sources"])
        assertTrue(line(board(emptyMap()), "Cloud-Mail").endsWith("build sha: open the line"))
        assertTrue(line(board(mapOf(StoresBoard.sidecar("https://x/a.source") to Read("identity\n$sha\n", now))), "Cloud-Mail").endsWith("built from 0123456789"))
        assertTrue(line(board(emptyMap()), "Cloud-Calc").endsWith("no build sha published"))
    }

    @Test
    fun `Bin lists every asset of every release - more than 100 releases and more than 100 assets, every kind has a chip with its true count`() {
        val kinds = listOf("apk", "aab", "aar", "so", "appimage", "deb", "iso", "zip")
        // 130 releases (two pages of the API), the rolling one carrying 160 assets: 40 apps x (apk arm64, apk x86_64, wasm.zip, sha256 sidecar) and one of each other kind
        val big = buildList {
            for (i in 1..40) {
                add("""{"name":"Cloud-App$i-arm64-v8a.apk","size":10,"updated_at":"2026-12-17T10:00:00Z","browser_download_url":"https://x/a$i"}""")
                add("""{"name":"Cloud-App$i-x86_64.apk","size":10,"updated_at":"2026-12-17T10:00:00Z","browser_download_url":"https://x/b$i"}""")
                add("""{"name":"Cloud-App$i.wasm.zip","size":10,"updated_at":"2026-12-17T10:00:00Z","browser_download_url":"https://x/c$i"}""")
                add("""{"name":"Cloud-App$i.wasm.zip.sha256","size":1,"updated_at":"2026-12-17T10:00:00Z","browser_download_url":"https://x/d$i"}""")
            }
            kinds.filter { it != "apk" }.forEach { k -> add("""{"name":"tool.$k","size":10,"updated_at":"2026-12-17T10:00:00Z","browser_download_url":"https://x/$k"}""") }
        }
        val rolling = """{"tag_name":"latest","name":"latest","body":"","prerelease":false,"draft":false,"published_at":"2026-01-01T00:00:00Z","html_url":"https://x","assets":[${big.joinToString(",")}]}"""
        val comms = (1..129).map { n -> """{"tag_name":"cloud-comms-mail-$n","name":"m$n","body":"","prerelease":false,"draft":false,"published_at":"2026-12-19T10:00:00Z","html_url":"https://x","assets":[{"name":"Cloud-Comms-Mail-$n.apk","size":10,"updated_at":"2026-12-19T10:00:00Z","browser_download_url":"https://x/m$n"}]}""" }
        val body = "[" + (comms + rolling).joinToString(",") + "]"
        val trimmed = (kotlinx.serialization.json.Json.parseToJsonElement(body) as kotlinx.serialization.json.JsonArray).map { StoresBoard.trimRelease(it) }
        val b = StoresBoard.binBoard(listOf("r"), mapOf(StoresBoard.releasesAll("r") to Read(kotlinx.serialization.json.JsonArray(trimmed).toString(), now)), now)
        val artifacts = 129 + 40 * 3 + 7   // the 160 assets minus the 40 sidecars, plus the 129 comms apks
        assertEquals("129 comms + 40 apps + the one tool name, 256 artifacts", "170 binaries, $artifacts artifacts", b.headline)
        assertEquals("every kind present has a chip, apk and wasm first", listOf("apk", "wasm", "aab", "aar", "appimage", "deb", "iso", "so", "zip"), b.states.map { it.first })
        assertEquals(129 + 40, b.count("apk"))
        assertEquals(40, b.count("wasm"))
        kinds.filter { it != "apk" }.forEach { k -> assertEquals("one $k line", 1, b.count(k)) }
        assertEquals("every line is under a state of the filters", b.rows.size, b.states.sumOf { b.count(it.first) })
    }

    @Test
    fun `Dagu is read mesh first with no token, then the public server with the bearer the app already holds - never a new credential`() {
        assertEquals(listOf("http://10.0.0.6:8070" to ""), StoresStore.daguLegs("10.0.0.6:8070", "https://dagu.example.org", ""))
        assertEquals(listOf("http://10.0.0.6:8070" to "", "https://dagu.example.org" to "tok"), StoresStore.daguLegs("10.0.0.6:8070", "https://dagu.example.org", "tok"))
        assertEquals("no route declared and no bearer: nothing to try", emptyList<Pair<String, String>>(), StoresStore.daguLegs(null, "https://dagu.example.org", ""))
        val decl = com.diegonmarcos.cloudc3.pages.DeclEdit.parse(File(appDir(), "data/routing_decl.json").readText())
        assertTrue("the Dagu route is declared with a mesh upstream", decl.caddy.routes.any { it.host == OrchFlow.parse(File(appDir(), "data/orch_flow.json").readText()).daguRoute && it.upstream.isNotBlank() })
    }

    // ── #2210 Actions by Group > Category ───────────────────────────────────

    private val taxFixture by lazy { ActionTaxonomy.parse(File(appDir(), "app/src/test/resources/actions/ci-taxonomy-fixture.json").readText()) }

    @Test
    fun `Actions are grouped Repo - Group - Category from the declared taxonomy, each action exactly once, with a group chip row`() {
        val reads = mapOf(StoresBoard.ghWorkflows("cloudy-u-android") to Read(declared, now), StoresBoard.ghRuns("cloudy-u-android") to Read(ghRuns, now), StoresBoard.DAGU to Read(dagu, now))
        val b = StoresBoard.actionsBoard(wfIn(), reads, now, taxFixture)
        assertTrue(b.foldable)
        val ship = b.rows.first { it.id == "action:cloudy-u-android:ship-cloud-c3.yml" }
        assertEquals("cloudy-u-android  >  Pipeline  >  Ship", ship.group)
        assertEquals("PIPELINE", ship.meta["chip"])
        assertEquals("cloudy-u-android  >  Guards  >  Repo rules", b.rows.first { it.title == "Guard" }.group)
        assertEquals("cloudy-u-android  >  Tests  >  Mutation", b.rows.first { it.title == "Never run" }.group)
        assertEquals("cloudy-u-android  >  Sec  >  Access", b.rows.first { it.title == "Off" }.group)
        val d = b.rows.first { it.id == "dagu:ops_git-sync.yaml" }
        assertEquals("Dagu  >  Ops  >  Dagu jobs  ·  ops", d.group)
        assertEquals("OPS", d.meta["chip"])
        assertEquals("a Dagu row keeps its Run now action", "Run now", d.action)
        assertEquals("the chips are the declared groups in order", listOf("PIPELINE", "TESTS", "GUARDS", "SEC", "DATA", "OPS"), b.chips.map { it.first })
        assertEquals("every action is in exactly one chip", b.rows.filter { it.id != "dagu:-" && !it.id.endsWith(":-") }.size, b.chips.sumOf { b.chipCount(it.first) })
        assertEquals("no row appears twice", b.rows.size, b.rows.map { it.id }.toSet().size)
    }

    @Test
    fun `an action with no taxonomy entry reads Unclassified with its own chip - never Other`() {
        val reads = mapOf(StoresBoard.ghWorkflows("cloudy-u-android") to Read(declared, now), StoresBoard.ghRuns("cloudy-u-android") to Read(ghRuns, now))
        val b = StoresBoard.actionsBoard(wfIn(), reads, now, ActionTaxonomy.EMPTY)
        assertTrue(b.rows.filter { it.id.startsWith("action:") }.all { it.group.endsWith("Unclassified") })
        assertEquals(listOf("unclassified"), b.chips.map { it.first })
    }

    @Test
    fun `the taxonomy copy is byte-equal to the CI declaration and every workflow of this repo is classified once it has landed`() {
        val root = appDir().parentFile
        val src = File(root, "1_cicd/src/data/ci-taxonomy.json")
        val copy = File(appDir(), "data/ci_taxonomy.json")
        if (!src.isFile) { assertTrue("the copy is the groups-only placeholder until 1_cicd/src/data/ci-taxonomy.json lands", ActionTaxonomy.parse(copy.readText()).workflows.isEmpty()); return }
        assertEquals("data/ci_taxonomy.json must be a byte copy of 1_cicd/src/data/ci-taxonomy.json", src.readText(), copy.readText())
        val tax = ActionTaxonomy.parse(copy.readText())
        val files = File(root, "1_cicd/src/cicd").listFiles { f -> f.name.endsWith(".yml") }.orEmpty().map { it.name }
        val missing = files.filter { tax.workflow("cloudy-u-android", it).unclassified }
        assertEquals("workflows with no taxonomy entry (never shown as Other)", emptyList<String>(), missing)
    }

    // ── #2210 Commits: every declared repo, the repo on every line, All | By repo, paging ──

    private fun commitsJson(vararg shas: String) = "[" + shas.joinToString(",") { sh ->
        """{"sha":"${sh.padEnd(40, '0')}","html_url":"https://x/$sh","commit":{"message":"title $sh","author":{"name":"A","date":"2026-12-19T10:00:00Z"}}}"""
    } + "]"

    @Test
    fun `Commits reads every declared repo, each line names its repo and By repo groups by it`() {
        val flow = OrchFlow.parse(File(appDir(), "data/orch_flow.json").readText())
        val declaredRepos = (kotlinx.serialization.json.Json.parseToJsonElement(File(appDir(), "data/repos_declared.json").readText()) as kotlinx.serialization.json.JsonObject)["repos"]
            .let { it as kotlinx.serialization.json.JsonArray }.map { ((it as kotlinx.serialization.json.JsonObject)["name"] as kotlinx.serialization.json.JsonPrimitive).content }.toSet()
        assertTrue("the declared commit repos are the owner's six", flow.commitRepos.containsAll(listOf("cloudy-u-android", "cloudy-t-infra", "cloudy-u-containers", "cloud-me-pub-stack", "cloudy-h-webapps-mob", "cloud-me-pvt-tasks")))
        assertEquals("every commit repo is a repo of the registry", emptyList<String>(), flow.commitRepos.filter { it !in declaredRepos })
        val reads = flow.commitRepos.associate { StoresBoard.commits(it, 1, flow.commitPageSize) to Read(commitsJson(it.take(3) + "aaa"), now) }
        val b = StoresBoard.commitsBoard(reads, null, now, flow.commitRepos, 1, flow.commitPageSize, flow.commitPagesMax)
        assertEquals("one filter chip per repo", flow.commitRepos.size, b.states.size)
        assertEquals("every repo has its commit", flow.commitRepos.toSet(), b.rows.map { it.meta["repo"] }.toSet())
        b.rows.forEach { r -> assertTrue("${r.id}: the repo is on the line (${r.reason})", r.reason.startsWith(StoresBoard.short(r.meta["repo"]!!))) }
        assertEquals(listOf("all", "repo"), b.views.map { it.first })
        assertTrue(b.more)
    }

    @Test
    fun `a repo the read could not see says so on its own row, and paging adds pages without repeating a commit`() {
        val reads = mapOf(
            StoresBoard.commits("cloud-me-pvt-tasks") to Read(null, 0L, "HTTP 404"),
            StoresBoard.commits("cloudy-u-android", 1) to Read(commitsJson("a1", "a2"), now),
            StoresBoard.commits("cloudy-u-android", 2) to Read(commitsJson("a2", "a3"), now),
        )
        val one = StoresBoard.commitsBoard(reads, null, now, listOf("cloudy-u-android", "cloud-me-pvt-tasks"), 1)
        assertEquals(2, one.rows.count { it.meta["repo"] == "cloudy-u-android" })
        assertTrue(one.rows.single { it.id == "commit:cloud-me-pvt-tasks:-" }.reason.contains("HTTP 404"))
        val two = StoresBoard.commitsBoard(reads, null, now, listOf("cloudy-u-android", "cloud-me-pvt-tasks"), 2)
        assertEquals("a commit on two pages is one row", 3, two.rows.count { it.meta["repo"] == "cloudy-u-android" })
    }

    // ── #2210 Queue: each runner queue ──────────────────────────────────────

    private fun ciRuns(repo: String, n: Int, status: String, lane: String) = (1..n).joinToString(",") { k ->
        """{"id":${repo.hashCode().toLong().and(0xffff) * 1000 + k},"number":$k,"name":"Ship $repo","title":"run $k","status":"$status","created_at":1797507000,"started_at":${if (status == "in_progress") 1797507100 else 0},"wait_s":${k * 60},"lane":"$lane","labels":["ubuntu-latest"],"jobs":[{"name":"build","status":"$status","runner_name":"","labels":["ubuntu-latest"]}],"url":"https://x/$repo/$k"}"""
    }

    private val ciAnswer = """{"generated_at":1797507300,"read_error":"","queues":[
        {"id":"gh:cloudy-u-android","kind":"github","label":"cloudy-u-android (GitHub-hosted)","repo":"cloudy-u-android","runner":null,"running":2,"queued":120,"oldest_wait_s":7200,
         "lanes":[{"group":"ship-cloud-mail","running":1,"queued":60},{"group":"wg-runner","running":1,"queued":60}],
         "runs":[${ciRuns("cloudy-u-android", 2, "in_progress", "ship-cloud-mail")},${ciRuns("cloudy-u-android", 120, "queued", "wg-runner")}]},
        {"id":"gh:cloudy-t-infra","kind":"github","label":"cloudy-t-infra (GitHub-hosted)","repo":"cloudy-t-infra","runner":null,"running":0,"queued":0,"oldest_wait_s":0,"lanes":[],"runs":[]},
        {"id":"self:oci-apps","kind":"self-hosted","label":"oci-apps runner","repo":"","runner":{"name":"gha-runner","status":"online","busy":true,"labels":["self-hosted","oci-apps"]},"running":1,"queued":3,"oldest_wait_s":300,"lanes":[{"group":"deploy-oci-apps","running":1,"queued":3}],
         "runs":[${ciRuns("cloudy-u-containers", 1, "in_progress", "deploy-oci-apps")},${ciRuns("cloudy-u-containers", 3, "queued", "deploy-oci-apps")}]},
        {"id":"dagu","kind":"dagu","label":"Dagu","repo":"","runner":null,"running":0,"queued":0,"oldest_wait_s":0,"lanes":[],"runs":[]}]}"""

    @Test
    fun `Queue lists EACH runner queue with running, queued and the oldest wait, unfolding to its lanes and runs`() {
        val b = StoresBoard.queuesBoard(null, Read("x", now), now, "k", Read(ciAnswer, now))
        val q = b.rows.filter { it.id.startsWith("queue:") }.associateBy { it.id }
        assertEquals(setOf("queue:gh:cloudy-u-android", "queue:gh:cloudy-t-infra", "queue:self:oci-apps", "queue:dagu"), q.keys)
        assertEquals("running", q.getValue("queue:gh:cloudy-u-android").state)
        assertTrue(q.getValue("queue:gh:cloudy-u-android").reason, q.getValue("queue:gh:cloudy-u-android").reason.startsWith("2 running, 120 queued  -  oldest wait "))
        assertEquals("idle", q.getValue("queue:gh:cloudy-t-infra").state)
        assertTrue("the self-hosted runner shows busy", q.getValue("queue:self:oci-apps").reason.contains("gha-runner busy"))
        assertEquals(2, q.getValue("queue:gh:cloudy-u-android").sections.single().lines.size)
        val runs = b.rows.filter { it.id.startsWith("qrun:gh:cloudy-u-android") }
        assertEquals("every run of the queue is a row (more than one page)", 122, runs.size)
        assertEquals(setOf("cloudy-u-android (GitHub-hosted)  >  ship-cloud-mail", "cloudy-u-android (GitHub-hosted)  >  wg-runner"), runs.map { it.group }.toSet())
        assertTrue(b.foldable)
        assertEquals("4 queues, 3 running, 123 queued", b.headline)
    }

    @Test
    fun `Queue without the runner-queue answer says why and keeps the Ship rows`() {
        val b = StoresBoard.queuesBoard(null, Read("x", now), now, "k", Read(null, 0L, "HTTP 404"))
        assertTrue(b.rows.single { it.id == "queue:-" }.reason.contains("HTTP 404"))
        assertEquals(null, StoresBoard.parseCiQueues("{\"x\":1}"))
    }

    @Test
    fun `host routes use the declared VM id the API resolves, never the alias the page carries`() {
        val slice = FleetFixtures.slice()
        val vm = slice.vms.first { it.alias.isNotBlank() && it.alias != it.id }
        val old = StoresBoard.apiHostId
        try {
            StoresBoard.apiHostId = { h -> slice.vms.firstOrNull { it.alias == h || it.id == h }?.id ?: h }
            assertEquals("api:/hosts/${vm.id}/installed", StoresBoard.installed(vm.alias))
            assertEquals("api:/hosts/${vm.id}/history", StoresBoard.hostHistory(vm.alias))
            assertEquals("api:/hosts/${vm.id}/history", StoresBoard.hostHistory(vm.id))
            assertEquals("api:/stores/${vm.id}/state", StoresBoard.storeState(vm.alias))
            assertEquals("an unknown host is left as it is (the API says 404 with the reason)", "api:/hosts/nope/installed", StoresBoard.installed("nope"))
        } finally { StoresBoard.apiHostId = old }
    }

    @Test
    fun `Actions put a per-app workflow under its app and a cross-app one straight under its category`() {
        val tax = ActionTaxonomy.parse("""{"groups":{"PIPELINE":["Ship"],"GUARDS":["Repo rules"]},"workflows":{"cloudy-u-android":{"ship-cloud-c3.yml":"PIPELINE/Ship","guard.yml":"GUARDS/Repo rules"}},"apps":{"cloudy-u-android":{"ship-cloud-c3.yml":"ac_cloud-c3"}},"dagu":{}}""")
        val reads = mapOf(StoresBoard.ghWorkflows("cloudy-u-android") to Read(declared, now), StoresBoard.ghRuns("cloudy-u-android") to Read(ghRuns, now))
        val b = StoresBoard.actionsBoard(wfIn(), reads, now, tax)
        assertEquals("cloudy-u-android  >  Pipeline  >  Ship  >  ac_cloud-c3", b.rows.first { it.id.endsWith("ship-cloud-c3.yml") }.group)
        assertEquals("cloudy-u-android  >  Guards  >  Repo rules", b.rows.first { it.id.endsWith("guard.yml") }.group)
    }

    // ── #2210 Deploys | Drift ──────────────────────────────────────────────

    private val vm = StoresPipeline.Host("oci-apps", "oci-apps", StoresPipeline.HostKind.VM)
    private val decls = listOf(StoresPipeline.Decl("alpha", "ghcr.io/x/alpha:latest", "oci-apps"), StoresPipeline.Decl("held-one", "ghcr.io/x/held:latest", "oci-apps"))
    private val installed = """{"host":"oci-apps","read":true,"items":[
        {"name":"alpha","service":"alpha","declared":true,"state":"running","status":"Up","image":"ghcr.io/x/alpha:latest","running_digest":"sha256:aaa","latest_digest":"sha256:bbb"},
        {"name":"beta","service":"beta","declared":true,"state":"running","status":"Up","image":"ghcr.io/x/beta:latest","running_digest":"sha256:ccc","latest_digest":"sha256:ccc"},
        {"name":"held-one","service":"held-one","declared":true,"state":"not present","status":"","image":"ghcr.io/x/held:latest"}]}"""
    private fun deployReads(log: String) = mapOf(StoresBoard.installed("oci-apps") to Read(installed, now), StoresBoard.DEPLOYS to Read(log, now), StoresBoard.hostHistory("oci-apps") to Read("""{"host":"oci-apps","items":[]}""", now))
    private val held = mapOf("held-one" to FleetDown.Lifecycle("held-one", "ship_hold", "held on purpose"))

    @Test
    fun `Deploys merges deployments and events, says an empty deploy log, and offers All and By host`() {
        val b = StoresBoard.deploysBoard(listOf(vm), decls, null, deployReads("[]"), emptyMap(), "k", now, held)
        assertEquals(listOf("all", "repo", "host"), b.views.map { it.first })
        assertTrue(b.note, b.note.contains("deploy log empty: no events recorded by the API"))
        assertTrue(b.rows.any { it.id == "svc:oci-apps:alpha" })
        assertEquals("held", b.rows.first { it.id == "svc:oci-apps:held-one" }.state)
    }

    @Test
    fun `Deploys By repo groups each row under its declared source repo and By host keeps the hosts`() {
        val repos = OrchFlow.parse(File(appDir(), "data/orch_flow.json").readText()).deployRepos
        assertEquals(setOf("container", "phone", "host", "desktop"), repos.keys)
        val hist = """{"host":"oci-apps","items":[{"at":1797500000,"source":"nix","item":"home-manager","what":"switch","ok":false,"detail":"switch failed"},{"at":1797500100,"source":"deploy","item":"alpha","what":"pull","ok":true,"detail":""}]}"""
        val reads = deployReads("[]") + (StoresBoard.hostHistory("oci-apps") to Read(hist, now))
        val b = StoresBoard.deploysBoard(listOf(vm), decls, null, reads, emptyMap(), "k", now, held, repos)
        assertEquals(repos["container"], b.rows.first { it.id == "svc:oci-apps:alpha" }.meta["repo"])
        assertEquals(repos["host"], b.rows.first { it.id == "host:oci-apps" }.meta["repo"])
        val ev = b.rows.filter { it.state.startsWith("event") }
        assertEquals(repos["host"], ev.first { it.title.startsWith("home-manager") }.meta["repo"])
        assertEquals(repos["container"], ev.first { it.title.startsWith("alpha") }.meta["repo"])
        assertTrue("every row has a repo and a host", b.rows.all { !it.meta["repo"].isNullOrBlank() && !it.meta["host"].isNullOrBlank() })
        assertEquals(setOf("oci-apps"), b.rows.map { it.meta["host"] }.toSet())
    }

    @Test
    fun `Drift lists only what is wrong, its counts equal the Deploys chips, and a held container is never drift`() {
        val dep = StoresBoard.deploysBoard(listOf(vm), decls, null, deployReads("[]"), emptyMap(), "k", now, held)
        val dr = StoresBoard.driftBoard(listOf(vm), decls, null, deployReads("[]"), emptyMap(), "k", now, held)
        for (st in listOf("outdated", "missing", "failed", "extra")) assertEquals(st, dep.rows.count { it.state == st }, dr.rows.count { it.state == st })
        assertEquals(1, dr.rows.count { it.state == "outdated" })
        assertEquals("held is grey and not drift", 1, dr.rows.count { it.state == "held" })
        assertTrue(dr.headline, dr.headline.startsWith("1 drifted"))
        val clean = StoresBoard.driftBoard(listOf(vm), emptyList(), null, mapOf(StoresBoard.installed("oci-apps") to Read("""{"host":"oci-apps","read":true,"items":[]}""", now)), emptyMap(), "k", now, held)
        assertTrue(clean.headline, clean.headline.startsWith("No drift"))
    }
}
