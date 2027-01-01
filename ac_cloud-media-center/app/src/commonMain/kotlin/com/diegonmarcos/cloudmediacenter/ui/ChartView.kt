package com.diegonmarcos.cloudmediacenter.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudmediacenter.pages.Artist
import com.diegonmarcos.cloudmediacenter.pages.GUTTER
import com.diegonmarcos.cloudmediacenter.pages.GenreStream
import com.diegonmarcos.cloudmediacenter.pages.Layout
import com.diegonmarcos.cloudmediacenter.pages.Places
import com.diegonmarcos.cloudmediacenter.pages.TOP
import com.diegonmarcos.cloudmediacenter.pages.chartLayout
import com.diegonmarcos.cloudmediacenter.pages.edges
import com.diegonmarcos.cloudmediacenter.pages.matches
import com.diegonmarcos.cloudmediacenter.pages.unitOf
import com.diegonmarcos.cloudmediacenter.pages.yearOf
import com.diegonmarcos.superapp.uikit.safeDrawText
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MAX_ZOOM = 8f
private const val MIN_WIDTH = 280f
private val YEARS = listOf(1000, 1200, 1400, 1600, 1700, 1800, 1850, 1900)

fun ticks(stream: GenreStream): List<Int> {
    val last = stream.years.last()
    return YEARS + (1920 until last step 10).toList() + last
}

private fun clampZoom(zoom: Float) = zoom.coerceIn(1f, MAX_ZOOM)

