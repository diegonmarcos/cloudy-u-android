package com.diegonmarcos.cloudme.health

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.HealthConnectClient
import com.diegonmarcos.superapp.health.HealthConnectGateway

/**
 * A tracker section fed by Health Connect: says honestly when Health Connect is missing, when permission is not granted
 * (with the grant button) and when it is loading; [content] only ever sees real data.
 */
@Composable
internal fun <T> HcPanel(needed: Set<String>, load: suspend (HealthConnectClient) -> T, content: @Composable (T) -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val state by produceState<HcState<T>>(HcState.Loading, tick) { value = HealthHc.guarded(ctx, needed, load) }
    val launcher = rememberLauncherForActivityResult(HealthConnectGateway.requestPermissionsContract()) { tick++ }
    when (val s = state) {
        HcState.Loading -> HEmpty("Reading Health Connect...")
        is HcState.Unavailable -> HEmpty(s.why)
        is HcState.NeedPermission -> HCard {
            HText("Health Connect has not been allowed to share this with Cloud Me yet.")
            Pill("Allow in Health Connect", true) { launcher.launch(s.missing) }
        }
        is HcState.Ready -> content(s.data)
    }
}

/**
 * A tracker page's data: Health Connect's when it holds any; otherwise [mock] (HealthMock, badged "mock data") with a banner on top
 * and the [sources] card at the bottom saying why (Health Connect missing, permission not granted, or nothing written yet) and how to
 * connect each source. [content] gets the data and whether it is mock. [key] re-reads (a range change).
 */
@Composable
internal fun <T> HealthData(
    needed: Set<String>, sources: List<HealthSources.Source>, key: Any?, load: suspend (HealthConnectClient) -> T,
    empty: (T) -> Boolean, mock: () -> T, content: @Composable (T, Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val state by produceState<HcState<T>>(HcState.Loading, tick, key) { value = HealthHc.guarded(ctx, needed, load) }
    val launcher = rememberLauncherForActivityResult(HealthConnectGateway.requestPermissionsContract()) { tick++ }
    val s = state
    if (s is HcState.Loading) { HText("Reading Health Connect..."); return }
    if (s is HcState.Ready && !empty(s.data)) { content(s.data, false); SourceCard(sources, null, null); return }
    val why = when (s) {
        is HcState.Unavailable -> s.why
        is HcState.NeedPermission -> "Cloud Me is not allowed to read this from Health Connect yet."
        else -> "Health Connect holds no data for this yet."
    }
    MockBanner(why)
    content(remember(key) { mock() }, true)
    SourceCard(sources, why, (s as? HcState.NeedPermission)?.let { p -> { launcher.launch(p.missing) } })
}
