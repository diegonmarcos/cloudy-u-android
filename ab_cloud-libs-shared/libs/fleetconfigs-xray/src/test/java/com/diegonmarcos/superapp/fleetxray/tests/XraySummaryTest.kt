package com.diegonmarcos.superapp.fleetxray.tests

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XraySummaryTest {
    @Test fun the_summary_counts_a_timeout_as_failed_and_the_report_names_every_test() {
        val s = XraySummary(listOf(
            XrayResult("a", "A", XrayState.PASS, "", 3), XrayResult("b", "B", XrayState.FAIL, "boom", 4),
            XrayResult("c", "C", XrayState.TIMEOUT, "stopped", 5), XrayResult("d", "D", XrayState.SKIP, "no grant", 1),
        ))
        assertEquals("4 tests: 1 passed, 2 failed, 1 skipped in 13 ms", s.line())
        val md = s.markdown()
        assertTrue(listOf("PASS A", "FAIL B (b) 4 ms: boom", "TIMEOUT C", "SKIP D").all { md.contains(it) })
    }
}
