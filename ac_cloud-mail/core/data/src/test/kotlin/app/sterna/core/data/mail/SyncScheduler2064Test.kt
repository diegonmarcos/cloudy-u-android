package app.sterna.core.data.mail

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2064 step 6 (design B.5.4, B.5.5): the core pass is sized by the link's measured capacity and its declared cost, and
 * the order of the first fill is the core's (its fake-server tests T10, T11, T12, T16 are `t2064_*` in mail-core-rs).
 *
 * Planted defects that turn it red (test/mutations-2064.json): raw messages prefetched on a metered link
 * (`metered-raw-prefetch`); a weak-link refresh running the full pass (`refresh-always-full`); the verifier on a trickle
 * (`verify-on-trickle`); the worker's pass without the plan (`worker-pass-unplanned`).
 */
class SyncScheduler2064Test {
    private val wifi = PrefetchConditions(connected = true, unmetered = true, batterySaver = false)
    private val mobile = PrefetchConditions(connected = true, unmetered = false, batterySaver = false)
    private val saver = PrefetchConditions(connected = true, unmetered = true, batterySaver = true)

    @Test fun `a metered link never prefetches raw messages and verifies weekly`() {
        val fast = SyncScheduler.plan(wifi, LinkClass.FAST, interactive = false, accountHeld = true, serverBatch = 500)
        assertEquals(SyncScheduler.PREFETCH_BODIES, fast.prefetchRaw)
        assertEquals(SyncScheduler.DAY_MS, fast.verifyAfterMs)
        val metered = SyncScheduler.plan(mobile, LinkClass.FAST, interactive = false, accountHeld = true, serverBatch = 500)
        assertEquals("no 8 MB raw messages on mobile data", 0, metered.prefetchRaw)
        assertTrue(metered.prefetchBodies in 1 until SyncScheduler.PREFETCH_BODIES)
        assertEquals(SyncScheduler.WEEK_MS, metered.verifyAfterMs)
    }

    @Test fun `a link never measured starts small but keeps the raw prefetch and the verifier`() {
        val p = SyncScheduler.plan(wifi, link = null, interactive = true, accountHeld = true, serverBatch = 500)
        assertEquals("a fresh install still stores raw messages for the offline reader", SyncScheduler.PREFETCH_BODIES, p.prefetchRaw)
        assertTrue(p.verify)
        assertEquals(SyncScheduler.MODE_FULL, p.mode)
        assertEquals(LinkClass.SLOW.headerChunkMax, p.getChunk)
        assertEquals(LinkClass.SLOW.bodyChunkMax, p.bodyChunk)
        assertEquals(256 * 1024, p.maxBodyBytes)
        assertEquals(0, SyncScheduler.plan(mobile, link = null, interactive = false, accountHeld = true, serverBatch = 500).prefetchRaw)
    }

    @Test fun `battery saver stops the body fill, a weak link stops the raw fill`() {
        val s = SyncScheduler.plan(saver, LinkClass.FAST, interactive = false, accountHeld = true, serverBatch = 500)
        assertEquals(0, s.prefetchBodies)
        assertEquals(0, s.headBodies)
        assertEquals(0, s.prefetchRaw)
        val slow = SyncScheduler.plan(wifi, LinkClass.SLOW, interactive = false, accountHeld = true, serverBatch = 500)
        assertEquals("a slow Wi-Fi is a weak link although it is unmetered", 0, slow.prefetchRaw)
    }

    @Test fun `a refresh on a weak link of a held account is one delta, everything else is the full pass`() {
        for (link in listOf(LinkClass.TRICKLE, LinkClass.SLOW)) {
            assertEquals(SyncScheduler.MODE_DELTA, SyncScheduler.plan(wifi, link, interactive = true, accountHeld = true, serverBatch = 500).mode)
            assertEquals("a first fill needs the full pass", SyncScheduler.MODE_FULL, SyncScheduler.plan(wifi, link, true, accountHeld = false, serverBatch = 500).mode)
            assertEquals(SyncScheduler.MODE_FULL, SyncScheduler.plan(wifi, link, interactive = false, accountHeld = true, serverBatch = 500).mode)
        }
        assertEquals(SyncScheduler.MODE_FULL, SyncScheduler.plan(wifi, LinkClass.FAST, interactive = true, accountHeld = true, serverBatch = 500).mode)
    }

    @Test fun `the verifier never runs on a trickle and bodies are cut to the class cap`() {
        val t = SyncScheduler.plan(wifi, LinkClass.TRICKLE, interactive = false, accountHeld = true, serverBatch = 500)
        assertFalse(t.verify)
        assertEquals(32 * 1024, t.maxBodyBytes)
        assertEquals(LinkClass.TRICKLE.bodyChunkMax, t.bodyChunk)
        assertEquals(LinkClass.TRICKLE.headerChunkMax, t.getChunk)
        assertTrue(SyncScheduler.plan(wifi, LinkClass.NORMAL, false, true, 500).verify)
    }

    @Test fun `no request asks more objects than the server takes`() {
        for (link in LinkClass.values()) {
            val p = SyncScheduler.plan(wifi, link, interactive = false, accountHeld = true, serverBatch = 7)
            assertTrue("$link get ${p.getChunk}", p.getChunk in 1..7)
            assertTrue("$link body ${p.bodyChunk}", p.bodyChunk in 1..7)
        }
    }

    @Test fun `every key sent to the core is a field of its SyncConfig (serde would ignore a typo silently)`() {
        val src = repoFile("ab_cloud-libs-shared/libs/mail-core-rs/src/sync.rs").readText()
        val body = src.substringAfter("pub struct SyncConfig {").substringBefore("\n}")
        val fields = Regex("""pub (\w+):""").findAll(body).map { m ->
            m.groupValues[1].split('_').mapIndexed { i, w -> if (i == 0) w else w.replaceFirstChar { it.uppercase() } }.joinToString("")
        }.toSet()
        assertTrue("parsed the core's fields: $fields", "headNewest" in fields && "mode" in fields && "verify" in fields)
        val plan = SyncScheduler.plan(mobile, LinkClass.SLOW, interactive = false, accountHeld = true, serverBatch = 100)
        val config = SyncScheduler.coreConfig(plan, "acc", "u1", listOf("id"), budgetMs = 1000)
        for (k in config.keys) assertTrue("$k is not a field of the core's SyncConfig", k in fields)
        assertEquals("full", config["mode"]!!.jsonPrimitive.content)
        assertEquals("0", config["prefetchRaw"]!!.jsonPrimitive.content)
    }

    @Test fun `both core passes of the repository run with the plan`() {
        val repo = repoFile("ac_cloud-mail/core/data/src/main/kotlin/app/sterna/core/data/mail/MailRepository.kt").readText()
        assertEquals(
            "the interactive and the worker pass both carry a plan",
            2,
            Regex("""plan = corePassPlan\(session, \w+(\.id)?, interactive = (true|false)\)""").findAll(repo).count(),
        )
        assertTrue(repo.contains("plan = corePassPlan(session, credentials.id, interactive = false)"))
    }

    private fun repoFile(path: String): File =
        generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, path) }.firstOrNull { it.isFile }
            ?: error("cannot find $path from ${File("").absolutePath}")
}
