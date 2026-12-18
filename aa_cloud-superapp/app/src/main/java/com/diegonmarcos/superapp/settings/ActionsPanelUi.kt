package com.diegonmarcos.superapp.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.launcher.Sections
import com.diegonmarcos.superapp.ui.Haptics
import com.diegonmarcos.superapp.uikit.KitQsColumn
import com.diegonmarcos.superapp.uikit.KitQsContainer
import com.diegonmarcos.superapp.uikit.KitQsMultiColumnCard
import com.diegonmarcos.superapp.uikit.KitQsPanel
import com.diegonmarcos.superapp.uikit.KitQsPillTile
import com.diegonmarcos.superapp.uikit.KitQsRoundButton
import com.diegonmarcos.superapp.uikit.KitQsRoundButtonRow
import com.diegonmarcos.superapp.uikit.KitQsSlider
import com.diegonmarcos.superapp.uikit.KitQsToggle
import com.diegonmarcos.superapp.uikit.KitQsToggleGrid
import com.diegonmarcos.superapp.uikit.KitQsTwoColumns
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/*
 * #2169 The Actions panel, drawn: every block is one shared libs:ui-kit component (KitQuickSettings.kt) and every item is drawn by the
 * block its PanelKind names. Actions > All draws all of them (the Samsung One UI quick panel, data-dense); each topic page draws its own
 * items with the same blocks. What an item shows and does comes from a PanelSource, never from a value held here, so a tile can only
 * say what the source says. Unknown is "—" (never a fake "on").
 */

/** What the source knows about one item right now. [on] null = unknown. [status] replaces the default On / Off / — line. */
data class PanelState(
    val on: Boolean? = null,
    val status: String? = null,
    val detail: String = "",
    val blocked: String = "",
    val level: Int? = null,
) {
    /** The first status word: the source's own, else On / Off, else the dash of an unknown. */
    val statusText: String get() = status ?: when (on) { true -> "On"; false -> "Off"; null -> UNKNOWN }
}

/** The dash shown wherever a state cannot be read. */
const val UNKNOWN = "—"

/** Where the panel reads and writes. The live one reads the device; a test stands a fake here. */
interface PanelSource {
    fun state(item: PanelItem): PanelState
    /** a tap: toggle, pick, press */
    fun tap(item: PanelItem)
    /** a long press: the detail (the system screen behind the control) */
    fun longPress(item: PanelItem)
    /** a slider released at [value], or a stepper moved to it */
    fun setLevel(item: PanelItem, value: Int)
    /** the two status lines of a status column */
    fun info(item: PanelItem): List<String>
    /** #2177 what the media player card shows right now (the real session, or why there is none) */
    fun media(): PanelMedia = PanelMedia.NONE
    /** #2177 a press on the media card's transport */
    fun media(cmd: PanelMediaCmd) {}
    /** #2177 a press on the header's edit / power / settings button */
    fun header(button: PanelHeader) {}
}

/** #2177 The media player card's reading: the session's title and artist, or [reason] when there is no session to drive. */
data class PanelMedia(val title: String, val subtitle: String, val playing: Boolean, val reason: String = "") {
    companion object { val NONE = PanelMedia("", "", false, "No media session is active") }
}

enum class PanelMediaCmd { PREV, PLAY_PAUSE, NEXT, OPEN }

/** The three buttons at the right of the One UI panel's header. */
enum class PanelHeader { EDIT, POWER, SETTINGS }

