package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.diegonmarcos.superapp.vcard.VCardActions
import com.diegonmarcos.superapp.vcard.rememberVCardActions

private val docTypes = listOf("ID", "Licences", "Health", "Civil", "Tax")

/**
 * #2528 the IDs tab: official documents only, each a public sample of its type (portrait blurred, tagged SAMPLE DOC) with its private
 * fields in the table. [country] is the filter strip's; [focus] a document to show first.
 */
@Composable
internal fun WalletIdsTab(country: String, focus: String?, cards: List<WalletStore.Card>, onRecordTap: (WalletStore.Card) -> Unit) {
    val env = LocalWalletEnv.current
    val served by env.qrManifest()
    val documents = remember(env) { WalletDecl.documents(env.walletJson) }
    val holder = remember(env) { Specimens.parse(env.walletJson).holder }
    val values = remember(served) { PrivateValues(served?.text) }
    val actions = rememberVCardActions()
    var types by rememberSaveable { mutableStateOf("") }
    val chosen = types.split(',').filter { it.isNotEmpty() }.toSet()
    val shown = remember(country, types) { filterDocuments(documents, country, chosen) }
    val others = remember(cards, country) { if (country == "all") undeclaredRecords(cards, documents) else emptyList() }
    val list = rememberLazyListState()
    LaunchedEffect(focus) {
        val at = shown.indexOfFirst { it.id == focus }
        if (at >= 0) list.scrollToItem(at + 1)
    }
    LazyColumn(Modifier.fillMaxSize(), state = list) {
        item {
            Column(Modifier.padding(horizontal = 14.dp)) {
                Note("Each document shows a sample image of that document type, marked SAMPLE DOC, with your data in the Show details table; front / back tap to flip.")
                ChipRow(Modifier.padding(vertical = 4.dp)) {
                    docTypes.forEach { type ->
                        WalletChip(type, active = type in chosen) { types = (if (type in chosen) chosen - type else chosen + type).joinToString(",") }
                    }
                }
            }
        }
        items(shown, key = { it.id }) { doc -> DocumentEntry(doc, documentRows(doc, cards, holder, values), actions) }
        items(others, key = { it.id }) { record ->
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp).height(180.dp).clickable { onRecordTap(record) }) {
                WalletCardView(card = record, isExpanded = false, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
fun DocumentEntry(doc: DocDecl, rows: List<DetailRow>, actions: VCardActions, load: suspend (String) -> ImageBitmap? = walletImages()) {
    val say = LocalWalletSay.current
    var back by rememberSaveable(doc.id) { mutableStateOf(false) }
    var full by remember(doc.id) { mutableStateOf(false) }
    Hero {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(doc.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Note(doc.country.uppercase())
        }
        SampleFace(doc, back, Modifier.fillMaxWidth().clickable { back = !back }, load)
        Note(doc.scan)
        ChipRow {
            WalletChip("Front", active = !back) { back = false }
            WalletChip("Back", active = back) { back = true }
            WalletChip("Full screen") { full = true }
            WalletChip("Share") { say(actions.share(doc.id + ".txt", "text/plain", copyAll(rows))) }
            WalletChip("PDF") { say(actions.save(doc.id + ".pdf", "application/pdf", textPdf(doc.title, rows).encodeToByteArray())) }
        }
        DetailsBar("doc_${doc.id}", rows, actions)
    }
    if (full) Dialog(onDismissRequest = { full = false }) {
        actions.FullBrightness()
        Box(Modifier.fillMaxWidth().clickable { full = false }) { SampleFace(doc, back, Modifier.fillMaxWidth(), load) }
    }
}

/** The wallet's own image source; a host without a [WalletEnv] passes its own. */
@Composable
fun walletImages(): suspend (String) -> ImageBitmap? {
    val env = LocalWalletEnv.current
    return { env.image(it, 1000) }
}

/** One side of a document's sample: the public specimen with its portrait blurred, or a drawn one; always tagged. */
@Composable
fun SampleFace(doc: DocDecl, back: Boolean, modifier: Modifier, load: suspend (String) -> ImageBitmap? = walletImages()) {
    Box(modifier.clip(RoundedCornerShape(8.dp))) {
        val drawn = doc.drawn
        val name = if (back) doc.back else doc.front
        when {
            drawn != null -> Drawn(drawn, back)
            name.isNotEmpty() -> Specimen(name, if (back) emptyList() else doc.blur, load)
            else -> Box(Modifier.fillMaxWidth().aspectRatio(1.586f).background(Surface), contentAlignment = Alignment.Center) { Note("No public specimen of this side") }
        }
        Text(
            "SAMPLE DOC", color = Color.White, fontSize = 7.sp, lineHeight = 9.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x88000000)).padding(horizontal = 4.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun Specimen(name: String, blur: List<Int>, load: suspend (String) -> ImageBitmap?) {
    val bitmap by produceState<ImageBitmap?>(null, name) { value = load(name) }
    val image = bitmap ?: return Box(Modifier.fillMaxWidth().aspectRatio(1.586f).background(Surface))
    // the portrait as a handful of pixels, scaled back up: it works on every Android version and the web
    val soft = remember(image, blur) {
        if (blur.size != 4) null else {
            val small = ImageBitmap(8, 10)
            androidx.compose.ui.graphics.Canvas(small).drawImageRect(
                image, IntOffset(image.width * blur[0] / 100, image.height * blur[1] / 100),
                IntSize(image.width * blur[2] / 100, image.height * blur[3] / 100), IntOffset.Zero, IntSize(8, 10),
                Paint().apply { filterQuality = FilterQuality.Low },
            )
            small
        }
    }
    Canvas(Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height)) {
        val full = IntSize(size.width.toInt(), size.height.toInt())
        drawImage(image, dstSize = full, filterQuality = FilterQuality.Medium)
        if (soft != null) drawImage(
            soft, dstOffset = IntOffset(full.width * blur[0] / 100, full.height * blur[1] / 100),
            dstSize = IntSize(full.width * blur[2] / 100, full.height * blur[3] / 100), filterQuality = FilterQuality.Low,
        )
    }
}

@Composable
private fun Drawn(doc: DrawnDoc, back: Boolean) {
    val colors = doc.colors.map { parseColor(it) }
    val ink = if (colors.first().red + colors.first().green + colors.first().blue < 1.5f) Color.White else Color(0xFF1F2937)
    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(colors)).padding(12.dp)) {
        Text(doc.head, color = ink, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
        Text(doc.sub, color = ink.copy(alpha = 0.8f), fontSize = 10.sp)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val portrait = doc.portrait && !back
            if (portrait) Box(Modifier.size(62.dp, 78.dp).clip(RoundedCornerShape(6.dp)).background(Brush.radialGradient(listOf(Color(0xFFB6BCC6), Color(0xFF9CA3AF)))))
            Column(Modifier.weight(1f)) {
                (if (back) doc.labels.drop(4).ifEmpty { doc.labels } else doc.labels.take(4)).forEach {
                    Text(it.uppercase(), color = ink.copy(alpha = 0.65f), fontSize = 8.sp)
                    Text("XXXXXXXXXX", color = ink, fontSize = 10.sp, letterSpacing = 1.sp)
                }
            }
            if (!portrait) Canvas(Modifier.size(54.dp).background(Color.White).padding(4.dp)) {
                val cell = size.width / 9
                for (x in 0 until 9) for (y in 0 until 9) if ((x * 7 + y * 5 + x * y) % 3 == 0) {
                    drawRect(Color(0xFF111111), androidx.compose.ui.geometry.Offset(x * cell, y * cell), androidx.compose.ui.geometry.Size(cell, cell))
                }
            }
        }
    }
}
