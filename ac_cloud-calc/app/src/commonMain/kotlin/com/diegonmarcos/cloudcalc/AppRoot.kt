package com.diegonmarcos.cloudcalc

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import com.diegonmarcos.cloudcalc.ui.CalcChrome
import com.diegonmarcos.cloudcalc.ui.CalcNav
import com.diegonmarcos.cloudcalc.ui.CalcTheme
import com.diegonmarcos.cloudcalc.ui.PlotData

/** The whole app: the APK's theme and shell ([CalcChrome], the nav build.json::ui declares), over the host's screens. */
@Composable
fun AppRoot(
    state: CalcNav,
    appName: String,
    fontFamily: FontFamily? = null,
    extras: @Composable () -> Unit = {},
    pageHeader: @Composable (List<Declarations.Mode>) -> Unit = {},
    modeScreen: @Composable (Declarations.Mode) -> Unit,
) {
    CalcTheme(fontFamily) {
        Surface(Modifier.fillMaxSize()) { CalcChrome(state, appName, modeScreen, extras, pageHeader) }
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
