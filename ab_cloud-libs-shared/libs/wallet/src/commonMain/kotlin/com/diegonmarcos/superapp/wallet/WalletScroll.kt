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
import com.diegonmarcos.superapp.vcard.VCard
import com.diegonmarcos.superapp.vcard.VCardActions
import com.diegonmarcos.superapp.vcard.rememberVCardActions

// #2529 the Wallet's cards as one scroll, for the apps that show them outside the Wallet (Cloud Me's Scroll pages): the same
// renderers as the tabs, never a copy. Every details table is masked.

/** A record with no face of its own: a name, a kind and its fields. */
data class WalletRecord(val id: String, val title: String, val tag: String, val rows: List<DetailRow>)

/** A pay card's table: what the wallet declares, and the served number and expiry. */
fun payRows(card: WalletStore.Card, served: Map<String, PayDetails.Private>?, holder: String = ""): List<DetailRow> {
    val own = served?.get(card.id)
    val bank = bankOf(card)
    return listOf(
        DetailRow("Label", "${card.brand} · ${card.tagline}"),
        DetailRow("Bank", bank),
        DetailRow("Kind", card.kind),
        DetailRow("Form", card.tagline.substringAfter(" · ", "")),
        DetailRow("Network", card.network),
        DetailRow("Holder", holder.ifBlank { NOT_LOADED }),
        DetailRow("Number", own?.let { "··${it.last4}" } ?: NOT_LOADED),
        DetailRow("Expiry", own?.expiry ?: NOT_LOADED),
        // the wallet holds no card credentials: the CVV is read in the issuer's app
        DetailRow("CVV", "in the $bank app, never stored here"),
        DetailRow("Account", card.account),
        DetailRow("Use", card.brand.substringAfterLast("-", "")),
        DetailRow("Status", PayDetails.line(card, served)),
        DetailRow("Card ID", card.id),
    )
}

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

/** An event record's table: every field it holds. */
fun eventRows(card: WalletStore.Card): List<DetailRow> {
    fun at(millis: Long) = if (millis > 0) "${WalletDates.long(millis)} ${WalletDates.time(millis)}" else ""
    return listOf(
        DetailRow("Label", card.brand),
        DetailRow("Kind", card.kind),
        DetailRow("Details", card.tagline),
        DetailRow(if (card.isBooking) "Check-in" else "Date", at(card.eventAt)),
        DetailRow("Check-out", at(card.checkOutAt)),
        DetailRow("Nights", if (card.nights > 0) card.nights.toString() else ""),
        DetailRow("Location", card.eventLocation),
        DetailRow("Number", card.number),
        DetailRow("Barcode", card.barcode),
    ).filter { it.value.isNotBlank() }
}

/**
 * [page] is all (documents, VCards, events), ids (documents), both filtered by country; vcards (the VCards tab); tickets, bookings,
 * passes or cal (the Events tab's pages); card:<vcard id> (that card alone, its fields open); pay (the cards, then [more]),
 * bank:<name> (that bank's cards) or transfers (the Account Transfer card with its every row).
 */
