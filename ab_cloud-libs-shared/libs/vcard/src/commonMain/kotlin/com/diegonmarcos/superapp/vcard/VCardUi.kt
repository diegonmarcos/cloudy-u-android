package com.diegonmarcos.superapp.vcard

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/**
 * One VCard: the two-sided card (tap or swipe flips it), then its rows (copy, open), Download .vcf and Share card. The caller scrolls.
 * [notice] is shown under the card when the private values could not be read. [below] (#2528 Cloud Wallet's controls and table) replaces
 * the rows and the two buttons.
 */
@Composable
fun VCardView(card: VCard, notice: String? = null, actions: VCardActions = rememberVCardActions(), below: (@Composable () -> Unit)? = null) {
    var flipped by rememberSaveable(card.id) { mutableStateOf(false) }   // kept while a lazy list drops the card
    var full by remember(card.id) { mutableStateOf<VCardCode?>(null) }
    var note by remember(card.id) { mutableStateOf<String?>(null) }
    var exporting by remember(card.id) { mutableStateOf(false) }
    val frontLayer = rememberGraphicsLayer()
    val backLayer = rememberGraphicsLayer()
    val angle by animateFloatAsState(if (flipped) 180f else 0f, tween(700))
    val download = { exporting = true }
    Column(Modifier.fillMaxWidth().padding(14.dp).testTag("vcard:${card.id}"), horizontalAlignment = Alignment.CenterHorizontally) {
        FixedType {
            Box(Modifier.fillMaxWidth().aspectRatio(CARD_ASPECT)) {
                // drawn into their layers only, never on screen: the two pictures of the download-all zip
                if (exporting) {
                    Side(card, Modifier.recordOnly(frontLayer)) { Front(card) {} }
                    Side(card, Modifier.recordOnly(backLayer)) { Back(card, {}, {}, {}) }
                }
                var drag = 0f
                Box(
                    Modifier.fillMaxSize()
                        .graphicsLayer { rotationY = angle; cameraDistance = 14f * density }
                        .pointerInput(card.id) {
                            detectHorizontalDragGestures(onDragStart = { drag = 0f }, onDragEnd = { if (kotlin.math.abs(drag) > 60f) flipped = !flipped }) { _, d -> drag += d }
                        }
                        .clickable { flipped = !flipped }
                        .testTag("vcard:${card.id}:card"),
                ) {
                    if (angle <= 90f) {
                        Side(card, Modifier) { Front(card) { full = it } }
                    } else {
                        Side(card, Modifier.graphicsLayer { rotationY = 180f }) {
                            Back(card, { full = it }, { note = actions.copy(it.label, it.text) }, download)
                        }
                    }
                }
            }
        }
        note?.let { Text(it, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp).testTag("vcard:${card.id}:note")) }
        notice?.let { Text(it, color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp)) }
        if (below != null) below() else {
        Rows(card, actions) { note = it }
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("Download .vcf", "vcard:${card.id}:vcf", filled = true, card) { note = actions.save(fileStem(card) + ".vcf", "text/vcard", card.vcf.encodeToByteArray()) }
            Pill("Share card", "vcard:${card.id}:share", filled = false, card) { note = actions.share(fileStem(card) + ".vcf", "text/vcard", card.vcf) }
        }
        }
    }
    if (exporting) {
        LaunchedEffect(card) {
            repeat(2) { withFrameNanos {} }
            note = runCatching {
                val sides = listOf("card-front.png" to frontLayer.png(), "card-back.png" to backLayer.png())
                actions.save(fileStem(card) + ".zip", "application/zip", cardZip(card, sides))
            }.getOrElse { "Could not build the zip: ${it.message}" }
            exporting = false
        }
    }
    full?.let { code ->
        Dialog(onDismissRequest = { full = null }) {
            actions.FullBrightness()
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).clickable { full = null }.padding(16.dp).testTag("vcard:full"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Qr(code.value, code.label, Modifier.fillMaxWidth().aspectRatio(1f))
                Text(code.label, color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp))
                Text("Tap to close", color = Color.DarkGray, fontSize = 12.sp)
            }
        }
    }
}

