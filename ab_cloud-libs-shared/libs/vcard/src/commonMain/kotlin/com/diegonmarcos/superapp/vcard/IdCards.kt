package com.diegonmarcos.superapp.vcard

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// #2515 the universal ID cards: the declaration's `ids`, drawn as the two-sided card of [VCardView] (flip, full-screen code, copy, save, share).

/** [number]: the card's own document number, printed in the accent colour. */
data class IdField(val label: String, val value: String, val wide: Boolean = false, val number: Boolean = false)

data class IdColumn(val title: String, val fields: List<IdField>)

/** One filled shape of a card's map, in a 600 by 400 space; [color] null = the card's accent. */
data class IdMapLayer(val d: String, val color: Long?, val alpha: Float)

/** What an ID card draws and a VCard does not. [flags] already holds the [residence] flag, present only when it differs from the citizenship. */
data class IdFace(
    val title: String, val subtitle: String, val accent: Long, val stripe: List<Long>, val flags: List<String>, val signature: String,
    val front: List<IdField>, val back: List<IdColumn>, val micro: String, val frontMap: List<IdMapLayer>, val backMap: List<IdMapLayer>,
    val residence: String, val blood: String, val mrz: List<String>,
    val docs: List<IdField>,   // a document's name to the address of its file in the private vault: a code each
)

private fun JsonElement?.obj() = this as? JsonObject ?: JsonObject(emptyMap())
private fun JsonElement?.list() = (this as? JsonArray).orEmpty()
private fun JsonElement?.text() = (this as? JsonPrimitive)?.content.orEmpty()
private fun argb(hex: String) = 0xFF000000L or hex.removePrefix("#").toLong(16)

/** The tourist counts of one passport, as the scheduled job wrote them; in the order the card names them. */
private val TOURIST = listOf("visaFree" to "visa-free", "onArrival" to "on arrival", "eVisa" to "e-visa", "eta" to "ETA")

/** The Visas column: the permanent rights proven by a document, then the tourist counts of [passport] with their source and date. */
private fun visas(title: String, permanent: List<JsonElement>, passport: String, data: JsonObject): IdColumn {
    val held = permanent.map { it.obj() }.map { IdField(it["country"].text() + " · " + it["type"].text(), "since " + it["since"].text() + " · until " + it["until"].text()) }
    val fields = held.ifEmpty { listOf(IdField("Permanent", "none on file")) }
    val counts = data["counts"].obj()[passport].obj()
    val asOf = data["asOf"].text()
    val tourist = if (asOf.isEmpty()) emptyList() else TOURIST.mapNotNull { (key, label) -> counts[key].text().takeIf { it.isNotEmpty() }?.let { IdField("Tourist · $label", "$it destinations") } }
    return IdColumn(title, if (tourist.isEmpty()) fields else fields + tourist + IdField("Source · as of $asOf", data["source"].text().substringBefore(',')))
}

/** The code of a document the sync has not served yet: a mock that names its slot and opens nothing. */
const val MOCK_DOC = "mock:"