/** The test tags of the panel: the legacy tag of an item where the old pages had one, so nothing that found a tile loses it. */
object PanelTags {
    fun tile(i: PanelItem): String = when (i.origin) {
        PanelOrigin.CONTROL -> "control:tile:${i.id}"
        PanelOrigin.TOGGLE -> "toggle:${i.id}"
        PanelOrigin.MASTER -> "master:${i.label}"
        PanelOrigin.BRIGHTNESS, PanelOrigin.VOLUME, PanelOrigin.SCALE, PanelOrigin.SAVER_TIMEOUT -> "slider:${i.label}"
        PanelOrigin.PRESET -> "slider:preset:${i.label}"
        PanelOrigin.DEFAULT_LAUNCHER -> "launcher:default-cta"
        else -> "qp:${i.kind.name.lowercase()}:${i.id}"
    }
    fun disc(i: PanelItem): String = when (i.origin) {
        PanelOrigin.CONTROL -> "control:badge:${i.id}"
        PanelOrigin.TOGGLE -> "toggle:badge:${i.id}"
        else -> "qp:disc:${i.id}"
    }
    fun light(i: PanelItem): String = if (i.origin == PanelOrigin.CONTROL) "control:light:${i.id}" else "qp:status:${i.id}"
    const val TOGGLES = "qp:container:toggles"
    const val INFO = "qp:info"
    fun section(i: PanelItem) = "qp:section:${i.id}"
    fun block(name: String) = "qp:block:$name"
}

/** The words after a slider's label: the level as the owner reads it. */
fun levelText(item: PanelItem, level: Int?): String {
    if (level == null) return UNKNOWN
    return when (item.origin) {
        PanelOrigin.BRIGHTNESS -> "${(level * 100f / (item.max - item.min).coerceAtLeast(1)).toInt()}%"
        PanelOrigin.VOLUME -> "$level%"
        PanelOrigin.SAVER_TIMEOUT -> if (level == 0) "never" else "${level}s"
        else -> level.toString()
    }
}

/** The second line of a pill or launcher tile: the status word and what was read, joined. */
fun secondLine(item: PanelItem, st: PanelState): String =
    listOf(if (item.kind == PanelKind.LAUNCH && st.detail.isNotBlank()) "" else st.statusText, st.detail)
        .filter { it.isNotBlank() }.joinToString(" · ")

@Composable
internal fun iconOf(name: String): Painter? {
    if (name.isBlank()) return null
    return painterResource(Sections.iconResFor(LocalContext.current, name))
}

/** A node's spoken sentence: its name, then its state. */
internal fun Modifier.said(label: String, status: String): Modifier =
    semantics(mergeDescendants = true) { contentDescription = "$label: $status"; stateDescription = status }

