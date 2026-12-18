package com.diegonmarcos.superapp.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.ui.Haptics
import com.diegonmarcos.superapp.uikit.KitQs
import com.diegonmarcos.superapp.uikit.KitQsAction
import com.diegonmarcos.superapp.uikit.KitQsColumn
import com.diegonmarcos.superapp.uikit.KitQsCompactRow
import com.diegonmarcos.superapp.uikit.KitQsContainer
import com.diegonmarcos.superapp.uikit.KitQsDropdown
import com.diegonmarcos.superapp.uikit.KitQsExpandableGrid
import com.diegonmarcos.superapp.uikit.KitQsGroupLabel
import com.diegonmarcos.superapp.uikit.KitQsHeader
import com.diegonmarcos.superapp.uikit.KitQsMediaButton
import com.diegonmarcos.superapp.uikit.KitQsMediaCard
import com.diegonmarcos.superapp.uikit.KitQsMediumTile
import com.diegonmarcos.superapp.uikit.KitQsMultiColumnCard
import com.diegonmarcos.superapp.uikit.KitQsPanel
import com.diegonmarcos.superapp.uikit.KitQsRoundButtonRow
import com.diegonmarcos.superapp.uikit.KitQsToggle
import com.diegonmarcos.superapp.uikit.KitQsTwoColumns
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/*
 * #2177 Actions > All as the Samsung One UI quick panel, top to bottom: header (time, date, edit / power / settings), the two large Wi-Fi and
 * Bluetooth pills, the rounded block of round toggles (4 per row, 2 rows visible, a drag handle that expands it to the whole set), the
 * brightness and volume sliders with their dark-mode and mute buttons, the media player card, the SIM row (Calls | Messages | Mobile data),
 * the wide tiles (Smart View, Modes, Nearby devices, Device control) and the bottom row of small round shortcuts. Everything the page drew
 * before #2177 follows that, unchanged and in the same components: the ADB shell card, the Mobile data / WireGuard mesh / battery master
 * cards, the Cloud apps / Phone apps steppers, the other sliders, the launcher actions, the status card, the Battery Hunger / Display
 * sections (the animated Background is no section: its settings are rows of the dropdown), and every control and switch as one dense row of the collapsed-by-default "Background settings" dropdown.
 * Each topic page keeps [ActionsPanelContent]. Every state is the [PanelSource]'s: the same live reads as the topic pages.
 */
object OneUiPanel {
    /** The blocks, top to bottom: each is tagged [tag]. "more" is everything the page drew before, below the One UI part. */
    val ORDER = listOf("header", "pills", "toggles", "sliders", "media", "sim", "wide", "shortcuts", "more")
    fun tag(block: String) = "qs:block:$block"

    val PILLS = listOf("wifi", "bluetooth")
    /** The 8 toggles of the two visible rows, in One UI's order (mobile data, cast, DND, airplane, torch, power saving, lock, location). */
    val TOGGLES_FIRST = listOf("mobile_data", ActionsPanel.QUICK_CAST, "dnd", "airplane_mode", "torch", "power_saving", ActionsPanel.QUICK_LOCK, "location")
    /** What the drag handle adds: the rest of the quick toggles, all real controls. */
    val TOGGLES_MORE = listOf("hotspot", "nfc", "rotation_lock", "auto_brightness", "super_power_saving", "firewall", "always_on_vpn", "private_dns", "vpn",
        "haptics", "all_anim", "keep_screen_on", "floating_nav", "auto_update", "wireless_debugging")
    val SLIDERS = listOf(ActionsPanel.BRIGHTNESS, ActionsPanel.VOLUME)
    val SIM = listOf(ActionsPanel.INFO_CALLS, ActionsPanel.INFO_SMS, ActionsPanel.INFO_DATA)
    val WIDE = listOf(ActionsPanel.OPEN_SMARTVIEW, ActionsPanel.OPEN_MODES, ActionsPanel.OPEN_NEARBY, ActionsPanel.OPEN_DEVICES)
    const val DROPDOWN = "qs:dropdown:background"
    const val HANDLE = "qs:handle"
    const val ROWS_VISIBLE = 2
    const val COLUMNS = 4