/** The ID cards of [declaration]; [dataset] is the served personal/qrcodes text the `from` values come out of (null = not served). */
fun VCards.ids(declaration: String, dataset: String?): List<VCard> {
    val root = Json.parseToJsonElement(declaration).obj()
    val data = dataset?.let { runCatching { Json.parseToJsonElement(it).obj() }.getOrNull() }.obj()
    fun served(from: String) = from.split('.').fold(data as JsonElement?) { node, k -> node.obj()[k] }.text()
    /** The served value of a `{from, value}` slot, else its public mock. */
    fun mocked(slot: JsonObject) = served(slot["from"].text()).ifBlank { slot["value"].text() }
    fun map(name: String) = root["maps"].obj()[name].list().map { it.obj() }.map { layer ->
        IdMapLayer(layer["d"].text(), layer["color"].text().takeIf { it.isNotEmpty() }?.let { argb(it) }, layer["alpha"].text().toFloat())
    }
    return root["ids"].list().map { it.obj() }.map { c ->
        val entries = ArrayList<VCardEntry>()
        val columns = c["back"].list().map { it.obj() }.map { column ->
            IdColumn(column["title"].text(), column["fields"].list().map { it.obj() }.mapNotNull { f ->
                val from = f["from"].text()
                val real = if (from.isEmpty()) f["value"].text() else served(from)
                // owner order: the public mock value stands until the sync serves the real one
                val value = real.ifBlank { f["value"].text() }
                val kind = f["kind"].text()
                if (value.isBlank()) return@mapNotNull null
                if (kind.isNotEmpty() && real.isNotBlank()) entries.add(VCardEntry("contact", f["label"].text().uppercase(), f["label"].text().uppercase(), value, kind, ""))
                IdField(f["label"].text(), value)
            })
        }
        val citizenship = c["citizenship"].text()
        val residence = c["residence"].text()
        val accent = argb(c["accent"].text())
        val columnsHeld = columns.filter { it.fields.isNotEmpty() }
        VCard(
            id = c["id"].text(), label = c["label"].text(), title = c["title"].text(), palette = listOf(accent, accent, accent),
            given = c["given"].text(), family = c["family"].text(), titles = emptyList(), work = false,
            sections = listOf(VCardSection("contact", "CONTACT", entries)), address = emptyList(), icons = emptyMap(),
            identity = IdFace(
                title = c["title"].text(), subtitle = c["subtitle"].text(), accent = accent, stripe = c["stripe"].list().map { argb(it.text()) },
                flags = c["flags"].list().map { it.text() } + listOf(citizenship, residence.takeIf { it != citizenship }.orEmpty()).filter { it.isNotEmpty() },
                signature = c["signature"].text(),
                // a front field with `from` shows the served value; with no record served, its declared `value` is a mock and says so
                front = c["front"].list().map { it.obj() }.mapNotNull { f ->
                    val from = f["from"].text()
                    val value = if (from.isEmpty()) "" else served(from)
                    val mock = from.isNotEmpty() && value.isBlank()
                    // `append`: a private part of a public value (the military number after the rank)
                    val shown = listOf(value.ifBlank { f["value"].text() }, served(f["append"].text())).filter { it.isNotBlank() }.joinToString(" · ")
                    IdField(f["label"].text() + if (mock) " · MOCK" else "", shown, f["wide"].text() == "true", from.startsWith("ids."))
                },
                // the visas stand before the last column, the contact, as on the mocks
                back = columnsHeld.dropLast(1) + visas(c["visaTitle"].text(), c["permanent"].list(), c["passport"].text(), root["visas"].obj()) + columnsHeld.takeLast(1),
                residence = residence, blood = mocked(c["blood"].obj()), mrz = c["mrz"].list().map { mocked(it.obj()) }.filter { it.isNotBlank() },
                // a document not served yet is a mock code that names its slot (never a real address), so the row of the mock stands
                docs = c["docs"].list().map { it.obj() }.map { d -> IdField(d["label"].text(), served(d["from"].text()).ifBlank { MOCK_DOC + d["from"].text() }) },
                micro = c["micro"].text(), frontMap = map(c["frontMap"].text()), backMap = map(c["backMap"].text()),
            ),
        )
    }
}

internal val PAPER = listOf(Color(0xFFFBF3E6), Color(0xFFF6EAD8), Color(0xFFF3E6E2), Color(0xFFEFE3D1))
private val Ink = Color(0xFF1C1B1F)
private val Faded = Color(0xFF7A604F)

/** The security print under the text: the map (600 by 400 space, whole, never cropped), the guilloche (856 by 540) and the moving sheen. */
@Composable
private fun Print(face: IdFace, map: List<IdMapLayer>) {
    val outlines = remember(map) { map.map { it to PathParser().parsePathString(it.d).toPath() } }
    val accent = Color(face.accent)
    val sheen by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(3000, easing = LinearEasing), RepeatMode.Reverse))
    // a layer of its own: the outline and guilloche are recorded once, not again at every frame of the sheen above them
    Canvas(Modifier.fillMaxSize().graphicsLayer {}) {
        val fit = minOf(size.width / 600f, size.height / 400f)
        translate((size.width - 600f * fit) / 2f, (size.height - 400f * fit) / 2f) {
            scale(fit, fit, Offset.Zero) {
                outlines.forEach { (layer, path) -> drawPath(path, layer.color?.let { Color(it) } ?: accent, alpha = layer.alpha); drawPath(path, Faded, alpha = 0.3f, style = Stroke(0.6f)) }
            }
        }
        scale(size.width / 856f, size.height / 540f, Offset.Zero) { guilloche(accent) }
    }
    Canvas(Modifier.fillMaxSize()) {
        val at = size.width * (2f * sheen - 0.5f)
        drawRect(
            Brush.linearGradient(
                listOf(Color.Transparent, Color(0xAAFF7AD9), Color(0xAA7FE9FF), Color(0xAAC9FF8A), Color(0xAAFFD27A), Color.Transparent),
                start = Offset(at - size.width / 2f, 0f), end = Offset(at + size.width / 2f, size.height),
            ),
            blendMode = BlendMode.Softlight,
        )
    }
}

