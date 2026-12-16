package com.diegonmarcos.superapp.appstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/**
 * #2131 The About card's two figures and the Actions / Commits / Repos readers, over RECORDED GitHub answers. The jobs fixture is run
 * #882 of ship-cloud-store.yml (14 Dec 2026), trimmed to the fields the reader uses: two build jobs that waited 11m37s and 19m25s for a
 * runner, then three emulator test jobs queued seconds. It proves queued time is kept apart from build time.
 */
class GhActionsTest {
    private val utc = TimeZone.getTimeZone("UTC")

    private fun job(name: String, created: String, started: String, completed: String, concl: String = "success") =
        """{"id":1,"name":"$name","status":"completed","conclusion":"$concl","created_at":"$created","started_at":"$started","completed_at":"$completed","runner_name":"GitHub Actions 1","html_url":"u","steps":[]}"""

    private val jobs882 = GhActions.parseJobs("""{"total_count":5,"jobs":[
        ${job("Build APK + Push (x86_64)", "2026-12-14T06:42:56Z", "2026-12-14T06:54:33Z", "2026-12-14T07:08:31Z")},
        ${job("Build APK + Push (arm64)", "2026-12-14T06:42:57Z", "2026-12-14T07:02:22Z", "2026-12-14T07:13:01Z")},
        ${job("store_install_sessions / Store: 40 installs leave zero open sessions (API 34)", "2026-12-14T07:13:02Z", "2026-12-14T07:13:12Z", "2026-12-14T07:15:00Z")},
        ${job("store_unpack_cross_process / cloud-terminal-termux", "2026-12-14T07:13:02Z", "2026-12-14T07:13:18Z", "2026-12-14T07:16:26Z")},
        ${job("store_unpack_cross_process / cloud-terminal-nix", "2026-12-14T07:13:02Z", "2026-12-14T07:13:24Z", "2026-12-14T07:16:38Z")}]}""")

    private fun run(id: Long, n: Long, status: String = "completed", concl: String? = "success") =
        GhActions.Run(id, n, "Ship", "t", status, concl, "push", "98fbfbf", ".github/workflows/ship-cloud-store.yml", 1000, 1000, 2000, "https://x/run/$id")

    @Test fun buildAndQueuedAreSeparated() {
        val t = GhActions.buildTimes(run(49229220378, 882), jobs882)!!
        assertEquals(838L + 639L, t.buildSeconds)          // 13m58s + 10m39s of runner time
        assertEquals(697L + 1165L, t.queuedSeconds)        // 11m37s + 19m25s waiting for a runner
        assertEquals(2, t.buildJobs)
        // the old single figure (run created to run end = 33m43s) is neither of them: it mixed the two
        assertTrue(t.buildSeconds != t.buildSeconds + t.queuedSeconds)
        assertEquals(882L, t.runNumber)
    }

    @Test fun runDateIsTheLatestJobEndInTheGivenZone() {
        val t = GhActions.buildTimes(run(1, 882), jobs882)!!
        assertEquals("14 Dec 2026 07:16", GhActions.dateTime(t.completedAt, utc))
        assertEquals("14 Dec 2026 08:16", GhActions.dateTime(t.completedAt, TimeZone.getTimeZone("Europe/Madrid")))
        assertEquals("Build 24m 37s · Queued 31m 02s — last successful build 14 Dec 2026 07:16 (run #882)", GhActions.aboutLine(t, utc))
    }

    @Test fun skippedJobsAndTestJobsAreNotBuildJobs() {
        val withSkipped = jobs882 + GhActions.parseJobs("""{"jobs":[${job("Build Release", "2026-12-14T06:42:56Z", "2026-12-14T06:42:56Z", "2026-12-14T06:42:56Z", "skipped")}]}""")
        assertEquals(2, GhActions.buildJobs(withSkipped).size)
        assertEquals(1477L, GhActions.buildTimes(run(1, 1), withSkipped)!!.buildSeconds)
    }

    @Test fun aWorkflowWithNoBuildNamedJobFallsBackToItsOwnJobs() {
        val j = GhActions.parseJobs("""{"jobs":[${job("ship", "2026-12-14T06:00:00Z", "2026-12-14T06:10:00Z", "2026-12-14T06:15:00Z")},
            ${job("guard / check", "2026-12-14T06:15:00Z", "2026-12-14T06:15:05Z", "2026-12-14T06:16:00Z")}]}""")
        val t = GhActions.buildTimes(run(1, 1), j)!!
        assertEquals(300L, t.buildSeconds); assertEquals(600L, t.queuedSeconds); assertEquals(1, t.buildJobs)
    }

