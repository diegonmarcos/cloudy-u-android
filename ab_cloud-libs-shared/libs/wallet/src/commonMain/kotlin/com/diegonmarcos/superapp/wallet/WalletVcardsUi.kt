package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * #2489 one side of a VCard on a plain image: the front names it, the back is its QR code — the Lnktree page for a declared
 * Connect VCard (tap opens it), the served contact's vCard for the business and imported ones.
 */
@Composable
internal fun VcardFace(card: WalletStore.Card, back: Boolean, modifier: Modifier = Modifier) {
    val env = LocalWalletEnv.current
    val contact by env.contact()   // #1562 async: the served contact replaces the plain card once Cloud Account serves it
    val own = card.kind != "vcard_link"
    Box(modifier.clip(RoundedCornerShape(16.dp))) {
        PlainImage("vcard", back = back, modifier = Modifier.fillMaxSize())
        if (back) {
            val payload = if (own) contact?.let(::vcardPayload).orEmpty() else card.barcode
            val open = if (own) Modifier else Modifier.clickable { env.openUrl(card.barcode) }
            if (payload.isNotBlank()) {
                env.QrImage(payload, "vCard QR", Modifier.align(Alignment.Center).size(150.dp).then(open).background(Color.White).padding(4.dp))
            } else {
                Text("Contact not served yet", color = Color.White, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
            }
        } else {
            Column(Modifier.fillMaxSize().padding(20.dp)) {
                Text(contact?.displayName?.takeIf { own } ?: card.brand, color = Color.White, fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold)
                Text(if (own) card.brand else "Lnktree · Connect", color = Color(0xCCFFFFFF), fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                Text(contact?.fullCardTagline()?.takeIf { own } ?: card.tagline, color = Color(0xCCFFFFFF), fontSize = 10.sp,
                    lineHeight = 13.sp, maxLines = 6)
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
