package org.fossify.phone.sim

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.themebg.ThemeColors
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreQuick
import com.diegonmarcos.superapp.uikit.KitStoreRow
import org.fossify.phone.nav.WhatsAppLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object SimQrSpec {
    const val TAG_CONTACT = "dialer_sim_qr_contact"
    const val TAG_WA = "dialer_sim_qr_wa"
    const val TAG_NUMBER_FIELD = "dialer_sim_qr_number"
    const val TAG_OPEN_WA = "dialer_sim_open_wa"
    const val WA_LINK_HOST = "https://wa.me/"

    /** The WhatsApp link of this SIM's own number: null without a number. The SIM's country supplies the prefix for a number typed without one. */
    fun whatsAppLink(c: SimCard, m: SimManual): String? =
        SimVCard.shareNumber(c, m)?.let { WhatsAppLink.build(WhatsAppLink.prefixFor(c.country), it, null) }

    const val NO_NUMBER = "n/a (needs the Phone numbers permission, or a carrier that stores the line number on the SIM; Android hides it otherwise. Type it below.)"
}

/**
 * #2102 THE SIM contact QR card, one component for the SIM pages and Home: a vCard 3.0 QR (scanning offers "Add contact"), Share / Copy vCard /
 * Save image, and a second QR for the SIM's own wa.me link with "Open my WhatsApp". [onNumber] stores the typed number when Android hides it.
 */
@Composable
fun SimQrCard(card: SimCard, manual: SimManual, c: ThemeColors, onNumber: (String) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val number = SimVCard.shareNumber(card, manual)
    val owner = SimVCard.ownerName(manual)
    val vcard = SimVCard.build(owner, number, SimFields.title(card))
    val wa = SimQrSpec.whatsAppLink(card, manual)
    var vBmp by remember(vcard) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var wBmp by remember(wa) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(vcard) { vBmp = vcard?.let { withContext(Dispatchers.Default) { SimQr.bitmap(it) } } }
    LaunchedEffect(wa) { wBmp = wa?.let { withContext(Dispatchers.Default) { SimQr.bitmap(it) } } }
    val label = SimFields.title(card).ifBlank { "SIM" }
    ConsoleCard("Share this SIM · $label", c, modifier, subtitle = "Contact QR (vCard 3.0): scan it to add this number as a contact") {
        ConsoleRow("Number", number ?: SimQrSpec.NO_NUMBER, c)
        ConsoleRow("Name", owner ?: "$label (no Line owner name typed)", c)
        if (number == null) {
            var typed by remember(SimFields.key(card)) { mutableStateOf("") }
            OutlinedTextField(
                typed, { typed = it }, Modifier.fillMaxWidth().testTag(SimQrSpec.TAG_NUMBER_FIELD), label = { KitStoreCaption("Number (if hidden)") },
                textStyle = TextStyle(fontSize = KitStoreRow.body, color = c.onIsland), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            )
            ActionRow { KitStoreQuick("Save number", KitStoreRow.BLUE_FILL, onClick = { if (SimVCard.number(typed).isNotEmpty()) onNumber(typed.trim()) }) }
            return@ConsoleCard
        }
        vBmp?.let { b ->
            Image(b.asImageBitmap(), "Contact QR for $label", Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White).padding(6.dp).testTag(SimQrSpec.TAG_CONTACT))
            ActionRow {
                KitStoreQuick("Share", KitStoreRow.BLUE_FILL, onClick = { SimQr.share(ctx, b, "contact_$label") })
                KitStoreQuick("Copy vCard", KitStoreRow.RULE, onClick = { vcard?.let { copyToClipboard(ctx, "vCard", it, false) } })
                KitStoreQuick("Save image", KitStoreRow.RULE, onClick = { SimQr.save(ctx, b, "contact_$label") })
            }
        }
        if (wa != null) {
            ConsoleHeading("WhatsApp", c)
            Row(horizontalArrangement = Arrangement.spacedBy(KitStoreRow.gap), verticalAlignment = Alignment.Top) {
                wBmp?.let { b ->
                    Image(b.asImageBitmap(), "WhatsApp QR for $label", Modifier.width(132.dp).aspectRatio(1f).background(Color.White).padding(4.dp).testTag(SimQrSpec.TAG_WA))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(KitStoreRow.tight)) {
                    ConsoleRow("Link", wa.removePrefix("https://"), c, onCopy = { copyToClipboard(ctx, "WhatsApp link", wa, false) })
                    ActionRow {
                        KitStoreQuick("Open my WhatsApp", KitStoreRow.UP, Modifier.testTag(SimQrSpec.TAG_OPEN_WA), onClick = {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(wa)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        })
                    }
                    ActionRow {
                        wBmp?.let { b -> KitStoreQuick("Share QR", KitStoreRow.RULE, onClick = { SimQr.share(ctx, b, "whatsapp_$label") }) }
                        KitStoreQuick("Copy link", KitStoreRow.RULE, onClick = { copyToClipboard(ctx, "WhatsApp link", wa, false) })
                        wBmp?.let { b -> KitStoreQuick("Save QR", KitStoreRow.RULE, onClick = { SimQr.save(ctx, b, "whatsapp_$label") }) }
                    }
                }
            }
        }
    }
}

/**
 * Every active SIM's QR card, loaded by itself (cards, typed fields, store): Home draws this. The same [SimQrCard] the SIM pages use.
 * Nothing is drawn without the Phone state permission (the SIM pages ask for it); a typed number is saved to the SIM's own field.
 */
@Composable
fun SimQrCards(c: ThemeColors, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val schema = org.fossify.phone.helpers.rememberFleetDataset(SimSchema.DATASET) { SimSchema.parse(it) }
    val store = remember(schema) { schema?.let { SimManualStore(ctx, it) } }
    var cards by remember { mutableStateOf<List<Pair<SimCard, SimManual>>>(emptyList()) }
    var rev by remember { mutableStateOf(0) }
    LaunchedEffect(store, rev) {
        cards = withContext(Dispatchers.IO) { SimReader(ctx).cards().filter { it.active }.map { it to (store?.load(SimFields.key(it)) ?: SimManual()) } }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(KitStoreRow.gap)) {
        cards.forEach { (card, m) ->
            SimQrCard(card, m, c, onNumber = { n -> store?.save(SimFields.key(card), "number", n); rev++ })
        }
    }
}
