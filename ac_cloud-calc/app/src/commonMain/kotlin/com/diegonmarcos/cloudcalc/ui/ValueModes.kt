@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.Edit
import com.diegonmarcos.cloudcalc.Editor
import com.diegonmarcos.cloudcalc.Fx
import com.diegonmarcos.cloudcalc.Logic
import com.diegonmarcos.cloudcalc.Rounding
import com.diegonmarcos.cloudcalc.calcDateTime
import com.diegonmarcos.cloudcalc.calcSig6
import com.diegonmarcos.cloudcalc.flag
import com.diegonmarcos.cloudcalc.obj
import com.diegonmarcos.cloudcalc.str
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetDispatchers
import com.diegonmarcos.fleet.platform.fleetResources
import com.diegonmarcos.fleet.platform.fleetString
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Engine calls block on a binder: always off the main thread. */
internal suspend fun <T> io(block: () -> T): T = withContext(FleetDispatchers.io) { block() }

/** How long typing must pause before a live result is asked for. */
private const val DEBOUNCE_MS = 150L

// ── expression: Standard, Scientific, Programmer, CAS ──────────────────────────────────────

@Composable
fun ExpressionMode(mode: Declarations.Mode) {
    val api = LocalCalcApi.current
    val state = LocalCalcSession.current
    // ONE input value - text AND selection - that the soft keyboard and the keypad both edit.
    var field by rememberSaveable(mode.id, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    val text = field.text
    fun current() = Edit.of(field.text, field.selection.start, field.selection.end)
    fun setEdit(e: Edit) { field = TextFieldValue(e.text, TextRange(e.start, e.end)) }
    var overrides by remember(mode.id) { mutableStateOf(mapOf<String, Int>()) }
    // What the engine answered, and the text it answered FOR: a result is shown only while the two agree,
    // so the result line can never be an older text's value (or an echo of the expression) after an edit.
    var answer by remember(mode.id) { mutableStateOf<Pair<String, Logic.Result>?>(null) }
    val result = answer?.takeIf { it.first == text }?.second
    var bases by remember(mode.id) { mutableStateOf(listOf<Pair<String, String>>()) }
    var suggestions by remember(mode.id) { mutableStateOf(listOf<Logic.Item>()) }
    val options = Logic.options(mode.options, overrides)
    val palette = PadPalette.of(fleetResources(), dark = true)
    val scope = rememberCoroutineScope()

    LaunchedEffect(state.pending) {
        val p = state.pending
        if (p != null && p.first == mode.id) {
            setEdit(Editor.reuse(current(), p.second))
            state.pending = null
        }
    }

    LaunchedEffect(text, options) {
        if (text.isBlank()) { answer = null; bases = emptyList(); return@LaunchedEffect }
        delay(DEBOUNCE_MS)
        val asked = text
        answer = asked to Logic.result(io { api.eval(Logic.normalize(asked), options) })
        bases = mode.showBases.map { c -> c.label to Logic.result(io { api.eval(Logic.normalize(asked), Logic.options(options, mapOf(c.key to c.value))) }).text }
    }
    LaunchedEffect(text, field.selection.start) {
        val word = Editor.wordBeforeCursor(current())
        suggestions = if (word.length >= 2) Logic.items(io { api.complete(word, 8) }) else emptyList()
    }

    BoxWithConstraints(Modifier.fillMaxSize().padding(CalcMetrics.gutter)) {
    // The display has ONE height for the mode, a share of the screen never more than what leaves every key row its minimum; its content scrolls inside it. A result appearing or
    // growing can therefore never push the keypad, which takes all the rest (test C14: it never moves).
    val displayMax = (maxHeight - CalcMetrics.padKeyMin * mode.keys.size).coerceAtLeast(0.dp)
    val displayHeight = (maxHeight * 0.3f).coerceIn(CalcMetrics.displayMinHeight.coerceAtMost(displayMax), displayMax)
    Column(Modifier.fillMaxSize()) {
        // DISPLAY BEGIN: every view that depends on the text or its result lives in this one box.
        Column(Modifier.fillMaxWidth().height(displayHeight).verticalScroll(rememberScrollState()).testTag(CalcTags.DISPLAY)) {
            ChoiceRow(mode.angleChoices, options) { c -> overrides = overrides + (c.key to c.value) }
            ChoiceRow(mode.baseChoices, options) { c -> overrides = overrides + (c.key to c.value) }
            ExpressionField(field, { field = it }, palette)
            if (suggestions.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.small)) {
                    items(suggestions) { s ->
                        AssistChip(onClick = { setEdit(Editor.complete(current(), s.name)) }, label = { Text(s.name) })
                    }
                }
            }
            // #2240 between the input and the result: this mode's last two calculations, smaller, the newest next to the result.
            val outBase = Logic.optionValue(options, "out_base", 10)
            val rounding = state.rounding.takeIf { Rounding.appliesTo(mode.id) }
            CalcTape(state.history.filter { it.mode == mode.id && it.kind.isEmpty() }.take(TAPE_ROWS), outBase, rounding) { state.send(mode.id, it) }
            ResultBlock(result, outBase, MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.SemiBold), rounding, TextAlign.End)
            bases.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = CalcMetrics.small), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, style = MaterialTheme.typography.labelLarge)
                    Text(value, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        // DISPLAY END
        PadGrid(mode.keys, palette, Modifier.weight(1f)) { k ->
            if (k.action != Declarations.Action.EVALUATE) {
                setEdit(Editor.press(current(), k))
            } else if (text.isNotBlank()) {
                // A second = on an expression that already is the saved result adds nothing.
                val last = state.history.firstOrNull()
                if (last != null && last.mode == mode.id && last.result == text) return@PadGrid
                val asked = text
                val known = result
                scope.launch {
                    // = pressed before the debounced answer arrived: ask the engine now, so no calculation goes unsaved.
                    val r = known ?: Logic.result(io { api.eval(Logic.normalize(asked), options) })
                    if (r.ok) {
                        state.remember(Logic.Entry(mode.id, asked, r.text), historyMax())
                        if (field.text == asked) setEdit(Editor.replaceAll(r.text))
                    }
                }
            }
        }
    }
    }
}