/** The chart, its table, and the artists that cannot be placed. */
@Composable
fun ChartView(stream: GenreStream, places: Places, q: String, artist: (String) -> Unit) {
    var zoom by remember { mutableStateOf(1f) }
    var table by remember { mutableStateOf(false) }
    var tip by remember { mutableStateOf("") }
    var more by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var why by remember { mutableStateOf("") }
    val placed = places.placed.filter { matches(q, it.name) }
    val cant = places.cant.filter { matches(q, it.name) }
    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { zoom = clampZoom(zoom * 0.66f) }) { Text("−") }
                TextButton(onClick = { zoom = clampZoom(zoom * 1.5f) }) { Text("＋") }
                TextButton(onClick = { table = !table }) { Text(if (table) "Chart" else "Table") }
                Text("${placed.size} placed · ${cant.size} can't place", Modifier.padding(top = 12.dp), color = dim())
            }
        }
        if (table) {
            val rows = placed.sortedWith(compareBy<Artist> { it.year }.thenBy { it.name.lowercase() })
            items(rows) { a ->
                Text(
                    "${a.name} · ${stream.bands[a.band].label} · ${a.year} (${a.kind}) · ${a.tracks}",
                    Modifier.fillMaxWidth().clickable { artist(a.name) }.padding(vertical = 4.dp),
                )
            }
            items(cant) { c -> Text("${c.name} · can't place: ${c.reason} · ${c.tracks}", Modifier.padding(vertical = 4.dp)) }
            item { ShareTable(stream) }
        } else {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    stream.bands.forEach { b ->
                        Row {
                            Box(Modifier.padding(top = 6.dp, end = 4.dp).size(8.dp).background(colorOf(b.color)))
                            Text(b.label, color = dim(), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            if (tip.isNotEmpty()) item { Text(tip, Modifier.padding(vertical = 6.dp)) }
            item {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val width = max(MIN_WIDTH, maxWidth.value)
                    val layout = remember(placed.size, q, width, zoom) { chartLayout(placed, stream, width, zoom) }
                    Stream(stream, layout, zoom, { zoom = clampZoom(zoom * it) }, { tip = it }, artist, { more = it })
                }
            }
            item { Text("CAN'T PLACE · ${cant.size}", Modifier.padding(top = 12.dp), color = dim()) }
            cant.groupBy { it.reason }.entries.sortedBy { it.key }.forEach { (reason, list) ->
                item {
                    Text("$reason · ${list.size}", Modifier.fillMaxWidth().clickable { why = if (why == reason) "" else reason }.padding(8.dp))
                }
                if (why == reason) {
                    items(list) { c -> Text(c.name, Modifier.fillMaxWidth().clickable { artist(c.name) }.padding(start = 20.dp, top = 6.dp)) }
                }
            }
        }
    }
    if (more.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { more = emptyList() },
            confirmButton = { TextButton(onClick = { more = emptyList() }) { Text("Close") } },
            title = { Text(artistCount(more.size)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(more) { a ->
                        Text(
                            "${a.name} · ${stream.bands[a.band].label} · ${a.year}",
                            Modifier.fillMaxWidth().clickable {
                                more = emptyList()
                                artist(a.name)
                            }.padding(vertical = 8.dp),
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun Stream(
    stream: GenreStream,
    layout: Layout,
    zoom: Float,
    zoomBy: (Float) -> Unit,
    tip: (String) -> Unit,
    artist: (String) -> Unit,
    more: (List<Artist>) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.onSurface
    val surface = MaterialTheme.colorScheme.surfaceVariant
    val label = MaterialTheme.typography.labelSmall
    Box(
        Modifier.width(layout.width.dp).height(layout.height.dp)
            .pointerInput(Unit) {
                // two fingers zoom; one finger is left to the scrolling list
                awaitEachGesture {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2) {
                            val by = event.calculateZoom()
                            if (by != 1f) zoomBy(by)
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(layout) {
                // who / which genre / which year
                detectTapGestures { at ->
                    val x = at.x / density
                    val y = at.y / density
                    val dot = layout.dots.firstOrNull { abs(it.x - x) < 6 && abs(it.y - y) < 6 }
                    if (dot != null) {
                        tip("${dot.artist.name} · ${stream.bands[dot.artist.band].label} · ${dot.artist.year}")
                    } else if (y > TOP) {
                        val year = stream.yearOf(((y - TOP) / zoom).toDouble())
                        val fraction = (x - GUTTER) / (layout.width - GUTTER)
                        val edges = stream.edges(year)
                        val i = edges.indexOfFirst { fraction >= it.first && fraction < it.second }
                        if (i >= 0) tip("${stream.bands[i].label} · ${year.roundToInt()} · ${percent(edges[i])}% share")
                    }
                }
            },
    ) {
        Canvas(Modifier.size(layout.width.dp, layout.height.dp)) {
            val w = layout.width - GUTTER
            fun at(x: Float, y: Float) = Offset(x * density, y * density)
            val end = stream.unitOf(stream.years.last().toDouble()).toFloat() * zoom
            val ys = generateSequence(0f) { it + 8f }.takeWhile { it < end }.toList() + end
            val rows = ys.map { (TOP + it) to stream.edges(stream.yearOf((it / zoom).toDouble())) }
            stream.bands.forEachIndexed { i, band ->
                val path = Path()
                rows.forEachIndexed { n, (y, e) ->
                    val p = at(GUTTER + (e[i].first * w).toFloat(), y)
                    if (n == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                }
                rows.asReversed().forEach { (y, e) ->
                    val p = at(GUTTER + (e[i].second * w).toFloat(), y)
                    path.lineTo(p.x, p.y)
                }
                path.close()
                drawPath(path, colorOf(band.color))
            }
            drawRect(surface, at(GUTTER, 0f), androidx.compose.ui.geometry.Size(w * density, (TOP - 2) * density))
            safeDrawText(measurer, "Before 1000", at(GUTTER + w / 2 - 34, 10f), label.copy(color = ink))
            ticks(stream).forEach { year ->
                val y = TOP + stream.unitOf(year.toDouble()).toFloat() * zoom
                drawLine(ink.copy(alpha = 0.12f), at(GUTTER, y), at(layout.width, y))
                safeDrawText(measurer, "$year", at(0f, y - 7), label.copy(color = ink.copy(alpha = 0.7f)))
            }
            // a direct label where each band is widest
            stream.bands.forEachIndexed { i, band ->
                val best = rows.maxByOrNull { it.second[i].second - it.second[i].first } ?: return@forEachIndexed
                val room = (best.second[i].second - best.second[i].first) * w
                val name = band.label.replace("World · ", "")
                if (room >= name.length * 6.5 + 4) {
                    val mid = GUTTER + ((best.second[i].first + best.second[i].second) / 2 * w).toFloat()
                    val y = min(layout.height - 14, max(TOP + 4, best.first - 10))
                    safeDrawText(measurer, name, at(mid - name.length * 3.2f, y), label.copy(color = ink))
                }
            }
            layout.dots.forEach { drawCircle(ink.copy(alpha = 0.6f), 2.2f * density, at(it.x, it.y)) }
        }
        layout.tags.forEach { t ->
            ChartTag(t.artist.name, stream.bands[t.artist.band].color, t.box.x, t.box.y, t.box.w) { artist(t.artist.name) }
        }
        layout.more.forEach { m ->
            ChartTag("+${m.artists.size}", stream.bands[m.band].color, m.x, m.y, null) { more(m.artists) }
        }
    }
}

@Composable
private fun ChartTag(text: String, color: String, x: Float, y: Float, width: Float?, tap: () -> Unit) {
    val sized = if (width == null) Modifier else Modifier.width(width.dp)
    Row(
        Modifier.offset(x.dp, y.dp).then(sized).height(18.dp).background(MaterialTheme.colorScheme.inverseSurface)
            .clickable(onClick = tap).padding(horizontal = 4.dp),
    ) {
        Box(Modifier.padding(top = 5.dp, end = 4.dp).size(8.dp).background(colorOf(color)))
        Text(text, color = MaterialTheme.colorScheme.inverseOnSurface, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Clip)
    }
}

@Composable
private fun ShareTable(stream: GenreStream) {
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        Text("Genre share by year (%)", Modifier.padding(vertical = 8.dp), color = dim())
        Row {
            Text("Genre", Modifier.width(130.dp))
            stream.years.forEach { Text("$it", Modifier.width(44.dp)) }
        }
        val edges = stream.years.map { stream.edges(it.toDouble()) }
        stream.bands.forEachIndexed { i, band ->
            Row {
                Text(band.label, Modifier.width(130.dp), maxLines = 1)
                edges.forEach { Text("${percent(it[i])}", Modifier.width(44.dp)) }
            }
        }
    }
}
