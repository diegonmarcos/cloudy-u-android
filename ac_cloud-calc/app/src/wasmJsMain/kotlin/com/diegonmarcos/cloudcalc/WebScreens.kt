package com.diegonmarcos.cloudcalc

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.diegonmarcos.cloudcalc.tools.Bases
import com.diegonmarcos.cloudcalc.tools.ToolCalcs
import com.diegonmarcos.cloudcalc.ui.CalcMetrics
import com.diegonmarcos.cloudcalc.ui.CalcNav
import com.diegonmarcos.cloudcalc.ui.GraphScreen
import com.diegonmarcos.cloudcalc.ui.IconCatalog
import com.diegonmarcos.cloudcalc.ui.probed
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The page's own record of what is on screen, read by the browser test (the canvas has no DOM to query). */
@JsFun("(at) => { document.body.dataset.calcPage = at; }")
private external fun jsShown(at: String)

@JsFun("() => new Date().toLocaleDateString('en-CA')")
private external fun jsToday(): String

/** What this session evaluated, newest first. */
class WebHistory { val entries = mutableStateListOf<String>() }

/** What works in the browser, per mode kind: every kind the APK's ModeScreen draws has a line (test/test-calc-web.sh). */
private val WORKS: Map<String, String> = buildMap {
    fun on(why: String, vararg kinds: String) = kinds.forEach { put(it, why) }
    on("arithmetic and functions, by the app's own evaluator. Units, currencies and symbolic maths need libqalculate, which is in the APK.", "expression")
    on("plots by the app's own expression evaluator; the APK plots with libqalculate.", "plot")
    on("the tools tree and every page it opens.", "home")
    on("every field, and the results the app computes itself or that are plain arithmetic; the others are libqalculate's (APK).", "form")
    on("the conversions, in double precision (the APK converts in exact decimals).", "data_converter")
    on("base conversion, by the app's own converter.", "base_converter")
    on("what this browser session evaluated. The APK keeps History on the phone.", "history")
    on("this page's categories and settings are listed. The unit tables and values are libqalculate's, in the APK.", "catalog", "converter")
    on("this page's controls and declarations are listed. Rates, saved items and food data are in the APK.", "nutrition", "calc_rounding", "worldclock", "tracker_link")
    on("this page's controls and declarations are listed. The LaTeX renderer is in the APK.", "latex_library", "latex_editor", "latex_graph")
    on("this page's controls and declarations are listed. The microphone tools are in the APK.", "meter", "sound_events", "sound_history", "sound_generator", "sound_identify", "recorder")
    on("this page's controls and declarations are listed. The camera and image engine are in the APK.", "camera_measure", "camera_level", "camera_identify", "camera_colour", "camera_text", "image_route", "ruler", "protractor")
    on("this page's controls and declarations are listed. Sensors and radios need the phone.", "sensor_group", "sensor_all", "sensor_compass", "sensor_seismo", "sensor_metal", "light", "lfrfid")
    on("this page's controls are listed. Decision models are called with a key held on the phone.", "jev", "jev_token", "jev_routing", "jev_models", "jev_test")
    on("this page's controls are listed. Device settings, permissions and logs are the phone's.", "fleet_general", "fleet_about", "fleet_agents", "fleet_cache")
}

/** The kinds the web draws with its own stand-in controls; every other kind that reaches the last branch is a listing only. */
private val LISTED_ONLY: Set<String> get() = WORKS.keys - setOf("expression", "plot", "home", "form", "data_converter", "base_converter", "history")

/** build.json sections a kind's screen reads besides its own mode declaration. */
private fun docOf(kind: String): String? = when {
    kind.startsWith("jev") -> "jev"
    kind.startsWith("sound_") || kind == "meter" -> "sound"
    kind.startsWith("camera_") || kind == "image_route" -> "camera"
    kind.startsWith("sensor_") -> "sensors"
    kind.startsWith("latex_") -> "latex"
    else -> null
}

private fun parse(doc: String): JsonElement? = webDocs[doc]?.let { Json.parseToJsonElement(it) }

private val declaredModes: Map<String, JsonObject> by lazy {
    (parse("ui.modes") as JsonArray).map { it as JsonObject }.associateBy { (it["id"] as JsonPrimitive).content }
}