/** #2240 how many past calculations the expression display shows between the input and the result. */
internal const val TAPE_ROWS = 2

/**
 * #2240 the expression display's tape: [rows] newest first (as History keeps them), drawn oldest on top so the newest sits next to
 * the result; each row is its calculation on the left and its result on the right, smaller than the result. A tap reuses the
 * calculation or the result at the cursor, like a History tap.
 */
@Composable
internal fun CalcTape(rows: List<Logic.Entry>, outBase: Int, rounding: Rounding.Setting?, onReuse: (String) -> Unit) {
    rows.withIndex().reversed().forEach { (i, e) ->
        Row(Modifier.fillMaxWidth().padding(vertical = CalcMetrics.small).testTag(CalcTags.tapeRow(i)), verticalAlignment = Alignment.CenterVertically) {
            Text(e.expr, Modifier.weight(1f).clickable { onReuse(e.expr) }.testTag(CalcTags.tapeExpr(i)),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Start,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("= " + Logic.shown(e.result, outBase, rounding), Modifier.padding(start = CalcMetrics.gap).clickable { onReuse(e.result) }.testTag(CalcTags.tapeResult(i)),
                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End, maxLines = 1)
        }
    }
}

/** The history cap the History mode declares. */
internal fun historyMax(): Int = Declarations.modes.firstOrNull { it.kind == "history" }?.historyMax ?: 200

@Composable
private fun ChoiceRow(choices: List<Declarations.Choice>, options: String, onPick: (Declarations.Choice) -> Unit) {
    if (choices.isEmpty()) return
    // No chip is lit unless the options really carry that value: lighting the first one by
    // default would claim a setting the engine is not using.
    val current = Logic.optionValue(options, choices.first().key, Int.MIN_VALUE)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
        items(choices, key = { it.label }) { c ->
            FilterChip(selected = c.value == current, onClick = { onPick(c) }, label = { Text(c.label) })
        }
    }
}