    @Test fun noTimedJobMeansNoFigures() {
        assertNull(GhActions.buildTimes(run(1, 1), emptyList()))
        val open = GhActions.parseJobs("""{"jobs":[{"id":2,"name":"Build","status":"in_progress","created_at":"2026-12-14T06:00:00Z","started_at":"2026-12-14T06:01:00Z"}]}""")
        assertNull(GhActions.buildTimes(run(1, 1), open))
    }

    @Test fun lastSuccessfulSkipsFailedAndRunningRuns() {
        val runs = listOf(run(5, 5, "in_progress", null), run(4, 4, "completed", "failure"), run(3, 3, "completed", "cancelled"), run(2, 2), run(1, 1))
        assertEquals(2L, GhActions.lastSuccessful(runs)!!.id)
        assertNull(GhActions.lastSuccessful(runs.take(3)))
    }

    @Test fun noSuccessfulRunIsSaidExplicitly() {
        assertEquals("No successful Ship run yet", GhActions.aboutText(GhActions.AboutBuild.NoSuccess))
        assertEquals("No Ship workflow found for this app", GhActions.aboutText(GhActions.AboutBuild.NoWorkflow))
        assertTrue(GhActions.aboutText(GhActions.AboutBuild.NoTimes(run(9, 77))).contains("#77"))
    }

    @Test fun durationsAreOwnerFormat() {
        assertEquals("40s", GhActions.duration(40)); assertEquals("12m 40s", GhActions.duration(760)); assertEquals("31m 05s", GhActions.duration(1865))
        assertEquals("1h 02m 05s", GhActions.duration(3725)); assertEquals("—", GhActions.duration(null)); assertEquals("—", GhActions.duration(-1))
    }

    @Test fun workflowFileFollowsTheModuleFolder() {
        val base = "https://github.com/diegonmarcos/cloudy-u-android/tree/main/"
        assertEquals("ship-cloud-store.yml", GhActions.shipWorkflow(base + "ac_cloud-store"))
        assertEquals("ship-c3-morpheus.yml", GhActions.shipWorkflow(base + "ac_c3-morpheus"))
        assertEquals("ship-cg-omniverse.yml", GhActions.shipWorkflow(base + "ad_CG-Omniverse"))
        assertEquals("ship-termux-boot.yml", GhActions.shipWorkflow(base + "a_solutions/ae-tool_termux-boot"))
        assertEquals("ship-cloud-libs.yml", GhActions.shipWorkflow(base + "ab_cloud-libs-shared/libs/gh"))
        assertEquals("ac_cloud-store", GhActions.moduleDir(base + "ac_cloud-store"))
        assertNull(GhActions.shipWorkflow("")); assertNull(GhActions.shipWorkflow("https://github.com/x/y"))
    }

    @Test fun queueIsOldestFirstAndProgressNamesTheStep() {
        val q = GhActions.queueOrder(listOf(run(3, 3).let { GhActions.Run(3, 3, "a", "", "queued", null, "push", "", "", 300, null, null, "") },
            GhActions.Run(1, 1, "b", "", "queued", null, "push", "", "", 100, null, null, ""), GhActions.Run(2, 2, "c", "", "queued", null, "push", "", "", 200, null, null, "")))
        assertEquals(listOf(1L, 2L, 3L), q.map { it.id })
        val j = GhActions.parseJobs("""{"jobs":[{"id":1,"name":"b","status":"in_progress","steps":[
            {"number":1,"name":"Set up job","status":"completed","conclusion":"success"},
            {"number":2,"name":"Checkout","status":"completed","conclusion":"success"},
            {"number":3,"name":"Gradle build","status":"in_progress","started_at":"2026-12-14T06:00:00Z"},
            {"number":4,"name":"Push","status":"pending"}]}]}""")[0]
        assertEquals("step 3/4 · Gradle build", GhActions.progress(j))
    }

    @Test fun latestRunPerWorkflowIsTheNewestOne() {
        fun r(id: Long, p: String) = GhActions.Run(id, id, "n", "", "completed", "success", "push", "", p, null, null, null, "")
        val m = GhActions.latestByWorkflow(listOf(r(9, ".github/workflows/ship-a.yml"), r(8, ".github/workflows/ship-b.yml"), r(7, ".github/workflows/ship-a.yml")))
        assertEquals(9L, m["ship-a.yml"]!!.id); assertEquals(8L, m["ship-b.yml"]!!.id)
    }