/**
 * THE panel. [items] are the items of the page (all of them for Actions > All); [section] draws the body of a SECTION item; [adbCard] is
 * the ADB shell status card, drawn first when given; [columns] is the round container's width (5 wide, 4 narrow). Every item is drawn once.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ActionsPanelContent(
    items: List<PanelItem>,
    source: PanelSource,
    columns: Int,
    modifier: Modifier = Modifier,
    adbCard: (@Composable () -> Unit)? = null,
    section: @Composable (PanelItem) -> Unit = {},
) {
    val layout = ActionsPanel.layout(items)
    val byId = items.associateBy { it.id }
    KitQsPanel(modifier) {
        if (adbCard != null) adbCard()
        // ── wide pill tiles, about two per row ──
        if (layout.pills.isNotEmpty()) Column(Modifier.testTag(PanelTags.block("pills"))) {
            KitQsTwoColumns(layout.pills) { item, m -> PillTile(item, source, m) }
        }
        // ── one rounded container of round icon toggles, 5 per row wide / 4 narrow ──
        if (layout.rounds.isNotEmpty()) KitQsToggleGrid(layout.rounds, Modifier.testTag(PanelTags.TOGGLES), columns = columns) { item, m ->
            RoundCell(item, source, m)
        }
        // ── slider pills with the level fill, a round toggle on the right ──
        for (s in layout.sliders) SliderPill(s, byId[s.pair], source)
        // ── the split card: three columns, thin dividers ──
        if (layout.infos.isNotEmpty()) {
            val cols = layout.infos.map { i ->
                val lines = source.info(i).take(2).let { it + List(2 - it.size) { UNKNOWN } }
                KitQsColumn(i.label, lines, tag = PanelTags.tile(i), icon = iconOf(i.icon))
            }
            KitQsMultiColumnCard(cols, Modifier.testTag(PanelTags.INFO))
        }
        // ── two-line pill tiles of the launcher actions ──
        if (layout.launch.isNotEmpty()) KitQsTwoColumns(layout.launch) { item, m -> LaunchTile(item, source, m) }
        // ── the sections that keep their own rows ──
        for (s in layout.sections) KitQsContainer(Modifier.testTag(PanelTags.section(s))) {
            Text(s.label.uppercase(), color = LocalKitPalette.current.accent, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
            section(s)
        }
        // ── a bottom row of round icon buttons ──
        if (layout.buttons.isNotEmpty()) KitQsRoundButtonRow(Modifier.testTag(PanelTags.block("buttons"))) {
            for (b in layout.buttons) RoundButton(b, source)
        }
    }
}

/** A wide pill: round disc (accent when on), title, then the live status; a stepper rides its right end. Tap toggles, long-press opens the detail. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PillTile(item: PanelItem, source: PanelSource, modifier: Modifier) {
    val view = LocalView.current
    val st = source.state(item)
    val stepper = item.origin == PanelOrigin.STEPPER
    val line = if (stepper) item.subtitle else secondLine(item, st)
    // a stepper keeps its own two buttons reachable one by one, so its tile is not merged into one node
    val tile = (if (stepper) modifier else modifier.said(item.label, st.statusText)).testTag(PanelTags.tile(item))
    KitQsPillTile(
        item.label, line, iconOf(item.icon), st.on == true, tile,
        discModifier = Modifier.testTag(PanelTags.disc(item)),
        enabled = st.blocked.isEmpty(),
        onLongClickLabel = "Open settings",
        onLongClick = if (stepper) null else ({ Haptics.tap(view); source.longPress(item) }),
        onClick = if (stepper) null else ({ Haptics.tap(view); source.tap(item) }),
        trailing = if (!stepper) null else ({
            Stepper(item, st, source)
        }),
        below = if (st.blocked.isEmpty()) null else ({
            Text(st.blocked, color = colorResource(R.color.control_blocked), fontSize = 9.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("control:note:${item.id}"))
        }),
    )
}

/** The − readout + of a stepper pill (icons per row), the same tags the old page had. */
@Composable
internal fun androidx.compose.foundation.layout.RowScope.Stepper(item: PanelItem, st: PanelState, source: PanelSource) {
    val view = LocalView.current
    val p = LocalKitPalette.current
    val cur = st.level
    fun step(delta: Int) {
        val base = cur ?: return
        val next = (base + delta).coerceIn(item.min, item.max)
        if (next == base) return
        Haptics.tap(view)
        source.setLevel(item, next)
    }
    KitQsRoundButton(null, "Fewer icons per row", Modifier.testTag("stepper:${item.label}:Fewer icons per row"), text = "−", size = 32.dp) { step(-1) }
    Text(cur?.toString() ?: UNKNOWN, color = p.accent, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
        modifier = Modifier.width(36.dp).testTag("stepper:readout:${item.label}"))
    KitQsRoundButton(null, "More icons per row", Modifier.testTag("stepper:${item.label}:More icons per row"), text = "+", size = 32.dp) { step(1) }
}