@Composable
internal fun ResultBlock(
    result: Logic.Result?, outBase: Int = 10, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.headlineMedium,
    rounding: Rounding.Setting? = null, align: TextAlign = TextAlign.Start,
) {
    if (result == null) return
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth().padding(vertical = CalcMetrics.gap)) {
        if (result.error.isNotBlank()) {
            Text(result.error, color = MaterialTheme.colorScheme.error, textAlign = align, modifier = Modifier.fillMaxWidth().testTag(CalcTags.RESULT))
        } else {
            Text(
                "= " + Logic.shown(result.text, outBase, rounding),
                style = style,
                textAlign = align,
                color = if (result.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                // Long-press copies the plain number (no separators) so it pastes cleanly elsewhere.
                modifier = Modifier.fillMaxWidth().testTag(CalcTags.RESULT).pointerInput(result) {
                    detectTapGestures(onLongPress = { if (result.ok) clipboard.setText(AnnotatedString(Logic.copied(result))) })
                },
            )
        }
        result.messages.forEach { Text(it, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = align) }
    }
}

// ── catalog: Physics & Constants ────────────────────────────────────────────────────────────

@Composable
fun CatalogMode(mode: Declarations.Mode) {
    val api = LocalCalcApi.current
    val state = LocalCalcSession.current
    var rows by remember(mode.id) { mutableStateOf(listOf<Logic.Item>()) }
    val values = remember(mode.id) { mutableStateMapOf<String, String>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(mode.id) {
        rows = mode.catalog.flatMap { src -> Logic.items(io { api.items(src.kind, src.category, 500) }) }.distinctBy { it.name }
    }
    LazyColumn(Modifier.fillMaxSize().probed("calc_catalog"), contentPadding = PaddingValues(CalcMetrics.gutter)) {
        if (rows.isEmpty()) item { Text(fleetString("loading")) }
        items(rows, key = { it.name }) { r ->
            Column(
                Modifier.fillMaxWidth().clickable {
                    scope.launch {
                        val v = Logic.result(io { api.eval(r.name, mode.options) })
                        values[r.name] = if (v.ok) v.text else v.error
                        if (v.ok) state.remember(Logic.Entry(mode.id, r.name, v.text), historyMax())
                    }
                }.padding(vertical = CalcMetrics.gap),
            ) {
                Text(r.title.ifBlank { r.name }, style = MaterialTheme.typography.bodyLarge)
                Text(r.name + "  ·  " + r.category, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                values[r.name]?.let { Text("= " + (state.rounding.takeIf { Rounding.appliesTo(mode.id) }?.let { s -> Rounding.apply(it, s) } ?: it), color = MaterialTheme.colorScheme.primary) }
            }
            HorizontalDivider()
        }
    }
}

// ── converter: Units, Currency (Network / Data: ui/DataScreens.kt) ─────────────────────────────

@Composable
fun ConverterMode(mode: Declarations.Mode) {
    val api = LocalCalcApi.current
    val state = LocalCalcSession.current
    val scope = rememberCoroutineScope()
    var category by rememberSaveable(mode.id) { mutableStateOf(mode.defaults["category"] ?: mode.categories.firstOrNull().orEmpty()) }
    var value by rememberSaveable(mode.id) { mutableStateOf(mode.defaults["value"] ?: "1") }
    var from by rememberSaveable(mode.id) { mutableStateOf(mode.defaults["from"].orEmpty()) }
    var to by rememberSaveable(mode.id) { mutableStateOf(mode.defaults["to"].orEmpty()) }
    var units by remember(mode.id) { mutableStateOf(listOf<Logic.Item>()) }
    // The answer carries the conversion it answers; it is shown only while that is still the current one.
    var answer by remember(mode.id) { mutableStateOf<Pair<String, Logic.Result>?>(null) }
    val expr = Logic.convert(value, from, to)
    val result = answer?.takeIf { it.first == expr }?.second
    // A currency amount reads to at most 4 decimals, cut (not rounded), zeros stripped - on screen and in History.
    val shown = if (mode.rates) result?.copy(text = Fx.truncateNumbers(result.text)) else result
    var rates by remember(mode.id) { mutableStateOf("") }
    /** The stamp the rates carry; the matrix recomputes when it moves. */
    var ratesTime by remember(mode.id) { mutableStateOf(0L) }

    LaunchedEffect(state.jump) {
        val j = state.jump?.takeIf { it.modeId == mode.id } ?: return@LaunchedEffect
        if (j.category in mode.categories) category = j.category
        if (j.unit.isNotBlank()) from = j.unit
        state.jump = null
    }
    LaunchedEffect(category) {
        units = Logic.items(io { api.items("unit", category, 1000) })
        val names = units.map { it.name }
        if (from !in names) from = names.getOrElse(0) { "" }
        if (to !in names) to = names.getOrElse(1) { from }
    }
    LaunchedEffect(value, from, to) {
        if (value.isBlank() || from.isBlank() || to.isBlank()) { answer = null; return@LaunchedEffect }
        delay(DEBOUNCE_MS)
        val asked = Logic.convert(value, from, to)
        answer = asked to Logic.result(io { api.eval(asked, mode.options) })
    }
    // On open: show the date the rates carry, and when it is older than the latest ECB publication fetch. The
    // line is always re-read from the engine after a fetch, so it shows the fetched file's own date.
    if (mode.rates) LaunchedEffect(mode.id) {
        rates = ratesLine(io { api.ratesInfo() }.also { ratesTime = Fx.time(it) })
        val fetched = io { Fx.refreshIfStale(api, FleetClock.nowMs()) } ?: return@LaunchedEffect
        val info = io { api.ratesInfo() }
        ratesTime = Fx.time(info)
        rates = ratesLine(info) + failureNote(fetched)
        answer = Logic.convert(value, from, to).let { q -> q to Logic.result(io { api.eval(q, mode.options) }) }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter)) {
        if (mode.categories.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
                items(mode.categories, key = { it }) { c -> FilterChip(selected = c == category, onClick = { category = c }, label = { Text(c) }) }
            }
        }
        OutlinedTextField(
            value = value, onValueChange = { value = it },
            modifier = Modifier.fillMaxWidth().probed(CalcTags.INPUT),
            label = { Text(fleetString("value")) },
            textStyle = MaterialTheme.typography.titleMedium,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                shown?.takeIf { it.ok }?.let { r -> state.remember(Logic.Entry(mode.id, Logic.convert(value, from, to), r.text), historyMax()) }
            }),
        )
        Row(Modifier.fillMaxWidth().padding(vertical = CalcMetrics.gap), horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
            UnitPicker(units, from, mode.favourites, Modifier.weight(1f)) { from = it }
            TextButton(onClick = { val f = from; from = to; to = f }, modifier = Modifier.height(CalcMetrics.compactHeight).probed(CalcTags.CONVERT_SWAP), contentPadding = PaddingValues(horizontal = CalcMetrics.gap)) { Text("⇄") }
            UnitPicker(units, to, mode.favourites, Modifier.weight(1f)) { to = it }
        }
        ResultBlock(shown)
        // = keeps the conversion in History (the keypad's = for a converter); compact, one row with the rates line.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
            if (mode.rates) Text(rates, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Box(Modifier.weight(1f))
            shown?.takeIf { it.ok }?.let { r ->
                FilledTonalButton(
                    onClick = { state.remember(Logic.Entry(mode.id, Logic.convert(value, from, to), r.text), historyMax()) },
                    modifier = Modifier.height(CalcMetrics.compactHeight).testTag(CalcTags.CONVERT_EQ), contentPadding = PaddingValues(horizontal = CalcMetrics.gap),
                ) { Text("=") }
            }
            if (mode.rates) OutlinedButton(
                onClick = {
                    scope.launch {
                        val fetched = io { Fx.refresh(api, FleetClock.nowMs()) }
                        val info = io { api.ratesInfo() }
                        ratesTime = Fx.time(info)
                        rates = ratesLine(info) + failureNote(fetched)
                        answer = Logic.convert(value, from, to).let { q -> q to Logic.result(io { api.eval(q, mode.options) }) }
                    }
                },
                modifier = Modifier.height(CalcMetrics.compactHeight), contentPadding = PaddingValues(horizontal = CalcMetrics.gap),
            ) { Text(fleetString("update_rates"), style = MaterialTheme.typography.labelMedium) }
        }
        if (mode.rates && mode.favourites.size > 1) RatesMatrix(mode, ratesTime, rates)
    }
}

