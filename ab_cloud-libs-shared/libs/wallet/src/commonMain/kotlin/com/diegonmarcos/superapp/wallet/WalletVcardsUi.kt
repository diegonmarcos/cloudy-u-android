package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import com.diegonmarcos.superapp.vcard.VCard
import com.diegonmarcos.superapp.vcard.VCardActions
import com.diegonmarcos.superapp.vcard.fileStem
import com.diegonmarcos.superapp.vcard.rememberVCardActions
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.diegonmarcos.superapp.vcard.VCardView
import com.diegonmarcos.superapp.vcard.VCards
import com.diegonmarcos.superapp.vcard.ids
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The cards of libs:vcard in the order the tab shows them: Personal, Pro, EU Spain ID, Brasil ID. */
internal fun walletVcards(declaration: String, served: String?): List<VCard> =
    if (declaration.isBlank()) emptyList()
    else VCards.parse(declaration, served).sortedBy { it.id != "personal" } + VCards.ids(declaration, served)

/** The name the redesign gives a card above it. */
internal fun vcardHeading(card: VCard): String = when (card.id) {
    "personal" -> "Personal"
    "professional" -> "Pro"
    "id-es" -> "EU Spain ID"
    "id-br" -> "Brasil ID"
    else -> card.title
}

internal fun filterVcards(cards: List<VCard>, filter: String): List<VCard> = cards.filter {
    when (filter) {
        "personal" -> it.id == "personal"
        "pro" -> it.id == "professional"
        "ids" -> it.identity != null
        else -> true
    }
}

/**
 * #2528 the VCards tab: every card in one scroll (libs:vcard's own two-sided card, shared with Cloud Me), under each Download .vcf,
 * Share card, Full-screen QR and its fields; the stored VCard records (imported, business card) follow under All.
 */
@Composable
internal fun WalletVcardsTab(filter: String, records: List<WalletStore.Card>, onRecordTap: (WalletStore.Card) -> Unit) {
    val env = LocalWalletEnv.current
    val served by env.qrManifest()
    val cards = remember(served) { walletVcards(env.vcardsJson, served?.text) }
    val actions = rememberVCardActions()
    var full by remember { mutableStateOf<VCard?>(null) }
    // lazy: only the cards on screen exist (their codes, prints and rows), the memory budget of the emulator run
    LazyColumn(Modifier.fillMaxSize()) {
        item { Note("Every card in one scroll; Show details opens a table where each field copies on its own", Modifier.padding(horizontal = 14.dp)) }
        items(filterVcards(cards, filter), key = { it.id }) { card -> VcardEntry(card, served?.text, actions) { full = card } }
        if (filter == "all") items(records, key = { it.id }) { record ->
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp).height(180.dp).clickable { onRecordTap(record) }) {
                WalletCardView(card = record, isExpanded = false, modifier = Modifier.fillMaxSize())
            }
        }
    }
    full?.let { card -> FullScreenQr(card.vcf, vcardHeading(card), actions) { full = null } }
}

/** One VCard of the declaration: the card, Download .vcf, Share card, Full-screen QR and every field. [served] is the private dataset. */
@Composable
internal fun VcardEntry(card: VCard, served: String?, actions: VCardActions, opened: Boolean = false, onQr: () -> Unit) {
    val say = LocalWalletSay.current
    Hero {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(vcardHeading(card), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Note(if (card.identity != null) "ID" else "vCard")
        }
        val missing = if (card.identity == null) "Phone, address and birthday are" else "The phone is"
        VCardView(card, notice = if (served == null) "$missing not served yet (showing the mock): " + (WalletSync.why ?: "from your account") + "." else null, actions = actions) {
            ChipRow(Modifier.padding(top = 8.dp)) {
                WalletChip("Download .vcf") { say(actions.save(fileStem(card) + ".vcf", "text/vcard", card.vcf.encodeToByteArray())) }
                WalletChip("Share card") { say(actions.share(fileStem(card) + ".vcf", "text/vcard", card.vcf)) }
                WalletChip("Full-screen QR", onClick = onQr)
            }
            DetailsBar("vcard_${card.id}", vcardRows(card), actions, opened)
        }
    }
}

/** A code alone on white at full brightness; a tap closes it. */
@Composable
internal fun FullScreenQr(payload: String, label: String, actions: VCardActions, onClose: () -> Unit) {
    val env = LocalWalletEnv.current
    Dialog(onDismissRequest = onClose) {
        actions.FullBrightness()
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).clickable(onClick = onClose).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            env.QrImage(payload, label, Modifier.fillMaxWidth().aspectRatio(1f))
            Text(label, color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp))
            Text("Tap to close", color = Color.DarkGray, fontSize = 12.sp)
        }
    }
}

/**
 * #2489 one side of a stored VCard record on a plain image: the front names it, the back is the served contact's vCard code.
 */
@Composable
internal fun VcardFace(card: WalletStore.Card, back: Boolean, modifier: Modifier = Modifier) {
    val env = LocalWalletEnv.current
    val contact by env.contact()   // #1562 async: the served contact replaces the plain card once Cloud Account serves it
    Box(modifier.clip(RoundedCornerShape(16.dp))) {
        PlainImage("vcard", back = back, modifier = Modifier.fillMaxSize())
        if (back) {
            val payload = contact?.let(::vcardPayload).orEmpty()
            if (payload.isNotBlank()) {
                env.QrImage(payload, "vCard QR", Modifier.align(Alignment.Center).size(150.dp).background(Color.White).padding(4.dp))
            } else {
                Text("Contact not served yet", color = Color.White, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
            }
        } else {
            Column(Modifier.fillMaxSize().padding(20.dp)) {
                Text(contact?.displayName ?: card.brand, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(card.brand, color = Color(0xCCFFFFFF), fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                Text(contact?.fullCardTagline() ?: card.tagline, color = Color(0xCCFFFFFF), fontSize = 10.sp, lineHeight = 13.sp, maxLines = 6)
            }
        }
    }
}

private fun vcardPayload(q: QrcodesContact): String = buildString {
    append("BEGIN:VCARD\nVERSION:3.0\n")
    val parts = q.displayName.trim().split(Regex("\\s+"))
    if (parts.isNotEmpty()) append("N:${if (parts.size > 1) parts.drop(1).joinToString(" ") else ""};${parts.first()};\n")
    if (q.displayName.isNotBlank()) append("FN:${q.displayName}\n")
    if (q.email.isNotBlank())       append("EMAIL;TYPE=PERSONAL:${q.email}\n")
    if (q.tel.isNotBlank())         append("TEL;TYPE=MOBILE:${q.tel}\n")
    if (q.street.isNotBlank() || q.city.isNotBlank() || q.country.isNotBlank())
        append("ADR;TYPE=HOME:;;${q.street};${q.city};${q.region};;${q.country}\n")
    if (q.socials.isNotBlank())     append("URL;TYPE=Socials:${q.socials}\n")
    if (q.linktreeUrl.isNotBlank()) append("URL;TYPE=Linktree:${q.linktreeUrl}\n")
    if (q.telegramUrl.isNotBlank()) append("URL;TYPE=Telegram:${q.telegramUrl}\n")
    if (q.whatsappUrl.isNotBlank()) append("URL;TYPE=WhatsApp:${q.whatsappUrl}\n")
    if (q.landingUrl.isNotBlank())  append("URL;TYPE=Website:${q.landingUrl}\n")
    if (q.birthday.isNotBlank())    append("BDAY:${q.birthday}\n")
    append("END:VCARD")
}
