package com.diegonmarcos.capitalfinterm.ui

import com.diegonmarcos.fleet.platform.fleetContext
import com.diegonmarcos.capitalfinterm.platformShare
import com.diegonmarcos.fleet.platform.FleetDispatchers
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.diegonmarcos.capitalfinterm.calc.Market
import com.diegonmarcos.capitalfinterm.calc.MarketStore
import kotlinx.coroutines.withContext

/** #2465 the host of a PR or VL page: the runtime dataset in, a CSV out through the share sheet. */
@Composable
fun CalcHost(id: String, onOpenPage: (String) -> Unit) {
    val ctx = fleetContext()
    val market by produceState(MarketStore.cached ?: Market()) { value = withContext(FleetDispatchers.io) { MarketStore.load(ctx) } ?: value }
    CalcScreen(id, market, onOpenPage) { name, csv -> platformShare(ctx, name, csv) }
}
