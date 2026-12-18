package com.diegonmarcos.superapp.appstore

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket

/**
 * #2140 P6 runs, jobs, contents (the Files tree and a file preview) and job logs go through the fleet git-proxy first, GitHub on any miss, and
 * what the proxy answers reads into the SAME model GitHub's own answer would give (field parity). A fake proxy on loopback answers the shape of
 * git-proxy-api's /runs, /runs/:id/jobs, /contents and /jobs/:id/logs.
 */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class GhActionsProxyRoutes2140Test {
    private var server: ServerSocket? = null
    private val seen = java.util.Collections.synchronizedList(mutableListOf<Pair<String, String?>>())
    private var status = 200
    private val savedBase = GhActions.proxyBase
    private val savedBearer = GhActions.proxyBearer
    private val repo = GhActions.REPO

    private val proxyRun = """{"id":4242,"run_number":77,"name":"Ship Cloud Store","display_title":"fix it","status":"completed","conclusion":"success","event":"push","head_sha":"abcdef1234","path":".github/workflows/ship-store.yml","created_at":"2026-12-18T09:00:00Z","started_at":"2026-12-18T09:00:05Z","updated_at":"2026-12-18T09:10:00Z","completed_at":"2026-12-18T09:10:00Z","html_url":"https://github.com/x/y/actions/runs/4242"}"""
    private val githubRun = """{"id":4242,"run_number":77,"name":"Ship Cloud Store","display_title":"fix it","status":"completed","conclusion":"success","event":"push","head_sha":"abcdef1234","path":".github/workflows/ship-store.yml","created_at":"2026-12-18T09:00:00Z","run_started_at":"2026-12-18T09:00:05Z","updated_at":"2026-12-18T09:10:00Z","html_url":"https://github.com/x/y/actions/runs/4242"}"""
    private val jobs = """{"repo":"$repo","run_id":4242,"total_count":1,"jobs":[{"id":9,"run_id":4242,"name":"Build apk","status":"completed","conclusion":"failure","created_at":"2026-12-18T09:00:01Z","started_at":"2026-12-18T09:00:10Z","completed_at":"2026-12-18T09:05:00Z","html_url":"https://github.com/x/y/job/9","runner_name":"r1","steps":[{"name":"Compile","status":"completed","conclusion":"failure","number":3,"started_at":"2026-12-18T09:01:00Z","completed_at":"2026-12-18T09:04:00Z"}]}],"cached_at":"2026-12-18T10:00:00Z"}"""
    private val dirProxy = """{"repo":"$repo","ref":"main","path":"ab","type":"dir","entries":[{"type":"file","name":"b.txt","path":"ab/b.txt","sha":"s1","size":5,"html_url":"https://github.com/x/y/blob/main/ab/b.txt"},{"type":"dir","name":"sub","path":"ab/sub","sha":"s2","size":0,"html_url":"https://github.com/x/y/tree/main/ab/sub"}],"cached_at":"2026-12-18T10:00:00Z"}"""
    private val dirGithub = """[{"type":"file","name":"b.txt","path":"ab/b.txt","sha":"s1","size":5,"html_url":"https://github.com/x/y/blob/main/ab/b.txt"},{"type":"dir","name":"sub","path":"ab/sub","sha":"s2","size":0,"html_url":"https://github.com/x/y/tree/main/ab/sub"}]"""
    private val file = """{"type":"file","name":"a.txt","path":"a.txt","sha":"s3","size":5,"html_url":"https://github.com/x/y/blob/main/a.txt","encoding":"base64","content":"aGVsbG8="}"""
    private val log = "2026-12-18T09:01:00Z ##[error]Compilation failed\n2026-12-18T09:01:01Z fine\n"

    private fun answer(path: String): String = when {
        path.startsWith("/git/repos/$repo/runs/4242/jobs") -> jobs
        path.startsWith("/git/repos/$repo/runs") -> """{"repo":"$repo","runs":[$proxyRun],"cached_at":"2026-12-18T10:00:00Z"}"""
        path.startsWith("/git/repos/$repo/contents?path=ab") -> dirProxy
        path.startsWith("/git/repos/$repo/contents") -> """${file.dropLast(1)},"repo":"$repo","cached_at":"x"}"""
        path.startsWith("/git/repos/$repo/jobs/9/logs") -> log
        else -> "{}"
    }

    @Before fun up() {
        val s = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        Thread {
            while (!s.isClosed) try {
                s.accept().use { c ->
                    val r = c.getInputStream().bufferedReader()
                    val first = r.readLine() ?: return@use
                    var auth: String? = null
                    while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break; if (l.startsWith("Authorization:", ignoreCase = true)) auth = l.substringAfter(':').trim() }
                    val path = first.split(' ')[1]
                    seen += path to auth
                    val out = (if (status == 200) answer(path) else """{"error":"upstream_error","code":"$status"}""").toByteArray()
                    val o = c.getOutputStream()
                    o.write("HTTP/1.1 $status X\r\nContent-Type: application/json\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray()); o.write(out); o.flush()
                }
            } catch (ignored: java.io.IOException) { /* closed while accepting */ }
        }.also { it.isDaemon = true; it.start() }
        server = s
        val base = "http://127.0.0.1:${s.localPort}/git/repos/$repo"
        GhActions.proxyBase = { base }
        GhActions.proxyBearer = { "fleet-bearer-SECRET-123" }
    }

    @After fun down() { server?.close(); GhActions.proxyBase = savedBase; GhActions.proxyBearer = savedBearer }

    @Test fun `the plan maps each GitHub read onto a proxy route with its filters`() {
        val api = "https://api.github.com/repos/$repo"
        val p = GhActions.proxyPlan("$api/actions/workflows/ship-store.yml/runs?branch=main&status=success&per_page=5") as GhActions.ProxyPlan
        assertEquals(listOf("runs?per_page=5&page=1&workflow=ship-store.yml&branch=main&status=success"), p.paths)
        val two = GhActions.proxyPlan("$api/actions/runs?per_page=100&page=2") as GhActions.ProxyPlan
        assertEquals(listOf("runs?per_page=50&page=3", "runs?per_page=50&page=4"), two.paths)
        assertEquals(listOf("runs/4242/jobs"), (GhActions.proxyPlan("$api/actions/runs/4242/jobs?per_page=100") as GhActions.ProxyPlan).paths)
        assertEquals(listOf("contents?path=a%20b%2Fc&ref=main"), (GhActions.proxyPlan("$api/contents/a%20b/c?ref=main") as GhActions.ProxyPlan).paths.map { it.replace("+", "%20") })
        assertEquals(listOf("contents?path=&ref=main"), (GhActions.proxyPlan("$api/contents/?ref=main") as GhActions.ProxyPlan).paths)
        assertTrue(GhActions.proxyPlan("$api/commits/abc") is String)           // commit detail: GitHub only
        assertTrue(GhActions.proxyPlan("$api/check-runs/9/annotations?per_page=30") is String)
    }

    @Test fun `runs come from the proxy first with the bearer and read into the same Run as GitHub's row`() {
        val runs = GhActions.workflowRuns("ship-store.yml", 1)
        assertEquals("fleet git-proxy", GhActions.routeLine("runs"))
        assertEquals("/git/repos/$repo/runs?per_page=1&page=1&workflow=ship-store.yml", seen.single().first)
        assertEquals("Bearer fleet-bearer-SECRET-123", seen.single().second)
        val gh = GhActions.parseRuns("""{"workflow_runs":[$githubRun]}""").single()
        val r = runs.single()
        fun key(x: GhActions.Run) = listOf(x.id, x.number, x.name, x.title, x.status, x.conclusion, x.event, x.sha, x.path, x.createdAt, x.startedAt, x.updatedAt, x.url)
        assertEquals(key(gh), key(r))
        assertEquals("abcdef1234", r.sha); assertEquals(4242L, r.id); assertNotNull(r.startedAt)
    }

    @Test fun `a hundred runs a page are two proxy pages of fifty, in order`() {
        val runs = GhActions.recentRuns(2)
        assertEquals(listOf("/git/repos/$repo/runs?per_page=50&page=3", "/git/repos/$repo/runs?per_page=50&page=4"), seen.map { it.first })
        assertEquals(2, runs.size)
    }

    @Test fun `jobs and steps read the same through the proxy as from GitHub`() {
        val viaProxy = GhActions.jobs(4242)
        assertEquals("fleet git-proxy", GhActions.routeLine("jobs"))
        assertEquals("/git/repos/$repo/runs/4242/jobs", seen.single().first)
        val j = viaProxy.single()
        assertEquals(listOf(9L, "Build apk", "completed", "failure", "r1"), listOf(j.id, j.name, j.status, j.conclusion, j.runner))
        assertNotNull(j.createdAt); assertNotNull(j.startedAt); assertNotNull(j.completedAt)
        assertEquals("Compile", GhActions.failedStep(j)?.name)
        assertEquals(3, j.steps.single().number)
    }

    @Test fun `the files tree and a file preview come through the contents route in GitHub's shape`() {
        val t = GhActions.tree("ab")
        assertEquals("fleet git-proxy", GhActions.routeLine("contents"))
        assertTrue(seen.single().first.startsWith("/git/repos/$repo/contents?path=ab"))
        val gh = GhActions.parseTree(dirGithub)
        assertEquals(gh.map { listOf(it.name, it.path, it.dir, it.size, it.url) }, t.map { listOf(it.name, it.path, it.dir, it.size, it.url) })
        assertTrue(t.first().dir)   // folders first
        val f = GhActions.file("a.txt")
        assertEquals("hello", f.text); assertEquals("a.txt", f.name); assertEquals(5L, f.size)
    }

    @Test fun `a job log's error lines come from the proxy log route`() {
        val lines = GhActions.jobLogErrors(9)
        assertEquals("fleet git-proxy", GhActions.routeLine("logs"))
        assertEquals("/git/repos/$repo/jobs/9/logs", seen.single().first)
        assertTrue(lines.toString(), lines.any { it.contains("Compilation failed") })
        assertFalse(GhActions.routeLine("logs").contains("SECRET"))
    }

    @Test fun `a refusing proxy is passed over per kind, says why, and never leaks the bearer`() {
        status = 502
        for (call in listOf<() -> Any>({ GhActions.jobs(4242) }, { GhActions.workflowRuns("ship-store.yml", 1) }, { GhActions.tree("ab") }, { GhActions.jobLogErrors(9) })) {
            runCatching { call() }   // the fallback is GitHub itself; whatever it answers is not this test's business
        }
        for (kind in listOf("jobs", "runs", "contents", "logs")) {
            val line = GhActions.routeLine(kind)
            assertTrue("$kind: $line", line.startsWith("GitHub (fleet git-proxy failed:") && line.contains("502"))
            assertFalse(line.contains("SECRET"))
        }
        assertTrue(seen.isNotEmpty())
    }

    @Test fun `without a fleet sign-in or a declared proxy none of these reads asks the proxy`() {
        GhActions.proxyBearer = { "" }
        runCatching { GhActions.jobs(4242) }
        assertTrue(GhActions.routeLine("jobs").startsWith("GitHub (not signed in to the fleet"))
        GhActions.proxyBearer = { "fleet-bearer-SECRET-123" }; GhActions.proxyBase = { "" }
        runCatching { GhActions.workflowRuns("ship-store.yml", 1) }
        assertTrue(GhActions.routeLine("runs").contains("names no git-proxy"))
        assertTrue(seen.isEmpty())
    }

    @Test fun `commit detail has no proxy route and stays on GitHub`() {
        assertNotNull(GhActions.proxyRoute("commit-detail"))
        assertTrue(GhActions.proxyPlan("https://api.github.com/repos/$repo/commits/abc") is String)
    }
}
