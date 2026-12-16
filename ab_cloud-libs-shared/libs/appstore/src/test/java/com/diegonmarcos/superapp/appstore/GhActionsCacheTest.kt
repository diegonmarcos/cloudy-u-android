package com.diegonmarcos.superapp.appstore

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

/**
 * #2141 The Actions / Commits / Repos reads over a real local HTTP server: the first read is stored with its ETag, the refresh is conditional (a 304
 * moves the time, spends nothing), a 403 rate limit and an offline server leave the stored data readable with its timestamp, and a refused quota is
 * not hammered before GitHub's own reset time.
 */
class GhActionsCacheTest {
    private lateinit var dir: File
    private var server: HttpServer? = null
    private val hits = AtomicInteger()
    @Volatile private var mode = "ok"
    @Volatile private var clockNow = 1_000L
    private lateinit var url: String

    @Before fun setUp() {
        RemoteCache.detach(); dir = Files.createTempDirectory("gh-cache").toFile(); RemoteCache.init(dir)
        GhActions.clearBlock(); GhActions.clock = { clockNow }
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex ->
            hits.incrementAndGet()
            val inm = ex.requestHeaders.getFirst("If-None-Match")
            when {
                mode == "quota" -> { ex.responseHeaders.add("X-RateLimit-Remaining", "0"); ex.responseHeaders.add("X-RateLimit-Reset", (clockNow + 840).toString())
                    val b = """{"message":"API rate limit exceeded for 1.2.3.4"}""".toByteArray(); ex.sendResponseHeaders(403, b.size.toLong()); ex.responseBody.use { it.write(b) } }
                inm == "\"v1\"" -> { ex.sendResponseHeaders(304, -1) }
                else -> { ex.responseHeaders.add("ETag", "\"v1\""); val b = """{"hello":"world"}""".toByteArray(); ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) } }
            }
            ex.close()
        }
        s.start(); server = s
        url = "http://127.0.0.1:${s.address.port}/repos/x/actions/runs"
    }

    @After fun tearDown() { server?.stop(0); RemoteCache.detach(); dir.deleteRecursively(); GhActions.clock = { System.currentTimeMillis() / 1000 }; GhActions.clearBlock() }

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
        try { GhActions.get(url) } catch (_: SourceResolver.HttpStatus) {}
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
        server!!.stop(0); server = null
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
