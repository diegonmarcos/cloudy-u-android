package com.diegonmarcos.superapp.core

import com.diegonmarcos.superapp.core.BackgroundNet.Job
import com.diegonmarcos.superapp.core.BackgroundNet.Metered
import com.diegonmarcos.superapp.core.BackgroundNet.Net
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files

/** #2029 C / #2039 the BackgroundNet rules, the ledger, the session's re-check and the counting transports. Pure JVM. */
class BackgroundNetTest {
    private val dir: File = Files.createTempDirectory("bgnet").toFile()
    private var now = 1_764_000_000_000L
    private val clock = { now }
    private val ledger = BackgroundNetLedger(dir, clock)

    @After fun reset() { BackgroundNet.declaredForTest = null; dir.deleteRecursively() }

    private fun job(m: Metered, day: Long = 0, run: Long = 0, store: String = "") = Job("j", m, day, run, 0, store)

    /** [size] zero bytes, read in [chunk]-byte buffers until the end or a refusal. */
    private fun pump(s: Session, size: Long, chunk: Int = 8192): Long {
        val src = object : InputStream() {
            var left = size
            override fun read(): Int = if (left-- > 0) 0 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = minOf(len.toLong(), left).toInt(); left -= n; return n
            }
        }
        val input = s.input(src)
        val buf = ByteArray(chunk)
        var got = 0L
        try { while (true) { val n = input.read(buf); if (n < 0) break; got += n } } catch (e: BackgroundNetRefused) { /* the gate */ }
        return got
    }

    private fun session(j: Job?, user: Boolean, net: () -> Net) = Session("j", j, user, net, ledger, clock)

    @Test fun parseReadsTheBakedShapeAndDropsBadIds() {
        val jobs = BackgroundNet.parse("a|never|0|0|0|;b-2|budget|20|100|5|pins;BAD|allowed;c|nonsense;;")
        assertEquals(listOf("a", "b-2", "c"), jobs.map { it.id })
        assertEquals(Job("b-2", Metered.BUDGET, 20, 100, 5, "pins"), jobs[1])
        assertEquals("an unknown rule is never", Metered.NEVER, jobs[2].metered)
        assertTrue(BackgroundNet.parse("").isEmpty())
    }

    @Test fun theRuleTable() {
        fun ok(j: Job?, n: Net, user: Boolean, today: Long = 0, run: Long = 0, next: Long = 0) = BackgroundNet.decide(j, "j", n, user, today, run, next).allowed
        assertFalse("undeclared", ok(null, Net.UNMETERED, true))
        for (m in Metered.values()) {
            assertFalse("no network $m", ok(job(m), Net.NONE, true))
            assertTrue("unmetered $m", ok(job(m), Net.UNMETERED, false))
        }
        assertFalse(ok(job(Metered.NEVER), Net.METERED, false))
        assertFalse(ok(job(Metered.NEVER), Net.METERED, true))
        assertFalse(ok(job(Metered.USER_ONLY), Net.METERED, false))
        assertTrue(ok(job(Metered.USER_ONLY), Net.METERED, true))
        assertTrue(ok(job(Metered.ALLOWED), Net.METERED, false))
        val b = job(Metered.BUDGET, day = 10)
        assertTrue(ok(b, Net.METERED, false, today = 9 * BackgroundNet.MB, next = BackgroundNet.MB))
        assertFalse(ok(b, Net.METERED, false, today = 9 * BackgroundNet.MB, next = BackgroundNet.MB + 1))
        assertTrue("the user's own start is not budgeted", ok(b, Net.METERED, true, today = 99 * BackgroundNet.MB))
        val r = job(Metered.ALLOWED, run = 2)
        assertTrue(ok(r, Net.UNMETERED, false, run = BackgroundNet.MB, next = BackgroundNet.MB))
        assertFalse(ok(r, Net.UNMETERED, false, run = BackgroundNet.MB, next = BackgroundNet.MB + 1))
    }

    @Test fun theSchedulerConstraintFollowsTheRule() {
        BackgroundNet.declaredForTest = listOf(Job("n", Metered.NEVER), Job("u", Metered.USER_ONLY), Job("b", Metered.BUDGET), Job("a", Metered.ALLOWED))
        assertEquals("UNMETERED", BackgroundNet.workNetworkType("n", userInitiated = true))
        assertEquals("UNMETERED", BackgroundNet.workNetworkType("u"))
        assertEquals("CONNECTED", BackgroundNet.workNetworkType("u", userInitiated = true))
        assertEquals("CONNECTED", BackgroundNet.workNetworkType("b"))
        assertEquals("CONNECTED", BackgroundNet.workNetworkType("a"))
        assertEquals("an undeclared job waits for Wi-Fi", "UNMETERED", BackgroundNet.workNetworkType("nope", userInitiated = true))
        assertEquals(5, BackgroundNet.maxAttempts("n"))
    }

    @Test fun aNeverJobMovesNoByteOnMeteredAndTheRefusalIsInTheLedger() {
        val s = session(job(Metered.NEVER), false) { Net.METERED }
        assertFalse(s.admit.allowed)
        assertEquals(0L, pump(s, 4 * BackgroundNet.MB))
        assertEquals(0L, s.bytes())
        s.close()
        val row = ledger.rows().single()
        assertEquals(Net.METERED.key, row.network)
        assertTrue(row.refused >= 1)
        assertEquals(1, row.runs)
        assertTrue(row.lastReason, row.lastReason.contains("unmetered"))
    }

    @Test fun aRunThatStartedOnWifiStopsWhenThePhoneMovesToMobileData() {
        var net = Net.UNMETERED
        val s = session(job(Metered.NEVER), false) { net }
        val src = object : InputStream() { override fun read(): Int = 0; override fun read(b: ByteArray, off: Int, len: Int) = len }
        val input = s.input(src)
        val buf = ByteArray(1024)
        assertEquals(1024, input.read(buf))
        net = Net.METERED
        now += 1_000
        try { input.read(buf); fail("a metered read went through") } catch (e: BackgroundNetRefused) { assertEquals("j", e.jobId) }
        assertEquals(1024L, s.bytes())
        assertEquals(0L, s.meteredBytes())
    }

    @Test fun aBudgetJobStopsAtItsDayBudgetAcrossRuns() {
        val b = job(Metered.BUDGET, day = 3)
        val first = session(b, false) { Net.METERED }
        val got1 = pump(first, 2 * BackgroundNet.MB)
        first.close()
        assertEquals(2 * BackgroundNet.MB, got1)
        val second = session(b, false) { Net.METERED }
        val got2 = pump(second, 10 * BackgroundNet.MB)
        second.close()
        assertTrue("second run $got2", got2 <= BackgroundNet.MB && got2 > BackgroundNet.MB - 8192)
        assertEquals(got1 + got2, ledger.meteredToday("j"))
    }

    @Test fun anUploadIsGatedAndCounted() {
        val s = session(job(Metered.USER_ONLY), true) { Net.METERED }
        val sink = ByteArrayOutputStream()
        s.output(sink).use { it.write(ByteArray(5000)) }
        assertEquals(5000, sink.size())
        s.close()
        assertEquals(5000L, ledger.rows().single().up)
        val refused = session(job(Metered.USER_ONLY), false) { Net.METERED }
        try { refused.output(ByteArrayOutputStream()).write(ByteArray(10)); fail("unattended upload on metered") } catch (e: BackgroundNetRefused) { }
    }

    @Test fun theLedgerAddsPerDayAndNetworkAndKeeps35Days() {
        ledger.add("a", "unmetered", 10, 1, 1, 0, "")
        ledger.add("a", "unmetered", 5, 0, 1, 0, "")
        ledger.add("a", "metered", 7, 0, 1, 1, "why")
        assertEquals(2, ledger.rows().size)
        assertEquals(16L, ledger.totals("a", ledger.today()).unmeteredBytes)
        assertEquals(7L, ledger.totals(null, ledger.today()).meteredBytes)
        assertEquals(3, ledger.totals("a", ledger.today()).runs)
        assertEquals(7L, ledger.meteredToday("a"))
        assertEquals(BackgroundNetLedger.HEADER, File(dir, BackgroundNetLedger.FILE).readLines().first())
        now += 36 * BackgroundNetLedger.DAY_MS
        ledger.add("a", "metered", 1, 0, 1, 0, "")
        assertEquals("rows older than 35 days are dropped", 1, ledger.rows().size)
        assertEquals(0L, ledger.meteredToday("b"))
    }

    @Test fun aStoreKeepsItsLastRefreshResult() {
        val s1 = session(job(Metered.ALLOWED, store = "pins"), false) { Net.UNMETERED }
        pump(s1, 1000)
        s1.close()
        assertEquals("ok", ledger.storeResults().getValue("pins").result)
        assertEquals(1000L, ledger.storeResults().getValue("pins").bytes)
        val s2 = session(job(Metered.NEVER, store = "pins"), false) { Net.METERED }
        s2.close()
        assertEquals("refused", ledger.storeResults().getValue("pins").result)
        val s3 = session(job(Metered.ALLOWED, store = "pins"), false) { Net.UNMETERED }
        s3.close(IllegalStateException("http 500"))
        assertEquals("failed", ledger.storeResults().getValue("pins").result)
        assertEquals("http 500", ledger.storeResults().getValue("pins").detail)
        assertEquals(BackgroundNetLedger.STORES_HEADER, File(dir, BackgroundNetLedger.STORES).readLines().first())
    }

    @Test fun anEngineReportsItsCountersPerNetwork() {
        var net = Net.UNMETERED
        val e = BackgroundNetEngine("t", job(Metered.NEVER), { net }, ledger, clock)
        e.report(100, 10)
        e.report(600, 60)
        net = Net.METERED
        e.report(700, 60)
        e.report(50, 0) // the engine restarted: its counters start again
        e.flush()
        val t = ledger.totals("t", ledger.today())
        assertEquals(550L, t.unmeteredBytes)
        assertEquals(100L, t.meteredBytes)
        assertFalse(e.admit(userInitiated = false).allowed)
    }
}
