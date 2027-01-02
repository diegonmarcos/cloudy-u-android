package com.diegonmarcos.cloudnews

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.news.core.GdeltArticle

private val THEME_INK = Color(0xFFC4B5FD)
private val THEME_BG = Color(0x2E7C3AED)

@Composable
fun ThemeTag(theme: String, onClick: () -> Unit) {
    Text("#$theme", Modifier.clip(RoundedCornerShape(50)).background(THEME_BG).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 2.dp), color = THEME_INK, fontSize = 11.sp, maxLines = 1)
}

@Composable
fun Score(label: String, value: String, colors: NewsColors, modifier: Modifier = Modifier, ink: Color = colors.text) {
    Column(modifier.clip(RoundedCornerShape(8.dp)).background(colors.surfaceStrong).padding(horizontal = 6.dp, vertical = 4.dp)) {
        Text(label, color = colors.textMuted, fontSize = 10.sp, maxLines = 1)
        Text(value, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun Pair2(key: String, value: String, colors: NewsColors, onClick: (() -> Unit)? = null) {
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 3.dp)) {
        Text(key, Modifier.weight(0.4f), color = colors.textMuted, fontSize = 12.sp)
        Text(value, Modifier.weight(0.6f), color = colors.text, fontSize = 12.sp)
    }
}

@Composable
private fun SheetButton(label: String, filled: Boolean, colors: NewsColors, modifier: Modifier, onClick: () -> Unit) {
    Text(
        label,
        modifier.clip(RoundedCornerShape(12.dp)).background(if (filled) colors.fill else colors.surfaceStrong).clickable(onClick = onClick).padding(12.dp),
        color = if (filled) colors.fillText else colors.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
    )
}

/** One decimal, signed. */
fun signed(v: Double?): String = v?.let(::toneLabel).orEmpty()

/** The slide-up sheet of a card: the article, every field the source returned, and its actions. [filter] narrows the wire by a value. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailSheet(
    a: GdeltArticle, actions: FeedActions, colors: NewsColors, channel: String, filter: (WireFilters) -> Unit,
    onCalendar: () -> Unit, onClose: () -> Unit,
) {
    val g = a.fields
    val state = actions.s
    val now = actions.host.now()
    fun narrow(f: WireFilters) { filter(f); onClose() }
    Sheet(a.domain, colors, onClose) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp).testTag("news:detail"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(a.title, color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (g.summary.isNotBlank()) Text(g.summary, color = colors.textSecondary, fontSize = 13.sp)
            a.tone?.let { if (state.has("tone")) ToneChip(it, colors) }
            val scores = listOfNotNull(
                a.tone?.let { GdeltText.TONE to signed(it) }, g.positive?.let { GdeltText.POSITIVE to signed(it) },
                g.negative?.let { GdeltText.NEGATIVE to signed(it) }, g.polarity?.let { GdeltText.POLARITY to signed(it) },
                g.activity?.let { GdeltText.ACTIVITY to signed(it).removePrefix("+") }, g.words?.let { GdeltText.WORDS to it.toString() },
            )
            if (g.positive != null || g.negative != null || g.polarity != null) {
                Label(GdeltText.SCORES, colors)
                scores.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { Score(it.first, it.second, colors, Modifier.weight(1f)) } }
                }
            }
            if (g.cameo.isNotBlank() || g.quad != null || g.goldstein != null || g.mentions != null) {
                Label(GdeltText.EVENT, colors)
                Pair2(GdeltText.CAMEO, g.cameo, colors)
                Pair2(GdeltText.QUAD, g.quad?.let { QUAD_NAMES[it - 1] }.orEmpty(), colors)
                Pair2(GdeltText.GOLDSTEIN, g.goldstein?.let { signed(it) + " " + GdeltText.GOLDSTEIN_SCALE }.orEmpty(), colors)
                Pair2(GdeltText.MENTIONS, g.mentions?.toString().orEmpty(), colors)
                Pair2(GdeltText.SOURCE_COUNT, g.sources?.toString().orEmpty(), colors)
                Pair2(GdeltText.ARTICLE_COUNT, g.articles?.toString().orEmpty(), colors)
            }
            if (g.themes.isNotEmpty()) {
                Label(GdeltText.THEMES, colors)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    g.themes.forEach { t -> ThemeTag(t) { narrow(WireFilters(theme = t)) } }
                }
            }
            if (g.locations.isNotEmpty()) {
                Label(GdeltText.LOCATIONS, colors)
                g.locations.forEach { p ->
                    Text(
                        flagOf(p.country) + " " + p.name, Modifier.fillMaxWidth().clickable { narrow(WireFilters(country = p.country)) }.padding(vertical = 2.dp),
                        color = colors.text, fontSize = 12.sp,
                    )
                }
            }
            if (g.persons.isNotEmpty()) { Label(GdeltText.PEOPLE, colors); Text(g.persons.joinToString(" · "), color = colors.text, fontSize = 12.sp) }
            if (g.organizations.isNotEmpty()) { Label(GdeltText.ORGANISATIONS, colors); Text(g.organizations.joinToString(" · "), color = colors.text, fontSize = 12.sp) }
            Pair2(GdeltText.DOMAIN, a.domain, colors)
            Pair2(
                GdeltText.COUNTRY, if (a.sourcecountry.isBlank()) "" else flagOf(a.sourcecountry) + " " + a.sourcecountry, colors,
            ) { narrow(WireFilters(country = a.sourcecountry)) }
            Pair2(GdeltText.LANGUAGE, a.language, colors)
            Pair2(GdeltText.CHANNEL, channel, colors)
            Pair2(GdeltText.PUBLISHED, relTime(parseSeenDate(a.seendate), now), colors)
            Pair2(GdeltText.IMAGE, if (a.socialimage.isNotEmpty()) GdeltText.IMAGE_YES else GdeltText.IMAGE_NONE, colors)
            Pair2(GdeltText.LINK, a.url, colors)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetButton(GdeltText.OPEN, true, colors, Modifier.weight(1f)) { actions.openArticle(a.url) }
                SheetButton(if (a.url in state.savedUrls) FeedText.SAVED else FeedText.SAVE, false, colors, Modifier.weight(1f)) { actions.toggleSaved(a) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetButton(GdeltText.SHARE, false, colors, Modifier.weight(1f)) { actions.host.share(a.title, a.url) }
                SheetButton(GdeltText.COPY, false, colors, Modifier.weight(1f)) { actions.host.copy(a.url) }
            }
            SheetButton(FeedText.SHEET_TITLE, false, colors, Modifier.fillMaxWidth(), onCalendar)
            if (actions.host.on) Text(GdeltText.DEMO_LINKS, color = colors.textMuted, fontSize = 11.sp)
        }
    }
}