/** Every key and value of [e] as indented lines: nothing declared is left out. */
private fun lines(e: JsonElement, name: String, depth: Int, out: MutableList<Pair<Int, String>>) {
    when {
        name.startsWith("_") -> Unit
        e is JsonObject -> { out += depth to name; e.forEach { (k, v) -> lines(v, k, depth + 1, out) } }
        e is JsonArray && e.any { it !is JsonPrimitive } -> { out += depth to name; e.forEachIndexed { i, v -> lines(v, "${i + 1}", depth + 1, out) } }
        e is JsonArray -> out += depth to "$name: " + e.joinToString { (it as JsonPrimitive).content }
        else -> out += depth to "$name: " + (e as JsonPrimitive).content
    }
}

private val FORMAT_ARG = Regex("%(\\d\\$)?\\.?\\d*[sdf]")

@Composable
fun WebScreen(nav: CalcNav, mode: Declarations.Mode, history: WebHistory) {
    LaunchedEffect(mode.id) { jsShown("${mode.tab}/${mode.id}") }
    val note = "On the web: " + (WORKS[mode.kind] ?: "this page's declarations are listed; the rest is in the APK.")
    when (mode.kind) {
        "plot" -> {
            val plot = requireNotNull(mode.plot)
            GraphScreen(mode.id, plot, webStrings.getValue("plot_hint"), note) { e, lo, hi -> sample(e, lo, hi, plot.steps) }
        }
        "home" -> WebHome(nav, note)
        "sheet" -> WebSheet()
        "exchange" -> WebExchange(mode, history)
        "bluetooth", "nfc", "wifi", "fleet_perms", "fleet_notifications", "fleet_logcat", "fleet_xray", "fleet_remote" -> WebUnavailable(mode)
        else -> {
            val declared = remember(mode.id) {
                mutableListOf<Pair<Int, String>>().also { out ->
                    declaredModes[mode.id]?.let { lines(it, "Declared", 0, out) }
                    docOf(mode.kind)?.let { d -> parse(d)?.let { lines(it, "Settings ($d)", 0, out) } }
                }
            }
            val labels = webScreenLabels[mode.kind].orEmpty().mapNotNull { webStrings[it] }.map { it.replace(FORMAT_ARG, "…") }
            // the modes not yet ported list their declaration and texts; the walk fails a ported mode that still lands here
            val dump = if (mode.kind in LISTED_ONLY) Modifier.probed("web_text_dump") else Modifier
            LazyColumn(dump.fillMaxSize().padding(horizontal = CalcMetrics.gutter), verticalArrangement = Arrangement.spacedBy(CalcMetrics.small)) {
                item { Text(note, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                item {
                    when (mode.kind) {
                        "expression" -> WebCalculator(mode, history)
                        "form" -> WebForms(mode)
                        "data_converter" -> WebDataConverter(mode)
                        "base_converter" -> WebBases()
                        "history" -> Column { history.entries.forEach { Text(it) }; if (history.entries.isEmpty()) Text(webStrings.getValue("history_empty")) }
                    }
                }
                if (labels.isNotEmpty()) item { Heading("Controls and texts of this page") }
                items(labels) { Text(it, style = MaterialTheme.typography.bodySmall) }
                item { Heading("Declaration") }
                items(declared) { (depth, text) ->
                    Text(text, Modifier.padding(start = CalcMetrics.gutter * depth), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = CalcMetrics.gap), style = MaterialTheme.typography.titleSmall)

@Composable
private fun Chips(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.small)) {
        items(options) { (value, label) -> FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(label) }) }
    }
}

@Composable
private fun Input(label: String, value: String, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true)

/** [expr] by PlotExpr; null when it is not plain arithmetic. */
private fun arithmetic(expr: String): String? = try {
    val plain = expr.replace('×', '*').replace('÷', '/').replace('−', '-')
    ToolCalcs.fmt(PlotExpr.compile(plain, emptyList()).eval(emptyMap()))
} catch (x: PlotExpr.ExprException) {
    null
}

@Composable
private fun WebCalculator(mode: Declarations.Mode, history: WebHistory) {
    var text by remember(mode.id) { mutableStateOf("") }
    val result = if (text.isBlank()) null else arithmetic(text)
    Column(Modifier.fillMaxWidth()) {
        Input(mode.label, text) { text = it }
        Text(
            if (text.isBlank()) "" else result ?: "needs libqalculate (APK)",
            Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.End,
        )
        mode.keys.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CalcMetrics.small)) {
                row.forEach { key ->
                    FilledTonalButton(
                        onClick = {
                            when (key.action) {
                                Declarations.Action.CLEAR -> text = ""
                                Declarations.Action.DELETE -> text = text.dropLast(1)
                                Declarations.Action.EVALUATE -> result?.let { history.entries.add(0, "$text = $it"); text = it }
                                null -> text += key.insert
                            }
                            Unit
                        },
                        Modifier.weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(CalcMetrics.hairline),
                    ) { Text(key.label, maxLines = 1) }
                }
            }
        }
        (mode.angleChoices + mode.baseChoices + mode.showBases).forEach { Text(it.label + " (APK)", style = MaterialTheme.typography.labelSmall) }
    }
}

