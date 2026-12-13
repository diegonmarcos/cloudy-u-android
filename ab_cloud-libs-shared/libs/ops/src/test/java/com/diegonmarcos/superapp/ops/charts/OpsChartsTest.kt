package com.diegonmarcos.superapp.ops.charts

import org.junit.Assert.assertEquals
import org.junit.Test

/** #2105 the pure parts of the shared chart kit and data table: axis, sweeps, share, sort and search. */
class OpsChartsTest {
    @Test fun `the axis top has headroom and never divides by zero`() {
        assertEquals(110.0, OpsChartMath.top(listOf(10.0, 100.0, null)), 1e-9)
        assertEquals(1.0, OpsChartMath.top(listOf(null, 0.0)), 1e-9)
    }

    @Test fun `points map onto the plot`() {
        assertEquals(0f, OpsChartMath.x(0, 5, 100f)); assertEquals(100f, OpsChartMath.x(4, 5, 100f)); assertEquals(50f, OpsChartMath.x(0, 1, 100f))
        assertEquals(100f, OpsChartMath.y(0.0, 10.0, 100f)); assertEquals(0f, OpsChartMath.y(10.0, 10.0, 100f))
    }

    @Test fun `donut sweeps cover the circle and skip empty parts`() {
        val s = OpsChartMath.sweeps(listOf(1.0, 3.0, 0.0, -2.0))
        assertEquals(listOf(90f, 270f, 0f, 0f), s)
        assertEquals(listOf(0f), OpsChartMath.sweeps(listOf(0.0)))
    }

    private val rows = listOf(
        OpsRow("a", "/pricing", mapOf("v" to 5.0), 25.0),
        OpsRow("b", "/About", mapOf("v" to 12.0), 60.0),
        OpsRow("c", "/blog", mapOf("v" to null), 0.0, note = "pricing note"),
        OpsRow("d", "/zeta", mapOf("v" to 3.0), 15.0),
    )

    @Test fun `sort by a column puts nulls last both ways`() {
        assertEquals(listOf("b", "a", "d", "c"), OpsTableModel.sort(rows, "v", true).map { it.key })
        assertEquals(listOf("d", "a", "b", "c"), OpsTableModel.sort(rows, "v", false).map { it.key })
        assertEquals(listOf("b", "c", "a", "d"), OpsTableModel.sort(rows, "name", false).map { it.key })
    }

    @Test fun `search matches name or note case-insensitively`() {
        assertEquals(listOf("a", "c"), OpsTableModel.filter(rows, "PRICING").map { it.key })
        assertEquals(4, OpsTableModel.filter(rows, "  ").size)
    }

    @Test fun `compact numbers`() {
        assertEquals("1,234", opsCompact(1234.0)); assertEquals("12.3k", opsCompact(12345.0)); assertEquals("1.5M", opsCompact(1_500_000.0)); assertEquals("2.5", opsCompact(2.5))
    }
}