const val CARD_ASPECT = 1.45f
private val Muted = Color(0xFF9A93C4)

/** The card is a picture of fixed proportions: its type does not follow the system's font size (the rows under it do). */
@Composable
private fun FixedType(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, 1f), content = content)
}

private fun Modifier.recordOnly(layer: GraphicsLayer) = drawWithContent { layer.record { this@drawWithContent.drawContent() } }

private suspend fun GraphicsLayer.png(): ByteArray {
    val map = toImageBitmap().toPixelMap()
    return png(map.width, map.height) { x, y -> map[x, y].toArgb() }
}

@Composable
private fun Side(card: VCard, modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(if (card.identity != null) PAPER else card.palette.map { Color(it) }))) { content() }
}

@Composable
private fun Front(card: VCard, onCode: (VCardCode) -> Unit) {
    if (card.identity != null) return IdFront(card.identity)
    val all = remember(card) { codes(card).first() }
    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)) {
        val qr = maxWidth * 0.24f
        val text = maxWidth - qr - 8.dp   // read here: inside the Column the box's width is out of scope
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.width(text).height(qr + 4.dp)) {
                Text(card.label, color = Color.White.copy(alpha = 0.8f), fontSize = 8.sp, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
                Line(card.name, 15.sp.value, bold = true)
                card.titles.forEach { Line(it, 9f) }
            }
            // sections in declaration order, two to a row, so the titles of a row are aligned
            card.sections.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { Cell(card, it, Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        Qr(all.value, "vCard", Modifier.align(Alignment.TopEnd).size(qr).clip(RoundedCornerShape(8.dp)).clickable { onCode(all) }.testTag("vcard:${card.id}:qr"))
    }
}

@Composable
private fun Cell(card: VCard, section: VCardSection, modifier: Modifier) {
    Column(modifier) {
        Text(section.title, color = Color.White.copy(alpha = 0.8f), fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1)
        Box(Modifier.padding(bottom = 2.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.2f)))
        section.entries.groupBy { it.group }.forEach { (group, entries) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(group, color = Color.White.copy(alpha = 0.7f), fontSize = 6.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.width(44.dp))
                if (entries[0].kind != "icons") {
                    Line(entries[0].shown, 7.5f)
                } else if (entries.all { it.icon.isEmpty() }) {
                    Line(entries.joinToString(" · ") { it.label }, 7f)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { entries.forEach { Mark(card, it, 9.dp) } }
                }
            }
        }
    }
}

