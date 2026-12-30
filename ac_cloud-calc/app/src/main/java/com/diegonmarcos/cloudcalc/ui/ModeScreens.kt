@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.diegonmarcos.cloudcalc.ui

import com.diegonmarcos.clocktools.ui.WorldClockScreen
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.DateForms
import com.diegonmarcos.cloudcalc.WorkingDays
import com.diegonmarcos.cloudcalc.Logic
import com.diegonmarcos.cloudcalc.R
import com.diegonmarcos.cloudcalc.Rounding
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Engine calls block on a binder: always off the main thread. */
private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

/** How long typing must pause before a live result is asked for. */
private const val DEBOUNCE_MS = 150L

/**
 * THE ONE DISPATCH from a mode's declared `kind` to its renderer. test/test-calc-shell.sh reads
 * these branch labels and diffs them against every kind build.json declares, both ways.
 */
@Composable
fun ModeScreen(mode: Declarations.Mode) {
    Box(Modifier.fillMaxSize().testTag(CalcTags.mode(mode.id))) {
        when (mode.kind) {
            "expression" -> ExpressionMode(mode)
            "catalog" -> CatalogMode(mode)
            "converter" -> ConverterMode(mode)
            "data_converter" -> DataConverterMode(mode)
            "base_converter" -> BaseConverterMode(mode)
            "nutrition" -> NutritionMode(mode)
            "form" -> FormMode(mode)
            "exchange" -> ExchangeMode(mode)
            "plot" -> PlotMode(mode)
            "meter" -> MeterMode(mode)
            "sound_events" -> SoundEventsMode(mode)
            "sound_history" -> SoundHistoryMode(mode)
            "sound_generator" -> SoundGeneratorMode(mode)
            "sound_identify" -> SoundIdentifyMode(mode)
            "camera_measure" -> CameraMeasureMode(mode)
            "camera_level" -> CameraLevelMode(mode)
            "camera_identify" -> CameraIdentifyMode(mode)
            "camera_colour" -> CameraColourMode(mode)
            "camera_text" -> CameraTextMode(mode)
            "image_route" -> ImageRouteMode(mode)
            "calc_rounding" -> CalcRoundingMode(mode)   // #2240 Configs ▸ Calc result rounding
            "fleet_general" -> FleetGeneralMode()
            "fleet_perms" -> FleetPermsMode()
            "fleet_about" -> FleetAboutMode()
            "fleet_notifications" -> FleetTailMode("notifications")
            "fleet_agents" -> FleetTailMode("agents")
            "fleet_cache" -> FleetTailMode("cache")   // #2031 Cache & Data, right before Permissions
            "fleet_logcat" -> FleetTailMode("logcat")
            "fleet_xray" -> FleetTailMode("xray")
            "fleet_remote" -> FleetTailMode("remote")
            "history" -> HistoryMode(mode)
            "latex_library" -> LatexLibraryMode(mode)
            "latex_editor" -> LatexEditorMode(mode)
            "latex_graph" -> LatexGraphMode(mode)
            // #1987 Tools > Clock keeps only the World clock; the other Clock pages live in Cloud Tasks (CalcState.show hands them over)
            "worldclock" -> WorldClockScreen()
            "sheet" -> SheetMode(mode)
            "home" -> HomeMode()
            "jev" -> JevMode(mode)
            "jev_token" -> JevTokenMode(mode)
            "jev_routing" -> JevRoutingMode(mode)
            "jev_models" -> JevModelsMode(mode)
            "jev_test" -> JevTestMode(mode)
            "light" -> LightMode(mode)
            "bluetooth" -> BluetoothMode(mode)
            "nfc" -> NfcMode(mode)
            "lfrfid" -> LfRfidMode(mode)
            "wifi" -> WifiMode(mode)
            "recorder" -> RecorderMode(mode)
            "tracker_link" -> TrackerLinkMode(mode)
            "sensor_group" -> SensorGroupMode(mode)
            "sensor_all" -> SensorAllMode(mode)
            "sensor_compass" -> SensorCompassMode(mode)
            "sensor_seismo" -> SensorSeismoMode(mode)
            "sensor_metal" -> SensorMetalMode(mode)
            "ruler" -> RulerMode(mode)
            "protractor" -> ProtractorMode(mode)
            else -> Text(stringResource(R.string.unknown_kind, mode.kind), Modifier.padding(CalcMetrics.gutter))
        }
    }
}

/** The holiday rules the mode's spec names (a runtime dataset served by Cloud Store, #1547: "datetime/holidays.json" is the dataset datetime/holidays), an empty book when the mode names none, null while not served yet. */
private fun holidayBook(ctx: android.content.Context, mode: Declarations.Mode): WorkingDays.Book? {
    val path = runCatching { org.json.JSONObject(mode.spec).optString("holidays") }.getOrDefault("")
    if (path.isEmpty()) return WorkingDays.Book(emptyList())
    return runCatching { com.diegonmarcos.superapp.fleetdata.FleetData.get(ctx, path.removeSuffix(".json"), own = true) { WorkingDays.parse(it) } }.getOrNull()
}

// ── form: Tools ▸ Time & Date, Fin, Sound ───────────────────────────────────────────────────

