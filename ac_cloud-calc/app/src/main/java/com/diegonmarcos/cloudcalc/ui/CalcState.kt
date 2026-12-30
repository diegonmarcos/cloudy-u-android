package com.diegonmarcos.cloudcalc.ui

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.Logic
import com.diegonmarcos.cloudcalc.Latex
import com.diegonmarcos.fleet.platform.KvStore

/** What every tab shares: the selected tab and mode per tab, the history, and a pending insert. */
class CalcState(prefs: SharedPreferences?, now: () -> Long = System::currentTimeMillis) : CalcSession(prefs?.let(::PrefsStore), now) {
    /** #1329 the LaTeX modes' shared state: saved formulas, favourites, the Library -> Editor draft. */
    val latex = LatexModel(prefs, now)

    /** Open the LaTeX Editor on [draft] (the Library's Edit, a LaTeX History entry's tap). */
    fun openLatexEditor(draft: LatexModel.Draft) {
        val m = Declarations.modes.firstOrNull { it.kind == KIND_LATEX_EDITOR } ?: return
        latex.draft = draft
        modeByTab[m.tab] = m.id
        tab = m.tab
    }

    /** #1336 Open the Graph page on [target] (the detail's Graph button). */
    fun openLatexGraph(target: LatexModel.GraphTarget) {
        val m = Declarations.modes.firstOrNull { it.kind == KIND_LATEX_GRAPH } ?: return
        latex.graphTarget = target
        modeByTab[m.tab] = m.id
        tab = m.tab
    }

    override fun isLatex(e: Logic.Entry): Boolean = Latex.isLatexEntry(e, Latex.config)
    override fun openLatexText(tex: String) = openLatexEditor(LatexModel.Draft(tex, null, ""))

    /** Open mode [modeId] on its tab (a Clock notification tap); an unknown id changes nothing. */
    /** #1987 opens a Clock page Calc no longer has in Cloud Tasks (MainActivity sets it: ClockLink.handOff); false when it cannot. */
    var handOff: ((String) -> Boolean)? = null

    fun show(modeId: String?) {
        // #1987 Tools > Clock keeps only the World clock: a link to another Clock page opens it in Cloud Tasks, else the World clock
        if (modeId != null && Declarations.mode(modeId) == null && modeId in com.diegonmarcos.clocktools.ClockSubpages.MOVED_TO_TASKS) {
            if (handOff?.invoke(modeId) != true) show(com.diegonmarcos.clocktools.ClockSubpages.CALC.first())
            return
        }
        // #2008 libs:wifi's tabs became Providers / Network / Log: a link to a former Wi-Fi mode opens the tab that holds it now
        modeId?.let { id -> WIFI_MOVED[id]?.let { moved -> if (Declarations.mode(id) == null) return show(moved) } }
        val m = Declarations.mode(modeId ?: return) ?: return
        modeByTab[m.tab] = m.id
        tab = m.tab
    }

    companion object {
        const val KEY = CalcSession.KEY
        const val KEY_ROUND_MODE = CalcSession.KEY_ROUND_MODE
        const val KEY_ROUND_DECIMALS = CalcSession.KEY_ROUND_DECIMALS
        const val KIND_EXPRESSION = CalcSession.KIND_EXPRESSION
        const val KIND_LATEX_EDITOR = "latex_editor"
        const val KIND_LATEX_GRAPH = "latex_graph"
        /** #2008 the former Wi-Fi mode ids and the mode of the tab that holds their content now. */
        val WIFI_MOVED: Map<String, String> = mapOf(
            "wifi_scan" to "wifi_providers", "wifi_channels" to "wifi_providers",
            "wifi_link" to "wifi_network", "wifi_tools" to "wifi_network",
        )
    }
}

/** The app's own preferences as the shared store, every value kept in the type it was always written in. */
private class PrefsStore(private val prefs: SharedPreferences) : KvStore {
    override fun getString(key: String): String? = prefs.all[key]?.toString()
    override fun putString(key: String, value: String) { prefs.edit().putString(key, value).apply() }
    override fun putInt(key: String, value: Int) { prefs.edit().putInt(key, value).apply() }
    override fun remove(key: String) { prefs.edit().remove(key).apply() }
    override fun keys(): Set<String> = prefs.all.keys.toSet()
}

val LocalCalcState = staticCompositionLocalOf<CalcState> { CalcState(null) }  // a detached state when none is provided (a screen under test); the shell always provides the real one