@Composable
private fun Line(text: String, size: Float, bold: Boolean = false) {
    Text(text, color = Color.White, fontSize = size.sp, lineHeight = (size * 1.2f).sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The brand mark of an entry, on a white dot; an entry with none (no mark under a licence we bundle) shows its first letter. */
@Composable
private fun Mark(card: VCard, entry: VCardEntry, size: Dp) {
    val icon = card.icons[entry.icon]
    Box(Modifier.size(size).clip(CircleShape).background(Color.White).semantics { contentDescription = entry.label }, contentAlignment = Alignment.Center) {
        if (icon == null) {
            Text(entry.label.removePrefix("my").take(1), color = Color.Black, fontSize = (size.value * 0.65f).sp, lineHeight = size.value.sp, fontWeight = FontWeight.Bold)
        } else {
            val path = remember(icon.path) { PathParser().parsePathString(icon.path).toPath() }
            Canvas(Modifier.fillMaxSize()) {
                val s = this.size.minDimension * 0.8f / 24f
                translate(this.size.width * 0.1f, this.size.height * 0.1f) { scale(s, s, Offset.Zero) { drawPath(path, Color(icon.color)) } }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Back(card: VCard, onCode: (VCardCode) -> Unit, onCopy: (VCardCode) -> Unit, onDownload: () -> Unit) {
    if (card.identity != null) return IdBack(card, card.identity, onCode, onDownload)
    val all = remember(card) { codes(card) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 40.dp, top = 10.dp, bottom = 10.dp)) {
            card.sections.forEach { section ->
                val here = all.filter { it.section == section.id }
                if (here.isNotEmpty()) {
                    Text(section.title, color = Color.White.copy(alpha = 0.8f), fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(vertical = 3.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        here.forEach { code ->
                            Column(
                                Modifier.width(46.dp).clip(RoundedCornerShape(7.dp)).background(Color.White).clickable { onCode(code) }.padding(2.dp).testTag("vcard:${card.id}:${code.file}"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Qr(code.value, code.label, Modifier.size(42.dp))
                                Text(code.label, color = Color.Black, fontSize = 6.sp, lineHeight = 7.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "Copy", color = Color(card.palette[1]), fontSize = 7.sp, lineHeight = 9.sp,
                                    modifier = Modifier.border(1.dp, Color(card.palette[1]), RoundedCornerShape(5.dp)).clickable { onCopy(code) }.padding(horizontal = 5.dp).testTag("vcard:${card.id}:${code.file}:copy"),
                                )
                            }
                        }
                    }
                }
            }
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(CircleShape).background(Color.White).clickable { onDownload() }
                .semantics { contentDescription = "Download all" }.testTag("vcard:${card.id}:download-all"),
            contentAlignment = Alignment.Center,
        ) { Text("⤓", color = Color(card.palette[1]), fontSize = 18.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold) }
    }
}

/** Black on white with the four-module quiet zone: one bitmap of a pixel per module, scaled up unfiltered (not a draw op per module). */
@Composable
internal fun Qr(value: String, label: String, modifier: Modifier) {
    val bitmap = remember(value) { modules(QrCode.matrix(value)) }
    Canvas(modifier.background(Color.White).semantics { contentDescription = "QR code: $label" }) {
        val side = size.minDimension.toInt()
        drawImage(bitmap, dstSize = IntSize(side, side), filterQuality = FilterQuality.None)
    }
}

private fun modules(m: Array<BooleanArray>): ImageBitmap {
    val bitmap = ImageBitmap(m.size + 8, m.size + 8)
    val canvas = androidx.compose.ui.graphics.Canvas(bitmap)
    val ink = Paint().apply { color = Color.Black; isAntiAlias = false }
    for (y in m.indices) for (x in m[y].indices) if (m[y][x]) canvas.drawRect(x + 4f, y + 4f, x + 5f, y + 5f, ink)
    return bitmap
}

@Composable
private fun Rows(card: VCard, actions: VCardActions, say: (String?) -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(shape).background(Color(card.palette.last()).copy(alpha = 0.35f)).border(1.dp, Color(card.palette.first()), shape)) {
        card.entries.forEachIndexed { i, e ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).testTag("vcard:${card.id}:row:$i"), verticalAlignment = Alignment.CenterVertically) {
                if (e.icon.isNotEmpty()) { Mark(card, e, 22.dp); Spacer(Modifier.width(8.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(if (e.kind == "icons") "${e.group} · ${e.label}" else e.group, color = Muted, fontSize = 11.sp, letterSpacing = 1.sp)
                    Text(e.shown, color = Color(0xFF8C85C9), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text("⧉", color = Muted, fontSize = 18.sp, modifier = Modifier.clickable { say(actions.copy(e.label, e.value)) }.semantics { contentDescription = "Copy ${e.label}" }.padding(8.dp))
                if (e.link.isNotBlank()) {
                    Text("↗", color = Muted, fontSize = 18.sp, modifier = Modifier.clickable { say(actions.open(e.link)) }.semantics { contentDescription = "Open ${e.label}" }.padding(8.dp))
                }
            }
        }
    }
}

@Composable
private fun Pill(text: String, tag: String, filled: Boolean, card: VCard, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val color = Color(card.palette.first())
    Box(Modifier.clip(shape).background(if (filled) color else Color.Transparent).border(1.dp, color, shape).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp).testTag(tag)) {
        Text(text, color = if (filled) Color.White else color, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}