    class Plan(
        val pills: List<PanelItem>, val toggles: List<PanelItem>, val sliders: List<PanelItem>, val sim: List<PanelItem>, val wide: List<PanelItem>,
        val shortcuts: List<PanelItem>,
        /** below the One UI part */
        val morePills: List<PanelItem>, val steppers: List<PanelItem>, val moreSliders: List<PanelItem>, val launch: List<PanelItem>,
        val status: List<PanelItem>, val sections: List<PanelItem>,
        /** every control and switch, the rows of the dropdown */
        val settings: List<PanelItem>,
    )

    fun plan(items: List<PanelItem>): Plan {
        val byId = items.associateBy { it.id }
        fun ids(l: List<String>) = l.mapNotNull { byId[it] }
        val paired = items.filter { it.kind == PanelKind.SLIDER }.map { it.pair }.filter { it.isNotBlank() }.toSet()
        val layout = ActionsPanel.layout(items)
        val top = (PILLS + SLIDERS + SIM + WIDE).toSet()
        return Plan(
            pills = ids(PILLS), toggles = ids(TOGGLES_FIRST + TOGGLES_MORE), sliders = ids(SLIDERS), sim = ids(SIM), wide = ids(WIDE),
            shortcuts = layout.buttons,
            morePills = layout.pills.filter { it.origin != PanelOrigin.STEPPER && it.id !in top },
            steppers = layout.pills.filter { it.origin == PanelOrigin.STEPPER },
            moreSliders = layout.sliders.filter { it.id !in top },
            launch = layout.launch.filter { it.id !in top },
            status = layout.infos.filter { it.id !in top },
            sections = layout.sections,
            settings = layout.rounds.filter { it.id !in paired },
        )
    }

    /**
     * Every item the plan draws (the quick toggles of the block are a second view of the same item as their dropdown row, like Battery
     * Hungers; the paired round items, dark mode and mute, ride their slider): the parity proof of the layout.
     */
    fun drawnIds(items: List<PanelItem>): List<String> {
        val p = plan(items)
        val paired = items.filter { it.kind == PanelKind.SLIDER }.mapNotNull { s -> s.pair.takeIf { it.isNotBlank() && items.any { i -> i.id == it } } }
        return (p.pills + p.sliders + p.sim + p.wide + p.shortcuts + p.morePills + p.steppers + p.moreSliders + p.launch + p.status + p.sections +
            p.settings + p.toggles).map { it.id } + paired
    }

    /** The heading of a dropdown group of rows: the topic page the rows live on in the Actions row. */
    fun groupOf(item: PanelItem): String = item.topic?.label ?: "Other"
}

private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, d MMM")