@Composable
private fun FormMode(mode: Declarations.Mode) {
    if (mode.forms.isEmpty()) return
    var formId by rememberSaveable(mode.id) { mutableStateOf(mode.forms.first().id) }
    val form = mode.forms.firstOrNull { it.id == formId } ?: mode.forms.first()
    val chips: @Composable () -> Unit = {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
            items(mode.forms, key = { it.id }) { f -> FilterChip(selected = f.id == form.id, onClick = { formId = f.id }, label = { Text(f.label) }, modifier = Modifier.testTag(CalcTags.form(f.id))) }
        }
    }
    // #1377 a form with a view is a screen of its own (it scrolls itself): the chip row stays on top.
    if (form.view.isNotEmpty()) Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(start = CalcMetrics.gutter, end = CalcMetrics.gutter, top = CalcMetrics.gutter)) { chips() }
        androidx.compose.runtime.key(form.id) { ToolView(mode, form.view) }
    } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter)) {
        chips()
        androidx.compose.runtime.key(form.id) { FormBody(mode, form) }
    }
}

@Composable
private fun FormBody(mode: Declarations.Mode, form: Declarations.Form) {
    val api = LocalCalcApi.current
    val state = LocalCalcState.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // #1329 the declared holiday rules (the dataset the mode's spec names, served by Cloud Store); none until it is served.
    val book = rememberServed(mode.id) { holidayBook(ctx, mode) } ?: remember { WorkingDays.Book(emptyList()) }
    val regionOptions = remember(book) {
        listOf(Declarations.Option(WorkingDays.NONE, "None (weekends only)")) + book.regions.map { Declarations.Option(it.id, it.label) }
    }
    val values = remember(form.id, book) {
        mutableStateMapOf<String, String>().apply {
            form.fields.forEach {
                put(it.id, when {
                    it.optionsFrom == DateForms.CURRENCIES -> ToolPrefs.currency(ctx)
                    it.default.isEmpty() && it.defaultFrom == "locale_country" -> book.forCountry(java.util.Locale.getDefault().country)
                    else -> it.default
                })
            }
        }
    }
    var outputs by remember(form.id) { mutableStateOf(listOf<Pair<String, Logic.Result>>()) }
    val snapshot = values.toMap()
    LaunchedEffect(snapshot) {
        // The counted outputs are instant; the engine's wait for the typing to pause.
        if (form.outputs.any { it.calc.isEmpty() }) delay(DEBOUNCE_MS)
        outputs = form.outputs.map { o ->
            DateForms.label(o, snapshot, form.bind) to
                if (o.calc.isNotEmpty()) DateForms.toolResult(o, form, snapshot) ?: DateForms.result(book, o, form.bind, snapshot)
                else Logic.result(io { api.eval(Logic.fill(o.expr, snapshot), mode.options) })
        }
    }
    // The tint of a calendar day: the form's own weekend and region fields, else Sat + Sun and no holidays.
    val cal = remember(book, snapshot) { book.calendar(snapshot[form.bind["region"].orEmpty()] ?: WorkingDays.NONE, weekendFor(form.bind, snapshot)) }
    val tint: (java.time.LocalDate) -> Pair<Boolean, String?> = { d -> cal.isWeekend(d) to cal.holidayName(d) }
    val ends = form.fields.mapNotNull { it.rangeEnd.ifEmpty { null } }.toSet()
    form.fields.filter { it.id !in ends }.forEach { f ->
        when (f.type) {
            "date" -> {
                val end = form.fields.firstOrNull { it.id == f.rangeEnd }
                DateField(
                    label = f.label, text = values[f.id].orEmpty(), onText = { values[f.id] = it }, tag = CalcTags.INPUT + "_" + f.id,
                    rangeEnd = end?.let { values[it.id].orEmpty() to it.label }, onEndText = { end?.let { e -> values[e.id] = it } },
                    endTag = CalcTags.INPUT + "_" + f.rangeEnd, open = f.calendarOpen, calendar = tint,
                )
            }
            "toggle" -> ToggleField(f.label, values[f.id] == "true", DateTags.toggle(f.id)) { values[f.id] = it.toString() }
            "choice" -> ChoiceField(
                f.label, when (f.optionsFrom) { "holiday_regions" -> regionOptions; DateForms.CURRENCIES -> ToolPrefs.currencies; else -> f.options },
                values[f.id].orEmpty(), DateTags.choice(f.id),
            ) { values[f.id] = it; if (f.optionsFrom == DateForms.CURRENCIES) ToolPrefs.setCurrency(ctx, it) }
            else -> OutlinedTextField(
                value = values[f.id].orEmpty(),
                onValueChange = { values[f.id] = it },
                label = { Text(f.label) },
                modifier = Modifier.fillMaxWidth().padding(vertical = CalcMetrics.small).testTag(CalcTags.INPUT + "_" + f.id),
                singleLine = true,
            )
        }
    }
    outputs.forEach { (label, r) ->
        // #1377 a multi-line result (a loan's schedule) is a block under its label.
        if (r.ok && '\n' in r.text) Column(Modifier.fillMaxWidth().padding(vertical = CalcMetrics.gap)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(r.text, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, modifier = Modifier.testTag(CalcTags.RESULT))
        } else Row(
            Modifier.fillMaxWidth().clickable {
                if (r.ok) state.remember(Logic.Entry(mode.id, label, r.text), historyMax())
            }.padding(vertical = CalcMetrics.gap),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(
                if (r.ok) r.text else r.error.ifBlank { r.messages.joinToString() },
                style = MaterialTheme.typography.titleMedium,
                color = if (r.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag(CalcTags.RESULT),
            )
        }
    }
}

