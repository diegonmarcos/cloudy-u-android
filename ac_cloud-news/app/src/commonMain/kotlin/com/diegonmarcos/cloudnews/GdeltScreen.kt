package com.diegonmarcos.cloudnews

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.news.core.GdeltArticle

private val GOOD = Color(0xFF4ADE80)
private val BAD = Color(0xFFF87171)
private val EVEN = Color(0xFF94A3B8)

@Composable
private fun FilterRow(label: String, options: List<Pair<String, String>>, chosen: String, colors: NewsColors, onPick: (String) -> Unit) {
    PillRow {
        Text(label, Modifier.padding(vertical = 6.dp), color = colors.textMuted, fontSize = 11.sp)
        options.forEach { (value, name) -> FeedPill(name, value == chosen, false, colors) { onPick(value) } }
    }
}

/** The GDELT filters of mock v3: recency, themes, source country, language, tone and the order. A row shows only when the source returned the field. */
@Composable
fun WireFilterRows(state: FeedState, colors: NewsColors, onChange: (WireFilters) -> Unit) {
    val f = state.filters
    val items = state.items
    val all = "" to GdeltText.ALL
    FilterRow("", listOf("0" to GdeltText.ALL, "1" to "1h", "6" to "6h", "24" to "24h"), f.hours.toString(), colors) { onChange(f.copy(hours = it.toInt())) }
    val themes = remember(items, f.theme) {
        (listOf(f.theme) + items.flatMap { it.fields.themes }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(12).map { it.key })
            .filter { it.isNotEmpty() }.distinct()
    }
    if (themes.isNotEmpty()) FilterRow(GdeltText.THEMES, listOf(all) + themes.map { it to it }, f.theme, colors) { onChange(f.copy(theme = it)) }
    val countries = remember(items, f.country) { (listOf(f.country) + items.map { it.sourcecountry }).filter { it.isNotBlank() }.distinct() }
    if (countries.isNotEmpty()) FilterRow(GdeltText.COUNTRY, listOf(all) + countries.map { it to flagOf(it) + " " + countryCode(it).ifEmpty { it } }, f.country, colors) { onChange(f.copy(country = it)) }
    val languages = remember(items, f.language) { (listOf(f.language) + items.map { it.language }).filter { it.isNotBlank() }.distinct() }
    if (languages.isNotEmpty()) FilterRow(GdeltText.LANGUAGE, listOf(all) + languages.map { it to it }, f.language, colors) { onChange(f.copy(language = it)) }
    FilterRow(GdeltText.TONE, listOf("-1" to GdeltText.NEGATIVE, "0" to GdeltText.ANY, "1" to GdeltText.POSITIVE), f.tone.toString(), colors) { onChange(f.copy(tone = it.toInt())) }
    FilterRow("↕", WireSort.entries.map { it.name to it.label }, f.sort.name, colors) { onChange(f.copy(sort = WireSort.valueOf(it))) }
    // what a tap on Sentiment or a sheet added beyond the rows above
    if (f.outlet.isNotEmpty() || f.kind.isNotEmpty()) PillRow {
        FeedPill((f.outlet + " " + f.kind).trim() + " ×", true, false, colors) { onChange(f.copy(outlet = "", kind = "")) }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WireCard(a: GdeltArticle, state: FeedState, actions: FeedActions, colors: NewsColors, onFilter: (WireFilters) -> Unit, onOpen: () -> Unit) {
    val g = a.fields
    val saved = a.url in state.savedUrls
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(16.dp)).background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp)).clickable(onClick = onOpen).padding(12.dp).testTag("news:wire:card"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(flagOf(a.sourcecountry), fontSize = 16.sp)
            Text(
                listOf(countryCode(a.sourcecountry), a.domain, a.language).filter { it.isNotBlank() }.joinToString(" · "),
                Modifier.weight(1f), color = colors.textMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            a.tone?.let { if (state.has("tone")) ToneChip(it, colors) }
            Box(Modifier.clickable { actions.toggleSaved(a) }.padding(6.dp).semantics { contentDescription = SavedText.SAVE }) {
                Bookmark(saved, if (saved) colors.text else colors.textMuted)
            }
        }
        Text(a.title, color = colors.text, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
        if (g.summary.isNotBlank()) Text(g.summary, color = colors.textSecondary, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (g.themes.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            g.themes.take(3).forEach { t -> ThemeTag(t) { onFilter(state.filters.copy(theme = t)) } }
            if (g.themes.size > 3) Text("+${g.themes.size - 3}", color = colors.textMuted, fontSize = 11.sp)
        }
        if (g.locations.isNotEmpty()) Text("📍 " + g.locations.joinToString(" · ") { flagOf(it.country) + " " + it.name }, color = colors.textMuted, fontSize = 11.sp)
        val scores = listOfNotNull(
            a.tone?.let { Triple(GdeltText.TONE, signed(it), colors.text) },
            g.positive?.let { Triple(GdeltText.POS, signed(it).removePrefix("+"), GOOD) },
            g.negative?.let { Triple(GdeltText.NEG, signed(it).removePrefix("+"), BAD) },
            g.goldstein?.let { Triple(GdeltText.GOLDSTEIN, signed(it), if (it >= 0) GOOD else BAD) },
            g.mentions?.let { Triple(GdeltText.MENTIONS, it.toString(), colors.text) },
        )
        if (scores.isNotEmpty() && state.has("tone")) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            scores.forEach { Score(it.first, it.second, colors, Modifier.weight(1f), it.third) }
        }
        Text(
            listOfNotNull(
                g.cameo.takeIf { it.isNotBlank() }, g.quad?.let { QUAD_NAMES[it - 1] }, g.sources?.let { "$it" + GdeltText.SOURCES },
                relTime(parseSeenDate(a.seendate), actions.host.now()).takeIf { it.isNotEmpty() },
            ).joinToString(" · "),
            color = colors.textMuted, fontSize = 11.sp,
        )
    }
}

