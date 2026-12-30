package com.diegonmarcos.cloudme

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** The app's drawable of a declared icon name; the phone provides its resources, the browser has none. */
val LocalBlockIcons = staticCompositionLocalOf<@Composable (String) -> Painter?> { { null } }

/** The block kinds [SharedBlock] draws. */
internal val SHARED_BLOCK_KINDS = setOf("section_title", "note", "stats", "cards", "link_grid", "bullets", "quote", "table", "link")

/**
 * The page blocks the phone (StackScreen) and the web page draw with the same code: section_title, note, stats, cards, link_grid, bullets,
 * quote, table and link ([SHARED_BLOCK_KINDS]); another kind is the host's to draw.
 */
@Composable
internal fun SharedBlock(o: JsonObject) {
    when (o.str("kind")) {
        "section_title" -> Heading(o.str("title"))
        "note" -> NoteCard(o.str("title"), o.str("body"))
        "stats" -> StatsCard(o)
        "cards" -> {
            Titles(o)
            o.objs("items").forEach { ItemCard(it) }
        }
        "link_grid" -> {
            Titles(o)
            LinkGrid(o.objs("links"))
        }
        "bullets" -> BulletsCard(o)
        "quote" -> QuoteCard(o)
        "table" -> TableCard(o)
        "link" -> LinkRow(o.str("label"), o.str("url"))
    }
}

/** The optional heading and dim subtitle a grid or card list opens with. */
@Composable
internal fun Titles(o: JsonObject) {
    o.str("title").takeIf { it.isNotBlank() }?.let { Heading(it) }
    o.str("subtitle").takeIf { it.isNotBlank() }?.let { Dim(it) }
}

@Composable
private fun StatsCard(o: JsonObject) {
    MeCard {
        o.str("title").takeIf { it.isNotBlank() }?.let { CardTitle(it) }
        o.str("subtitle").takeIf { it.isNotBlank() }?.let { Dim(it) }
        o.objs("rows").forEach { KeyValueRow(it.str("label"), it.str("value")) }
    }
}

@Composable
private fun BulletsCard(o: JsonObject) {
    MeCard {
        o.str("title").takeIf { it.isNotBlank() }?.let { CardTitle(it) }
        o.objs("items").forEach { item ->
            val label = item.str("label")
            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                if (label.isNotBlank()) Text(label, color = MeColors.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(item.str("text"), color = MeColors.text, fontSize = 14.sp, lineHeight = 20.sp)
            }
        }
    }
}

@Composable
private fun QuoteCard(o: JsonObject) {
    MeCard {
        Text("\"${o.str("text")}\"", color = MeColors.text, fontSize = 15.sp, lineHeight = 22.sp, fontStyle = FontStyle.Italic)
        o.str("by").takeIf { it.isNotBlank() }?.let { Dim("\u2014 $it") }
    }
}

/** `columns` header, then `rows`; a row flagged `group` is a bold subtotal that the rows under it belong to. */
@Composable
private fun TableCard(o: JsonObject) {
    MeCard {
        o.str("title").takeIf { it.isNotBlank() }?.let { CardTitle(it) }
        TableRow(o.list("columns").map { it.text }, group = false, header = true)
        o.objs("rows").forEach { r ->
            if (r["cells"] is JsonArray) TableRow(r.list("cells").map { it.text }, group = r.str("group") == "true", header = false)
        }
        (o["link"] as? JsonObject)?.let { LinkRow(it.str("label"), it.str("url")) }
    }
}

@Composable
private fun TableRow(cells: List<String>, group: Boolean, header: Boolean) {
    val ink = if (header) MeColors.textDim else MeColors.text
    val weight = if (group || header) FontWeight.Bold else FontWeight.Normal
    Row(Modifier.fillMaxWidth().padding(top = if (group) 12.dp else 6.dp, start = if (group || header) 0.dp else 12.dp)) {
        cells.forEachIndexed { i, c ->
            Text(c, color = ink, fontSize = 13.sp, fontWeight = weight, modifier = Modifier.weight(if (i == 0) (if (cells.size > 4) 1.6f else 2.4f) else 1f),   // #1976 the five-column Places table keeps its headings on one line
                textAlign = if (i == 0) TextAlign.Start else TextAlign.End)
        }
    }
}

@Composable
private fun LinkRow(label: String, url: String) {
    val onTarget = LocalMeTarget.current
    Text(label, color = MeColors.primary, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp).clickable { onTarget(url) })
}

@Composable
private fun ItemCard(o: JsonObject) {
    val onTarget = LocalMeTarget.current
    val accent = accentColor(o.str("accent"), MeColors.primary)
    val target = o.str("target").takeIf { it.isNotBlank() }
    MeCard(onClick = target?.let { t -> { onTarget(t) } }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // A card that declares an `icon` shows the drawing instead of the accent dot; the accent tints it.
            val icon = LocalBlockIcons.current(o.str("icon"))
            if (icon != null) Image(icon, null, Modifier.padding(end = 12.dp).size(40.dp), colorFilter = ColorFilter.tint(accent))
            else Box(Modifier.padding(end = 10.dp).size(10.dp).clip(CircleShape).background(accent))
            CardTitle(o.str("title"))
        }
        o.str("subtitle").takeIf { it.isNotBlank() }?.let { Dim(it) }
        o.str("body").takeIf { it.isNotBlank() }?.let { body ->
            Text(unmark(body), color = MeColors.textDim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 8.dp))
        }
        o.objs("meta").forEach { KeyValueRow(it.str("label"), it.str("value")) }
        // Progress is optional and only drawn when declared.
        if ("progress" in o) {
            val p = o.str("progress").toDoubleOrNull()?.toInt() ?: 0
            LinearProgressIndicator(progress = { p.coerceIn(0, 100) / 100f }, color = accent, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
        }
    }
}

@Composable
private fun LinkGrid(tiles: List<JsonObject>) {
    Column(Modifier.fillMaxWidth()) {
        tiles.chunked(COLUMNS).forEach { rowTiles ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                rowTiles.forEach { LinkTile(it, Modifier.weight(1f)) }
                // Pad the last row so three tiles do not stretch to fill four slots.
                repeat(COLUMNS - rowTiles.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun LinkTile(o: JsonObject, modifier: Modifier) {
    val onTarget = LocalMeTarget.current
    val target = o.str("target")
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.padding(horizontal = 3.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(MeColors.surface).border(1.dp, MeColors.outline, shape)
                .then(if (target.isNotBlank()) Modifier.clickable { onTarget(target) } else Modifier)
                .padding(horizontal = 6.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LocalBlockIcons.current(o.str("icon"))?.let { Image(it, null, Modifier.size(26.dp), colorFilter = ColorFilter.tint(MeColors.primary)) }
            Text(o.str("label"), color = MeColors.text, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
internal fun KeyValueRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = MeColors.textDim, fontSize = 13.sp, maxLines = 1)
        Text(value, color = MeColors.text, fontSize = 13.sp, textAlign = TextAlign.End, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 16.dp))
    }
}

/** `#RRGGBB` / `#AARRGGBB`, falling back to the theme accent: a bad colour string in JSON must not take a whole page down. */
internal fun accentColor(value: String, fallback: Color): Color {
    val hex = value.removePrefix("#")
    if (!value.startsWith("#") || (hex.length != 6 && hex.length != 8)) return fallback
    val n = hex.toLongOrNull(16) ?: return fallback
    return Color(if (hex.length == 6) 0xFF000000L or n else n)
}

private const val COLUMNS = 4
