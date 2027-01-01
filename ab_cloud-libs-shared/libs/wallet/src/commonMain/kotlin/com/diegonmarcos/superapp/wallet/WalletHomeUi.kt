package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.vcard.fileStem
import com.diegonmarcos.superapp.vcard.rememberVCardActions

/** #2528 the Wallet tab: VCard Pro, then Next up, Default card, Quick IDs, Expiring soon and Sync. */
@Composable
internal fun WalletHomeTab(cards: List<WalletStore.Card>, onOpen: (WalletStore.Card) -> Unit, onQuick: (QuickId) -> Unit) {
    val env = LocalWalletEnv.current
    val served by env.qrManifest()
    val pay by env.payDetails()
    val home = remember(env) { WalletDecl.home(env.walletJson) }
    val documents = remember(env) { WalletDecl.documents(env.walletJson) }
    val values = remember(served) { PrivateValues(served?.text) }
    val pro = remember(served) { walletVcards(env.vcardsJson, served?.text).firstOrNull { it.id == home.vcard } }
    val actions = rememberVCardActions()
    val say = LocalWalletSay.current
    var full by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 10.dp)) {
        if (pro != null) Hero(brush = Brush.linearGradient(listOf(Color(0xFF4F46E5), Color(0xFF7C3AED)))) {
            Row {
                Column(Modifier.weight(1f)) {
                    Text("VCARD PRO · shown automatically", color = Color.White, fontSize = 10.sp, fontStyle = FontStyle.Italic)
                    Text(pro.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    pro.titles.forEach { Text(it, color = Color.White, fontSize = 11.sp) }
                    val line = pro.entries.filter { it.label in listOf("EMAIL", "ADDRESS", "LINKEDIN", "LINKTREE") }.joinToString(" · ") { it.shown }
                    Text(line, color = Color.White, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
                }
                Box(Modifier.padding(start = 10.dp).size(84.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).clickable { full = true }) {
                    env.QrImage(pro.vcf, "vCard QR", Modifier.fillMaxSize())
                }
            }
            ChipRow(Modifier.padding(top = 8.dp)) {
                WalletChip("Share") { say(actions.share(fileStem(pro) + ".vcf", "text/vcard", pro.vcf)) }
                WalletChip("Full-screen QR") { full = true }
                WalletChip("Download .vcf") { say(actions.save(fileStem(pro) + ".vcf", "text/vcard", pro.vcf.encodeToByteArray())) }
            }
        }
        cards.filter { it.isTicket && !it.isPastTicket }.minByOrNull { it.eventAt }?.let { next ->
            Hero {
                Note("Next up")
                Text("${next.brand} ${next.tagline}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Note("${WalletDates.weekday(next.eventAt)} · ${WalletDates.time(next.eventAt)}")
                ChipRow {
                    WalletChip(if (next.kind == "flight") "Show boarding pass" else "Show ticket") { onOpen(next) }
                    WalletChip("Add to calendar") {
                        val day = WalletDates.day(next.eventAt)
                        val start = icsStamp(day.year, day.month.ordinal + 1, day.day, WalletDates.time(next.eventAt))
                        say(actions.save(next.id + ".ics", "text/calendar", ics(next.id, "${next.brand} ${next.tagline}", next.eventLocation, start).encodeToByteArray()))
                    }
                }
            }
        }
        cards.firstOrNull { it.id == home.defaultCard }?.let { card ->
            Hero(Modifier.clickable { onOpen(card) }) {
                Note("Default card")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${card.tagline.substringBefore(' ')} · ${card.brand}  ", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    val ready = card.status != "private" || pay?.containsKey(card.id) == true
                    Text(if (ready) "● ready" else "● details not served", color = if (ready) Ok else Warn, fontSize = 12.sp)
                }
            }
        }
        Hero {
            Note("Quick IDs")
            ChipRow { home.quickIds.forEach { quick -> WalletChip(quick.label) { onQuick(quick) } } }
        }
        Hero {
            Note("Expiring soon")
            val today = WalletDates.day(WalletDates.now())
            val soon = expiring(documents, values, Triple(today.year, today.month.ordinal + 1, today.day))
            soon.forEach { (doc, months) ->
                Text(if (months < 0) "● ${doc.title} · expired" else "● ${doc.title} · in $months months", color = Warn, fontSize = 12.sp)
            }
            if (documents.none { d -> d.from["expiry"]?.let { values[it] }?.isNotBlank() == true }) Note("Expiry dates load from your private data")
            else Text(if (soon.isEmpty()) "● everything valid" else "● everything else valid", color = Ok, fontSize = 12.sp)
        }
        Hero {
            Note("Sync")
            Text(if (values.loaded) "● private data loaded" else "● private data not loaded", color = if (values.loaded) Ok else Warn, fontSize = 12.sp)
            val missing = listOf("phone" to "contact.tel", "address" to "contact.address.street", "birthday" to "contact.birthday").filter { values[it.second].isBlank() }
            if (missing.isNotEmpty()) Text("● ${missing.joinToString(", ") { it.first }} not loaded", color = Warn, fontSize = 12.sp)
        }
    }
    if (full && pro != null) FullScreenQr(pro.vcf, "VCard Pro", actions) { full = false }
}
