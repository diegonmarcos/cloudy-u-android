package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import com.diegonmarcos.cloudcalc.DateForms
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.Logic
import com.diegonmarcos.cloudcalc.WorkingDays
import com.diegonmarcos.cloudcalc.calcCountry
import com.diegonmarcos.cloudcalc.calcCurrencies
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate

/** How long typing must pause before a live result is asked for. */
private const val DEBOUNCE_MS = 150L

/** The device's ISO 4217 table (offline), what a `currencies` choice lists. */
private val currencyOptions: List<Declarations.Option> by lazy {
    calcCurrencies().map { (code, name) -> Declarations.Option(code, "$code · $name") }
}

// ── form: Tools ▸ Time & Date, Fin, Sound ───────────────────────────────────────────────────

@Composable
fun FormMode(mode: Declarations.Mode) {
    if (mode.forms.isEmpty()) return
    var formId by rememberSaveable(mode.id) { mutableStateOf(mode.forms.first().id) }
    val form = mode.forms.firstOrNull { it.id == formId } ?: mode.forms.first()
    val chips: @Composable () -> Unit = {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
            items(mode.forms, key = { it.id }) { f -> FilterChip(selected = f.id == form.id, onClick = { formId = f.id }, label = { Text(f.label) }, modifier = Modifier.probed(CalcTags.form(f.id))) }
        }
    }
    // #1377 a form with a view is a screen of its own (it scrolls itself): the chip row stays on top.
    if (form.view.isNotEmpty()) Column(Modifier.fillMaxSize().probed(CalcTags.FORMS)) {
        Box(Modifier.padding(start = CalcMetrics.gutter, end = CalcMetrics.gutter, top = CalcMetrics.gutter)) { chips() }
        androidx.compose.runtime.key(form.id) {
            when (form.view) {
                "calendars" -> CalendarsView()
                "cycles" -> CyclesView()
                else -> LocalCalcHost.current.ToolView(mode, form.view)
            }
        }
    } else Column(Modifier.fillMaxSize().probed(CalcTags.FORMS).verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter)) {
        chips()
        androidx.compose.runtime.key(form.id) { FormBody(mode, form) }
    }
}

@Composable
private fun FormBody(mode: Declarations.Mode, form: Declarations.Form) {
    val api = LocalCalcApi.current
    val state = LocalCalcSession.current
    // #1329 the declared holiday rules (the dataset the mode's spec names, served by Cloud Store); none until it is served.
    val book = LocalCalcHost.current.rememberHolidays(mode) ?: remember { WorkingDays.Book(emptyList()) }
    val regionOptions = remember(book) {
        listOf(Declarations.Option(WorkingDays.NONE, "None (weekends only)")) + book.regions.map { Declarations.Option(it.id, it.label) }
    }
    val values = remember(form.id, book) {
        mutableStateMapOf<String, String>().apply {
            form.fields.forEach {
                put(it.id, when {
                    it.optionsFrom == DateForms.CURRENCIES -> state.toolCurrency
                    it.default.isEmpty() && it.defaultFrom == "locale_country" -> book.forCountry(calcCountry())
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
    val tint: (LocalDate) -> Pair<Boolean, String?> = { d -> cal.isWeekend(d) to cal.holidayName(d) }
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
                f.label, when (f.optionsFrom) { "holiday_regions" -> regionOptions; DateForms.CURRENCIES -> currencyOptions; else -> f.options },
                values[f.id].orEmpty(), DateTags.choice(f.id),
            ) { values[f.id] = it; if (f.optionsFrom == DateForms.CURRENCIES) state.toolCurrency = it }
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
            Text(r.text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.testTag(CalcTags.RESULT))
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

