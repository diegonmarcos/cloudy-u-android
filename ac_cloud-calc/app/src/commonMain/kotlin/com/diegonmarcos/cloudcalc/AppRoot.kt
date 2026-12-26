package com.diegonmarcos.cloudcalc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudcalc.ui.CalcTheme
import com.diegonmarcos.cloudcalc.ui.GraphScreen
import com.diegonmarcos.cloudcalc.ui.PlotData
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.fleet.platform.fleetString

private const val WEB_PLOT_NOTE = "Web: plotted by the app's own expression evaluator; the APK plots with libqalculate."

/** The screens of build.json::web.screens_on_web, as the web page and the parity run draw them (the APK's shell hosts the same composables). */
@Suppress("UNUSED_PARAMETER", "UnusedParameter") // the generated web host's fixed entry signature
@Composable
fun AppRoot(platform: AppPlatform, page: String?) {
    CalcTheme {
        Surface(Modifier.fillMaxSize()) {
            if (page == "graph") {
                val mode = Declarations.modesOf("graph").first { it.kind == "plot" }
                val plot = requireNotNull(mode.plot)
                Box(Modifier.fillMaxSize().fleetPage("graph")) {
                    GraphScreen(mode.id, plot, fleetString("plot_hint"), WEB_PLOT_NOTE) { e, lo, hi -> sample(e, lo, hi, plot.steps) }
                }
            }
        }
    }
}

/** y = f(x) at [steps] equal intervals by PlotExpr; a value that is not a finite number is a gap, an unreadable expression the error line. */
internal fun sample(expr: String, lo: Double, hi: Double, steps: Int): PlotData = try {
    val f = PlotExpr.compile(expr, listOf("x"))
    val n = steps.coerceAtLeast(1)
    val xs = List(n + 1) { lo + (hi - lo) * it / n }
    PlotData(xs, xs.map { x -> f.eval(mapOf("x" to x)).takeIf { it.isFinite() } }, "")
} catch (x: PlotExpr.ExprException) {
    PlotData(emptyList(), emptyList(), x.message ?: "not a plottable expression")
}