/** News > GDELT as the wire of mock v3. */
@Composable
fun WireList(state: FeedState, actions: FeedActions, colors: NewsColors, onOpen: (GdeltArticle) -> Unit, header: @Composable () -> Unit) {
    val shown = state.shown(actions.host.now())
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp)) {
        item { header() }
        if (shown.isEmpty()) {
            item {
                val words = when {
                    state.busy -> FeedText.LOADING
                    state.items.isNotEmpty() -> GdeltText.NO_MATCH
                    state.settled -> FeedText.EMPTY_SETTLED
                    else -> FeedText.EMPTY
                }
                Quiet(words, colors)
            }
        }
        items(shown) { a -> WireCard(a, state, actions, colors, actions::filter) { onOpen(a) } }
        if (state.items.isNotEmpty() && state.items.size >= state.limit) {
            item { LoadMore(actions, colors) }
        }
    }
}

@Composable
private fun Panel(title: String, colors: NewsColors, side: String = "", content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(16.dp)).background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row {
            Text(title, Modifier.weight(1f), color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(side, color = colors.textMuted, fontSize = 11.sp)
        }
        content()
    }
}

@Composable
private fun ShareBar(share: Int, ink: Color, colors: NewsColors, modifier: Modifier) {
    Canvas(modifier.height(8.dp).clip(RoundedCornerShape(4.dp)).background(colors.surfaceStrong)) {
        drawRect(ink, size = Size(size.width * share.coerceIn(0, 100) / 100f, size.height))
    }
}

@Composable
private fun SliceRow(name: String, slice: Slice, colors: NewsColors, extra: String, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(name, Modifier.weight(1f), color = colors.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${slice.share}%", color = colors.textMuted, fontSize = 11.sp)
        ShareBar(slice.share, if ((slice.tone ?: 0.0) >= 0) GOOD else BAD, colors, Modifier.width(80.dp))
        Text(signed(slice.tone), Modifier.width(38.dp), color = if ((slice.tone ?: 0.0) >= 0) GOOD else BAD, fontSize = 11.sp, textAlign = TextAlign.End)
        if (extra.isNotEmpty()) Text(extra, color = colors.textMuted, fontSize = 12.sp)
    }
}

private fun trend(change: Int): String = if (change > 0) "↑" else if (change < 0) "↓" else "→"

@Composable
private fun Kpi(label: String, value: String, before: String, colors: NewsColors, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(colors.surface).padding(10.dp)) {
        Text(label, color = colors.textMuted, fontSize = 11.sp, maxLines = 1)
        Text(value.ifEmpty { "—" }, color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(before, color = colors.textMuted, fontSize = 11.sp)
    }
}

private fun against(now: Double?, before: Double?): String =
    if (now == null || before == null) "—" else (if (now > before) "↑ " else if (now < before) "↓ " else "→ ") + signed(before)

