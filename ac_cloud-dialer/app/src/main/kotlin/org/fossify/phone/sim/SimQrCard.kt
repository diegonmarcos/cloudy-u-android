package org.fossify.phone.sim

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.diegonmarcos.superapp.perms.rememberRawPermAsk
import com.diegonmarcos.superapp.themebg.ThemeColors
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreQuick
import com.diegonmarcos.superapp.uikit.KitStoreRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.fossify.phone.nav.WhatsAppLink
import org.fossify.phone.ui.DialerRoundButton

object SimQrSpec {
    const val TAG_CONTACT = "dialer_sim_qr_contact"
    const val TAG_WA = "dialer_sim_qr_wa"
    const val TAG_PLACEHOLDER = "dialer_sim_qr_placeholder"
    const val TAG_NUMBER_FIELD = "dialer_sim_qr_number"
    const val TAG_ADD_NUMBER = "dialer_sim_qr_add_number"
    const val TAG_SAVE_NUMBER = "dialer_sim_qr_save_number"
    const val TAG_ALLOW = "dialer_sim_qr_allow"
    const val TAG_OPEN_WA = "dialer_sim_open_wa"
    const val WA_LINK_HOST = "https://wa.me/"
    /** The two grants that give the line number; asked right on the card and at first start. */
    val NUMBER_PERMS: Array<String> = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS)

    /** The WhatsApp link of this SIM's own number: null without a number. The SIM's country supplies the prefix for a number typed without one. */
    fun whatsAppLink(c: SimCard, m: SimManual): String? =
        SimVCard.shareNumber(c, m)?.let { WhatsAppLink.build(WhatsAppLink.prefixFor(c.country), it, null) }

    /** The card drawn while no SIM can be read yet (phone grants missing): placeholders, "Add number" and "Allow" chips. */
    val EMPTY = SimCard(-1, null, null, null, null, null, null, null, null, false, null, false, false, false, null, null)

    /** The name on the card: the Line owner field, else the SIM's display name, else its title. Never a "(no ... typed)" sentence. */
    fun displayName(c: SimCard, m: SimManual): String =
        SimVCard.ownerName(m) ?: c.displayName?.takeIf { it.isNotBlank() } ?: SimFields.title(c).ifBlank { "SIM" }
}

/** A QR slot: the image when there is one, else a framed placeholder with the QR glyph, so the QR is always on the card. */
@Composable
private fun QrSlot(bmp: android.graphics.Bitmap?, desc: String, tag: String, c: ThemeColors, modifier: Modifier) {
    if (bmp != null) Image(bmp.asImageBitmap(), desc, modifier.aspectRatio(1f).background(Color.White).padding(6.dp).testTag(tag))
    else Box(
        modifier.aspectRatio(1f).border(1.dp, c.islandBorder, RoundedCornerShape(10.dp)).testTag(SimQrSpec.TAG_PLACEHOLDER + ":" + tag),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Filled.QrCode, contentDescription = desc, tint = c.onIsland.copy(alpha = 0.35f)) }
}

