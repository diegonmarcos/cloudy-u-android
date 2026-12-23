package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import com.diegonmarcos.cloudcalc.Logic
import com.diegonmarcos.cloudcalc.R
import com.diegonmarcos.cloudcalc.Rounding
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.fleetconfigs.FleetAboutPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
import com.diegonmarcos.superapp.fleetconfigs.FleetGeneralPage
import com.diegonmarcos.superapp.perms.AppPermsSection
import com.diegonmarcos.superapp.perms.PermsLink
import com.diegonmarcos.superapp.themebg.ThemeBackground
import kotlinx.coroutines.delay

/** #1406 Configs ▸ General | Permissions | About: the fleet's shared pages, as three modes of the Configs page. */

/** The mode id MainActivity (the app's PermsHost) opens for every "Open Permissions". */
const val CONFIGS_PERMISSIONS_MODE = "configs_permissions"

@Composable
fun FleetGeneralMode() {
    val state = LocalCalcState.current
    FleetGeneralPage(FleetConfigs.current, dark = true, c = ThemeBackground.colors(true), onAppConfigs = { state.show("jev_token") })
}

@Composable
fun FleetPermsMode() {
    // The rows a feature asked for (PermsLink.open → MainActivity.openPermsPage) are drawn first and bold.
    val asked = remember { PermsLink.consume() }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }
    AppPermsSection(
        tick = tick,
        highlight = asked?.ids.orEmpty(),
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).testTag("calc:configs:perms"),
    )
}

@Composable
fun FleetAboutMode() {
    FleetAboutPage(FleetConfigs.current, ThemeBackground.colors(true))
}

/** #1630 the opt-in tail pages of the fleet Configs (Agents, Logcat, X-Ray App: libs:fleetconfigs-*), drawn by the shared page body. */
@Composable
fun FleetTailMode(id: String) {
    com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody(id)
}

/**
 * #2240 Configs ▸ Calc: how the Calc page's results are rounded for display - the mode (the declared choices: round up toward +∞,
 * round down toward −∞, truncate toward zero) and the maximum number of decimals inside the declared limits; build.json's
 * configs_calc spec gives the default (truncate at 7). The preview lines show the declared sample values as they will read.
 */
@Composable
fun CalcRoundingMode(@Suppress("UNUSED_PARAMETER") mode: com.diegonmarcos.cloudcalc.Declarations.Mode) {
    val state = LocalCalcState.current
    val spec = Rounding.spec
    var typed by remember { mutableStateOf(state.rounding.decimals.toString()) }
    val bad = Rounding.decimals(typed, spec) == null
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter).testTag(CalcTags.ROUND_PAGE)) {
        Text(stringResource(R.string.calc_rounding_doc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ChoiceField(stringResource(R.string.calc_rounding_mode), spec.options, state.rounding.mode.id, CalcTags.ROUND_MODE) { id ->
            Rounding.mode(id)?.let { state.setRounding(state.rounding.copy(mode = it)) }
        }
        OutlinedTextField(
            value = typed,
            onValueChange = { v -> typed = v.filter(Char::isDigit).take(3); Rounding.decimals(typed, spec)?.let { state.setRounding(state.rounding.copy(decimals = it)) } },
            label = { Text(stringResource(R.string.calc_rounding_decimals)) },
            supportingText = { Text(stringResource(R.string.calc_rounding_limits, spec.minDecimals, spec.maxDecimals)) },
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
