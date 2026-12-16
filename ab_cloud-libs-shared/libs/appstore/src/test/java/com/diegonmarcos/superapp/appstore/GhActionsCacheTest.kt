package com.diegonmarcos.superapp.appstore

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

/**
 * #2141 The Actions / Commits / Repos reads over a real local HTTP server: the first read is stored with its ETag, the refresh is conditional (a 304
 * moves the time, spends nothing), a 403 rate limit and an offline server leave the stored data readable with its timestamp, and a refused quota is
 * not hammered before GitHub's own reset time.
 */
class GhActionsCacheTest {
    private lateinit var dir: File
    private var server: ServerSocket? = null
    private val hits = AtomicInteger()
    @Volatile private var mode = "ok"
    @Volatile private var clockNow = 1_000L
    private lateinit var url: String

    /** A plain-socket HTTP/1.1 server (the Android unit-test classpath has no com.sun.net.httpserver): one request per connection, closed after the answer. */
    private fun serve(s: ServerSocket) = Thread {
        while (!s.isClosed) {
            try {
                s.accept().use { c ->
                    if (mode == "drop") return@use   // an unreachable server: the connection ends with no answer (a deterministic IOException)
                    val r = c.getInputStream().bufferedReader()
                    var inm: String? = null
                    while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break; if (l.startsWith("If-None-Match:", ignoreCase = true)) inm = l.substringAfter(':').trim() }
                    hits.incrementAndGet()
                    val out = c.getOutputStream()
                    fun send(status: String, headers: List<String>, body: String) {
                        val b = body.toByteArray()
                        out.write(("HTTP/1.1 $status\r\n" + headers.joinToString("") { "$it\r\n" } + "Content-Length: ${b.size}\r\nConnection: close\r\n\r\n").toByteArray()); out.write(b); out.flush()
                    }
                    when {
                        mode == "quota" -> send("403 Forbidden", listOf("X-RateLimit-Remaining: 0", "X-RateLimit-Reset: ${clockNow + 840}", "Content-Type: application/json"),
                            """{"message":"API rate limit exceeded for 1.2.3.4"}""")
                        inm == "\"v1\"" -> send("304 Not Modified", emptyList(), "")
                        else -> send("200 OK", listOf("ETag: \"v1\"", "Content-Type: application/json"), """{"hello":"world"}""")
                    }
                }
            } catch (ignored: java.io.IOException) { /* closed while accepting */ }
        }
    }.also { it.isDaemon = true; it.start() }

    @Before fun setUp() {
        RemoteCache.detach(); dir = Files.createTempDirectory("gh-cache").toFile(); RemoteCache.init(dir)
        GhActions.clearBlock(); GhActions.clock = { clockNow }
        val s = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        server = s; serve(s)
        url = "http://127.0.0.1:${s.localPort}/repos/x/actions/runs"
    }

    @After fun tearDown() { server?.close(); RemoteCache.detach(); dir.deleteRecursively(); GhActions.clock = { System.currentTimeMillis() / 1000 }; GhActions.clearBlock() }

    @Test fun theFirstReadIsStoredAndTheRefreshIsConditional() {
        val a = GhActions.reading(false) { GhActions.get(url) }
        assertEquals("""{"hello":"world"}""", a.value); assertEquals(1_000L, a.at)
        assertEquals("\"v1\"", RemoteCache.get(url)!!.etag)
        clockNow = 2_000
        val b = GhActions.reading(false) { GhActions.get(url) }
        assertEquals("a 304 answers from the stored body", """{"hello":"world"}""", b.value)
        assertEquals("and confirms it at the new time", 2_000L, b.at)
        assertEquals(2_000L, RemoteCache.get(url)!!.fetchedAt)
    }

    @Test fun aRateLimitLeavesTheStoredDataReadableWithItsTimestamp() {
        GhActions.reading(false) { GhActions.get(url) }
        mode = "quota"; clockNow = 5_000
        try { GhActions.reading(false) { GhActions.get(url) }; fail("the quota refusal must surface") } catch (e: SourceResolver.HttpStatus) {
            assertTrue(e.quota); assertEquals(5_840L, e.resetEpoch)
            assertTrue(FeedViewer.explain(e).contains("Rate limit reached"))
        }
        val stale = GhActions.reading(true) { GhActions.get(url) }
        assertEquals("the last data is still served from disk", """{"hello":"world"}""", stale.value)
        assertEquals("with the time it was really read", 1_000L, stale.at)
    }

    @Test fun aRefusedQuotaIsNotHammeredBeforeItsResetTime() {
        mode = "quota"
        try { GhActions.get(url) } catch (ignored: SourceResolver.HttpStatus) {}
        val after = hits.get()
        repeat(3) { try { GhActions.get(url); fail() } catch (e: SourceResolver.HttpStatus) { assertTrue(e.quota) } }
        assertEquals("no request goes out while GitHub says the quota is closed", after, hits.get())
        clockNow += 900          // past the reset
        mode = "ok"
        assertEquals("""{"hello":"world"}""", GhActions.get(url))
        assertEquals(after + 1, hits.get())
    }

    @Test fun offlineKeepsTheStoredDataToo() {
        GhActions.reading(false) { GhActions.get(url) }
        mode = "drop"
        try { GhActions.reading(false) { GhActions.get(url) }; fail("offline must surface") } catch (e: java.io.IOException) { assertFalse(e is GhActions.NotCached) }
        assertEquals("""{"hello":"world"}""", GhActions.reading(true) { GhActions.get(url) }.value)
    }

    @Test fun aViewNeverReadBeforeHasNothingToPaintFromDisk() {
        try { GhActions.reading(true) { GhActions.get(url) }; fail() } catch (e: GhActions.NotCached) { assertNotNull(e.message) }
        assertEquals("a cache-only read never touches the network", 0, hits.get())
    }

    @Test fun aCompositeReadIsStampedWithItsOldestIngredient() {
        val other = url.replace("runs", "jobs")
        GhActions.reading(false) { GhActions.get(url) }               // read at 1000
        clockNow = 4_000
        GhActions.reading(false) { GhActions.get(other) }             // read at 4000
        val s = GhActions.reading(true) { GhActions.get(url) + GhActions.get(other) }
        assertEquals(1_000L, s.at)
    }
}