/** One round icon toggle of the container, a tiny label under it and its status. Tap toggles, long-press opens the detail. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RoundCell(item: PanelItem, source: PanelSource, modifier: Modifier) {
    val view = LocalView.current
    val p = LocalKitPalette.current
    val st = source.state(item)
    val gesture = modifier.said(item.label, st.statusText)
        .then(if (st.blocked.isNotEmpty()) Modifier else Modifier.combinedClickable(
            onLongClickLabel = "Open settings",
            onLongClick = { Haptics.tap(view); source.longPress(item) },
            onClick = { Haptics.tap(view); source.tap(item) }))
        .testTag(PanelTags.tile(item))
    KitQsToggle(item.label, iconOf(item.icon), st.on == true, gesture, discModifier = Modifier.testTag(PanelTags.disc(item)), discSize = 30.dp) {
        Text(st.statusText, color = if (st.on == true) p.accent else p.textSecondary, fontSize = 9.sp, textAlign = TextAlign.Center,
            modifier = Modifier.testTag(PanelTags.light(item)))
        // what was read and the value it gave: a light that looks wrong explains itself (kept from the old tiles)
        if (st.detail.isNotBlank()) Text(st.detail, color = p.textSecondary, fontSize = 8.sp, lineHeight = 9.sp, maxLines = 2,
            textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("control:detail:${item.id}"))
        if (st.blocked.isNotEmpty()) Text(st.blocked, color = colorResource(R.color.control_blocked), fontSize = 9.sp, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("control:note:${item.id}"))
    }
}

/** A slider pill: the level fill, an icon and the label with the level; a round toggle on the right when [pair] is given. */
@Composable
internal fun SliderPill(item: PanelItem, pair: PanelItem?, source: PanelSource) {
    val view = LocalView.current
    val st = source.state(item)
    var drag by remember(item.id, st.level) { mutableStateOf<Int?>(st.level) }
    Column(Modifier.fillMaxWidth()) {
        KitQsSlider(
            "${item.label}  ${levelText(item, drag)}", drag ?: item.min, item.min, item.max,
            onValueChange = { drag = it.coerceIn(item.min, item.max) },
            onValueChangeFinished = { drag?.let { source.setLevel(item, it) } },
            barModifier = Modifier.testTag(PanelTags.tile(item)),
            icon = iconOf(item.icon),
            button = {
                if (pair != null) {
                    val ps = source.state(pair)
                    KitQsRoundButton(iconOf(pair.icon), "${pair.label}: ${ps.statusText}",
                        Modifier.testTag(PanelTags.tile(pair)).semantics { stateDescription = ps.statusText },
                        active = ps.on == true, enabled = ps.blocked.isEmpty()) { Haptics.tap(view); source.tap(pair) }
                } else {
                    KitQsRoundButton(null, "${item.label} ${levelText(item, drag)}", Modifier.testTag("slider:readout:${item.label}"),
                        active = true, text = levelText(item, drag))
                }
            },
        )
        if (item.subtitle.isNotBlank()) Text(item.subtitle, color = LocalKitPalette.current.textSecondary,
            style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 18.dp, top = 2.dp))
    }
}

/** A two-line pill tile of a launcher action: the title, then what it does or where it stands. */
@Composable
internal fun LaunchTile(item: PanelItem, source: PanelSource, modifier: Modifier) {
    val view = LocalView.current
    val st = source.state(item)
    val line = listOf(if (st.detail.isNotBlank()) st.detail else item.subtitle, if (st.on == true && st.detail.isBlank()) "Selected" else "")
        .filter { it.isNotBlank() }.joinToString(" · ")
    KitQsPillTile(item.label, line, iconOf(item.icon), st.on == true,
        modifier.said(item.label, st.statusText).testTag(PanelTags.tile(item)),
        discModifier = Modifier.testTag(PanelTags.disc(item)),
        onClick = { Haptics.tap(view); source.tap(item) })
}

/** A round icon button of the bottom row (a Scale size, an Android settings screen), its tiny label under it. */
@Composable
internal fun RoundButton(item: PanelItem, source: PanelSource) {
    val view = LocalView.current
    val st = source.state(item)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val preset = item.origin == PanelOrigin.PRESET
        KitQsRoundButton(if (preset) null else iconOf(item.icon), if (preset) "${item.label} (${item.arg})" else item.subtitle,
            Modifier.testTag(PanelTags.tile(item)), active = st.on == true, text = if (preset) item.arg else null) {
            Haptics.tap(view)
            if (preset) source.setLevel(item, item.arg.toInt()) else source.tap(item)
        }
        Text(item.label, color = LocalKitPalette.current.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}
