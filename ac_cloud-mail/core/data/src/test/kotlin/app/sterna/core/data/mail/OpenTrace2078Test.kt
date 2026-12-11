package app.sterna.core.data.mail

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #2078 the open trace (logcat tag `MailOpen`, the Sync page's "Open timing"): one record per open from the tap, first stamp wins, the
 * line says the total to first paint and the steps, a total over the 1000 ms budget is marked, the Sync page keeps the last 20, and the
 * projection tick reaches the page. Instrumentation only: nothing here changes what an open does.
 *
 * Planted defect that turns it red (test/mutations-2078.json): the budget raised tenfold (`open-budget-loosened`).
 */
class OpenTrace2078Test {
    private var ns = 0L
    private val lines = mutableListOf<String>()
    private val published = mutableListOf<OpenTraceLine>()

    @Before fun setUp() {
        OpenTrace.clear()
        OpenTrace.clockNs = { ns }
        OpenTrace.logger = { lines += it }
        OpenTrace.sink = { published += it }
    }

    @After fun tearDown() {
        OpenTrace.clear()
        OpenTrace.clockNs = System::nanoTime
        OpenTrace.sink = null
    }

    private fun at(ms: Long) { ns = ms * 1_000_000 }

    @Test fun `steps are stamped from the tap, the first stamp wins, the first paint is the total`() {
        at(10); OpenTrace.begin("m1", "check")
        at(15); OpenTrace.handoff("m1", true)
        at(40); OpenTrace.mark("m1", "state-loaded")
        at(60); OpenTrace.mark("m1", "state-loaded") // a second stamp is ignored
        OpenTrace.span("m1", "snap.core", 7)
        OpenTrace.source("m1", "core")
        at(310); OpenTrace.mark("m1", OpenTrace.STEP_COMMIT)
        val line = OpenTrace.lineOf("m1")!!
        assertEquals(30L, line.steps["state-loaded"])
        assertEquals(7L, line.steps["snap.core"])
        assertEquals(300L, line.totalMs)
        assertEquals("core", line.source)
        assertEquals("check", line.locks)
        assertEquals("hit", line.handoff)
        assertFalse(line.overBudget)
        val logged = lines.single()
        assertTrue(logged, "id=m1 total=300 handoff=hit" in logged && "state-loaded=30" in logged && "snap.core=7" in logged && "src=core locks=check" in logged)
        assertEquals(1, published.size)
    }

    @Test fun `a first paint over a second is marked, one at the budget is not`() {
        at(0); OpenTrace.begin("slow")
        at(1_001); OpenTrace.mark("slow", OpenTrace.STEP_COMMIT)
        assertTrue(OpenTrace.lineOf("slow")!!.overBudget)
        assertTrue(lines.last().endsWith("OVER-BUDGET"))
        at(2_000); OpenTrace.begin("edge")
        at(3_000); OpenTrace.mark("edge", OpenTrace.STEP_COMMIT)
        assertFalse(OpenTrace.lineOf("edge")!!.overBudget)
        assertEquals(1_000L, OpenTrace.BUDGET_MS)
    }

    @Test fun `a page that was never begun, or is long gone, is ignored and costs nothing`() {
        OpenTrace.mark("nobody", OpenTrace.STEP_COMMIT)
        OpenTrace.span("nobody", "x", 1)
        assertNull(OpenTrace.lineOf("nobody"))
        assertTrue(lines.isEmpty() && published.isEmpty())
    }

    @Test fun `the Sync page keeps the last twenty opens, newest first, one line per message`() {
        val hub = SyncMonitorHub()
        OpenTrace.sink = hub::openTrace
        for (i in 0 until 25) {
            at(i * 10L); OpenTrace.begin("m$i")
            at(i * 10L + 5); OpenTrace.mark("m$i", OpenTrace.STEP_COMMIT)
        }
        val shown = hub.state.value.openTraces
        assertEquals(20, shown.size)
        assertEquals("m24", shown.first().id)
        at(500); OpenTrace.mark("m24", OpenTrace.STEP_FINISHED) // a later milestone of the same open replaces its line
        assertEquals(20, hub.state.value.openTraces.size)
        assertEquals(1, hub.state.value.openTraces.count { it.id == "m24" })
        assertTrue(finishedStamped(hub.state.value.openTraces.first()))
    }

    private fun finishedStamped(l: OpenTraceLine) = OpenTrace.STEP_FINISHED in l.steps

    @Test fun `the projection tick reaches the page with the gate's counters`() {
        val hub = SyncMonitorHub()
        hub.projectionTick(tickMs = 12, mailboxes = 3, skipped = false, reconciles = 3, coreWaitMs = 4)
        hub.projectionTick(tickMs = 1, mailboxes = 0, skipped = true, coreWaitMs = 0)
        hub.projectionTick(tickMs = 1, mailboxes = 0, skipped = true)
        val p = hub.state.value.projection
        assertEquals(1L, p.tickMs)
        assertEquals(2L, p.ticksSkipped)
        assertEquals(3L, p.reconciles)
    }
}