@Composable
private fun WebForms(mode: Declarations.Mode) {
    if (mode.forms.isEmpty()) return
    var formId by remember(mode.id) { mutableStateOf(mode.forms.first().id) }
    val form = mode.forms.first { it.id == formId }
    val values = remember(mode.id, formId) { mutableStateMapOf<String, String>().also { m -> form.fields.forEach { m[it.id] = it.default } } }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CalcMetrics.small)) {
        Chips(mode.forms.map { it.id to it.label }, formId) { formId = it }
        form.fields.forEach { f ->
            val value = values[f.id].orEmpty()
            when {
                f.type == "toggle" -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(value == "true", { values[f.id] = it.toString() })
                    Text(f.label, Modifier.padding(start = CalcMetrics.gap))
                }
                f.options.isNotEmpty() -> { Text(f.label, style = MaterialTheme.typography.labelSmall); Chips(f.options.map { it.value to it.label }, value) { values[f.id] = it } }
                else -> Input(f.label, value) { values[f.id] = it }
            }
        }
        form.outputs.forEach { o ->
            val result = if (o.calc.isEmpty()) {
                arithmetic(form.fields.fold(o.expr) { e, f -> e.replace("{${f.id}}", values[f.id].orEmpty().trim()) })
            } else try {
                ToolCalcs.eval(o.calc, o.metric, { role -> values[form.bind[role] ?: role].orEmpty() }, "", LocalDate.parse(jsToday()))
            } catch (e: IllegalArgumentException) {
                "Not a valid value - ${e.message}"
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(o.label)
                Text(result ?: "computed in the APK", color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun WebDataConverter(mode: Declarations.Mode) {
    if (mode.unitSets.isEmpty()) return
    var category by remember(mode.id) { mutableStateOf(mode.unitSets.first().category) }
    val set = mode.unitSets.first { it.category == category }
    var from by remember(mode.id, category) { mutableStateOf(set.from) }
    var amount by remember(mode.id) { mutableStateOf("1") }
    val base = amount.toDoubleOrNull()?.let { a -> set.unit(from)?.factorText?.toDoubleOrNull()?.times(a) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CalcMetrics.small)) {
        Chips(mode.unitSets.map { it.category to it.category }, category) { category = it }
        Input(set.unit(from)?.label ?: from, amount) { amount = it }
        set.units.forEach { u ->
            val factor = u.factorText.toDoubleOrNull()
            Row(Modifier.fillMaxWidth().clickable { from = u.name }, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(u.label)
                Text(if (base == null || factor == null) "" else ToolCalcs.fmt(base / factor), color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun WebBases() {
    var text by remember { mutableStateOf("") }
    var base by remember { mutableStateOf("10") }
    val value = base.toIntOrNull()?.let { Bases.parse(text, it) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CalcMetrics.small)) {
        Chips(listOf("2", "8", "10", "16").map { it to "Base $it" }, base) { base = it }
        Input("Number", text) { text = it }
        if (value != null) listOf(2, 8, 10, 16).forEach { Text("Base $it: " + Bases.format(value, it)) }
    }
}

@Composable
private fun WebHome(nav: CalcNav, note: String) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = CalcMetrics.gutter)) {
        item { Text(note, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
        Declarations.homeTree.forEach { g -> item { HomeGroup(nav, g) } }
    }
}

@Composable
private fun HomeGroup(nav: CalcNav, g: Declarations.HomeGroup) {
    Column(Modifier.fillMaxWidth()) {
        Heading(g.label)
        // consecutive tiles share rows of ui.tile_columns; a sub-group sits below them
        g.items.filterIsInstance<Declarations.HomeLeaf>().chunked(Declarations.tileColumns).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = CalcMetrics.small)) {
                row.forEach { l ->
                    Column(
                        Modifier.weight(1f).clickable {
                            nav.showSection(Declarations.sectionOf(l.page))
                            nav.tab = l.page
                            l.mode?.let { nav.modeByTab[l.page] = it }
                        },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(IconCatalog.vector(l.icon), contentDescription = null)
                        Text(l.label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                    }
                }
                repeat(Declarations.tileColumns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        g.items.filterIsInstance<Declarations.HomeGroup>().forEach { HomeGroup(nav, it) }
    }
}
