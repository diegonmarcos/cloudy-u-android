package com.diegonmarcos.superapp.devcontrol

import com.diegonmarcos.superapp.devcontrol.DataPlanEstimates.PlanKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2032 the Estimations table's arithmetic: plan, used, estimate, available, left; unlimited; no plan; Cloud Dialer's answer. */
class DataPlanEstimatesTest {
    private val GB = 1L shl 30
    private val DAY = 24L * 3600_000L

    @Test fun `a sized plan - available, left at end, percentages, and the over warning`() {
        val r = DataPlanEstimates.row("SIM 1", PlanKind.SIZED, 20 * GB, 5 * GB, 25 * GB)
        assertEquals(15 * GB, r.available)
        assertEquals(-5 * GB, r.leftAtEnd)
        assertEquals(25, r.usedPct); assertEquals(125, r.estimatePct)
        assertTrue("the estimate passes the plan", r.over)
        val ok = DataPlanEstimates.row("SIM 1", PlanKind.SIZED, 20 * GB, 5 * GB, 10 * GB)
        assertFalse(ok.over); assertEquals(10 * GB, ok.leftAtEnd)
    }

    @Test fun `unlimited and no plan are never 0`() {
        val u = DataPlanEstimates.row("eSIM 1", PlanKind.UNLIMITED, null, 3 * GB, 9 * GB)
        assertNull(u.plan); assertNull(u.available); assertNull(u.leftAtEnd); assertFalse(u.over)
        assertEquals("unlimited", DataPlanEstimations.cells(u)[1])
        val n = DataPlanEstimates.row("SIM 2", PlanKind.NONE, null, GB, null)
        assertEquals("no plan set", DataPlanEstimations.cells(n)[1]); assertEquals("—", DataPlanEstimations.cells(n)[4])
        assertEquals("learning", DataPlanEstimations.cells(n)[3])
        // a "sized" plan of 0 bytes is no plan, not a 0 GB plan (mutation of the guard)
        assertEquals(PlanKind.NONE, DataPlanEstimates.row("x", PlanKind.SIZED, 0L, GB, GB).kind)
    }

    @Test fun `the estimate is the month-to-date model over the plan cycle`() {
        // 10 days into a 30-day cycle with 4 GB used: 12 GB at the end
        assertEquals(12 * GB, DataPlanEstimates.estimate(4 * GB, 0L, 30 * DAY, 10 * DAY))
        assertNull("day 1: learning", DataPlanEstimates.estimate(GB, 0L, 30 * DAY, DAY / 2))
    }

    @Test fun `total sums exact SIM rows, uses the combined figure otherwise`() {
        val a = DataPlanEstimates.row("SIM 1", PlanKind.SIZED, 20 * GB, 5 * GB, 10 * GB)
        val b = DataPlanEstimates.row("SIM 2", PlanKind.SIZED, 10 * GB, 2 * GB, 4 * GB)
        val t = DataPlanEstimates.total(listOf(a, b), 99 * GB, 99 * GB)
        assertEquals(30 * GB, t.plan); assertEquals(7 * GB, t.used); assertEquals(14 * GB, t.estimate)
        val c = DataPlanEstimates.row("SIM 1", PlanKind.SIZED, 20 * GB, 6 * GB, 12 * GB, exact = false)
        val d = DataPlanEstimates.row("SIM 2", PlanKind.UNLIMITED, null, 6 * GB, 12 * GB, exact = false)
        val t2 = DataPlanEstimates.total(listOf(c, d), 6 * GB, 12 * GB)
        assertEquals("not double-counted", 6 * GB, t2.used)
        assertEquals(PlanKind.UNLIMITED, t2.kind)
        assertEquals(PlanKind.NONE, DataPlanEstimates.total(emptyList(), 0, null).kind)
    }

    @Test fun `Cloud Dialer's answer parses, and a broken one is refused`() {
        val body = """{"v":1,"sims":[{"key":"ab12","slot":0,"subscriptionId":3,"carrier":"Vivo","embedded":false,"active":true,
            "allowance":"20 GB","allowanceBytes":21474836480,"unlimited":false,"renewal":"15","cycleStartMs":10,"cycleEndMs":20},
            {"key":"cd34","slot":1,"subscriptionId":null,"carrier":"","embedded":true,"active":false,"allowance":"unlimited",
            "allowanceBytes":null,"unlimited":true,"renewal":"","cycleStartMs":0,"cycleEndMs":0}]}"""
        val p = DataPlanEstimates.parseDialer(body)!!
        assertEquals(2, p.size)
        assertEquals(3, p[0].subscriptionId); assertEquals(20 * GB, p[0].bytes); assertEquals(PlanKind.SIZED, DataPlanEstimates.kindOf(p[0]))
        assertNull(p[1].subscriptionId); assertEquals(PlanKind.UNLIMITED, DataPlanEstimates.kindOf(p[1]))
        assertEquals(PlanKind.NONE, DataPlanEstimates.kindOf(null))
        assertNull(DataPlanEstimates.parseDialer("not json")); assertNull(DataPlanEstimates.parseDialer(null))
    }

    @Test fun `the plan field accepts what Cloud Dialer accepts`() {
        for (ok in listOf("20 GB", "500MB", "1.5 TB", "20", "unlimited", "", " 3,5 gb ")) assertTrue(ok, DataPlanEstimates.validPlanText(ok))
        for (bad in listOf("lots", "GB", "20 GiB", "-")) assertFalse(bad, DataPlanEstimates.validPlanText(bad))
    }
}
