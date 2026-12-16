package com.diegonmarcos.superapp.appstore

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.TimeZone

/**
 * #2141 Workflow > Apps reads each app's OWN Ship workflow (per-workflow endpoint), cache-first. Pure: the persisted [RemoteCache] is
 * seeded with recorded answers, so nothing touches the network.
 */
class AppShipTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val file = "ship-cloud-me.yml"
    private fun runJson(id: Long, n: Long, status: String, concl: String?) =
        """{"id":$id,"run_number":$n,"name":"Ship","display_title":"t","status":"$status","conclusion":${concl?.let { "\"$it\"" } ?: "null"},"event":"push","head_sha":"abcdef1234","path":".github/workflows/$file","created_at":"2026-12-16T08:00:00Z","run_started_at":"2026-12-16T08:05:00Z","updated_at":"2026-12-16T08:25:00Z","html_url":"https://x/$id"}"""
    private fun list(vararg r: String) = """{"total_count":${r.size},"workflow_runs":[${r.joinToString(",")}]}"""

    @Before fun up() { RemoteCache.detach(); GhActions.clock = { 1_000L } }
    @After fun down() { RemoteCache.detach(); GhActions.clock = { System.currentTimeMillis() / 1000 } }

    @Test fun anAppShowsItsOwnShipRunEvenWhenTheRepoWideListHasNone() {
        // the repo-wide last 200 runs hold no Ship run of this app (guard workflows crowd it out); its own endpoint has one
        val repoWide = (1L..200L).map { runJson(it, it, "completed", "success").replace(file, "guard-$it.yml") }
        assertTrue(GhActions.latestByWorkflow(GhActions.parseRuns(list(*repoWide.toTypedArray()))).containsKey(file).not())
        RemoteCache.put(GhActions.shipLatestUrl(file), null, list(runJson(900, 77, "completed", "success")), 900)
        val row = AppShip.cached(file)!!
        assertEquals("success", AppShip.headline(row))
        assertEquals(77L, row.latest!!.number)
        assertTrue(AppShip.lastOkText(row, utc).contains("run #77"))
        assertFalse(AppShip.headline(row).contains("no run")); assertFalse(AppShip.lastOkText(row, utc).contains("200"))
    }

    @Test fun lastSuccessIsReadSeparatelyWhenTheLatestRunFailed() {
        RemoteCache.put(GhActions.shipLatestUrl(file), null, list(runJson(901, 78, "completed", "failure")), 900)
        RemoteCache.put(GhActions.shipOkUrl(file), null, list(runJson(900, 77, "completed", "success")), 900)
        val row = AppShip.cached(file)!!
        assertEquals("failure", AppShip.headline(row))
        assertTrue(AppShip.lastOkText(row, utc).startsWith("last successful build 16 Dec 2026 08:25 (run #77) · queued 5m 00s · built 20m 00s"))
    }

    @Test fun neverBuiltIsSaidAsSuch() {
        RemoteCache.put(GhActions.shipLatestUrl(file), null, list(), 900)
        val row = AppShip.cached(file)!!
        assertEquals("never built", AppShip.headline(row)); assertTrue(row.never)
        assertTrue(AppShip.lastOkText(row, utc).startsWith("never built"))
    }

    @Test fun nothingCachedIsReadingNotNoRun() {
        assertNull(AppShip.cached(file))
        assertEquals("reading…", AppShip.headline(null)); assertEquals("reading…", AppShip.lastOkText(null))
    }

    @Test fun aFailedOrRateLimitedRefreshKeepsTheCachedRunWithItsStamp() {
        RemoteCache.put(GhActions.shipLatestUrl(file), null, list(runJson(900, 77, "completed", "success")), 900)
        val good = AppShip.cached(file)!!
        for (e in listOf<Throwable>(java.io.IOException("offline"),
            SourceResolver.HttpStatus(403, "u", "HTTP 403 — API rate limit exceeded", true, 4_000L))) {
            val row = AppShip.merge(good, Result.failure(e), file)
            assertEquals("success", AppShip.headline(row)); assertEquals(77L, row.latest!!.number)
            assertEquals(good.at, row.at)
            val note = AppShip.note(row, utc)!!
            assertTrue(note, note.startsWith("as of 00:15 · refresh failed: "))
        }
        assertTrue(AppShip.note(AppShip.merge(good, Result.failure(SourceResolver.HttpStatus(403, "u", "m", true, 4_000L)), file), utc)!!.contains("Rate limit"))
        assertTrue(AppShip.note(AppShip.withError(good, "Rate limit reached"), utc)!!.contains("as of"))
    }

    @Test fun aSuccessfulRefreshReplacesAndClearsTheError() {
        RemoteCache.put(GhActions.shipLatestUrl(file), null, list(runJson(900, 77, "completed", "success")), 900)
        val bad = AppShip.merge(AppShip.cached(file), Result.failure(java.io.IOException("x")), file)
        val fresh = AppShip.Row(GhActions.parseRuns(list(runJson(950, 80, "in_progress", null))).first(), null, 2_000, null, true)
        val row = AppShip.merge(bad, Result.success(fresh), file)
        assertNull(row.error); assertEquals(80L, row.latest!!.number); assertEquals("in_progress", AppShip.headline(row))
    }

    @Test fun aFailureWithNothingCachedNeverClaimsNeverBuilt() {
        val row = AppShip.merge(null, Result.failure(java.io.IOException("offline")), file)
        assertFalse(row.never); assertEquals("not read yet", AppShip.headline(row)); assertTrue(AppShip.note(row, utc)!!.contains("refresh failed"))
    }

    @Test fun loadMoreAppendsTheNextPageAndTheFilterStays() {
        fun r(id: Long, wf: String, concl: String) = GhActions.parseRuns(list(runJson(id, id, "completed", concl).replace(file, wf))).first()
        val known = listOf(r(5, "a.yml", "success"), r(4, "a.yml", "failure"))
        val page = listOf(r(4, "a.yml", "failure"), r(3, "a.yml", "failure"), r(2, "b.yml", "failure"), r(1, "a.yml", "success"))
        val all = GhActions.appendPage(known, page)
        assertEquals(listOf(5L, 4L, 3L, 2L, 1L), all.map { it.id })
        val failedA = GhActions.filterBuilds(all, GhActions.BuildStatus.FAILED, "a.yml", 0)
        assertEquals(listOf(4L, 3L), failedA.map { it.id })
    }

    @Test fun everyDeclaredAppsShipWorkflowFileExists() {
        val root = File("../../..").canonicalFile   // module dir is <root>/ab_cloud-libs-shared/libs/appstore
        val fleet = JSONObject(File(root, "aa_cloud-superapp/data/constellation-fleet.json").readText())
        val urls = mutableListOf<Pair<String, String>>()
        fun walk(o: Any?) { when (o) {
            is JSONObject -> { if (o.has("repo_url")) urls.add(o.optString("label") to o.getString("repo_url")); o.keys().forEach { walk(o.get(it)) } }
            is org.json.JSONArray -> for (i in 0 until o.length()) walk(o.get(i)) } }
        walk(fleet)
        assertTrue(urls.size >= 45)
        for ((label, url) in urls) {
            val wf = GhActions.shipWorkflow(url)
            assertNotNull("$label has no workflow mapping ($url)", wf)
            assertTrue("$label maps to $wf, which is not in .github/workflows", File(root, ".github/workflows/$wf").isFile)
        }
    }
}
