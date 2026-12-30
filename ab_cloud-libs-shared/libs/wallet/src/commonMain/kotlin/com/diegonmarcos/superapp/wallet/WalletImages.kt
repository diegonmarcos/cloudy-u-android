package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** #2489 the wallet's plain images, by asset name. */
fun walletImagePath(name: String) = "wallet/$name.webp"

/** One asset image filling [modifier], loaded off the main thread. */
@Composable
internal fun AssetImage(name: String, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) {
    val env = LocalWalletEnv.current
    BoxWithConstraints(modifier) {
        val target = with(LocalDensity.current) { if (maxWidth.value.isFinite()) maxWidth.roundToPx() else 0 }
        val bitmap by produceState<ImageBitmap?>(null, name, target) {
            value = env.image(name, target)
        }
        bitmap?.let { Image(it, contentDescription = name, contentScale = scale, modifier = Modifier.fillMaxSize()) }
    }
}

/** #2489 one side of an ID document: its specimen image with the mock fields drawn over it, marked MOCK. */
@Composable
internal fun DocumentFace(card: WalletStore.Card, back: Boolean, modifier: Modifier = Modifier) {
    val env = LocalWalletEnv.current
    val specimens = remember(env) { Specimens.parse(env.walletJson) }
    val face = remember(card.kind, back) { specimens.face(card.kind, back) }
    val values = remember(card.id, card.number) {
        MockDocument.fields(card.kind, card.id, specimens.holder) + ("number" to card.number)
    }
    val ratio by produceState(1.586f, face.image) {
        env.image(face.image, 1)?.let { value = it.width.toFloat() / it.height }
    }
    val measurer = rememberTextMeasurer()
    Box(modifier, contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.aspectRatio(ratio)) {
            AssetImage(face.image, Modifier.fillMaxSize(), ContentScale.FillBounds)
            if (face.image.startsWith("plain_")) PlainFields(card, back, values)
            face.fields.forEach { field ->
                val h = maxHeight * field.h
                val box = Modifier.offset(maxWidth * field.x, maxHeight * field.y).size(maxWidth * field.w, h)
                    .background(parseColor(field.bg))
                val text = values[field.key].orEmpty()
                val style = fieldStyle(field.key)
                val size = with(LocalDensity.current) {
                    fittedSize(measurer, text, style, (maxWidth * field.w).toPx(), h.toPx() * 0.78f, this).toSp()
                }
                Box(box, contentAlignment = Alignment.CenterStart) {
                    if (field.key == "photo") {
                        Text("👤", fontSize = with(LocalDensity.current) { (h * 0.6f).toSp() }, modifier = Modifier.align(Alignment.Center))
                    } else {
                        // the whole style is given: the theme's letter spacing is what clipped the long surname
                        BasicText(text, style = style.copy(fontSize = size, lineHeight = size), maxLines = 1, softWrap = false)
                    }
                }
            }
            Text("MOCK", color = Color(0x55D00000), fontSize = 40.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.align(Alignment.Center).rotate(-24f))
        }
    }
}

/** A document with no public specimen: its fields listed on the plain template. */
@Composable
private fun PlainFields(card: WalletStore.Card, back: Boolean, values: Map<String, String>) {
    val front = listOf("surnames", "given", "number", "birth", "expiry")
    val keys = if (back) front + listOf("address", "authority", "mrz1") else front
    androidx.compose.foundation.layout.Column(Modifier.offset(16.dp, 36.dp)) {
        Text(card.brand, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        keys.forEach { Text("${it.uppercase()}  ${values[it].orEmpty()}", color = Color.White, fontSize = 10.sp, maxLines = 1) }
    }
}

/** The ink and face of one mock field. */
internal fun fieldStyle(key: String): TextStyle = if (key == "signature") {
    TextStyle(color = Ink, fontStyle = FontStyle.Italic, fontFamily = FontFamily.Cursive)
} else {
    TextStyle(color = Ink, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
}

/** The largest font size in px, at most [max], at which [text] is measured no wider than [width] px. */
internal fun fittedSize(measurer: TextMeasurer, text: String, style: TextStyle, width: Float, max: Float, density: Density): Float {
    fun measured(px: Float) = measurer.measure(text, style.copy(fontSize = with(density) { px.toSp() }), softWrap = false, maxLines = 1).size.width
    var size = max
    var wide = measured(size)
    while (wide > width && size > 1f) {
        size = minOf(size * width / wide, size - 0.25f)
        wide = measured(size)
    }
    return size
}
private val Ink = Color(0xFF14142B)

/** #RRGGBB or #AARRGGBB, as the declaration writes a field's background. */
internal fun parseColor(hex: String): Color {
    if (hex.isEmpty()) return Color.Transparent
    val value = hex.removePrefix("#").toLong(16)
    return Color(if (hex.length == 7) value or 0xFF000000L else value)
}
