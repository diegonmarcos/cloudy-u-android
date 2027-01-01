package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.diegonmarcos.superapp.vcard.VCardActions
import com.diegonmarcos.superapp.vcard.rememberVCardActions

// #2529 the Wallet's cards as one scroll, for the apps that show them outside the Wallet (Cloud Me's Scroll pages): the same
// renderers as the tabs, never a copy. Every details table is masked.

/** A record with no face of its own: a name, a kind and its fields. */
data class WalletRecord(val id: String, val title: String, val tag: String, val rows: List<DetailRow>)

/** A pay card's table: what the wallet declares, and the served number and expiry. */
fun payRows(card: WalletStore.Card, served: Map<String, PayDetails.Private>?): List<DetailRow> = listOf(
    DetailRow("Label", "${card.brand} · ${card.tagline}"),
    DetailRow("Kind", card.kind),
    DetailRow("Account", card.account),
    DetailRow("Number", served?.get(card.id)?.let { "··${it.last4}" } ?: NOT_LOADED),
    DetailRow("Expiry", served?.get(card.id)?.expiry ?: NOT_LOADED),
)

@Composable
private fun Scroll(modifier: Modifier, content: @Composable (VCardActions) -> Unit) {
    var line by remember { mutableStateOf<String?>(null) }
    CompositionLocalProvider(LocalWalletSay provides { said: String? -> line = said }, LocalWalletMasked provides true) {
        val actions = rememberVCardActions()
        Column(modifier.fillMaxSize()) {
            line?.let { Note(it, Modifier.padding(horizontal = 14.dp).clickable { line = null }) }
            content(actions)
        }
    }
}

/** [page] is docs (every document, filtered by country), pay (cards, the account, then [more]) or transfers (the account). */
@Composable
fun WalletScrollPage(env: WalletEnv, page: String, modifier: Modifier = Modifier, more: List<WalletRecord> = emptyList(), moreNote: String = "") {
    CompositionLocalProvider(LocalWalletEnv provides env) {
        Scroll(modifier) { actions ->
            val cards = remember(env) { WalletStore.parseWalletJsonText(env.walletJson) }
            if (page == "docs") {
                var country by rememberSaveable { mutableStateOf("all") }
                ChipRow(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                    listOf("all", "eu", "es", "de", "br").forEach { WalletChip(if (it == "all") "All" else it.uppercase(), active = it == country) { country = it } }
                }
                WalletIdsTab(country, null, cards) {}
                return@Scroll
            }
            val served by env.qrManifest()
            val pay by env.payDetails()
            val account = remember(env) { WalletDecl.account(env.walletJson) }
            val rows = remember(served) { accountRows(account, PrivateValues(served?.text)) }
            var qr by remember { mutableStateOf(false) }
            LazyColumn(Modifier.fillMaxSize().testTag("scroll:$page")) {
                if (page == "pay") items(payCards(cards, "all"), key = { it.id }) { PayEntry(it, payRows(it, pay), actions) }
                item {
                    val say = LocalWalletSay.current
                    TransferCard(account.title, rows, actions, onQr = { qr = true }) {
                        val pdf = textPdf(account.title, rows).encodeToByteArray()
                        say(env.sharePdf("account.pdf", pdf) ?: actions.save("account.pdf", "application/pdf", pdf))
                    }
                }
                if (moreNote.isNotEmpty()) item { Note(moreNote, Modifier.padding(horizontal = 14.dp)) }
                items(more, key = { it.id }) { RecordEntry(it, actions) }
            }
            if (qr) FullScreenQr(epcPayload(account, PrivateValues(served?.text)), "SEPA transfer (EPC)", actions) { qr = false }
        }
    }
}

/** Records with masked tables, under a line that says what was read. */
@Composable
fun WalletRecordScroll(records: List<WalletRecord>, note: String, modifier: Modifier = Modifier) {
    Scroll(modifier) { actions ->
        LazyColumn(Modifier.fillMaxSize().testTag("scroll:records")) {
            item { Note(note, Modifier.padding(horizontal = 14.dp)) }
            items(records, key = { it.id }) { RecordEntry(it, actions) }
        }
    }
}

@Composable
private fun Head(title: String, tag: String) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Note(tag)
    }
}

@Composable
private fun ShareChips(id: String, title: String, rows: List<DetailRow>, actions: VCardActions, first: @Composable () -> Unit = {}) {
    val say = LocalWalletSay.current
    ChipRow(Modifier.padding(top = 6.dp)) {
        first()
        WalletChip("Share") { say(actions.share("$id.txt", "text/plain", copyAll(rows))) }
        WalletChip("PDF") { say(actions.save("$id.pdf", "application/pdf", textPdf(title, rows).encodeToByteArray())) }
    }
}

@Composable
private fun RecordEntry(record: WalletRecord, actions: VCardActions) {
    Hero {
        Head(record.title, record.tag)
        ShareChips(record.id, record.title, record.rows, actions)
        DetailsBar(record.id, record.rows, actions)
    }
}

@Composable
private fun PayEntry(card: WalletStore.Card, rows: List<DetailRow>, actions: VCardActions) {
    var full by remember(card.id) { mutableStateOf(false) }
    Hero {
        Head(card.brand, card.kind.uppercase())
        Box(Modifier.fillMaxWidth().aspectRatio(1.586f).clickable { full = true }) { WalletCardView(card = card, isExpanded = false, modifier = Modifier.fillMaxSize()) }
        ShareChips(card.id, card.brand, rows, actions) { WalletChip("Full screen") { full = true } }
        DetailsBar("pay_${card.id}", rows, actions)
    }
    if (full) Dialog(onDismissRequest = { full = false }) {
        actions.FullBrightness()
        Box(Modifier.fillMaxWidth().aspectRatio(1.586f).clickable { full = false }) { WalletCardView(card = card, isExpanded = true, modifier = Modifier.fillMaxSize()) }
    }
}
