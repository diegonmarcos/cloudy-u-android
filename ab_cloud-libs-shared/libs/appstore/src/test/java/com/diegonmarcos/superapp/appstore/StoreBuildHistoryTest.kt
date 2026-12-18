package com.diegonmarcos.superapp.appstore

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

/**
 * #2141 The per-app build history: the line the data repo's workflow writes (a real one, from run 50122574454 of Ship Cloud Store), the index,
 * the app mapping through the Store's own Ship-workflow rule, newest-first order, "load more" paging across year files, and the read over a real
 * local HTTP server (no credential, ETag, stale data kept offline).
 */
class StoreBuildHistoryTest {
    private val line = """{"schema":1,"app":"store","workflow":"ship-cloud-store.yml","run_id":50122574454,"run_attempt":1,"run_number":924,"event":"push","head_sha":"a585c6ed177d34bfcacf58a39618329508b27e45","actor":"diegonmarcos","created_at":"2026-12-17T18:09:48Z","started_at":"2026-12-17T18:09:48Z","completed_at":"2026-12-17T18:44:42Z","duration_s":2094,"conclusion":"success","html_url":"https://github.com/diegonmarcos/cloudy-u-android/actions/runs/50122574454","jobs":[{"name":"Build APK + Push (x86_64)","conclusion":"success","duration_s":543},{"name":"Build APK + Push (arm64)","conclusion":"success","duration_s":847},{"name":"store_install_sessions / Store: 40 installs leave zero open sessions (API 34)","conclusion":"success","duration_s":121}],"release_tag":"latest","version_name":"0.1.30305294 (sha-a585c6ed)","version_code":33305294,"assets":[{"name":"Cloud-Store-x86_64.apk","size":44428464,"sha256":"b60af827af18a80ff20a0db7bd765e7f20288ad020203bba3f5c49314ae184b3"},{"name":"Cloud-Store.apk","size":43953334,"sha256":"e538c07b3d757317d662784dcd3d7ea44d793acab047e32626989bb9d0ac9840"}]}"""
    private val index = """{"apps":{"store":{"counts":{"success":1,"total":3},"latest":{"run_id":50122574454},"years":["2025","2026"]}},"backfill":{"done":true,"floor":"x"},"cursor":"c","generated_at":"2026-12-18T06:30:00Z","schema":1,"source":"s","workflows":{"ship-cloud-store.yml":"store","ship-cloud-libs.yml":"cloud-libs"}}"""
    private val storeUrl = "https://github.com/diegonmarcos/cloudy-u-android/tree/main/ac_cloud-store"

    private fun entry(id: Long, attempt: Int = 1, at: Long = 1_000L + id, c: String? = "success") = BuildHistory.parseEntry(
        org.json.JSONObject(line).put("run_id", id).put("run_attempt", attempt).put("started_at", java.time.Instant.ofEpochSecond(at).toString()).put("conclusion", c))

    @Test fun theLineIsReadWithEveryField() {
        val e = BuildHistory.parseLines(line + "\n").entries.single()
        assertEquals(listOf("store", "ship-cloud-store.yml", 50122574454L, 1, 924L, "push"), listOf(e.app, e.workflow, e.runId, e.runAttempt, e.runNumber, e.event))
        assertEquals(listOf("a585c6ed177d34bfcacf58a39618329508b27e45", "diegonmarcos"), listOf(e.headSha, e.actor))
        assertEquals(GhActions.parseTime("2026-12-17T18:09:48Z"), e.createdAt); assertEquals(GhActions.parseTime("2026-12-17T18:44:42Z"), e.completedAt)
        assertEquals(2094L, e.durationS); assertEquals("success", e.conclusion); assertTrue(e.htmlUrl.endsWith("/50122574454"))
        assertEquals(listOf("Build APK + Push (x86_64)", "Build APK + Push (arm64)"), e.jobs.take(2).map { it.name }); assertEquals(543L, e.jobs[0].durationS)
        assertEquals("latest", e.releaseTag); assertEquals("0.1.30305294 (sha-a585c6ed)", e.versionName); assertEquals(33305294L, e.versionCode)
        assertEquals(listOf("Cloud-Store-x86_64.apk", "Cloud-Store.apk"), e.assets.map { it.name }); assertEquals(43953334L, e.assets[1].size); assertEquals(64, e.assets[1].sha256!!.length)
    }