    @Test fun errorLinesComeFromTheLogWithoutTimestamps() {
        val log = """
            2026-12-14T07:00:00.1234567Z ##[group]Run ./gradlew build
            2026-12-14T07:00:01.0000000Z > Task :app:compileDebugKotlin
            2026-12-14T07:00:02.0000000Z e: /w/StoreSubRow.kt:12:5 Unresolved reference: Foo
            2026-12-14T07:00:03.0000000Z > Task :app:compileDebugKotlin FAILED
            2026-12-14T07:00:04.0000000Z FAILURE: Build failed with an exception.
            2026-12-14T07:00:05.0000000Z ##[error]Process completed with exit code 1.
        """.trimIndent().lineSequence()
        val got = GhActions.errorLines(log)
        assertEquals(4, got.size)
        assertEquals("e: /w/StoreSubRow.kt:12:5 Unresolved reference: Foo", got[0])
        assertEquals("##[error]Process completed with exit code 1.", got.last())
        assertEquals(2, GhActions.errorLines(log, 2).size)
        assertEquals("FAILURE: Build failed with an exception.", GhActions.errorLines(log, 2)[0])
    }

    @Test fun failedStepIsTheFirstFailure() {
        val j = GhActions.parseJobs("""{"jobs":[{"id":1,"name":"b","status":"completed","conclusion":"failure","steps":[
            {"number":1,"name":"ok","status":"completed","conclusion":"success"},{"number":2,"name":"Gradle","status":"completed","conclusion":"failure"},
            {"number":3,"name":"after","status":"completed","conclusion":"skipped"}]}]}""")[0]
        assertEquals("Gradle", GhActions.failedStep(j)!!.name)
    }

    @Test fun commitDetailCarriesStats() {
        val d = GhActions.parseCommitDetail("""{"sha":"abcdef1234567","html_url":"https://github.com/x/commit/abcdef1","commit":{"message":"title line\n\nbody","author":{"name":"A","date":"2026-12-14T06:00:00Z"}},
            "stats":{"additions":12,"deletions":3,"total":15},"files":[{"filename":"a/b.kt","status":"modified","additions":10,"deletions":3},{"filename":"c.md","status":"added","additions":2,"deletions":0}]}""")
        assertEquals("title line", d.commit.title); assertEquals("A", d.commit.author)
        assertEquals(12, d.additions); assertEquals(3, d.deletions); assertEquals(2, d.files.size); assertEquals("a/b.kt", d.files[0].name)
        assertNotNull(d.commit.date)
        assertEquals(1, GhActions.parseCommits("""[{"sha":"1","commit":{"message":"m","author":{"name":"n","date":"2026-12-14T06:00:00Z"}},"html_url":"u"}]""").size)
    }

    @Test fun treeListsFoldersFirst() {
        val t = GhActions.parseTree("""[{"name":"b.kt","path":"d/b.kt","type":"file","size":5},{"name":"sub","path":"d/sub","type":"dir"},{"name":"A.md","path":"d/A.md","type":"file","size":9}]""")
        assertEquals(listOf("sub", "A.md", "b.kt"), t.map { it.name }); assertTrue(t[0].dir)
    }

    @Test fun filePreviewDecodesTextAndRefusesBinary() {
        val b64 = java.util.Base64.getMimeEncoder().encodeToString("hello\nworld\n".toByteArray())
        val p = GhActions.parseFile("""{"name":"a.txt","path":"a.txt","size":12,"encoding":"base64","content":"${b64.replace("\r\n", "\\n")}","html_url":"u"}""")
        assertEquals("hello\nworld\n", p.text); assertFalse(p.truncated)
        val bin = java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 0, 2, 3))
        val q = GhActions.parseFile("""{"name":"a.bin","path":"a.bin","size":4,"encoding":"base64","content":"$bin"}""")
        assertNull(q.text); assertEquals("Binary file, no preview", q.note)
        val big = GhActions.parseFile("""{"name":"big","path":"big","size":2000000,"encoding":"none","content":""}""")
        assertNull(big.text); assertTrue(big.note!!.contains("1 MB"))
    }
}
