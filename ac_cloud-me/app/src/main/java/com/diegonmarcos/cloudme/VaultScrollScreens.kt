package com.diegonmarcos.cloudme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.superapp.wallet.DetailRow
import com.diegonmarcos.superapp.wallet.WalletAndroidEnv
import com.diegonmarcos.superapp.wallet.WalletRecord
import com.diegonmarcos.superapp.wallet.WalletRecordScroll
import com.diegonmarcos.superapp.wallet.WalletScrollPage
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2529 the Scroll pages of the Vault bar page: libs:wallet's renderers (Cloud Wallet's own, shared) over Cloud Me's data. ID and Pay
 * draw the wallet's declared records; Pay adds every autofill card of the me-iddd pack, Secrets every item of the me-secrets pack, each
 * field of each masked until it is tapped.
 */
object VaultRecords {
    /** Every field of every card of the me-iddd `cards` dataset ([json] is the dataset, or the pack holding it), none left out. */
    fun cards(json: String): List<WalletRecord> = runCatching {
        val list = if (json.trimStart().startsWith("[")) JSONArray(json) else JSONObject(json).getJSONArray("cards")
        (0 until list.length()).map { i ->
            val card = list.getJSONObject(i)
            val rows = card.keys().asSequence().map { DetailRow(it.replace('_', ' ').replaceFirstChar(Char::uppercase), if (card.isNull(it)) "" else card.get(it).toString()) }.toList()
            WalletRecord("autofill_$i", card.optString("label").ifBlank { "Card ${i + 1}" }, "AUTOFILL", rows)
        }
    }.getOrDefault(emptyList())

    /** Every row of every table of the Vaultwarden export. */
    fun secrets(exportJson: String): List<WalletRecord> = VaultwardenMapping.tables(exportJson).flatMap { table ->
        table.rows.mapIndexed { i, row ->
            val name = row.cells.firstOrNull()?.takeIf { !it.reveal }?.value.orEmpty()
            WalletRecord("${table.type.id}_$i", name.ifBlank { "${table.type.label} ${i + 1}" }, table.type.label, row.cells.map { DetailRow(it.label, it.value) })
        }
    }

    /** What a page says about a pack that gave no records. */
    fun line(state: BuroState): String = when (state) {
        is BuroState.Loading -> "Loading…"
        is BuroState.SignedOut -> "Sign in with GitHub. " + BuroData.PENDING
        is BuroState.NoAccess -> state.reason
        is BuroState.Error -> state.message
        is BuroState.Ready -> state.note.ifBlank { "Values masked: tap one to reveal it, Copy takes it." }
    }
}

@Composable
private fun pack(name: String): BuroState {
    val ctx = LocalContext.current
    val state by produceState<BuroState>(BuroState.Loading, name) { value = BuroData.load(ctx, name) }
    return state
}

@Composable
fun WalletScrollScreen(page: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val env = remember { WalletAndroidEnv(ctx) }
    if (page != "pay") { WalletScrollPage(env, page, modifier); return }
    val state = pack("me-iddd")
    val cards = remember(state) { (state as? BuroState.Ready)?.let { VaultRecords.cards(it.datasets["cards"] ?: it.json) }.orEmpty() }
    WalletScrollPage(env, page, modifier, cards, "Autofill cards · " + VaultRecords.line(state))
}

@Composable
fun SecretsScrollScreen(modifier: Modifier = Modifier) {
    val state = pack("me-secrets")
    val records = remember(state) { (state as? BuroState.Ready)?.let { VaultRecords.secrets(it.json) }.orEmpty() }
    WalletRecordScroll(records, VaultRecords.line(state), modifier)
}
