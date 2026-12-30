package com.diegonmarcos.hardtechcad.ui

import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.hardtechcad.str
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
import com.diegonmarcos.hardtechcad.Holding
import com.diegonmarcos.hardtechcad.Holdings
import com.diegonmarcos.superapp.uikit.KitButton
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.KitSettingsRow
import com.diegonmarcos.superapp.uikit.KitTextButton

/** The `holdings` kind: a simple local list (ticker, quantity, unit cost) kept in this app's private preferences; nothing is fetched or priced. */
@Composable
fun HoldingsPanel() {
    val platform = LocalAppPlatform.current
    val prefs = remember { platform.kv("holdings") }
    var rows by remember { mutableStateOf(Holdings.parse(prefs.getString("rows") ?: "[]")) }
    var ticker by rememberSaveable { mutableStateOf("") }
    var quantity by rememberSaveable { mutableStateOf("") }
    var cost by rememberSaveable { mutableStateOf("") }
    var rejected by remember { mutableStateOf(false) }
    fun save(list: List<Holding>) {
        rows = list
        prefs.putString("rows", Holdings.toJson(list))
    }
    KitCard {
        KitSectionHeader(str("holdings_title"), str("holdings_sub"))
        OutlinedTextField(
            value = ticker, onValueChange = { ticker = it }, singleLine = true,
            label = { Text(str("holdings_ticker")) },
            modifier = Modifier.fillMaxWidth().testTag(Tags.TICKER),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = quantity, onValueChange = { quantity = it }, singleLine = true,
                label = { Text(str("holdings_quantity")) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f).testTag(Tags.QUANTITY),
            )
            OutlinedTextField(
                value = cost, onValueChange = { cost = it }, singleLine = true,
                label = { Text(str("holdings_cost")) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f).testTag(Tags.COST),
            )
        }
        if (rejected) Text(str("holdings_rejected"), color = MaterialTheme.colorScheme.error)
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
        }) { Text(str("holdings_add")) }
    }
    if (rows.isEmpty()) {
        Text(str("holdings_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        KitCard {
            rows.forEachIndexed { i, h ->
                KitSettingsRow(
                    title = h.ticker,
                    subtitle = str("holdings_line", fmt(h.quantity), fmt(h.cost)),
                    trailing = { KitTextButton(onClick = { save(Holdings.remove(rows, i)) }) { Text(str("holdings_remove")) } },
                )
            }
            Text(str("holdings_total", fmt(Holdings.costBasis(rows))))
        }
    }
}

private fun fmt(x: Double): String = fleetFormat("%,.2f", x)
