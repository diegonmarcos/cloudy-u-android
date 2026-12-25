package com.diegonmarcos.superapp.appstore

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket

/**
 * #2140 P6 the commit list goes through the fleet git-proxy first, with the fleet bearer sent only there; every read the proxy has no route for
 * (and every proxy failure) is GitHub's, and the screen says which leg answered. A fake proxy on loopback answers the recorded shape of
 * GET /git/repos/{owner}/{repo}/commits: {repo, commits:[{sha,message,author,date,html_url}], cached_at}.
 */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class GhActionsProxy2140Test {
    private var server: ServerSocket? = null
    private var acceptor: Thread? = null
    private val seenAuth = mutableListOf<String?>()
    private val seenPath = mutableListOf<String>()
    private var status = 200
    private val savedBase = GhActions.proxyBase
    private val savedBearer = GhActions.proxyBearer

    private val body = """{"repo":"diegonmarcos/cloudy-u-android","cached_at":"2026-12-18T10:00:00Z","commits":[
        {"sha":"82c6277119aaaa","message":"Cloud SuperApp #2164 P6: test import fix\n\nbody line","author":"Ada","date":"2026-12-18T09:00:00Z","html_url":"https://github.com/x/y/commit/82c6277119aaaa"},
        {"sha":"e8bc929f40bbbb","message":"second","author":"Bob","date":"2026-12-17T09:00:00Z","html_url":"https://github.com/x/y/commit/e8bc929f40bbbb"}]}"""

    /** A plain-socket HTTP/1.1 server: the Android unit-test classpath has no com.sun.net.httpserver (GhActionsCacheTest does the same). One request per connection. */
    @Before fun up() {
        val s = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        Thread {
            while (!s.isClosed) try {
                s.accept().use { c ->
                    val r = c.getInputStream().bufferedReader()
                    val first = r.readLine() ?: return@use
                    var auth: String? = null
                    while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break; if (l.startsWith("Authorization:", ignoreCase = true)) auth = l.substringAfter(':').trim() }
                    synchronized(seenAuth) { seenAuth += auth; seenPath += first.split(' ')[1] }
                    val out = (if (status == 200) body else """{"error":"missing_authorization","code":"$status"}""").toByteArray()
                    val o = c.getOutputStream()
                    o.write("HTTP/1.1 $status X\r\nContent-Type: application/json\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray()); o.write(out); o.flush()
                }
            } catch (ignored: java.io.IOException) { /* closed while accepting */ }
        }.also { it.isDaemon = true; it.start(); acceptor = it }
        server = s
        val base = "http://127.0.0.1:${s.localPort}/git/repos/${GhActions.REPO}"
        GhActions.proxyBase = { base }
        GhActions.proxyBearer = { "fleet-bearer-SECRET-123" }
    }

    @After fun down() { server?.close(); GhActions.proxyBase = savedBase; GhActions.proxyBearer = savedBearer }

    @Test fun `the first unfiltered commit page is the one list the proxy carries`() {
        assertNull(GhActions.proxyRoute("commits", null, 1, 30))
        assertNull(GhActions.proxyRoute("commits", "", 1, 50))
        assertNotNull(GhActions.proxyRoute("commits", "ac_cloud-store", 1, 30))   // no path filter
        assertNotNull(GhActions.proxyRoute("commits", null, 2, 30))                // no page parameter
        assertNotNull(GhActions.proxyRoute("commits", null, 1, 51))                // its ceiling is 50 rows
        assertNull(GhActions.proxyRoute("runs", null, 1, 100))                      // the runs rows now carry id, sha and times: two proxy pages of 50
        assertNotNull(GhActions.proxyRoute("runs", null, 1, 75))                    // a page size the proxy cannot tile
        assertNull(GhActions.proxyRoute("jobs")); assertNull(GhActions.proxyRoute("logs")); assertNull(GhActions.proxyRoute("contents"))
        assertNotNull(GhActions.proxyRoute("commit-detail"))                        // no such route
    }

    @Test fun `a proxy answer is read into the same commits GitHub's own answer would give`() {
        val viaProxy = GhActions.parseCommits(GhActions.proxyCommitsAsGithub(body))
        assertEquals(2, viaProxy.size)
        val c = viaProxy[0]
        assertEquals("82c6277119aaaa", c.sha); assertEquals("Ada", c.author)
        assertEquals("Cloud SuperApp #2164 P6: test import fix", c.title)
        assertEquals("Cloud SuperApp #2164 P6: test import fix\n\nbody line", c.message)
        assertEquals("https://github.com/x/y/commit/82c6277119aaaa", c.url)
        assertEquals(GhActions.parseTime("2026-12-18T09:00:00Z"), c.date)
        // GitHub's own shape for the same commit parses to the same row (parity of the two legs)
        val gh = GhActions.parseCommits("""[{"sha":"82c6277119aaaa","html_url":"https://github.com/x/y/commit/82c6277119aaaa","commit":{"message":"Cloud SuperApp #2164 P6: test import fix\n\nbody line","author":{"name":"Ada","date":"2026-12-18T09:00:00Z"}}}]""")[0]
        assertEquals(listOf(gh.sha, gh.author, gh.date, gh.title, gh.message, gh.url), listOf(c.sha, c.author, c.date, c.title, c.message, c.url))
    }

    @Test fun `the bearer goes to the proxy with the page size, and the leg is named`() {
        val got = GhActions.commitsViaProxy(30)
        assertNotNull(got)
        assertEquals(listOf("Bearer fleet-bearer-SECRET-123"), seenAuth)
        assertEquals("/git/repos/${GhActions.REPO}/commits?per_page=30", seenPath.single())
        assertEquals("fleet git-proxy", GhActions.routeLine())
        assertFalse(GhActions.routeLine().contains("SECRET"))
    }

    @Test fun `a refusing proxy is passed over and says why, without the bearer`() {
        for (code in listOf(401, 403, 502)) {
            status = code
            assertNull(GhActions.commitsViaProxy(30))
            assertTrue(GhActions.routeLine(), GhActions.routeLine().startsWith("GitHub (fleet git-proxy failed:"))
            assertTrue(GhActions.routeLine().contains(code.toString()))
            assertFalse(GhActions.routeLine().contains("SECRET"))
        }
    }

    @Test fun `the proxy comes from the feed declaration, for this repo only, and a declaration without one means GitHub`() {
        val decl = { proxy: String -> """{"feeds":[{"id":"commits","label":"c","url":"https://x/commits","proxy":{"url":"$proxy/commits?per_page=50","items":"commits"}}]}""" }
        FeedViewer.testDecl = decl("https://h.example/git/repos/${GhActions.REPO}")
        try {
            val ctx = org.robolectric.RuntimeEnvironment.getApplication()
            assertEquals("https://h.example/git/repos/${GhActions.REPO}", FeedViewer.proxyRepoBase(ctx))
            FeedViewer.testDecl = decl("https://h.example/git/repos/someone/else")
            assertNull(FeedViewer.proxyRepoBase(ctx))
            FeedViewer.testDecl = """{"feeds":[{"id":"commits","label":"c","url":"https://x/commits","proxy":null}]}"""
            assertNull(FeedViewer.proxyRepoBase(ctx))
        } finally { FeedViewer.testDecl = null }
        GhActions.proxyBase = { "" }
        assertNull(GhActions.commitsViaProxy(30))
        assertTrue(GhActions.routeLine().contains("names no git-proxy"))
        assertTrue(seenPath.isEmpty())
    }

    @Test fun `no fleet sign-in means the proxy is not asked at all`() {
        GhActions.proxyBearer = { "" }
        assertNull(GhActions.commitsViaProxy(30))
        assertTrue(seenPath.isEmpty())
        assertTrue(GhActions.routeLine().startsWith("GitHub (not signed in to the fleet"))
    }

    @Test fun `an unreachable proxy is a fallback, not an empty list`() {
        // close() can return while accept() still holds the listening socket, and a connect in that window is served: wait for the acceptor to leave.
        server?.close(); server = null; acceptor?.join(5_000)
        assertNull(GhActions.commitsViaProxy(30))
        assertTrue(GhActions.routeLine().contains("Unreachable"))
    }

    @Test fun `the bearer is never sent to GitHub`() {
        // authorize() adds only the scoped GitHub token and only for api.github.com: the fleet bearer has no path to it
        val src = java.io.File(System.getProperty("user.dir"), "src/main/java/com/diegonmarcos/superapp/appstore/GhActions.kt").readText()
        assertEquals(1, Regex("proxyBearer\\(\\)").findAll(src).count())
        assertFalse(src.substringAfter("private fun authorize").substringBefore("private fun noteQuota").contains("proxyBearer"))
    }
}
