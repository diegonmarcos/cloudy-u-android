package com.diegonmarcos.cloudme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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
fun WalletScrollScreen(page: String, modifier: Modifier = Modifier, toggle: String = "") {
    val ctx = LocalContext.current
    // #2536 the documents and VCards read the contact Cloud Me syncs itself, as its VCard blocks do
    val synced = CloudMeApiData.version
    LaunchedEffect(Unit) { CloudMeApiData.sync(ctx) }
    val env = remember(synced) { WalletAndroidEnv(ctx) { CloudMeApiData.text(ctx, CloudMeApiData.PERSONAL_VCARD).ifBlank { null } } }
    if (page == "ids") { IdsScroll(env, toggle, modifier); return }
    if (page != "pay") { WalletScrollPage(env, page, modifier); return }
    val state = pack("me-iddd")
    val cards = remember(state) { (state as? BuroState.Ready)?.let { VaultRecords.cards(it.datasets["cards"] ?: it.json) }.orEmpty() }
    WalletScrollPage(env, page, modifier, cards, "Autofill cards · " + VaultRecords.line(state))
}

/** ID > IDs: the Wallet's documents; the account IDs typed in by hand (Cloud Account's page, stored on this phone) behind one button. */
@Composable
private fun IdsScroll(env: WalletAndroidEnv, toggle: String, modifier: Modifier) {
    var byHand by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        TextButton(onClick = { byHand = !byHand }, modifier = Modifier.testTag("me:ids:toggle")) { Text(if (byHand) "Documents" else toggle) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (byHand) com.diegonmarcos.superapp.accountui.AccountUiPage("personal", "ids") { _, _ -> }
            else WalletScrollPage(env, "ids", Modifier.fillMaxSize())
        }
    }
}

@Composable
fun SecretsScrollScreen(modifier: Modifier = Modifier) {
    val state = pack("me-secrets")
    val records = remember(state) { (state as? BuroState.Ready)?.let { VaultRecords.secrets(it.json) }.orEmpty() }
    WalletRecordScroll(records, VaultRecords.line(state), modifier)
}
