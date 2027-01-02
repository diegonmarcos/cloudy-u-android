package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.vcard.VCardActions
import com.diegonmarcos.superapp.vcard.rememberVCardActions
import kotlinx.coroutines.delay

private val bankingKinds = setOf("credit", "debit", "virtual_debit")

/** The pay cards: the banking records. */
internal fun payCards(cards: List<WalletStore.Card>): List<WalletStore.Card> =
    cards.filter { !it.isTicket && it.category.isEmpty() && it.kind in bankingKinds }

/** A card's bank: the tagline up to its first " · " (Revolut · Virtual). */
fun bankOf(card: WalletStore.Card): String = card.tagline.substringBefore(" · ")

fun bankCards(cards: List<WalletStore.Card>, bank: String): List<WalletStore.Card> = payCards(cards).filter { bankOf(it) == bank }

/** #2528 the Pay tab: the card stack (the Account Transfer card first), then the controls of the open card. */
@Composable
internal fun WalletPayTab(
    cards: List<WalletStore.Card>,
    mode: WalletMode,
    onModeChange: (WalletMode) -> Unit,
    onAddTap: () -> Unit,
    onOpenVcard: () -> Unit,
) {
    val env = LocalWalletEnv.current
    val served by env.qrManifest()
    val pay by env.payDetails()
    val account = remember(env) { WalletDecl.account(env.walletJson) }
    val rows = remember(served) { accountRows(account, PrivateValues(served?.text)) }
    val actions = rememberVCardActions()
    val say = LocalWalletSay.current
    var qr by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(revealed) {
        if (revealed) {
            delay(30_000)
            revealed = false
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Note("Tap a card to open it; details load from your account after unlock", Modifier.padding(horizontal = 14.dp))
        Box(Modifier.fillMaxWidth().height(440.dp)) {
            WalletDeck(cards = cards, mode = mode, onModeChange = onModeChange, onAddTap = onAddTap, onOpenVcard = onOpenVcard, showAddTile = true)
        }
        cards.firstOrNull { it.id == ((mode as? WalletMode.Selected)?.cardId ?: account.card) }?.let { card ->
            if (card.id == account.card) Hero {
                Text(account.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                ChipRow {
                    WalletChip("Copy IBAN") { say(actions.copy("IBAN", rows.first().value)) }
                    WalletChip("Copy all") { say(actions.copy("account", copyAll(rows))) }
                    WalletChip("QR (EPC)") { qr = true }
                    WalletChip("Share PDF") {
                        val pdf = textPdf(account.title, rows).encodeToByteArray()
                        say(env.sharePdf("account.pdf", pdf) ?: actions.save("account.pdf", "application/pdf", pdf))
                    }
                }
                DetailsBar("pay_${card.id}", rows, actions)
            } else Hero {
                Text("${card.brand} · ${card.account}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Note(if (revealed) PayDetails.line(card, pay) else "Card number · expiry · CVV (tap to reveal, 30 s) · limits · freeze · last 5 transactions")
                ChipRow {
                    WalletChip("Reveal") { revealed = true }
                    // these live in the issuer's app: the wallet holds no card credentials
                    listOf("Freeze", "Limits", "Transactions", "Open Revolut").forEach { label -> WalletChip(label) { env.openUrl("https://app.revolut.com/") } }
                }
            }
        }
    }
    if (qr) FullScreenQr(epcPayload(account, PrivateValues(served?.text)), "SEPA transfer (EPC)", actions) { qr = false }
}

/** The account's transfer card: the IBAN large, the other rows under it, and Copy IBAN / Copy all / QR / Share PDF. */
@Composable
fun TransferCard(title: String, rows: List<DetailRow>, actions: VCardActions, onQr: () -> Unit, onSharePdf: () -> Unit) {
    val say = LocalWalletSay.current
    Hero(brush = Brush.linearGradient(listOf(Color(0xFF0F766E), Color(0xFF064E3B)))) {
        Row(Modifier.fillMaxWidth()) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("INTERNATIONAL", color = Color.White, fontSize = 11.sp)
        }
        rows.forEachIndexed { i, row ->
            if (i == 0) {
                Text("${row.label} ${row.value}", color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 6.dp))
            } else {
                Note("${row.label}: ${row.value}", color = Color(0xFFD1FAE5))
            }
        }
        ChipRow(Modifier.padding(top = 6.dp)) {
            WalletChip("Copy IBAN") { say(actions.copy("IBAN", rows.first().value)) }
            WalletChip("Copy all") { say(actions.copy("account", copyAll(rows))) }
            WalletChip("QR (EPC)", onClick = onQr)
            WalletChip("Share PDF", onClick = onSharePdf)
        }
    }
}
