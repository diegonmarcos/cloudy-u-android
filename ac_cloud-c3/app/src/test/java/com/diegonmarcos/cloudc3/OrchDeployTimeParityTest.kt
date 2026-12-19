package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.OrchFlow
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2207 stage B: OrchFlow.parseDeploys reads its times without java.time; every form it read before gives the same millis. */
class OrchDeployTimeParityTest {
    private val t = java.time.Instant.parse("2026-12-19T10:11:12Z").toEpochMilli()

    private fun ms(ts: String) = OrchFlow.parseDeploys("""[{"ts":"$ts","service":"s","step":"x","success":true}]""")!!.single().tsMillis

    @Test
    fun `epoch seconds, epoch millis, ISO instants and zone-less date times all read as the same instant`() {
        assertEquals(t, ms("${t / 1000}"))
        assertEquals(t, ms("$t"))
        assertEquals(t, ms("2026-12-19T10:11:12Z"))
        assertEquals(t, ms("2026-12-19 10:11:12"))
        assertEquals(t, ms("2026-12-19T10:11:12"))
        assertEquals(0L, ms("not a time"))
    }
}