private fun DrawScope.guilloche(color: Color) {
    val line = Stroke(0.55f)
    for (i in 0 until 34) rotate(i * 6f, Offset(560f, 300f)) {
        drawOval(color, Offset(560f - 40 - i * 13, 300f - 22 - i * 7), Size(2f * (40 + i * 13), 2f * (22 + i * 7)), alpha = 0.3f, style = line)
    }
    for (i in 0 until 30) {
        val y = 10f + i * 18
        val wave = Path().apply { moveTo(0f, y); cubicTo(200f, y - 40, 380f, y + 40, 560f, y); cubicTo(740f, y - 40, 760f, y - 30, 856f, y) }
        drawPath(wave, color, alpha = 0.3f, style = line)
    }
}

/** eu, es, de, br and sp (the State of São Paulo, as the approved v4 mock draws it; no coat of arms is drawn on these cards). */
@Composable
private fun Flag(code: String, small: Boolean) {
    Box(Modifier.size(if (small) DpSize(18.dp, 10.8.dp) else DpSize(27.dp, 18.dp)).clip(RoundedCornerShape(2.dp)).semantics { contentDescription = "Flag $code" }.testTag("idcard:flag:$code"), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            fun band(color: Long, top: Float, height: Float) = drawRect(Color(color), Offset(0f, top * h), Size(w, height * h))
            when (code) {
                "es" -> { band(0xFFAA151B, 0f, 1f); band(0xFFF1BF00, 0.25f, 0.5f) }
                "de" -> { band(0xFF000000, 0f, 1f); band(0xFFDD0000, 1f / 3, 1f / 3); band(0xFFFFCE00, 2f / 3, 1f / 3) }
                "eu" -> {
                    band(0xFF003399, 0f, 1f)
                    for (i in 0 until 12) {
                        val a = i * PI / 6
                        drawCircle(Color(0xFFFFCC00), w * 0.035f, Offset(w * (0.5f + 0.28f * cos(a).toFloat()), h * (0.5f + 0.4f * sin(a).toFloat())))
                    }
                }
                "br" -> {
                    band(0xFF00843D, 0f, 1f)
                    drawPath(Path().apply { moveTo(w / 2, h * 0.14f); lineTo(w * 0.9f, h / 2); lineTo(w / 2, h * 0.86f); lineTo(w * 0.1f, h / 2); close() }, Color(0xFFFFD400))
                    drawCircle(Color(0xFF002776), h * 0.22f)
                }
                "sp" -> {
                    // the approved v4 mock's flag of the State of São Paulo: thirteen stripes from black, the red canton, its white disc ringed blue
                    for (i in 0 until 13) band(if (i % 2 == 0) 0xFF000000 else 0xFFFFFFFF, i / 13f, 1f / 13)
                    val cw = w * 0.46f
                    val ch = h * 0.538f
                    drawRect(Color(0xFFE01E2B), Offset.Zero, Size(cw, ch))
                    val r = cw * 0.28f
                    val centre = Offset(cw * 0.5f, ch * 0.14f + r)
                    drawCircle(Color.White, r, centre)
                    drawCircle(Color(0xFF002776), r - w * 0.02f, centre, style = Stroke(w * 0.04f))
                }
            }
        }
        if (code == "eu" || code == "br") Text(code.uppercase(), color = Color.White, fontSize = 6.sp, lineHeight = 7.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun Field(field: IdField, modifier: Modifier = Modifier, small: Boolean = false, accent: Color = Ink) {
    Column(modifier) {
        Text(field.label.uppercase(), color = Faded, fontSize = 6.sp, lineHeight = 7.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(field.value, color = if (field.number) accent else Ink, fontSize = if (small) 8.sp else 10.sp, lineHeight = if (small) 10.sp else 12.sp, fontWeight = FontWeight.SemiBold, maxLines = if (small) 3 else 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun IdFront(face: IdFace) {
    Box(Modifier.fillMaxSize()) {
        Print(face, face.frontMap)
        BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)) {
            val portrait = maxWidth * 0.27f
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // one baseline, equal gaps; the residence flag is the smaller one
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) { face.flags.forEach { Flag(it, it == face.residence) } }
                    Column(Modifier.padding(start = 4.dp).weight(1f)) {
                        Text(face.title, color = Color(face.accent), fontSize = 15.sp, lineHeight = 17.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp, maxLines = 1)
                        Text(face.subtitle, color = Faded, fontSize = 6.sp, lineHeight = 8.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, maxLines = 1)
                    }
                    if (face.blood.isNotBlank()) Text(
                        face.blood, color = Color.White, fontSize = 8.sp, lineHeight = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                        modifier = Modifier.clip(CircleShape).background(Color(0xFFB3121B)).padding(horizontal = 6.dp, vertical = 2.dp).testTag("idcard:blood"),
                    )
                }
                Row(Modifier.padding(vertical = 5.dp).fillMaxWidth().height(2.dp)) { face.stripe.forEach { Box(Modifier.weight(1f).height(2.dp).background(Color(it))) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.width(portrait), horizontalAlignment = Alignment.CenterHorizontally) {
                        Silhouette(Modifier.fillMaxWidth().aspectRatio(3.5f / 4.5f).clip(RoundedCornerShape(6.dp)))
                        Text(face.signature, color = Color(0xFF23324D), fontSize = 12.sp, fontStyle = FontStyle.Italic, fontFamily = FontFamily.Cursive, maxLines = 1)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        pairs(face.front).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { Field(it, Modifier.weight(1f), small = true, accent = Color(face.accent)) }
                                if (row.size == 1 && !row[0].wide) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            // the ghost portrait and the colour-shift patch
            Row(Modifier.align(Alignment.BottomEnd).padding(bottom = 9.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(Brush.sweepGradient(listOf(Color(0x99FF9AD8), Color(0x999FE7FF), Color(0x99C6FF9A), Color(0x99FFE08A), Color(0x99FF9AD8)))))
                Silhouette(Modifier.size(24.dp, 31.dp).clip(RoundedCornerShape(3.dp)), alpha = 0.28f)
            }
            Text(face.micro, color = Faded.copy(alpha = 0.8f), fontSize = 4.sp, lineHeight = 5.sp, letterSpacing = 1.sp, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth())
        }
    }
}

/** A wide field takes a row, the others go two to a row, in declaration order. */
private fun pairs(fields: List<IdField>): List<List<IdField>> {
    val rows = ArrayList<MutableList<IdField>>()
    for (f in fields) {
        val last = rows.lastOrNull()
        if (!f.wide && last != null && last.size == 1 && !last[0].wide) last.add(f) else rows.add(mutableListOf(f))
    }
    return rows
}

/** Where a portrait would be: no photograph is published. */
@Composable
private fun Silhouette(modifier: Modifier, alpha: Float = 1f) {
    Canvas(modifier) {
        drawRect(Brush.linearGradient(listOf(Color(0xFFC7CCD6), Color(0xFF8D97AB))), alpha = alpha)
        val shape = Color(0xFFEEF1F6)
        drawCircle(shape, size.width * 0.17f, Offset(size.width / 2, size.height * 0.38f), alpha = alpha)
        drawOval(shape, Offset(size.width * 0.16f, size.height * 0.62f), Size(size.width * 0.68f, size.height * 0.76f), alpha = alpha)
    }
}

/** The back: chip, download-all, the card's document codes in one row, then every declared column side by side, as on the mocks. */
@Composable
internal fun IdBack(card: VCard, face: IdFace, onCode: (VCardCode) -> Unit, onDownload: () -> Unit) {
    val documents = remember(card) { codes(card).filter { it.section == "document" } }
    Box(Modifier.fillMaxSize()) {
        Print(face, face.backMap)
        Column(Modifier.fillMaxSize().padding(8.dp)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.size(30.dp, 24.dp).clip(RoundedCornerShape(5.dp)).background(Brush.linearGradient(listOf(Color(0xFFC79A3E), Color(0xFFF6DC90), Color(0xFFB88A32)))))
                Box(
                    Modifier.size(20.dp).clip(CircleShape).background(Color.White).clickable { onDownload() }.semantics { contentDescription = "Download all" }.testTag("vcard:${card.id}:download-all"),
                    contentAlignment = Alignment.Center,
                ) { Text("⤓", color = Color(face.accent), fontSize = 13.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold) }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.End)) {
                    documents.forEach { code ->
                        Column(Modifier.weight(1f, fill = false).widthIn(max = 32.dp).clip(RoundedCornerShape(4.dp)).background(Color.White).clickable { onCode(code) }.padding(1.dp).testTag("vcard:${card.id}:${code.file}"), horizontalAlignment = Alignment.CenterHorizontally) {
                            Qr(code.value, code.label, Modifier.fillMaxWidth().aspectRatio(1f))
                            Text(code.label, color = Faded, fontSize = 4.5.sp, lineHeight = 5.5.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            // the room left between the codes and the MRZ; it scrolls only if a value is far longer than the mock's
            Row(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp).verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                face.back.forEach { column ->
                    Column(Modifier.weight(1f).testTag("idcard:column:${column.title}"), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(column.title, color = Color(face.accent), fontSize = 4.5.sp, lineHeight = 5.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2)
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(face.accent).copy(alpha = 0.27f)))
                        column.fields.forEach {
                            Column {
                                Text(it.label.uppercase(), color = Faded, fontSize = 3.8.sp, lineHeight = 4.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                Text(it.value, color = Ink, fontSize = 5.sp, lineHeight = 6.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            face.mrz.forEach { Text(it, color = Ink, fontSize = 7.sp, lineHeight = 8.sp, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false) }
        }
    }
}