/** News > Sentiment: every figure of the range next to the range before it; a tap on a row opens News > GDELT narrowed by it. */
@Composable
fun SentimentScreen(state: FeedState, actions: FeedActions, colors: NewsColors, drill: (WireFilters) -> Unit, onOpen: (GdeltArticle) -> Unit) {
    LaunchedEffect(actions, state.channelId, state.sourceId, state.items) { actions.readRange() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 96.dp).testTag("news:sentiment")) {
        Text(GdeltText.SENTIMENT, Modifier.padding(top = 12.dp), color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
        Text(GdeltText.SENTIMENT_LEAD, color = colors.textMuted, fontSize = 12.sp)
        if (state.sources.isNotEmpty() && !state.has("tone")) {
            Text(FeedText.UNAVAILABLE, Modifier.padding(top = 16.dp), color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(FeedText.UNAVAILABLE_LEAD + (state.source?.label ?: "the current source") + FeedText.UNAVAILABLE_TAIL, color = colors.textSecondary, fontSize = 13.sp)
            return@Column
        }
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SentimentRange.entries.forEach { r -> FeedPill(r.label, r == state.range, true, colors) { state.range = r } }
        }
        val all = state.rangeItems
        if (all == null) {
            Quiet(GdeltText.LOADING_SENTIMENT, colors)
            return@Column
        }
        val now = actions.host.now()
        val s = remember(all, state.filters, state.range) { sentimentOf(all, state.filters, state.range, now) }
        if (s.count == 0) {
            Quiet(GdeltText.TOO_FEW, colors)
            return@Column
        }
        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val moved = if (s.count > s.previousCount) "↑ " else if (s.count < s.previousCount) "↓ " else "→ "
            Kpi(GdeltText.ARTICLES, s.count.toString(), moved + s.previousCount, colors, Modifier.weight(1f))
            Kpi(GdeltText.AVG_TONE, signed(s.tone), against(s.tone, s.previousTone), colors, Modifier.weight(1f))
            Kpi(GdeltText.AVG_GOLDSTEIN, signed(s.goldstein), against(s.goldstein, s.previousGoldstein), colors, Modifier.weight(1f))
        }
        Panel(GdeltText.MOOD, colors) {
            Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp))) {
                listOf(s.positive to GOOD, s.neutral to EVEN, s.negative to BAD).filter { it.first > 0 }
                    .forEach { Box(Modifier.weight(it.first.toFloat()).height(12.dp).background(it.second)) }
            }
            Row {
                Text("${GdeltText.POSITIVE} ${s.positive}%", Modifier.weight(1f), color = GOOD, fontSize = 11.sp)
                Text("${GdeltText.NEUTRAL} ${s.neutral}%", Modifier.weight(1f), color = colors.textMuted, fontSize = 11.sp, textAlign = TextAlign.Center)
                Text("${GdeltText.NEGATIVE} ${s.negative}%", Modifier.weight(1f), color = BAD, fontSize = 11.sp, textAlign = TextAlign.End)
            }
        }
        Panel(FeedText.TONE_OVER_TIME, colors, state.range.unit) {
            if (s.line.isEmpty()) Quiet(FeedText.NO_TIMELINE, colors) else Sparkline(s.line, colors)
        }
        Panel(GdeltText.BY_KIND, colors) {
            if (s.kinds.isEmpty()) Quiet(GdeltText.NOT_RETURNED, colors)
            s.kinds.forEach { k -> SliceRow(k.name, k, colors, trend(k.change)) { drill(state.filters.copy(kind = k.name)) } }
            Text(GdeltText.KIND_NOTE, color = colors.textMuted, fontSize = 11.sp)
        }
        Panel(GdeltText.BY_QUAD, colors) {
            if (s.quads.isEmpty()) Quiet(GdeltText.NOT_RETURNED, colors)
            s.quads.forEach { q ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(q.name, Modifier.weight(1f), color = colors.text, fontSize = 12.sp)
                    ShareBar(q.share, if (QUAD_NAMES.indexOf(q.name) < 2) GOOD else BAD, colors, Modifier.width(110.dp))
                    Text("${q.share}%", color = colors.textMuted, fontSize = 11.sp)
                    Text(signed(q.goldstein), Modifier.width(38.dp), color = colors.textMuted, fontSize = 11.sp, textAlign = TextAlign.End)
                }
            }
            Text(GdeltText.QUAD_NOTE, color = colors.textMuted, fontSize = 11.sp)
        }
        listOf(GdeltText.RISING to s.rising, GdeltText.FALLING to s.falling).forEach { (title, rows) ->
            Panel(title, colors) {
                if (rows.isEmpty()) Quiet("—", colors)
                rows.forEach { t ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ThemeTag(t.name) { drill(state.filters.copy(theme = t.name)) }
                        Text((if (t.change > 0) "+" else "") + t.change + " · " + GdeltText.TONE.lowercase() + " " + signed(t.tone), color = colors.textMuted, fontSize = 11.sp)
                    }
                }
            }
        }
        Panel(GdeltText.BY_COUNTRY, colors) {
            if (s.countries.isEmpty()) Quiet(GdeltText.NOT_RETURNED, colors)
            s.countries.forEach { c -> SliceRow(flagOf(c.name) + " " + c.name, c, colors, "") { drill(state.filters.copy(country = c.name)) } }
        }
        Panel(GdeltText.BY_OUTLET, colors) {
            s.outlets.forEach { o -> SliceRow(o.name, o, colors, "") { drill(state.filters.copy(outlet = o.name)) } }
        }
        Panel(GdeltText.EXTREMES, colors) {
            listOf(FeedText.POSITIVE to s.mostPositive, FeedText.NEGATIVE to s.mostNegative).forEach { (title, rows) ->
                Label(title, colors)
                rows.forEach { a ->
                    Row(Modifier.fillMaxWidth().clickable { onOpen(a) }.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ToneChip(a.tone ?: 0.0, colors)
                        Text(a.title, Modifier.weight(1f), color = colors.text, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(a.domain, color = colors.textMuted, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}