@Composable
fun WalletScrollPage(env: WalletEnv, page: String, modifier: Modifier = Modifier, more: List<WalletRecord> = emptyList(), moreNote: String = "") {
    CompositionLocalProvider(LocalWalletEnv provides env) {
        Scroll(modifier) { actions ->
            val cards = remember(env) { WalletStore.parseWalletJsonText(env.walletJson) }
            when {
                page == "all" -> { AllScroll(cards, actions); return@Scroll }
                page == "ids" -> {
                    var country by rememberSaveable { mutableStateOf("all") }
                    CountryChips(country) { country = it }
                    WalletIdsTab(country, null, cards) {}
                    return@Scroll
                }
                page == "vcards" -> {
                    WalletVcardsTab("all", vcardCards(WalletStore.curated(env.walletJson, cards), CountryFilter.All)) {}
                    return@Scroll
                }
                page == "cal" -> { CalendarPage(cards); return@Scroll }
                page.startsWith("card:") -> { ProfilePage(page.removePrefix("card:"), actions); return@Scroll }
                page in listOf("tickets", "bookings", "passes") -> {
                    val events = eventCards(cards, page)
                    LazyColumn(Modifier.fillMaxSize().testTag("scroll:$page")) {
                        if (events.isEmpty()) item { Note("No $page yet.", Modifier.padding(horizontal = 14.dp)) }
                        items(events, key = { it.id }) { EventEntry(it, actions) }
                    }
                    return@Scroll
                }
            }
            val bank = if (page.startsWith("bank:")) page.removePrefix("bank:") else null
            val served by env.qrManifest()
            val pay by env.payDetails()
            val account = remember(env) { WalletDecl.account(env.walletJson) }
            val rows = remember(served) { accountRows(account, PrivateValues(served?.text)) }
            var qr by remember { mutableStateOf(false) }
            LazyColumn(Modifier.fillMaxSize().testTag("scroll:$page")) {
                val shown = if (bank != null) bankCards(cards, bank) else if (page == "pay") payCards(cards) else emptyList()
                val holder = remember(env) { Specimens.parse(env.walletJson).holder.let { "${it.given} ${it.surnames}" } }
                items(shown, key = { it.id }) { CardEntry(it, it.kind.uppercase(), "pay_${it.id}", payRows(it, pay, holder), actions, opened = true) }   // a pay card shows every field
                // #2537 the card pages are only cards: the Account Transfer card lives on its own Transfers page
                if (page == "transfers") item {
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
private fun CountryChips(country: String, onPick: (String) -> Unit) {
    ChipRow(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
        listOf("all", "eu", "es", "de", "br").forEach { WalletChip(if (it == "all") "All" else it.uppercase(), active = it == country) { onPick(it) } }
    }
}

@Composable
private fun AllScroll(cards: List<WalletStore.Card>, actions: VCardActions) {
    val env = LocalWalletEnv.current
    val served by env.qrManifest()
    val documents = remember(env) { WalletDecl.documents(env.walletJson) }
    val holder = remember(env) { Specimens.parse(env.walletJson).holder }
    val values = remember(served) { PrivateValues(served?.text) }
    val vcards = remember(served) { walletVcards(env.vcardsJson, served?.text) }
    val events = remember(cards) { eventCards(cards) }
    var country by rememberSaveable { mutableStateOf("all") }
    var full by remember { mutableStateOf<VCard?>(null) }
    LazyColumn(Modifier.fillMaxSize().testTag("scroll:all")) {
        item { CountryChips(country) { country = it } }
        item { GroupTitle("Documents") }
        items(filterDocuments(documents, country, emptySet()), key = { it.id }) { DocumentEntry(it, documentRows(it, cards, holder, values), actions) }
        if (country == "all") items(undeclaredRecords(cards, documents), key = { it.id }) { CardEntry(it, it.kind.uppercase(), "record_${it.id}", eventRows(it), actions) }
        item { GroupTitle("VCards") }
        items(vcards, key = { "vcard_" + it.id }) { VcardEntry(it, served?.text, actions) { full = it } }
        item { GroupTitle("Events") }
        items(events, key = { it.id }) { EventEntry(it, actions) }
    }
    full?.let { card -> FullScreenQr(card.vcf, vcardHeading(card), actions) { full = null } }
}

@Composable
private fun ProfilePage(id: String, actions: VCardActions) {
    val env = LocalWalletEnv.current
    val served by env.qrManifest()
    val card = remember(served) { walletVcards(env.vcardsJson, served?.text).firstOrNull { it.id == id } }
    var full by remember { mutableStateOf<VCard?>(null) }
    LazyColumn(Modifier.fillMaxSize().testTag("scroll:card:$id")) {
        card?.let { item { VcardEntry(it, served?.text, actions, opened = true) { full = it } } }
    }
    full?.let { FullScreenQr(it.vcf, vcardHeading(it), actions) { full = null } }
}

@Composable
private fun CalendarPage(cards: List<WalletStore.Card>) {
    val env = LocalWalletEnv.current
    val tickets = remember(cards) { eventCards(cards, "tickets") }
    val bookings = remember(cards) { eventCards(cards, "bookings") }
    var archive by rememberSaveable { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf("") }
    val open = (tickets + bookings).firstOrNull { it.id == openId }
    if (open == null) {
        val past = tickets.count { it.isPast } + bookings.count { it.isPast }
        WalletCalendarView(
            tickets, bookings, archive, upcomingCount = tickets.size + bookings.size - past, archiveCount = past,
            onToggleArchive = { archive = !archive }, onTicketTap = { openId = it.id }, onBookingTap = { openId = it.id },
        )
    } else {
        env.BackHandler { openId = "" }
        if (open.isBooking) WalletBookingPage(open) { openId = "" } else WalletTicketPage(open) { openId = "" }
    }
}

@Composable
private fun EventEntry(card: WalletStore.Card, actions: VCardActions) {
    CardEntry(card, card.kind.uppercase() + if (card.isPast) " · PAST" else "", "event_${card.id}", eventRows(card), actions)
}

/** A wallet record with its face: Full screen, Share, PDF and the details table. */
@Composable
private fun CardEntry(card: WalletStore.Card, tag: String, details: String, rows: List<DetailRow>, actions: VCardActions, opened: Boolean = false) {
    var full by remember(card.id) { mutableStateOf(false) }
    Hero {
        Head(card.brand, tag)
        Box(Modifier.fillMaxWidth().aspectRatio(1.586f).clickable { full = true }) { WalletCardView(card = card, isExpanded = false, modifier = Modifier.fillMaxSize()) }
        ShareChips(card.id, card.brand, rows, actions) { WalletChip("Full screen") { full = true } }
        DetailsBar(details, rows, actions, opened)
    }
    if (full) Dialog(onDismissRequest = { full = false }) {
        actions.FullBrightness()
        Box(Modifier.fillMaxWidth().aspectRatio(1.586f).clickable { full = false }) { WalletCardView(card = card, isExpanded = true, modifier = Modifier.fillMaxSize()) }
    }
}
