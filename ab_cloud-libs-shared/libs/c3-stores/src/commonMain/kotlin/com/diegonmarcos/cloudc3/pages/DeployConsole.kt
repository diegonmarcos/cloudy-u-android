package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.pages.StoresBoard.Tone
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** #2481 the operations-console parts every Stores > Deploys page draws: state chips (icon AND word), summary strip, sparkline, pull to refresh, theme. */
object DeployConsole {
    const val DAY_S = 86_400L

    /** The age filter: id to word; an item without a time passes only "any". */
    val AGES = listOf("" to "any", "day" to "under 24 h", "week" to "under 7 d", "older" to "over 7 d")

    fun ageOk(age: String, nowS: Long, lastS: Long?): Boolean = when (age) {
        "day" -> lastS != null && nowS - lastS < DAY_S
        "week" -> lastS != null && nowS - lastS < 7 * DAY_S
        "older" -> lastS != null && nowS - lastS >= 7 * DAY_S
        else -> true
    }

    fun next(current: String, values: List<String>): String = (listOf("") + values.filter { it.isNotBlank() }.distinct()).let { it[(it.indexOf(current) + 1) % it.size] }

    /** The word of a row's state, never colour alone. */
    fun stateWord(tone: Tone, flags: Set<String>): String = when {
        "drift" in flags -> "drift"
        "not_deployed" in flags -> "not deployed"
        "outdated" in flags -> "outdated"
        tone == Tone.BAD -> "failed"
        tone == Tone.WARN -> "attention"
        tone == Tone.OK -> "ok"
        else -> "no data"
    }

    fun stateTone(tone: Tone, flags: Set<String>): Tone = when {
        "drift" in flags -> Tone.BAD
        "not_deployed" in flags || "outdated" in flags -> Tone.WARN
        else -> tone
    }

    /** 0 = bad first when sorting by state. */
    fun severity(t: Tone): Int = when (t) { Tone.BAD -> 0; Tone.WARN -> 1; Tone.OK -> 2; Tone.NONE -> 3 }

    val LIGHT = KitPalette(
        surface = Color(0xFFFFFFFF), surfaceSelected = Color(0xFFEAEEF2), textPrimary = Color(0xFF1F2328), textSecondary = Color(0xFF59636E),
        accent = Color(0xFF0969DA), hairline = Color(0xFFD0D7DE), tileInk = Color(0xFFFFFFFF), ok = Color(0xFF1A7F37), warn = Color(0xFF9A6700), bad = Color(0xFFCF222E),
    )
    val LIGHT_GROUND = Color(0xFFF6F8FA)

    const val PREF_THEME = "theme"

    fun tagTheme() = "deploys_theme"
    fun tagCard(label: String) = "deploys_card_$label"
}

@Composable
fun toneColor(t: Tone): Color {
    val p = LocalKitPalette.current
    return when (t) { Tone.BAD -> p.bad; Tone.WARN -> p.warn; Tone.OK -> p.ok; Tone.NONE -> p.textSecondary }
}

/** A colour, a drawn icon (tick, triangle, bar, dot) and the word. */
@Composable
fun StateChip(tone: Tone, label: String, tag: String = "") {
    val c = toneColor(tone)
    Row(Modifier.border(1.dp, c, RoundedCornerShape(9.dp)).padding(horizontal = 5.dp, vertical = 1.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(9.dp)) {
            val w = size.width
            val line = Stroke(1.6.dp.toPx())
            when (tone) {
                Tone.OK -> { drawLine(c, Offset(0f, w * 0.55f), Offset(w * 0.38f, w * 0.9f), line.width); drawLine(c, Offset(w * 0.38f, w * 0.9f), Offset(w, w * 0.1f), line.width) }
                Tone.BAD -> drawPath(Path().apply { moveTo(w / 2, 0f); lineTo(w, w); lineTo(0f, w); close() }, c, style = line)
                Tone.WARN -> drawLine(c, Offset(0f, w / 2), Offset(w, w / 2), line.width * 1.4f)
                Tone.NONE -> drawCircle(c, w / 4)
            }
        }
        Text(label, color = c, fontSize = KitStoreRow.caption, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
    }
}

/** The recent deploys of one item, oldest left: a bar per event, red ones taller. */
@Composable
fun Sparkline(history: List<Pair<Long, Tone>>, modifier: Modifier = Modifier) {
    val colors = mapOf(Tone.OK to toneColor(Tone.OK), Tone.WARN to toneColor(Tone.WARN), Tone.BAD to toneColor(Tone.BAD), Tone.NONE to toneColor(Tone.NONE))
    val last = history.sortedBy { it.first }.takeLast(16)
    Canvas(modifier.width(80.dp).height(14.dp)) {
        val step = size.width / 16
        last.forEachIndexed { i, (_, t) ->
            val h = size.height * if (t == Tone.BAD) 1f else if (t == Tone.WARN) 0.75f else 0.55f
            drawRect(colors.getValue(t), Offset((16 - last.size + i) * step, size.height - h), Size(step * 0.7f, h))
        }
    }
}

/** Counts by state, last deploy, failures: one card each, scrolled sideways. */
@Composable
fun SummaryStrip(cards: List<Pair<String, String>>) {
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH)) {
        cards.forEach { (label, value) ->
            Column(Modifier.width(118.dp).padding(end = KitStoreRow.tight).background(p.surface, RoundedCornerShape(KitStoreRow.gap))
                .border(1.dp, p.hairline, RoundedCornerShape(KitStoreRow.gap)).padding(KitStoreRow.tight).testTag(DeployConsole.tagCard(label))) {
                Text(label, color = p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1)
                Text(value, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold, maxLines = 2)
            }
        }
    }
}

/** Dragging down past the top of a list asks for a refresh: the connection a page puts on its column. */
@Composable
fun rememberPullRefresh(onRefresh: () -> Unit): NestedScrollConnection {
    val connection = remember(onRefresh) {
        object : NestedScrollConnection {
            var pulled = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0) pulled += available.y else if (consumed.y < 0) pulled = 0f
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pulled > 160f) onRefresh()
                pulled = 0f
                return Velocity.Zero
            }
        }
    }
    return connection
}

/** #2481 the page under its theme: the app's dark one, or the light one, kept in the page's preferences. */
@Composable
fun DeployTheme(platform: DeploysPlatform, content: @Composable () -> Unit) {
    var light by remember { mutableStateOf(platform.loadPref(DeployConsole.PREF_THEME) == "light") }
    CompositionLocalProvider(LocalKitPalette provides if (light) DeployConsole.LIGHT else LocalKitPalette.current) {
        val p = LocalKitPalette.current
        Column(Modifier.fillMaxSize().then(if (light) Modifier.background(DeployConsole.LIGHT_GROUND) else Modifier)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH)) {
                Box(Modifier.weight(1f))
                DeployChip(if (light) "Theme: light" else "Theme: dark", false, DeployConsole.tagTheme()) { light = !light; platform.savePref(DeployConsole.PREF_THEME, if (light) "light" else "dark") }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) { content() }
        }
    }
}

/** A column header that ranks by its column: tap again reverses, a third tap goes back; the arrow shows the direction. */
@Composable
fun SortHead(sort: String, col: String, label: String, tag: String, modifier: Modifier = Modifier, onSort: (String) -> Unit) {
    val p = LocalKitPalette.current
    Text(label + DeploySort.arrow(sort, col), color = if (sort.removePrefix("-") == col) p.accent else p.textSecondary, fontSize = KitStoreRow.caption,
        maxLines = 1, modifier = modifier.clickable { onSort(DeploySort.toggle(sort, col)) }.testTag(tag))
}
