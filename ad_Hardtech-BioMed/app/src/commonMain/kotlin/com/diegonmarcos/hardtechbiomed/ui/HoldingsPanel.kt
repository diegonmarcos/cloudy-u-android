package com.diegonmarcos.hardtechbiomed.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.diegonmarcos.fleet.platform.FleetFmt
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.hardtechbiomed.Holding
import com.diegonmarcos.hardtechbiomed.Holdings
import com.diegonmarcos.superapp.uikit.KitButton
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.KitSettingsRow
import com.diegonmarcos.superapp.uikit.KitTextButton
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetString

/** The `holdings` kind: a simple local list (ticker, quantity, unit cost) kept in this app's private preferences; nothing is fetched or priced. */
@Composable
fun HoldingsPanel() {
    val platform = LocalAppPlatform.current
    val store = remember(platform) { platform.kv("holdings") }
    var rows by remember { mutableStateOf(Holdings.parse(store.getString("rows") ?: "[]")) }
    var ticker by rememberSaveable { mutableStateOf("") }
    var quantity by rememberSaveable { mutableStateOf("") }
    var cost by rememberSaveable { mutableStateOf("") }
    var rejected by remember { mutableStateOf(false) }
    fun save(list: List<Holding>) {
        rows = list
        store.putString("rows", Holdings.toJson(list))
    }
    KitCard {
        KitSectionHeader(fleetString("holdings_title"), fleetString("holdings_sub"))
        OutlinedTextField(
            value = ticker, onValueChange = { ticker = it }, singleLine = true,
            label = { Text(fleetString("holdings_ticker")) },
            modifier = Modifier.fillMaxWidth().testTag(Tags.TICKER),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = quantity, onValueChange = { quantity = it }, singleLine = true,
                label = { Text(fleetString("holdings_quantity")) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f).testTag(Tags.QUANTITY),
            )
            OutlinedTextField(
                value = cost, onValueChange = { cost = it }, singleLine = true,
                label = { Text(fleetString("holdings_cost")) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f).testTag(Tags.COST),
            )
        }
        if (rejected) Text(fleetString("holdings_rejected"), color = MaterialTheme.colorScheme.error)
        KitButton(onClick = {
            val next = Holdings.add(rows, ticker, quantity, cost)
            if (next == null) {
                rejected = true
            } else {
                save(next)
                ticker = ""
                quantity = ""
                cost = ""
                rejected = false
            }
        }) { Text(fleetString("holdings_add")) }
    }
    if (rows.isEmpty()) {
        Text(fleetString("holdings_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        KitCard {
            rows.forEachIndexed { i, h ->
                KitSettingsRow(
                    title = h.ticker,
                    subtitle = fleetString("holdings_line").fleetFormat(fmt(h.quantity), fmt(h.cost)),
                    trailing = { KitTextButton(onClick = { save(Holdings.remove(rows, i)) }) { Text(fleetString("holdings_remove")) } },
                )
            }
            Text(fleetString("holdings_total").fleetFormat(fmt(Holdings.costBasis(rows))))
        }
    }
}

private fun fmt(x: Double): String = FleetFmt.number(x, 2)
