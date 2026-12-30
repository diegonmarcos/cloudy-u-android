package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.Logic
import com.diegonmarcos.cloudcalc.Rounding
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetString

/** A choice field: the button shows the picked option's label, the menu lists them all. */
@Composable
internal fun ChoiceField(label: String, options: List<Declarations.Option>, value: String, tag: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(vertical = CalcMetrics.small)) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().testTag(tag)) {
            Text(label + ": " + (options.firstOrNull { it.value == value }?.label ?: value), modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(o.label) }, onClick = { onPick(o.value); open = false }, modifier = Modifier.testTag("${tag}_${o.value}")) }
        }
    }
}

/**
 * #2240 Configs ▸ Calc: how the Calc page's results are rounded for display - the mode (the declared choices: round up toward +∞,
 * round down toward −∞, truncate toward zero) and the maximum number of decimals inside the declared limits; build.json's
 * configs_calc spec gives the default (truncate at 7). The preview lines show the declared sample values as they will read.
 */
@Composable
fun CalcRoundingMode(@Suppress("UNUSED_PARAMETER") mode: Declarations.Mode) {
    val state = LocalCalcSession.current
    val spec = Rounding.spec
    var typed by remember { mutableStateOf(state.rounding.decimals.toString()) }
    val bad = Rounding.decimals(typed, spec) == null
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter).probed(CalcTags.ROUND_PAGE)) {
        Text(fleetString("calc_rounding_doc"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ChoiceField(fleetString("calc_rounding_mode"), spec.options, state.rounding.mode.id, CalcTags.ROUND_MODE) { id ->
            Rounding.mode(id)?.let { state.rounding = state.rounding.copy(mode = it) }
        }
        OutlinedTextField(
            value = typed,
            onValueChange = { v -> typed = v.filter(Char::isDigit).take(3); Rounding.decimals(typed, spec)?.let { state.rounding = state.rounding.copy(decimals = it) } },
            label = { Text(fleetString("calc_rounding_decimals")) },
            supportingText = { Text(fleetString("calc_rounding_limits").fleetFormat(spec.minDecimals, spec.maxDecimals)) },
            isError = bad,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().padding(vertical = CalcMetrics.small).testTag(CalcTags.ROUND_DECIMALS),
        )
        spec.preview.forEachIndexed { i, v ->
            Row(Modifier.fillMaxWidth().padding(vertical = CalcMetrics.small), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(v, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("= " + Logic.shown(v, rounding = state.rounding), Modifier.testTag(CalcTags.roundPreview(i)), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
            }
        }
    }
}