    @Test fun theWordsThePageSays() {
        val e = BuildHistory.parseLines(line).entries.single()
        assertEquals("Success · 34m 54s · 0.1.30305294 (sha-a585c6ed) · code 33305294", BuildHistory.summaryText(e))
        assertEquals("17 Dec 2026 18:09 · run #924", BuildHistory.whenText(e, TimeZone.getTimeZone("UTC")))
        assertEquals("Success · 9m 03s", BuildHistory.jobText(e.jobs[0]))
        assertEquals("Failed", BuildHistory.conclusionLabel("failure")); assertEquals("Cancelled", BuildHistory.conclusionLabel("cancelled")); assertEquals("—", BuildHistory.conclusionLabel(null))
        assertTrue(BuildHistory.whenText(entry(5, attempt = 2), TimeZone.getTimeZone("UTC")).endsWith("attempt 2"))
        val noVer = BuildHistory.parseEntry(org.json.JSONObject(line).put("version_name", org.json.JSONObject.NULL).put("version_code", org.json.JSONObject.NULL))
        assertEquals("release latest", BuildHistory.versionText(noVer))
        assertEquals("commit a585c6e", BuildHistory.versionText(BuildHistory.parseEntry(org.json.JSONObject(line).put("version_name", org.json.JSONObject.NULL).put("release_tag", org.json.JSONObject.NULL))))
    }

    @Test fun aBadLineIsCountedNeverFatalAndNeverPassedOff() {
        val l = BuildHistory.parseLines(line + "\nnot json\n\n" + line)
        assertEquals(2, l.entries.size); assertEquals(1, l.skipped)
    }

    @Test fun newestFirstAndARerunIsItsOwnRowWhileAnExactRepeatIsOne() {
        val rows = BuildHistory.newestFirst(listOf(entry(1, at = 100), entry(2, at = 300), entry(2, attempt = 2, at = 400), entry(3, at = 200), entry(3, at = 200)))
        assertEquals(listOf(2L to 2, 2L to 1, 3L to 1, 1L to 1), rows.map { it.runId to it.runAttempt })
    }

    @Test fun theAppIsTheOneTheIndexFiledTheShipWorkflowUnder() {
        val idx = BuildHistory.parseIndex(index)
        assertEquals("store", BuildHistory.appOf(idx, storeUrl))
        assertEquals("cloud-libs", BuildHistory.appOf(idx, "https://github.com/o/r/tree/main/ab_cloud-libs-shared/libs/gh"))
        assertNull(BuildHistory.appOf(idx, "https://github.com/o/r/tree/main/ac_cloud-unknown"))
        assertNull(BuildHistory.appOf(idx, "https://example.com/no-tree"))
        assertEquals(listOf("2026", "2025"), idx.apps["store"]!!.years); assertEquals(3, idx.apps["store"]!!.total); assertEquals("2026-12-18T06:30:00Z", idx.generatedAt)
    }

    @Test fun theUrlsAreThePublicRawPathsOfTheDataRepo() {
        BuildHistory.base = BuildHistory.BASE   // setUp points the reads at a local server; the URL shape is asserted on the real base
        assertEquals("https://raw.githubusercontent.com/diegonmarcos/cloudy_db_infra-ops-obsv_configs-sync/main/build-history/v1/index.json", BuildHistory.indexUrl())
        assertEquals("https://raw.githubusercontent.com/diegonmarcos/cloudy_db_infra-ops-obsv_configs-sync/main/build-history/v1/apps/store/2026.jsonl", BuildHistory.fileUrl("store", "2026"))
        assertEquals(10, BuildHistory.PAGE); assertEquals(20, BuildHistory.nextShown(10))
    }