/**
 * #2102 THE SIM contact QR card, one component for the SIM pages and Home. The contact QR (vCard 3.0, scanning offers "Add contact") and the
 * SIM's own wa.me QR are ALWAYS drawn (a framed placeholder until a number exists), with Share / Copy vCard / Save image and the WhatsApp actions
 * as round icon buttons. No number: one "Add number" chip opens a small inline editor ([onNumber] stores it per SIM); [onAllow] (when set) asks for the grants.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SimQrCard(card: SimCard, manual: SimManual, c: ThemeColors, onNumber: (String) -> Unit, modifier: Modifier = Modifier, onAllow: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val number = SimVCard.shareNumber(card, manual)
    val name = SimQrSpec.displayName(card, manual)
    val vcard = SimVCard.build(name, number, SimFields.title(card))
    val wa = SimQrSpec.whatsAppLink(card, manual)
    var vBmp by remember(vcard) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var wBmp by remember(wa) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(vcard) { vBmp = vcard?.let { withContext(Dispatchers.Default) { SimQr.bitmap(it) } } }
    LaunchedEffect(wa) { wBmp = wa?.let { withContext(Dispatchers.Default) { SimQr.bitmap(it) } } }
    val label = SimFields.title(card).ifBlank { "SIM" }
    var adding by rememberSaveable(SimFields.key(card)) { mutableStateOf(false) }
    ConsoleCard("Share this SIM \u00b7 $label", c, modifier, subtitle = "Contact QR (vCard 3.0): scan it to add this number as a contact") {
        ConsoleRow("Name", name, c)
        ConsoleRow("Number", number ?: "-", c)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KitStoreRow.gap), verticalAlignment = Alignment.Top) {
            QrSlot(vBmp, "Contact QR for $label", SimQrSpec.TAG_CONTACT, c, Modifier.weight(1f))
            QrSlot(wBmp, "WhatsApp QR for $label", SimQrSpec.TAG_WA, c, Modifier.weight(1f))
        }
        if (number == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(KitStoreRow.gap), verticalAlignment = Alignment.CenterVertically) {
                if (!adding) KitStoreQuick("Add number", KitStoreRow.BLUE_FILL, Modifier.testTag(SimQrSpec.TAG_ADD_NUMBER), onClick = { adding = true })
                if (onAllow != null) KitStoreQuick("Allow phone numbers", KitStoreRow.UP, Modifier.testTag(SimQrSpec.TAG_ALLOW), onClick = onAllow)
            }
            if (adding) {
                var typed by remember(SimFields.key(card)) { mutableStateOf("") }
                Row(horizontalArrangement = Arrangement.spacedBy(KitStoreRow.gap), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        typed, { typed = it }, Modifier.weight(1f).testTag(SimQrSpec.TAG_NUMBER_FIELD), placeholder = { KitStoreCaption("+94 77 123 4567") },
                        textStyle = TextStyle(fontSize = KitStoreRow.body, color = c.onIsland), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    )
                    KitStoreQuick("Save", KitStoreRow.BLUE_FILL, Modifier.testTag(SimQrSpec.TAG_SAVE_NUMBER), onClick = {
                        if (SimVCard.number(typed).isNotEmpty()) { onNumber(typed.trim()); adding = false }
                    })
                    KitStoreQuick("Cancel", KitStoreRow.RULE, onClick = { adding = false })
                }
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KitStoreRow.tight), verticalArrangement = Arrangement.spacedBy(KitStoreRow.tight)) {
            DialerRoundButton(Icons.Filled.Share, "Share", c, { vBmp?.let { SimQr.share(ctx, it, "contact_$label") } }, enabled = vBmp != null, primary = true)
            DialerRoundButton(Icons.Filled.ContentCopy, "Copy vCard", c, { vcard?.let { copyToClipboard(ctx, "vCard", it, false) } }, enabled = vcard != null)
            DialerRoundButton(Icons.Filled.Save, "Save image", c, { vBmp?.let { SimQr.save(ctx, it, "contact_$label") } }, enabled = vBmp != null)
            DialerRoundButton(Icons.Filled.Chat, "My WhatsApp", c, {
                wa?.let { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }, enabled = wa != null, tag = SimQrSpec.TAG_OPEN_WA)
            DialerRoundButton(Icons.Filled.Share, "Share QR", c, { wBmp?.let { SimQr.share(ctx, it, "whatsapp_$label") } }, enabled = wBmp != null)
            DialerRoundButton(Icons.Filled.Link, "Copy link", c, { wa?.let { copyToClipboard(ctx, "WhatsApp link", it, false) } }, enabled = wa != null)
            DialerRoundButton(Icons.Filled.Save, "Save QR", c, { wBmp?.let { SimQr.save(ctx, it, "whatsapp_$label") } }, enabled = wBmp != null)
        }
        if (wa != null) KitStoreCaption(wa.removePrefix("https://"), color = c.onIsland.copy(alpha = 0.6f))
    }
}

/**
 * Every active SIM's QR card, loaded by itself (cards, typed fields, store): Home draws this. The same [SimQrCard] the SIM pages use. Without the
 * phone grants it ASKS right here (once on first composition, again from the card's chip) and meanwhile draws one card with the placeholder QRs, so the
 * QR is never missing; a typed number is saved to the SIM's own field and the QR renders at once.
 */
@Composable
fun SimQrCards(c: ThemeColors, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val schema = org.fossify.phone.helpers.rememberFleetDataset(SimSchema.DATASET) { SimSchema.parse(it) }
    val store = remember(schema) { schema?.let { SimManualStore(ctx, it) } }
    var cards by remember { mutableStateOf<List<Pair<SimCard, SimManual>>>(emptyList()) }
    var rev by remember { mutableStateOf(0) }
    val ask = rememberRawPermAsk { rev++ }
    var asked by rememberSaveable { mutableStateOf(false) }
    val missing = remember(rev) { SimQrSpec.NUMBER_PERMS.filter { ctx.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }.toTypedArray() }
    LaunchedEffect(Unit) { if (!asked && missing.isNotEmpty()) { asked = true; ask(missing) } }
    LaunchedEffect(store, rev) {
        cards = withContext(Dispatchers.IO) { SimReader(ctx).cards().filter { it.active }.map { it to (store?.load(SimFields.key(it)) ?: SimManual()) } }
    }
    val allow: (() -> Unit)? = if (missing.isEmpty()) null else ({ ask(missing) })
    Column(modifier, verticalArrangement = Arrangement.spacedBy(KitStoreRow.gap)) {
        if (cards.isEmpty()) SimQrCard(SimQrSpec.EMPTY, SimManual(), c, onNumber = {}, onAllow = allow)
        cards.forEach { (card, m) ->
            SimQrCard(card, m, c, onNumber = { n -> store?.save(SimFields.key(card), "number", n); rev++ }, onAllow = allow)
        }
    }
}