/** Cross rates of the favourites: a row's one unit in each column's currency, dense, with the rates date. */
@Composable
private fun RatesMatrix(mode: Declarations.Mode, ratesTime: Long, ratesText: String) {
    val api = LocalCalcApi.current
    val codes = mode.favourites
    var cells by remember(mode.id) { mutableStateOf(mapOf<Pair<String, String>, String>()) }
    LaunchedEffect(ratesTime) {
        // ONE table: what 1 EUR buys of each favourite, from the engine; every cell is a ratio of two of its entries.
        val perEur = io {
            codes.mapNotNull { c ->
                if (c == Fx.BASE) Fx.BASE to 1.0
                else Fx.numberIn(Logic.result(api.eval(Logic.convert("1", Fx.BASE, c), mode.options)).text)?.let { c to it }
            }.toMap()
        }
        cells = Fx.matrix(codes, perEur).mapValues { (_, v) -> v?.let { Fx.trunc(it) } ?: "?" }
    }
    Column(Modifier.fillMaxWidth().padding(top = CalcMetrics.gap).testTag(CalcTags.MATRIX)) {
        Text(ratesText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(vertical = CalcMetrics.hairline)) {
            Text("", Modifier.weight(1f))
            codes.forEach { c -> Text(c, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.End) }
        }
        codes.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = CalcMetrics.hairline)) {
                Text(r, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                codes.forEach { c ->
                    Text(cells[r to c].orEmpty(), Modifier.weight(1f).testTag(CalcTags.matrixCell(r, c)), style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.End, maxLines = 1)
                }
            }
        }
    }
}