    // ── the read, over a real local HTTP server ──────────────────────────────

    private lateinit var dir: File
    private var server: ServerSocket? = null
    private val hits = AtomicInteger()
    @Volatile private var sawAuth = false
    @Volatile private var offline = false
    private val files = mapOf("/index.json" to index, "/apps/store/2026.jsonl" to (line + "\n"),
        "/apps/store/2025.jsonl" to (org.json.JSONObject(line).put("run_id", 7).put("started_at", "2025-06-01T10:00:00Z").put("created_at", "2025-06-01T10:00:00Z").toString() + "\n"))

    @Before fun up() {
        RemoteCache.detach(); dir = Files.createTempDirectory("bh").toFile(); RemoteCache.init(dir)
        val s = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1")); server = s
        Thread {
            while (!s.isClosed) try {
                s.accept().use { c ->
                    if (offline) return@use
                    val r = c.getInputStream().bufferedReader(); val first = r.readLine() ?: return@use
                    var inm: String? = null
                    while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break
                        if (l.startsWith("If-None-Match:", true)) inm = l.substringAfter(':').trim(); if (l.startsWith("Authorization:", true)) sawAuth = true }
                    hits.incrementAndGet()
                    val body = files[first.split(' ')[1]]
                    val out = c.getOutputStream()
                    val etag = "\"e${body?.length}\""
                    val resp = when { body == null -> "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()
                        inm == etag -> "HTTP/1.1 304 Not Modified\r\nConnection: close\r\n\r\n".toByteArray()
                        else -> ("HTTP/1.1 200 OK\r\nETag: $etag\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body").toByteArray() }
                    out.write(resp); out.flush()
                }
            } catch (ignored: java.io.IOException) { }
        }.also { it.isDaemon = true; it.start() }
        BuildHistory.base = "http://127.0.0.1:${s.localPort}"
        GhActions.githubToken = { "SECRET-TOKEN" }
    }

    @After fun down() { server?.close(); RemoteCache.detach(); dir.deleteRecursively(); BuildHistory.base = BuildHistory.BASE; GhActions.githubToken = { "" } }

    @Test fun theReadNeedsNoCredentialIsConditionalAndLoadMoreReadsTheOlderYear() {
        val first = GhActions.reading(false) { BuildHistory.read(storeUrl, 1) }.value
        assertEquals("store", first.app); assertEquals(1, first.entries.size); assertTrue(first.moreYears); assertEquals(3, first.total)
        assertFalse("the token is sent only to api.github.com, never to the raw host", sawAuth)
        val before = hits.get()
        val again = GhActions.reading(false) { BuildHistory.read(storeUrl, 1) }.value
        assertEquals(1, again.entries.size)
        assertEquals("both files answered 304 (still one request each)", before + 2, hits.get())
        val more = GhActions.reading(false) { BuildHistory.read(storeUrl, 2) }.value
        assertEquals(listOf(50122574454L, 7L), more.entries.map { it.runId }); assertFalse(more.moreYears)
    }

    @Test fun offlineKeepsTheLastReadAndSaysWhen() {
        GhActions.clock = { 5_000L }
        GhActions.reading(false) { BuildHistory.read(storeUrl, 1) }
        offline = true; GhActions.clock = { 9_000L }
        assertTrue(runCatching { GhActions.reading(false) { BuildHistory.read(storeUrl, 1) } }.isFailure)
        val kept = GhActions.reading(true) { BuildHistory.read(storeUrl, 1) }
        assertEquals(1, kept.value.entries.size); assertEquals(5_000L, kept.at)
        GhActions.clock = { System.currentTimeMillis() / 1000 }
    }

    @Test fun anAppWithoutAShipWorkflowIsSaidNotDrawnAsAnEmptyLog() {
        val log = GhActions.reading(false) { BuildHistory.read("https://github.com/o/r/tree/main/ac_cloud-unknown", 1) }.value
        assertNull(log.app); assertTrue(log.entries.isEmpty())
    }
}