/** Actions > All: the One UI quick panel. [adbCard] and [section] are the same hosts the topic pages use. */
@Composable
fun OneUiPanelContent(
    items: List<PanelItem>,
    source: PanelSource,
    modifier: Modifier = Modifier,
    adbCard: (@Composable () -> Unit)? = null,
    section: @Composable (PanelItem) -> Unit = {},
) {
    val plan = OneUiPanel.plan(items)
    val byId = items.associateBy { it.id }
    var gridOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    KitQsPanel(modifier) {
        // ── header ──
        Header(source)
        // ── Wi-Fi and Bluetooth, the two large pills ──
        if (plan.pills.isNotEmpty()) Column(Modifier.testTag(OneUiPanel.tag("pills"))) {
            KitQsTwoColumns(plan.pills) { item, m -> PillTile(item, source, m) }
        }
        // ── the round toggles, 4 per row, 2 rows, the drag handle ──
        if (plan.toggles.isNotEmpty()) KitQsExpandableGrid(
            plan.toggles, gridOpen, { gridOpen = it }, Modifier.testTag(OneUiPanel.tag("toggles")), Modifier.testTag(OneUiPanel.HANDLE),
            columns = OneUiPanel.COLUMNS, collapsedRows = OneUiPanel.ROWS_VISIBLE,
        ) { item, m -> QuickCell(item, source, m) }
        // ── brightness + dark mode, volume + mute ──
        if (plan.sliders.isNotEmpty()) Column(Modifier.testTag(OneUiPanel.tag("sliders")), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (s in plan.sliders) SliderPill(s, byId[s.pair], source)
        }
        // ── the media player card ──
        MediaCard(source)
        // ── the SIM row: Calls | Messages | Mobile data ──
        if (plan.sim.isNotEmpty()) KitQsMultiColumnCard(columnsOf(plan.sim, source), Modifier.testTag(OneUiPanel.tag("sim")))
        // ── the wide tiles: Smart View, Modes, Nearby devices, Device control ──
        if (plan.wide.isNotEmpty()) Column(Modifier.testTag(OneUiPanel.tag("wide"))) {
            KitQsTwoColumns(plan.wide) { item, m -> WideTile(item, source, m) }
        }
        // ── the bottom row of small round shortcuts ──
        if (plan.shortcuts.isNotEmpty()) KitQsRoundButtonRow(Modifier.testTag(OneUiPanel.tag("shortcuts"))) {
            for (b in plan.shortcuts) RoundButton(b, source)
        }

        // ── below: everything the page drew before #2177, in the same components ──
        Column(Modifier.testTag(OneUiPanel.tag("more")), verticalArrangement = Arrangement.spacedBy(KitQs.gap)) {
            if (adbCard != null) adbCard()
            if (plan.morePills.isNotEmpty()) KitQsTwoColumns(plan.morePills) { item, m -> PillTile(item, source, m) }
            if (plan.steppers.isNotEmpty()) KitQsTwoColumns(plan.steppers) { item, m -> PillTile(item, source, m) }
            for (s in plan.moreSliders) SliderPill(s, byId[s.pair], source)
            if (plan.launch.isNotEmpty()) KitQsTwoColumns(plan.launch) { item, m -> LaunchTile(item, source, m) }
            if (plan.status.isNotEmpty()) KitQsMultiColumnCard(columnsOf(plan.status, source), Modifier.testTag(PanelTags.INFO))
            if (plan.settings.isNotEmpty()) SettingsDropdown(plan.settings, source, settingsOpen) { settingsOpen = !settingsOpen }
            for (s in plan.sections) KitQsContainer(Modifier.testTag(PanelTags.section(s))) {
                Text(s.label.uppercase(), color = LocalKitPalette.current.accent, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
                section(s)
            }
        }
    }
}

@Composable
private fun columnsOf(infos: List<PanelItem>, source: PanelSource): List<KitQsColumn> = infos.map { i ->
    val lines = source.info(i).take(2).let { it + List(2 - it.size) { UNKNOWN } }
    KitQsColumn(i.label, lines, tag = PanelTags.tile(i), icon = iconOf(i.icon))
}

@Composable
private fun Header(source: PanelSource) {
    val view = LocalView.current
    val now by produceState(LocalDateTime.now()) { while (true) { value = LocalDateTime.now(); delay(15_000) } }
    fun act(b: PanelHeader) { Haptics.tap(view); source.header(b) }
    KitQsHeader(
        now.format(TIME), now.format(DATE),
        listOf(
            KitQsAction(iconOf("ic_qs_edit"), "Edit the quick panel", Modifier.testTag("qs:header:edit")) { act(PanelHeader.EDIT) },
            KitQsAction(iconOf("ic_act_power"), "Power: lock the screen", Modifier.testTag("qs:header:power")) { act(PanelHeader.POWER) },
            KitQsAction(iconOf("ic_settings"), "Android settings", Modifier.testTag("qs:header:settings")) { act(PanelHeader.SETTINGS) },
        ),
        Modifier.testTag(OneUiPanel.tag("header")), Modifier.testTag("qs:header:time"),
    )
}

/** The media player card: the live session's title and artist (or the reason there is none), previous / play-pause / next. */
@Composable
private fun MediaCard(source: PanelSource) {
    val view = LocalView.current
    val m = source.media()
    fun press(c: PanelMediaCmd) { Haptics.tap(view); source.media(c) }
    KitQsMediaCard(
        m.title.ifBlank { "Nothing playing" }, m.subtitle.ifBlank { m.reason }, iconOf("ic_qs_music"), m.playing,
        listOf(
            KitQsMediaButton(iconOf("ic_qs_prev"), "Previous", Modifier.testTag("qs:media:prev")) { press(PanelMediaCmd.PREV) },
            KitQsMediaButton(iconOf(if (m.playing) "ic_qs_pause" else "ic_nav_play"), if (m.playing) "Pause" else "Play",
                Modifier.testTag("qs:media:play"), active = m.playing) { press(PanelMediaCmd.PLAY_PAUSE) },
            KitQsMediaButton(iconOf("ic_qs_next"), "Next", Modifier.testTag("qs:media:next")) { press(PanelMediaCmd.NEXT) },
        ),
        Modifier.testTag(OneUiPanel.tag("media")),
        onClick = { source.media(PanelMediaCmd.OPEN) },
    )
}

/** One round toggle of the One UI block: the disc and its name; the state shows in the disc, a dash appears only when it cannot be read. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickCell(item: PanelItem, source: PanelSource, modifier: Modifier) {
    val view = LocalView.current
    val p = LocalKitPalette.current
    val st = source.state(item)
    val gesture = modifier.said(item.label, st.statusText)
        .then(if (st.blocked.isNotEmpty()) Modifier else Modifier.combinedClickable(
            onLongClickLabel = "Open settings",
            onLongClick = { Haptics.tap(view); source.longPress(item) },
            onClick = { Haptics.tap(view); source.tap(item) }))
        .testTag("qs:cell:${item.id}")
    KitQsToggle(item.label, iconOf(item.icon), st.on == true, gesture, discModifier = Modifier.testTag("qs:disc:${item.id}"), discSize = 44.dp) {
        if (st.on == null || st.blocked.isNotEmpty()) Text(if (st.blocked.isNotEmpty()) st.blocked else UNKNOWN,
            color = if (st.blocked.isNotEmpty()) colorResource(R.color.control_blocked) else p.textSecondary, fontSize = 9.sp, maxLines = 1,
            textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    }
}

/** A wide tile of the One UI panel: Smart View, Modes, Nearby devices, Device control. */
@Composable
private fun WideTile(item: PanelItem, source: PanelSource, modifier: Modifier) {
    val view = LocalView.current
    val st = source.state(item)
    val line = st.detail.ifBlank { item.subtitle }
    KitQsMediumTile(item.label, line, iconOf(item.icon), st.on == true, modifier.said(item.label, st.statusText).testTag(PanelTags.tile(item)),
        onClick = { Haptics.tap(view); source.tap(item) })
}

/**
 * Every control and switch of the page as one dense row each, grouped by the topic page it lives on. Collapsed by default: one header
 * line saying how many are on; open, one tap switches a row, a long press opens its system screen, and each row shows its state word
 * and what was read (the source) on one line.
 */
@Composable
private fun SettingsDropdown(settings: List<PanelItem>, source: PanelSource, open: Boolean, onToggle: () -> Unit) {
    val on = settings.count { source.state(it).on == true }
    KitQsDropdown("Background settings", "$on of ${settings.size} on", open, onToggle, headerModifier = Modifier.testTag(OneUiPanel.DROPDOWN)) {
        var last = ""
        for (item in settings.sortedBy { it.topic?.ordinal ?: Int.MAX_VALUE }) {
            val g = OneUiPanel.groupOf(item)
            if (g != last) { KitQsGroupLabel(g); last = g }
            SettingRow(item, source)
        }
    }
}

@Composable
private fun SettingRow(item: PanelItem, source: PanelSource) {
    val view = LocalView.current
    val st = source.state(item)
    val detail = st.blocked.ifBlank { st.detail }.ifBlank { if (item.origin == PanelOrigin.TOGGLE) "Launcher switch" else "" }
    KitQsCompactRow(
        item.label, st.statusText, detail, iconOf(item.icon), st.on == true,
        Modifier.said(item.label, st.statusText).testTag(PanelTags.tile(item)),
        discModifier = Modifier.testTag(PanelTags.disc(item)),
        statusModifier = Modifier.testTag(PanelTags.light(item)),
        enabled = st.blocked.isEmpty(),
        onLongClickLabel = "Open settings",
        onLongClick = { Haptics.tap(view); source.longPress(item) },
        onClick = { Haptics.tap(view); source.tap(item) },
    )
}
