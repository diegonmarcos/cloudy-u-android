package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.uiicons.UiIcons
import com.diegonmarcos.superapp.vcard.rememberVCardActions

/** The icons beside a tab's My page, each a page of its own. */
enum class WalletSide(val label: String, val icon: String) {
    Search("Search", "search"),
    Scan("Scan", "camera"),
    Add("Add", "add_circle"),
    Archive("Archive", "archive"),
    Share("Share", "share"),
}

internal fun walletSides(tab: WalletTab): List<WalletSide> = when (tab) {
    WalletTab.IDs -> listOf(WalletSide.Search, WalletSide.Scan, WalletSide.Share)
    WalletTab.Pay -> listOf(WalletSide.Search, WalletSide.Add, WalletSide.Share)
    WalletTab.Wallet -> listOf(WalletSide.Search, WalletSide.Scan)
    WalletTab.Tickets -> listOf(WalletSide.Search, WalletSide.Add, WalletSide.Archive)
    WalletTab.Vcards -> listOf(WalletSide.Share, WalletSide.Scan)
    WalletTab.Home, WalletTab.Config -> emptyList()
}

/** The red "My <Tab>" favourites chip, then the tab's icons. */
@Composable
internal fun WalletMyRow(tab: WalletTab, side: WalletSide?, onSide: (WalletSide?) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        WalletChip("★ My ${tab.label}", active = side == null) { onSide(null) }
        Spacer(Modifier.weight(1f))
        walletSides(tab).forEach {
            Icon(
                UiIcons.vector(it.icon), contentDescription = it.label, tint = Color.White,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (side == it) Accent else Surface).clickable { onSide(it) }.padding(6.dp).size(18.dp).testTag("side:${it.name}"),
            )
        }
    }
}

@Composable
internal fun WalletSidePage(
    side: WalletSide,
    tab: WalletTab,
    cards: List<WalletStore.Card>,
    onOpen: (WalletStore.Card) -> Unit,
    onDocument: (DocDecl) -> Unit,
    onAdd: () -> Unit,
) {
    when (side) {
        WalletSide.Search -> SearchPage(cards, onOpen, onDocument)
        WalletSide.Scan -> Column(Modifier.fillMaxSize()) {
            Hero { Text("Camera: scan a QR, barcode, document or ticket to add it", color = Color.White, fontSize = 13.sp) }
            ChipRow(Modifier.padding(horizontal = 14.dp)) { WalletChip("Scan or import", onClick = onAdd) }
        }
        WalletSide.Add -> ChipRow(Modifier.fillMaxSize().padding(14.dp)) {
            listOf("Card", "Pass", "Ticket", "Document").forEach { WalletChip("+ $it", onClick = onAdd) }
        }
        WalletSide.Archive -> CardList(cards.filter { it.isPastTicket || it.isPastBooking }, "Past tickets and stays", onOpen)
        WalletSide.Share -> SharePage(tab)
    }
}

@Composable
private fun CardList(cards: List<WalletStore.Card>, title: String, onOpen: (WalletStore.Card) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item { Note("$title (${cards.size})", Modifier.padding(horizontal = 14.dp)) }
        items(cards, key = { it.id }) { card -> Hit(card.brand, card.tagline) { onOpen(card) } }
    }
}

@Composable
private fun Hit(title: String, line: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Note(line)
    }
}

@Composable
private fun SearchPage(cards: List<WalletStore.Card>, onOpen: (WalletStore.Card) -> Unit, onDocument: (DocDecl) -> Unit) {
    val env = LocalWalletEnv.current
    val documents = remember(env) { WalletDecl.documents(env.walletJson) }
    var query by remember { mutableStateOf("") }
    fun hit(vararg text: String) = text.any { it.contains(query.trim(), ignoreCase = true) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Surface).padding(12.dp)) {
            if (query.isEmpty()) Note("Search cards, documents, passes")
            BasicTextField(query, { query = it }, textStyle = TextStyle(color = Color.White, fontSize = 14.sp), cursorBrush = SolidColor(Accent), singleLine = true, modifier = Modifier.fillMaxWidth().testTag("search"))
        }
        if (query.isNotBlank()) LazyColumn(Modifier.fillMaxSize()) {
            items(documents.filter { hit(it.title, it.country, it.type) }, key = { it.id }) { Hit(it.title, "Document · ${it.country.uppercase()}") { onDocument(it) } }
            items(cards.filter { hit(it.brand, it.tagline, it.eventLocation) }, key = { "card_${it.id}" }) { Hit(it.brand, it.tagline) { onOpen(it) } }
        }
    }
}

/** Share as text, .vcf, PDF or QR, with the fields chosen. */
@Composable
private fun SharePage(tab: WalletTab) {
    val env = LocalWalletEnv.current
    val served by env.qrManifest()
    val values = remember(served) { PrivateValues(served?.text) }
    val entries: List<Pair<String, List<DetailRow>>> = remember(tab, served) {
        when (tab) {
            WalletTab.Vcards -> walletVcards(env.vcardsJson, served?.text).map { vcardHeading(it) to vcardRows(it) }
            WalletTab.IDs -> {
                val holder = Specimens.parse(env.walletJson).holder
                val cards = WalletStore.parseWalletJsonText(env.walletJson)
                WalletDecl.documents(env.walletJson).map { it.title to documentRows(it, cards, holder, values) }
            }
            else -> WalletDecl.account(env.walletJson).let { listOf(it.title to accountRows(it, values)) }
        }
    }
    val actions = rememberVCardActions()
    val say = LocalWalletSay.current
    var open by remember(tab) { mutableStateOf("") }
    var left by remember(tab) { mutableStateOf(setOf<String>()) }   // the fields switched off
    var qr by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize()) {
        item { Note("Share as QR, .vcf, PDF or text; choose fields", Modifier.padding(horizontal = 14.dp)) }
        items(entries, key = { it.first }) { (title, rows) ->
            Hit(title, "${rows.size} fields") { open = if (open == title) "" else title; left = emptySet() }
            if (open != title) return@items
            val chosen = rows.filter { it.label !in left }
            Column(Modifier.padding(horizontal = 14.dp)) {
                ChipRow { rows.forEach { row -> WalletChip(row.label, active = row.label !in left) { left = if (row.label in left) left - row.label else left + row.label } } }
                ChipRow(Modifier.padding(top = 8.dp)) {
                    WalletChip("Share text") { say(actions.share("$title.txt", "text/plain", copyAll(chosen))) }
                    WalletChip("PDF") { say(actions.save("$title.pdf", "application/pdf", textPdf(title, chosen).encodeToByteArray())) }
                    WalletChip("QR") { qr = copyAll(chosen) }
                }
            }
        }
    }
    qr?.let { FullScreenQr(it, open, actions) { qr = null } }
}
