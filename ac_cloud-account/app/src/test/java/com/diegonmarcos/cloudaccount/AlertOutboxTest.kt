package com.diegonmarcos.cloudaccount

import com.diegonmarcos.cloudaccount.alerts.AlertOutbox
import com.diegonmarcos.cloudaccount.alerts.AlertOutbox.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.app.Application

/** #2091 P9 the phone's alert outbox: closed code set, persisted queue, backoff ladder, Retry-After, age limit, bound. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AlertOutboxTest {
    private class Mem : AlertOutbox.Store { var t = ""; override fun read() = t; override fun write(text: String) { t = text } }
    private val decl = AlertOutbox.Decl("/fleet/alert", setOf("bundle_stale", "sync_failed"), listOf(30, 120, 600), 3, 3600)
    private fun box(m: Mem = Mem()) = AlertOutbox(decl, m) to m

    @Test fun `an unknown code is not queued`() { val (b, _) = box(); assertFalse(b.enqueue("rm_rf", "", 0)); assertTrue(b.pending().isEmpty()) }

    @Test fun `the same code and device waiting is queued once`() {
        val (b, _) = box(); b.enqueue("sync_failed", "d", 0); b.enqueue("sync_failed", "d", 5); b.enqueue("sync_failed", "e", 6)
        assertEquals(2, b.pending().size)
    }

    @Test fun `the queue survives a new outbox over the same store`() {
        val (b, m) = box(); b.enqueue("bundle_stale", "d", 0)
        assertEquals(1, AlertOutbox(decl, m).pending().size)
    }

    @Test fun `failures climb the backoff ladder and stop at its last rung`() {
        val (b, _) = box(); b.enqueue("sync_failed", "", 0)
        var now = 0L
        val waits = ArrayList<Long>()
        repeat(5) {
            val it0 = b.due(now).single(); b.result(it0, Outcome.Failed, now)
            val next = b.pending().single().nextAt; waits += (next - now) / 1000; now = next
        }
        assertEquals(listOf(30L, 120L, 600L, 600L, 600L), waits)
    }

    @Test fun `a report is not due before its time`() {
        val (b, _) = box(); b.enqueue("sync_failed", "", 0); b.result(b.due(0).single(), Outcome.Failed, 0)
        assertTrue(b.due(29_000).isEmpty()); assertEquals(1, b.due(30_000).size)
    }

    @Test fun `Retry-After sets the wait and Sent or Refused remove the report`() {
        val (b, _) = box(); b.enqueue("sync_failed", "", 0); b.enqueue("bundle_stale", "", 0)
        val (a, c) = b.due(0)
        b.result(a, Outcome.RateLimited(90), 0); b.result(c, Outcome.Sent, 0)
        assertEquals(listOf(90_000L), b.pending().map { it.nextAt })
        b.result(b.pending().single(), Outcome.Refused, 100_000); assertTrue(b.pending().isEmpty())
    }

    @Test fun `old reports expire and the queue is bounded to its newest`() {
        val (b, _) = box(); b.enqueue("sync_failed", "a", 0)
        assertTrue(b.due(3_600_001).isEmpty()); assertTrue(b.pending().isEmpty())
        for (i in 0..4) b.enqueue("sync_failed", "d$i", i.toLong())
        assertEquals(listOf("d2", "d3", "d4"), b.pending().map { it.device })
    }

    @Test fun `drain sends the body with the code and device and counts what was sent`() {
        val (b, _) = box(); b.enqueue("bundle_stale", "galaxy-s21", 0)
        var seen = ""
        assertEquals(1, b.drain(0) { path, body -> seen = path + " " + body; Outcome.Sent })
        assertTrue(seen.startsWith("/fleet/alert ")); assertNotNull(Regex("\"code\":\"bundle_stale\"").find(seen)); assertTrue(seen.contains("galaxy-s21"))
        assertTrue(b.pending().isEmpty())
    }

    @Test fun `a transport that throws is a failure, not a crash`() {
        val (b, _) = box(); b.enqueue("sync_failed", "", 0)
        assertEquals(0, b.drain(0) { _, _ -> error("down") }); assertEquals(1, b.pending().single().attempts)
    }

    @Test fun `the declaration parses and an empty one does not`() {
        assertNotNull(AlertOutbox.Decl.parse("""{"path":"/fleet/alert","codes":["a"],"backoff_s":[1],"max_queue":5,"ttl_s":9}"""))
        assertEquals(null, AlertOutbox.Decl.parse("""{"path":"/x","codes":[],"backoff_s":[1],"max_queue":5,"ttl_s":9}"""))
    }
}
