package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.diegonmarcos.cloudcalc.ConvertSearch
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.Logic
import com.diegonmarcos.cloudcalc.Rounding
import com.diegonmarcos.cloudcalc.WorkingDays
import com.diegonmarcos.cloudcalc.calcLocaleCurrency
import com.diegonmarcos.cloudcalc.Nutrition
import com.diegonmarcos.cloudcalc.engine.CalcApi
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.KvStore
import com.diegonmarcos.superapp.uikit.KitPalette

/** What every screen shares on both targets: the history, the pending moves between pages and the rounding setting. */
open class CalcSession(private val store: KvStore?, private val now: () -> Long = { FleetClock.nowMs() }) : CalcNav() {
    val history = mutableStateListOf<Logic.Entry>().apply { addAll(Logic.decode(store?.getString(KEY))) }

    /** Text a history tap sends to an expression mode: (mode id, text). */
    var pending by mutableStateOf<Pair<String, String>?>(null)

    fun remember(e: Logic.Entry, max: Int) {
        save(Logic.remember(history.toList(), e.copy(ts = if (e.ts != 0L) e.ts else now()), max))
    }

    /** Keep [e] unless the newest entry of the same mode, kind and expression already holds the same result. */
    fun rememberOnce(e: Logic.Entry, max: Int) {
        val last = history.firstOrNull { it.mode == e.mode && it.kind == e.kind && it.expr == e.expr }
        if (last != null && last.result == e.result) return
        remember(e, max)
    }

    /** Exchange: [from] [amount] to [to], handed to the Exchange page once it is shown (a History tap). */
    var exchangeJump by mutableStateOf<Triple<String, String, String>?>(null)

    fun openExchange(modeId: String, from: String, amount: String, to: String) {
        val m = Declarations.mode(modeId) ?: return
        modeByTab[m.tab] = m.id
        tab = m.tab
        exchangeJump = Triple(from, amount, to)
    }

    /** Drop the entry at [index] (newest first); an index outside the list changes nothing. */
    fun deleteHistory(index: Int) {
        if (index !in history.indices) return
        save(history.toList().filterIndexed { i, _ -> i != index })
    }

    private fun save(next: List<Logic.Entry>) {
        history.clear(); history.addAll(next)
        store?.putString(KEY, Logic.encode(next))
    }

    /** #2240 Configs ▸ Calc result rounding (Rounding), kept in this same store under its own two keys. */
    private var roundingState by mutableStateOf(
        Rounding.restore(store?.getString(KEY_ROUND_MODE), store?.takeIf { it.getString(KEY_ROUND_DECIMALS) != null }?.getInt(KEY_ROUND_DECIMALS, 0)),
    )
    var rounding: Rounding.Setting
        get() = roundingState
        set(next) {
            roundingState = next
            store?.putString(KEY_ROUND_MODE, next.mode.id)
            store?.putInt(KEY_ROUND_DECIMALS, next.decimals)
        }

    /** #1377 the Fin forms' currency: the user's last pick, else the locale's. */
    var toolCurrency: String
        get() = store?.getString(KEY_TOOL_CURRENCY) ?: calcLocaleCurrency()
        set(code) { store?.putString(KEY_TOOL_CURRENCY, code) }

    fun clearHistory() {
        history.clear()
        store?.remove(KEY)
    }

    /** A Convert search hit being opened: the converter takes [category] and [unit] (a unit, or a food id) once, then clears it. */
    data class Jump(val modeId: String, val category: String, val unit: String)
    var jump by mutableStateOf<Jump?>(null)

    /** Open the converter a search hit names, on its category and unit. */
    fun open(e: ConvertSearch.Entry) {
        val m = Declarations.mode(e.modeId) ?: return
        modeByTab[m.tab] = m.id
        tab = m.tab
        jump = Jump(e.modeId, e.category, e.unit)
    }

    /** Show [modeId] and hand it [text]: an expression mode, else the first one declared. */
    fun send(modeId: String, text: String) {
        val target = Declarations.mode(modeId)?.takeIf { it.kind == KIND_EXPRESSION }
            ?: Declarations.modes.firstOrNull { it.kind == KIND_EXPRESSION } ?: return
        modeByTab[target.tab] = target.id
        tab = target.tab
        pending = target.id to text
    }

    /** Whether [e] is a LaTeX formula kept by the LaTeX Editor; and opening the Editor on one. */
    open fun isLatex(e: Logic.Entry): Boolean = false
    open fun openLatexText(tex: String) {}

    companion object {
        const val KEY = "history"
        const val KEY_TOOL_CURRENCY = "tools_currency"
        const val KEY_ROUND_MODE = "calc_round_mode"
        const val KEY_ROUND_DECIMALS = "calc_round_decimals"
        const val KIND_EXPRESSION = "expression"
    }
}

/** What the shared screens ask of their host beyond the engine: the APK passes its libraries, the browser keeps the defaults. */
interface CalcHost {
    /** The Nutrition table's foods, for the Convert search box. */
    val foods: List<ConvertSearch.Food> get() = runCatching { Nutrition.bundled.foods.map { ConvertSearch.Food(it.id, it.name, it.aliases) } }.getOrDefault(emptyList())

    /** #1329 the declared holiday rules of [mode]'s dataset; null until it is served. */
    @Composable fun rememberHolidays(mode: Declarations.Mode): WorkingDays.Book? = null

    /** #1377 a form view that needs the device or its libraries (world clock, FFT, tone). */
    @Composable fun ToolView(mode: Declarations.Mode, view: String) {}
    /** #770 the one-line reading of a follow-up decision kept with a History entry. */
    fun decisionSummary(json: String): String = ""

    // Home's tile kit: the APK draws libs:tile-grid's; the default is the same icon-over-label cell in plain Compose.
    val tileGap: Dp get() = 6.dp
    @Composable fun HomeTheme(palette: KitPalette, content: @Composable () -> Unit) = content()
    @Composable fun GroupHeader(label: String, modifier: Modifier) =
        Text(label, modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall)
    @Composable fun SubgroupHeader(label: String, modifier: Modifier) =
        Text(label, modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge)
    @Composable fun Tile(id: String, label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier) {
        Column(modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null)
            Text(label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2)
        }
    }
}

val LocalCalcApi = staticCompositionLocalOf<CalcApi> { error("no CalcApi provided") }
val LocalCalcSession = staticCompositionLocalOf<CalcSession> { CalcSession(null) }  // a detached one when none is provided
val LocalCalcHost = staticCompositionLocalOf<CalcHost> { object : CalcHost {} }
