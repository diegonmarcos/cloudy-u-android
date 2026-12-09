package app.sterna.core.data.mail

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2064 step 4, T13 (design B.5.5): requests are sized by the link so they finish. A timeout halves the next request,
 * a quick success grows it by 25 %, never above the server's limit; on a 5 KB/s link where the fixed batch of 25
 * (#1763) never finished, the run reaches chunk 1 and stores bodies within the run.
 *
 * Planted defects that turn it red: a fixed chunk (no halving on a timeout); growth past the server's maxObjectsInGet;
 * the class read from nothing (an unknown network not starting small).
 */
class LinkAdaptive2064Test {
    private var clock = 0L

    @Test fun `successes grow the chunk, never above the server, a timeout halves it`() {
        val c = AdaptiveChunk({ LinkClass.NORMAL }, serverMax = 20, now = { clock })
        assertEquals("starts at the class minimum", 10, c.size())
        val seen = mutableListOf<Int>()
        repeat(6) { c.onSuccess(1_000); seen += c.size() }
        assertEquals(listOf(13, 17, 20, 20, 20, 20), seen)
        c.onFailure()
        assertEquals(10, c.size())
        assertTrue("a failure backs off at least 30 s", c.waitMs() >= 30_000)
        c.onFailure()
        assertEquals(5, c.size())
        assertTrue(c.waitMs() >= 60_000)
        // A slow success (over 4 s) does not grow it.
        clock += 10 * 60_000
        c.onSuccess(9_000)
        assertEquals(5, c.size())
        assertEquals(0, c.waitMs())
    }

    @Test fun `an unknown network starts as SLOW with the smallest chunk, a measured trickle drops to TRICKLE`() {
        val m = LinkMeter(now = { clock })
        assertEquals(LinkClass.SLOW, m.classOf("k"))
        assertEquals(LinkClass.SLOW.bodyChunkMin, m.bodyChunk("k", 25).size())
        m.success("k", bytes = 300L * 1024, elapsedMs = 60_000)
        assertEquals(LinkClass.TRICKLE, m.classOf("k"))
        m.success("k", bytes = 50L * 1024 * 1024, elapsedMs = 10_000)
        m.success("k", bytes = 50L * 1024 * 1024, elapsedMs = 10_000)
        m.success("k", bytes = 50L * 1024 * 1024, elapsedMs = 10_000)
        assertEquals(LinkClass.FAST, m.classOf("k"))
    }

    @Test fun `on a 5 KB per s link the run reaches chunk 1 and stores bodies`() = runBlocking {
        val perMessage = 300L * 1024
        val bytesPerSec = 5L * 1024
        val timeoutMs = 90_000L
        val stored = linkedSetOf<String>()
        val sizes = mutableListOf<Int>()
        val meter = LinkMeter(now = { clock })
        val ids = (1..10).map { "m$it" }
        val port = object : BodyPrefetchPort {
            override suspend fun missingNewest(limit: Int) = ids.filter { it !in stored }.take(limit)
            override suspend fun missingAmong(ids: List<String>) = ids.filter { it !in stored }
            override suspend fun fetchAndStore(ids: List<String>) {
                sizes += ids.size
                val ms = ids.size * perMessage * 1000 / bytesPerSec
                if (ms > timeoutMs) {
                    clock += timeoutMs
                    meter.failure("k")
                    throw java.net.SocketTimeoutException("call timeout")
                }
                clock += ms
                meter.success("k", ids.size * perMessage, ms)
                stored += ids
            }
        }
        val chunk = meter.bodyChunk("k", serverMax = 25)
        val prefetcher = BodyPrefetcher(
            port, { PrefetchConditions.UNRESTRICTED },
            chunk = chunk, linkConcurrency = { meter.classOf("k").concurrency },
            clock = { clock }, pause = { clock += it },
        )
        val r = prefetcher.run(PrefetchTrigger.LIST_SYNC)
        assertTrue("bodies stored within the run (the fixed batch of 25 stored none): $stored", stored.size >= 1)
        assertEquals("every body of the run arrived", ids.toSet(), stored)
        assertEquals("the chunk ended at 1", 1, chunk.current())
        assertTrue("the first request was the unknown network's smallest chunk, never 25: $sizes", sizes.first() == LinkClass.SLOW.bodyChunkMin)
        assertTrue("never above the server's limit: $sizes", sizes.all { it <= 25 })
        assertEquals(null, r.skipped)
    }
}
