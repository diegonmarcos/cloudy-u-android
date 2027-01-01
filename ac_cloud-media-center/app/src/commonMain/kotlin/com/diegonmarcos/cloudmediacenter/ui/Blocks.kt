package com.diegonmarcos.cloudmediacenter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.diegonmarcos.cloudmediacenter.pages.Block
import com.diegonmarcos.cloudmediacenter.pages.Card
import com.diegonmarcos.cloudmediacenter.pages.PostView
import com.diegonmarcos.cloudmediacenter.pages.Shape
import com.diegonmarcos.cloudmediacenter.pages.Track
import com.diegonmarcos.cloudmediacenter.store.TabCfg

/** What a tap inside a page does. */
class Taps(val open: (String) -> Unit, val playlist: (String) -> Unit, val movie: (String) -> Unit, val back: () -> Unit)

private const val COLUMNS = 2
private const val POSTER_COLUMNS = 3

/** "#rrggbb", or "hsl:<hue>" for a card drawn without a picture. */
fun colorOf(text: String): Color = when {
    text.startsWith("hsl:") -> Color.hsl(text.removePrefix("hsl:").toFloat(), 0.45f, 0.32f)
    text.startsWith("#") && text.length == 7 -> Color(0xFF000000L or text.substring(1).toLong(16))
    else -> Color(0xFF2A3142L)
}

/** Cards per row for the chosen card size. */
private fun columns(shape: Shape, size: String): Int {
    val normal = if (shape == Shape.POSTER) POSTER_COLUMNS else COLUMNS
    return when (size) {
        "small" -> normal + 1
        "large" -> normal - 1
        else -> normal
    }
}

fun LazyListScope.blockItems(blocks: List<Block>, taps: Taps, cfg: TabCfg = TabCfg()) {
    blocks.forEach { block ->
        when (block) {
            is Block.Heading -> item { SectionTitle(block.text) }
            is Block.Cards -> if (block.shelf) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(block.cards) { CardTile(it, block.shape, taps, Modifier.width(128.dp)) }
                    }
                }
            } else {
                val columns = columns(block.shape, cfg.size)
                items(block.cards.chunked(columns)) { row ->
                    Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { CardTile(it, block.shape, taps, Modifier.weight(1f)) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            is Block.Tracks -> items(block.rows) { TrackRow(it, taps) }
            is Block.Article -> item { Article(block.post, taps, cfg.expand) }
            is Block.Back -> item { TextButton(onClick = taps.back) { Text(block.label) } }
            is Block.Link -> item { Button(onClick = { taps.open(block.url) }) { Text(block.label) } }
            is Block.Empty -> item {
                Text(block.text, Modifier.fillMaxWidth().padding(40.dp), color = dim(), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
fun dim(): Color = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
fun SectionTitle(text: String) {
    Text(text.uppercase(), Modifier.padding(top = 14.dp, bottom = 8.dp), color = dim(), style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun CardTile(card: Card, shape: Shape, taps: Taps, modifier: Modifier) {
    val tap = {
        when {
            card.playlist.isNotEmpty() -> taps.playlist(card.playlist)
            card.movie.isNotEmpty() -> taps.movie(card.movie)
            else -> taps.open(card.url)
        }
    }
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = tap)) {
        Box(Modifier.fillMaxWidth().aspectRatio(shape.ratio).background(colorOf(card.color)), Alignment.Center) {
            // the title shows where there is no picture, and stays under one that does not load
            Text(card.title, Modifier.padding(8.dp), color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (card.image != null) AsyncImage(card.image, card.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (card.badge.isNotEmpty()) {
                Text(
                    card.badge,
                    Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0xBF000000L)).padding(horizontal = 6.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        Column(Modifier.padding(8.dp)) {
            Text(card.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            if (card.meta.isNotEmpty()) Text(card.meta, color = dim(), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TrackRow(track: Track, taps: Taps) {
    Row(Modifier.fillMaxWidth().clickable { taps.open(track.url) }.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
        if (track.number != null) Text("${track.number}", Modifier.width(34.dp), color = dim(), textAlign = TextAlign.End)
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.sub, maxLines = 1, overflow = TextOverflow.Ellipsis, color = dim(), style = MaterialTheme.typography.bodySmall)
        }
        Text("↗", color = MaterialTheme.colorScheme.primary)
    }
}

/** The small markdown the feed's posts use: headings, bullets, quotes, fenced code, paragraphs. */
fun markdownLines(source: String): List<Pair<String, String>> {
    val out = mutableListOf<Pair<String, String>>()
    var code: MutableList<String>? = null
    val bullet = Regex("^\\s*([-*]|\\d+\\.)\\s+")
    source.split('\n').forEach { line ->
        val open = code
        when {
            line.startsWith("```") -> {
                if (open == null) {
                    code = mutableListOf()
                } else {
                    out += "code" to open.joinToString("\n")
                    code = null
                }
            }
            open != null -> open.add(line)
            line.startsWith("#") -> out += "heading" to line.trimStart('#').trim()
            bullet.containsMatchIn(line) -> out += "text" to "• " + line.replaceFirst(bullet, "").replace("**", "")
            line.startsWith(">") -> out += "quote" to line.removePrefix(">").trim()
            line.isNotBlank() -> out += "text" to line.replace("**", "")
        }
    }
    return out
}

@Composable
private fun Article(post: PostView, taps: Taps, expand: Boolean) {
    var open by remember(post.id, expand) { mutableStateOf(expand) }
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(14.dp),
    ) {
        Text(post.kind.uppercase(), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
        if (post.title.isNotEmpty()) Text(post.title, style = MaterialTheme.typography.titleMedium)
        Text(post.text)
        Text(post.meta, color = dim(), style = MaterialTheme.typography.bodySmall)
        if (post.tags.isNotEmpty()) Text(post.tags.joinToString("  "), color = dim(), style = MaterialTheme.typography.labelSmall)
        if (post.body.isNotEmpty()) {
            TextButton(onClick = { open = !open }) { Text(if (open) "Close" else "Read") }
            if (open) {
                markdownLines(post.body).forEach { (style, text) ->
                    Text(
                        text,
                        Modifier.padding(top = 4.dp),
                        style = if (style == "heading") MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                        color = if (style == "quote" || style == "code") dim() else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        if (post.url.isNotEmpty()) Button(onClick = { taps.open(post.url) }) { Text("Open ↗") }
    }
}