private fun failureNote(fetchJson: String): String {
    val o = obj(fetchJson) ?: return ""
    return if (o.flag("ok")) "" else " (update failed: " + o.str("error").ifBlank { "no source answered" } + ")"
}

private fun ratesLine(json: String): String {
    val o = obj(json) ?: return json
    val t = o.str("time").toLongOrNull() ?: 0L
    return "Rates as of " + (Fx.dateOf(t)?.toString() ?: "unknown")
}

/** [text] is a row's label: the engine's title with its symbol, unless the mode declares its own (Network / Data). */
@Composable
internal fun UnitPicker(
    units: List<Logic.Item>, selected: String, favourites: List<String>, modifier: Modifier,
    text: (Logic.Item?, String) -> String = { item, name -> (item?.title ?: name) + " (" + name + ")" },
    onPick: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().height(CalcMetrics.compactHeight), contentPadding = PaddingValues(horizontal = CalcMetrics.gap)) { Text(selected.ifBlank { "—" }) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // The favourites first, in their declared order, then a rule, then the rest.
            val (fav, rest) = Fx.pinned(units.map { it.name }, favourites)
            val byName = units.associateBy { it.name }
            @Composable fun item(name: String) = DropdownMenuItem(
                text = { Text(text(byName[name], name), style = MaterialTheme.typography.bodySmall) },
                onClick = { onPick(name); open = false },
                modifier = Modifier.height(CalcMetrics.compactHeight).testTag(CalcTags.pickerItem(name)),
            )
            fav.forEach { item(it) }
            if (fav.isNotEmpty()) HorizontalDivider()
            rest.forEach { item(it) }
        }
    }
}

// ── plot: Graph ─────────────────────────────────────────────────────────────────────────────

@Composable
fun PlotMode(mode: Declarations.Mode) {
    val api = LocalCalcApi.current
    val p = mode.plot ?: return
    GraphScreen(mode.id, p, fleetString("plot_hint")) { expr, lo, hi ->
        Logic.plot(io { api.plot(expr, lo, hi, p.steps) }).let { PlotData(it.xs, it.ys, it.error) }
    }
}

// ── history ─────────────────────────────────────────────────────────────────────────────────

