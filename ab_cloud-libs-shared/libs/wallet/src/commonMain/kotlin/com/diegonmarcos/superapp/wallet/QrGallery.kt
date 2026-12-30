package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * The QR gallery over the business card. Reads the served personal dataset `personal/qrcodes` (#1562: tier 1, Cloud Account's encrypted
 * private route, last-known-good offline; NEVER an APK asset) through [WalletEnv.qrManifest]: a loading state until it is read, a plain
 * "not served yet" state when Cloud Account has not served it. Same single source of truth the linktree project uses.
 */
@Composable
fun QrGallery(env: WalletEnv, colors: WalletColors, onClose: () -> Unit) {
    val served by env.qrManifest()
    QrGalleryContent(env, colors, served, onClose)
}

@Composable
internal fun QrGalleryContent(env: WalletEnv, colors: WalletColors, served: Served?, onClose: () -> Unit) {
    var fullScreen by remember { mutableStateOf<Triple<String, String, QrPalette>?>(null) }
    env.BackHandler { if (fullScreen != null) fullScreen = null else onClose() }

    val manifest = remember(served) { served?.text?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() } }
    if (served == null || manifest == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text(
                if (served == null) "Loading QR codes…"
                else "QR codes are not served yet. They come from Cloud Account (personal data); open it once while signed in, then come back.",
                color = if (served == null) colors.text else colors.error, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 48.dp).clickable { onClose() },
            )
        }
        return
    }

    val page = manifest["page"] as? JsonObject ?: JsonObject(emptyMap())
    val specs = (manifest["qrcodes"] as? JsonArray).orEmpty().map { it.jsonObject }
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.card)) {
        val screenW = maxWidth
        val screenH = maxHeight
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 24.dp),
        ) {
            Text(page.text("title", "QR Codes"), color = colors.accent, fontSize = 24.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth())
            Text(page.text("subtitle"), color = colors.text, fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().alpha(0.75f).padding(top = 4.dp, bottom = 18.dp))
            specs.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { spec ->
                        Box(Modifier.weight(1f).padding(vertical = 4.dp)) {
                            QrCard(env, colors, spec, manifest, screenW) { payload, title, palette ->
                                fullScreen = Triple(payload, title, palette)
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            Text("Close", color = colors.text, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().alpha(0.7f).clickable { onClose() }.padding(top = 24.dp))
        }
        fullScreen?.let { (payload, title, palette) ->
            Column(
                Modifier.fillMaxSize().background(colors.scrim).clickable { fullScreen = null },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Text(title, color = palette.title, fontSize = 24.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 16.dp))
                if (payload.isNotBlank()) env.QrImage(payload, title, Modifier.size(min(screenW, screenH) * 0.85f), palette.ink)
            }
        }
    }
}

@Composable
private fun QrCard(
    env: WalletEnv, colors: WalletColors, spec: JsonObject, manifest: JsonObject, screenW: Dp,
    onOpen: (String, String, QrPalette) -> Unit,
) {
    val title = spec.text("title", spec.text("id"))
    val palette = qrPalette(spec.text("category", "web"))
    val payload = remember(spec) { qrPayload(spec, manifest) }
    Column(
        Modifier.fillMaxWidth().background(colors.tile).clickable { onOpen(payload, title, palette) }.padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = palette.title, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 6.dp))
        if (payload.isNotBlank()) env.QrImage(payload, title, Modifier.size(max(screenW / 2 - 60.dp, 140.dp)), palette.ink)
    }
}

/** What one declared code holds: a URL (its own, or a named link's) or the contact as a vCard. */
internal fun qrPayload(spec: JsonObject, manifest: JsonObject): String {
    val source = spec["source"] as? JsonObject ?: return spec.text("id")
    return when (source.text("type")) {
        "url" -> {
            val ref = source.text("ref")
            if (ref.isEmpty()) source.text("value")
            else ((manifest["links"] as? JsonObject)?.get(ref) as? JsonObject)?.text("value").orEmpty()
        }
        "vcard" -> {
            val contact = manifest["contact"] as? JsonObject ?: return ""
            renderVcard(contact, manifest["links"] as? JsonObject)
        }
        else -> ""
    }
}

private fun renderVcard(contact: JsonObject, links: JsonObject?): String {
    val lines = mutableListOf("BEGIN:VCARD", "VERSION:3.0")
    val family = contact.text("family")
    val given = contact.text("given")
    lines += "N:$family;$given;"
    lines += "FN:${contact.text("displayName", "$given $family")}"
    contact.text("email").takeIf { it.isNotEmpty() }?.let { lines += "EMAIL;TYPE=${contact.text("emailType", "personal").uppercase()}:$it" }
    contact.text("tel").takeIf { it.isNotEmpty() }?.let { lines += "TEL;TYPE=${contact.text("telType", "mobile").uppercase()}:$it" }
    (contact["address"] as? JsonObject)?.let { a ->
        lines += "ADR;TYPE=${a.text("type", "home").uppercase()}:;;${a.text("street")};${a.text("city")};" +
            "${a.text("region")};${a.text("postalCode")};${a.text("country")}"
    }
    (contact["urls"] as? JsonArray).orEmpty().map { it.jsonObject }.forEach { u ->
        val link = if ("ref" in u) links?.get(u.text("ref")) as? JsonObject ?: return@forEach else u
        lines += "URL;TYPE=${link.text("type")}:${link.text("value")}"
    }
    contact.text("birthday").takeIf { it.isNotEmpty() }?.let { lines += "BDAY:$it" }
    lines += "END:VCARD"
    return lines.joinToString("\r\n")
}

internal class QrPalette(val title: Color, val ink: QrInk)

private fun qrPalette(category: String): QrPalette {
    fun of(start: Long, end: Long) = QrPalette(Color(end), QrInk(listOf(Color(start), Color(end)), high = true, margin = 2))
    return when (category) {
        "vcard" -> of(0xFFF5D0FE, 0xFF86198F)
        "social" -> of(0xFFC7D2FE, 0xFF1E1B4B)
        else -> of(0xFFA78BFA, 0xFF34208C)
    }
}
