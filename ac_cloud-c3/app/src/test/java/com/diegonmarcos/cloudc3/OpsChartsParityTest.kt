package com.diegonmarcos.cloudc3

import com.diegonmarcos.superapp.ops.charts.opsCompact
import com.diegonmarcos.superapp.ops.charts.opsFixed
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #2490 parity of the chart kit's move to libs:ops src/commonMain (the APK and the web build compile the same files): every declaration the
 * Android-only files had is still there, and the number texts it now prints without java equal what java printed.
 */
class OpsChartsParityTest {
    private val dir by lazy { File(FleetFixtures.moduleDir(), "../ab_cloud-libs-shared/libs/ops/src/commonMain/kotlin/com/diegonmarcos/superapp/ops/charts") }

    private val declared = mapOf(
        "OpsCharts.kt" to "OpsChartMath opsSeriesColors OpsSeries OpsSlice OpsSparkline OpsLineChart OpsLegend OpsDonut OpsKpiCard OpsBar OpsBarList OpsPanel opsCompact",
        "OpsTable.kt" to "OpsColumn OpsRow OpsTableModel OpsDataTable",
        "OpsTimeChart.kt" to "OpsTimeMath OpsAxisSide OpsTimeLine OpsTimeBars OpsTimeGlyph OpsTimeAxisGlyph OpsTimeMarker OpsTimeArrow OpsTimeSpan OpsDayGroup " +
            "OpsTimeLegend OpsTimePanel OpsTimeChart axisLabels panel arrow PanelInk OpsTimeLegendRow",
    )

    @Test fun `every declaration of the chart kit is still in the shared source`() {
        declared.forEach { (file, names) ->
            val src = File(dir, file).readText()
            val missing = names.split(" ").filterNot { Regex("""\b(class|object|fun|val)\s+(DrawScope\.)?$it\b""").containsMatchIn(src) }
            assertEquals("declarations $file lost in the move", emptyList<String>(), missing)
        }
    }

    @Test fun `the number texts equal java's`() {
        listOf(0.0, 2.5, 7.04, 12.34, 99.96, 100.0, 1234.0, 9999.0, 12345.0, 1_500_000.0, -3.2, -1234.0).forEach { v ->
            assertEquals("one decimal of $v", "%.1f".format(Locale.US, v), opsFixed(v))
            assertEquals("no decimal of ${v * 2}", "%.0f".format(Locale.US, v * 2), opsFixed(v * 2, 0))
            val java = when {
                v >= 1_000_000 -> "%.1fM".format(Locale.US, v / 1_000_000)
                v >= 10_000 -> "%.1fk".format(Locale.US, v / 1_000)
                v % 1.0 == 0.0 || v >= 100 -> "%,d".format(Locale.US, v.toLong())
                else -> "%.1f".format(Locale.US, v)
            }
            assertEquals("compact of $v", java, opsCompact(v))
        }
    }
}