@Composable
fun HistoryMode(mode: Declarations.Mode) {
    val api = LocalCalcApi.current
    val state = LocalCalcSession.current
    val host = LocalCalcHost.current
    var variables by remember(mode.id) { mutableStateOf(listOf<Logic.Item>()) }
    var filter by rememberSaveable { mutableStateOf("all") }
    LaunchedEffect(mode.id) { variables = Logic.items(io { api.items("variable", "Temporary", 100) }) }
    LazyColumn(Modifier.fillMaxSize().probed(CalcTags.HISTORY_LIST), contentPadding = PaddingValues(CalcMetrics.gutter)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(fleetString("history"), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { state.clearHistory() }, modifier = Modifier.testTag(CalcTags.HISTORY_CLEAR)) { Text(fleetString("clear")) }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
                items(listOf("all" to "history_filter_all", "calc" to "history_filter_calc", "exchange" to "history_filter_exchange")) { (id, label) ->
                    FilterChip(selected = filter == id, onClick = { filter = id }, label = { Text(fleetString(label)) }, modifier = Modifier.testTag(CalcTags.historyFilter(id)))
                }
            }
        }
        if (state.history.isEmpty()) item { Text(fleetString("history_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        // Newest first; the filter only hides rows (i stays the entry's place in the whole list, so delete and the tags keep pointing at it).
        val shown = state.history.toList().withIndex().filter { (_, e) ->
            val ex = e.kind == Logic.KIND_EXCHANGE
            filter == "all" || (filter == "exchange") == ex
        }
        items(shown, key = { it.index }) { (i, e) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = CalcMetrics.gap)) {
                    if (e.kind == Logic.KIND_EXCHANGE) {
                        val m = obj(e.meta)
                        Text(fleetString("history_exchange_label"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.testTag(CalcTags.historyKind(i)))
                        Text(e.expr, Modifier.fillMaxWidth().clickable { if (m != null) state.openExchange(e.mode, m.str("from"), m.str("amount"), m.str("to")) }.testTag(CalcTags.historyExpr(i)),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("= " + e.result, Modifier.fillMaxWidth().testTag(CalcTags.historyResult(i)), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
                        if (m != null) Text("1 ${m.str("from")} = ${m.str("rate").toDoubleOrNull()?.let(::calcSig6) ?: "?"} ${m.str("to")} · ${m.str("source")}" +
                            (m.str("asof").toLongOrNull()?.takeIf { it > 0 }?.let { " · " + calcDateTime(it, false) } ?: ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (e.ts != 0L) Text(calcDateTime(e.ts, true),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                    // Tap the expression to reuse it, the result to reuse that.
                    val isLatex = state.isLatex(e)
                    Text(e.expr, Modifier.fillMaxWidth().clickable { if (isLatex) state.openLatexText(e.expr) else state.send(e.mode, e.expr) }.testTag(CalcTags.historyExpr(i)),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // #2240 calculation on the left, result on the right, rounded per Configs ▸ Calc when its mode is a Calc one.
                    if (!isLatex || e.result.isNotEmpty()) Text("= " + Logic.shown(e.result, rounding = state.rounding.takeIf { Rounding.appliesTo(e.mode) }),
                        Modifier.fillMaxWidth().clickable { state.send(e.mode, e.result) }.testTag(CalcTags.historyResult(i)),
                        style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
                    if (e.ts != 0L) Text(calcDateTime(e.ts, true),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // #770 a follow-up question kept with its result: every option's probability.
                    if (e.decision.isNotEmpty()) Text(host.decisionSummary(e.decision), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
                TextButton(onClick = { state.deleteHistory(i) }, modifier = Modifier.testTag(CalcTags.historyDelete(i))) { Text(fleetString("delete")) }
            }
            HorizontalDivider()
        }
        item { Text(fleetString("variables"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = CalcMetrics.gutter)) }
        if (variables.isEmpty()) item { Text(fleetString("variables_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(variables, key = { it.name }) { v ->
            Text(v.name, Modifier.fillMaxWidth().clickable { state.send(mode.id, v.name) }.padding(vertical = CalcMetrics.gap))
        }
    }
}
