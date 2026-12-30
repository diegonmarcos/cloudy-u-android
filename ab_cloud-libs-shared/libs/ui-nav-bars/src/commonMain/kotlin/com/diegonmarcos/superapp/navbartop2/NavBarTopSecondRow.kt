package com.diegonmarcos.superapp.navbartop2

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse
import com.diegonmarcos.superapp.bottomnav.NavGroup
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavUiDecl
import com.diegonmarcos.superapp.bottomnav.PageTabsTags
import com.diegonmarcos.superapp.bottomnav.TabSurface
import com.diegonmarcos.superapp.navbartop1.platformChromeBarVisibility
import com.diegonmarcos.superapp.navbartop1.platformConfigsMemory
import com.diegonmarcos.superapp.navbartop1.platformCurrentNavUi
import com.diegonmarcos.superapp.navbartop1.platformTestTagsAsResourceId
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.themebg.ThemeColors

/**
 * The second row's sizes (#1154). It holds the CHILDREN of the bottom nav's page, so it is drawn clearly smaller
 * than [com.diegonmarcos.superapp.navbarbottom.BottomSpec]: a tab is [TAB_HEIGHT] against the nav's 56dp cell
 * (0.64), its glyph [ICON] against 24dp (0.67) and its name [LABEL] against 12sp (0.75, above the 8sp legibility
 * floor of the fleet). [SCALE_MAX] is the ratio ceiling NavBarTopSecondRowTest holds all three to.
 */
public object SecondRowSpec {
    public val TAB_HEIGHT: Dp = 36.dp
    /** Scrolled down (#1157): icons only, a shorter tab. */
    public val COMPACT_TAB_HEIGHT: Dp = 28.dp
    public val ICON: Dp = 16.dp
    public val LABEL: TextUnit = 9.sp
    public const val SCALE_MAX: Float = 0.75f
    public val STRIP_RADIUS: Dp = 14.dp
    /** The selected tab is a rounded RECTANGLE, never a circle or a full pill. */
    public val TAB_RADIUS: Dp = 10.dp
    public val TAB_MIN_WIDTH: Dp = 40.dp
    public val SELECTED_PAD_H: Dp = 12.dp
    public val IDLE_PAD_H: Dp = 8.dp
    public val STRIP_PAD_V: Dp = 4.dp
    public val SIDE: Dp = 8.dp
    public val TOP_INSET: Dp = 10.dp
    public val BOTTOM_INSET: Dp = 10.dp
}

/** The strip's test tags: the SAME strings as libs:bottomnav's [PageTabsTags], so an app's tests that find a tab by them still do. */
public object SecondRowTags {
    public const val STRIP: String = PageTabsTags.STRIP
    public fun tab(id: String): String = PageTabsTags.tab(id)
    public fun icon(id: String): String = PageTabsTags.icon(id)
    public fun label(id: String): String = PageTabsTags.label(id)
}

/**
 * A sub-page asked for from OUTSIDE the strip (the first row's hierarchy dropdown). The strip of the page shown selects it when
 * it holds it, or the tab that contains it (a container) and leaves the request pending for the strip one level down, so
 * a pick of "Buro > Fin > Accounts" walks the strips without any app state being hoisted.
 */
public class SubPageRequests {
    public var pending: String? by mutableStateOf(null)
        private set
    public fun request(pageId: String) { pending = pageId; lastRequested = pageId }
    public fun consume() { pending = null }
    private var lastRequested: String? by mutableStateOf(null)

    // The page each strip on screen now shows: the first row's title path reads it, so the path follows a pick from a strip or the
    // dropdown without the app hoisting its sub-page state. Strips on one page that show pages of the SAME depth (two pill rows) are
    // ordered by when each last changed, and the page the last request named goes last: the title follows the strip the reader used.
    private val shownBy = androidx.compose.runtime.mutableStateMapOf<Any, String>()
    private val changeOrder = ArrayList<Any>()
    public fun reportShown(strip: Any, pageId: String?) {
        if (pageId == null) { clearShown(strip); return }
        if (shownBy[strip] != pageId) { changeOrder.remove(strip); changeOrder.add(strip); if (pageId != lastRequested) lastRequested = null }
        shownBy[strip] = pageId
    }
    public fun clearShown(strip: Any) { shownBy.remove(strip); changeOrder.remove(strip) }
    /** The ids the strips on screen show (outermost and inner strips alike), the one the reader used last at the end. */
    public fun shownIds(): List<String> {
        val ordered = changeOrder.mapNotNull { shownBy[it] }.ifEmpty { shownBy.values.toList() }
        val last = lastRequested
        return if (last != null && last in ordered) ordered.filter { it != last } + last else ordered
    }
}

/** A strip tells the enclosing [SubPageRequests] which page it shows, for as long as it is composed. */
@Composable
internal fun ReportShownPage(selectedId: String?) {
    val requests = LocalSubPageRequests.current ?: return
    val key = remember { Any() }
    androidx.compose.runtime.DisposableEffect(requests, key, selectedId) {
        requests.reportShown(key, selectedId)
        onDispose { requests.clearShown(key) }
    }
}

/** The enclosing [SubPageRequests]; null outside libs:ui-nav-bars's scaffold (a strip then ignores requests). */
public val LocalSubPageRequests = staticCompositionLocalOf<SubPageRequests?> { null }

/** [id] is this page or sits anywhere below it. */
internal fun NavPage.holds(id: String): Boolean = this.id == id || pages.any { it.holds(id) }

/**
 * #2141 THE ONE SELECTION RULE of every strip: a tab is highlighted when it is the selected page OR a container whose descendant is the selected
 * one (Workflow while its Running leaf is shown), so a container is marked at its own level while its leaf is marked at the level below.
 * Same default for every app and page; an app passes only the selected id (leaf or container).
 */
internal fun NavPage.isOn(selectedId: String?): Boolean = selectedId != null && holds(selectedId)

/**
 * THE second top row of every app (#1154): the sub-pages of the bottom nav's page as small tabs. The free width is
 * shared SpaceEvenly, so one tab sits centred and several have equal gaps between them and to both borders. The
 * selected tab is a rounded rectangle with a neutral ink fill and a bold ink label ([SecondRowTone], #1852); every tab shows its
 * name next to its glyph (#1159), and scrolled down only the selected one does. [iconFor] may override a page's glyph; by default it is the page's declared icon (SecondRowIcons).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
public fun NavBarTopSecondRow(
    pages: List<NavPage>,
    selectedId: String?,
    onSelect: (NavPage) -> Unit,
    modifier: Modifier = Modifier,
    /** The app's light/dark mode: picks the shared palette (libs:theme-background). An app passes no colour. */
    dark: Boolean = true,
    onReselect: (NavPage) -> Unit = {},
    /** True: the strip clears the status bar and cutout (it sits at the very top of the window). */
    underTopChrome: Boolean = true,
    flushTop: Boolean = false,
    /** A page that is light (a white sheet): draws the light palette whatever [dark] says. Null = [dark]'s. */
    surface: TabSurface? = null,
    iconFor: @Composable (NavPage) -> Painter? = { null },
    /** Scrolled down (#1159): only the selected tab keeps its name and every tab is shorter. Default: the chrome's shared scroll state. */
    compact: Boolean = LocalNavChromeCollapse.current?.collapsed ?: false,
    /** HIDDEN scroll state (a downward drag in progress): the whole row is away. Default: the chrome's shared state. */
    hidden: Boolean = com.diegonmarcos.superapp.bottomnav.chromeHidden(),
) {
    // #1369 an app that declares nav_ui.actions = "drawer" keeps its launch pages in the Clean drawer's actions row, not here.
    val shown = NavUiDecl.stripPages(platformCurrentNavUi(), pages)
    if (shown.isEmpty()) return
    ReportShownPage(selectedId)
    val requests = LocalSubPageRequests.current
    val pending = requests?.pending
    LaunchedEffect(pending, shown, selectedId) {
        val want = pending ?: return@LaunchedEffect
        val target = shown.firstOrNull { it.holds(want) } ?: return@LaunchedEffect
        if (target.id == want) { requests?.consume(); if (target.id != selectedId) onSelect(target) }
        // #2449 a container already on (the page picked lies under it) is left alone: selecting it again opened its first page
        // over the pick (Cloud Store Workflow > Running landed back on Apps, Drive > Processes on Overview)
        else if (!target.isOn(selectedId)) onSelect(target)
        // #1760 the container is on screen: a container with a strip of its own (two or more pages) takes the request one level down, one
        // that has a single page draws no strip below, so the request was never consumed and the next tab the reader tapped was snapped
        // back to this container by it (Cloud C3 Ops: Orchestration, Health and Observability took no tap after Mail was picked)
        else if (target.pages.size < 2) requests?.consume()
    }
    // Clean mode (NavUiMode): the second row is GONE, its pages live in the left drawer; the pick above is still answered.
    if (NavUiDecl.plan(platformCurrentNavUi().mode).secondRow.not()) return
    val palette = when (surface) {
        TabSurface.Light -> ThemeBackground.colors(false)
        TabSurface.Dark -> ThemeBackground.colors(true)
        null -> ThemeBackground.colors(dark)
    }
    val density = LocalDensity.current
    val live = WindowInsets.statusBars.union(WindowInsets.displayCutout)
    val liveTop = if (underTopChrome && !flushTop) live.getTop(density) else 0
    val top = (if (flushTop) 0.dp else SecondRowSpec.TOP_INSET) + with(density) { liveTop.toDp() }
    val strip = RoundedCornerShape(SecondRowSpec.STRIP_RADIUS)
    val tab = RoundedCornerShape(SecondRowSpec.TAB_RADIUS)
    val tabHeight by animateDpAsState(if (compact) SecondRowSpec.COMPACT_TAB_HEIGHT else SecondRowSpec.TAB_HEIGHT, label = "secondrow_tab_height")
    // #2461 a Configs strip with pages of its own is two parents, App configs | Default configs, one shown at a time
    val split = configsSplit(shown)
    val memory = platformConfigsMemory()
    val parent = split?.let { s ->
        when {
            s.second.any { it.isOn(selectedId) } -> ConfigsParent.DEFAULT
            s.first.any { it.isOn(selectedId) } -> ConfigsParent.APP
            else -> ConfigsParent.entries.firstOrNull { it.name == memory.get("parent") } ?: ConfigsParent.APP
        }
    }
    LaunchedEffect(parent, selectedId) {
        if (parent != null && selectedId != null) { memory.put("parent", parent.name); memory.put(parent.name, selectedId) }
    }
    val rows = secondRowLines(if (split == null) shown else if (parent == ConfigsParent.APP) appRows(split.first) else split.second)
    // #2461 a strip with named rows (every Configs) starts each row's pages at the left, the app's unnamed row included
    val fromStart = rows.any { it.first().rowLabel.isNotEmpty() }
    // #2406 named rows: the label column is as wide as the widest name, so every row's "|" sits at the same x.
    val measurer = rememberTextMeasurer()
    val labels = rows.map { it.first().rowLabel }.filter { it.isNotEmpty() }
    val labelWidth = with(density) {
        groupLabelColumnWidth(labels.map { measurer.measure(groupIndexText(NavGroup(it, it, emptyList())), GroupLabelStyle, maxLines = 1, softWrap = false).size.width }).toDp()
    } + SecondRowSpec.SELECTED_PAD_H * 2
    platformChromeBarVisibility(hidden) {
    Column(modifier.platformTestTagsAsResourceId().fillMaxWidth().padding(top = top, bottom = SecondRowSpec.BOTTOM_INSET, start = SecondRowSpec.SIDE, end = SecondRowSpec.SIDE)
        // the strip's tag is on the node that scrolls: its one row, or (two rows, each scrolling alone) the box around them
        .then(if (rows.size > 1) Modifier.testTag(SecondRowTags.STRIP) else Modifier)
        .clip(strip).background(palette.top, strip).background(palette.tabStrip, strip).border(1.dp, palette.islandBorder, strip)
        .padding(vertical = SecondRowSpec.STRIP_PAD_V)) {
        val own = if (rows.size > 1) Modifier else Modifier.testTag(SecondRowTags.STRIP)
        if (split != null) ConfigsParentSwitch(parent!!, palette, tab) { to ->
            if (to != parent) {
                val pages = if (to == ConfigsParent.APP) split.first else split.second
                onSelect(pages.firstOrNull { it.id == memory.get(to.name) } ?: pages.first())
            }
        }
        rows.forEach { row ->
            val name = row.first().rowLabel
            if (name.isEmpty()) SecondRowLine(row, own, selectedId, onSelect, onReselect, compact, palette, tabHeight, tab, iconFor, fromStart)
            else Row(Modifier.fillMaxWidth().testTag(SecondRowGroupTags.row(name)), verticalAlignment = Alignment.CenterVertically) {
                GroupIndex(NavGroup(name, name, row), selectedId, onSelect, palette.island, palette.onIsland, palette.accentOnIsland, tabHeight, labelWidth)
                Text("|", color = palette.inkDim)
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    SecondRowLine(row, own, selectedId, onSelect, onReselect, compact, palette, tabHeight, tab, iconFor, fromStart)
                }
            }
        }
    }
    }
}

/** #2461 The two parents of a Configs strip. */
internal enum class ConfigsParent(val label: String, val tag: String) { APP("App configs", "cfgparent_app"), DEFAULT("Default configs", "cfgparent_default") }

/** (the app's own pages, the fleet's Default pages) when [shown] holds both, else null (no switcher). Every page is in exactly one. */
internal fun configsSplit(shown: List<NavPage>): Pair<List<NavPage>, List<NavPage>>? {
    val (def, own) = shown.partition { p -> com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.GROUPS.any { it.first == p.rowLabel && p.id in it.second } }
    return if (own.isEmpty() || def.isEmpty()) null else own to def
}

/** The app's pages under a named row when they are one unnamed row; rows the app declared stay as they are. */
private fun appRows(own: List<NavPage>): List<NavPage> =
    if (own.drop(1).none { it.rowBreakBefore } && own.all { it.rowLabel.isEmpty() }) own.map { it.copy(rowLabel = "App", rowRank = 1) } else own

@Composable
private fun ConfigsParentSwitch(shown: ConfigsParent, palette: ThemeColors, shape: androidx.compose.ui.graphics.Shape, onPick: (ConfigsParent) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = SecondRowSpec.SIDE).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        ConfigsParent.entries.forEach { p ->
            val on = p == shown
            Text(
                p.label,
                Modifier.clip(shape).then(if (on) Modifier.background(SecondRowTone.selectedFill(palette), shape) else Modifier)
                    .clickable(role = Role.Tab) { onPick(p) }
                    .semantics { selected = on; contentDescription = p.label }
                    .padding(horizontal = SecondRowSpec.SELECTED_PAD_H, vertical = 4.dp).testTag(p.tag),
                color = if (on) SecondRowTone.selectedInk(palette) else palette.inkDim,
                fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
            )
        }
    }
}

/**
 * The strip's rows: the unnamed pages first, split where one is declared `rowBreakBefore` (#2271); then (#2406) one row per
 * [NavPage.rowLabel], ordered by [NavPage.rowRank], each keeping the pages' own order. Every page is in exactly one row.
 */
internal fun secondRowLines(shown: List<NavPage>): List<List<NavPage>> {
    val plain = shown.filter { it.rowLabel.isEmpty() }
    val starts = listOf(0) + (1 until plain.size).filter { plain[it].rowBreakBefore }
    val unnamed = if (plain.isEmpty()) emptyList() else starts.mapIndexed { n, from -> plain.subList(from, starts.getOrElse(n + 1) { plain.size }) }
    return unnamed + shown.filter { it.rowLabel.isNotEmpty() }.groupBy { it.rowLabel }.values.sortedBy { it.first().rowRank }.map(::declaredOrder)
}

/** #2461 A row named after a [com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.GROUPS] group reads in that group's order; any other row is unchanged. */
private fun declaredOrder(row: List<NavPage>): List<NavPage> {
    val ids = com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.GROUPS.firstOrNull { it.first == row.first().rowLabel }?.second ?: return row
    return row.sortedBy { p -> ids.indexOf(p.id).let { if (it < 0) ids.size else it } }
}

/** One row of the strip: SpaceEvenly when roomy ([fromStart]: from the left), scrolling (and bringing its selected tab on screen) when crowded. */
@Composable
private fun SecondRowLine(
    shown: List<NavPage>,
    tagged: Modifier,
    selectedId: String?,
    onSelect: (NavPage) -> Unit,
    onReselect: (NavPage) -> Unit,
    compact: Boolean,
    palette: ThemeColors,
    tabHeight: Dp,
    tab: androidx.compose.ui.graphics.Shape,
    iconFor: @Composable (NavPage) -> Painter?,
    fromStart: Boolean,
) {
    val scroll = rememberScrollState()
    // #1831 the selected tab is brought on screen: a crowded row scrolled, and a tab picked elsewhere (a deep link, a page reached inside
    // another view) could sit off the edge with nothing on screen marked (Cloud Wiki's Chronos simulators at the end of its era tabs)
    val tabX = remember { androidx.compose.runtime.mutableStateMapOf<String, Int>() }
    val lead = with(LocalDensity.current) { SecondRowSpec.SIDE.roundToPx() * 3 }
    LaunchedEffect(selectedId, tabX[selectedId]) {
        val x = selectedId?.let { tabX[it] } ?: return@LaunchedEffect
        if (x < scroll.value || x > scroll.value + scroll.viewportSize - lead) scroll.animateScrollTo((x - lead).coerceAtLeast(0))
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    Row(
        Modifier.fillMaxWidth()
            .then(tagged)
            // A crowded row scrolls rather than clipping a tab; the free width of a roomy one is shared SpaceEvenly.
            .horizontalScroll(scroll)
            .widthIn(min = maxWidth)
            .selectableGroup()
            .semantics { collectionInfo = CollectionInfo(rowCount = 1, columnCount = shown.size) },
        horizontalArrangement = if (fromStart) Arrangement.Start else Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        shown.forEachIndexed { i, page ->
            // #1630 a declared group boundary: a "|" character (not a tab) just before this page.
            if (i > 0 && page.separatorBefore) Text("|", Modifier.testTag("secondrow_sep_" + page.id), color = palette.inkDim)
            androidx.compose.foundation.layout.Box(Modifier.onGloballyPositioned { c -> tabX[page.id] = c.positionInParent().x.toInt() }) {
            SecondRowTab(
                page, i, shown.size, page.isOn(selectedId),
                // #1159 at rest EVERY tab shows its name; scrolled down only the selected one does, and the tab is shorter.
                named = !compact || page.isOn(selectedId),
                palette = palette, tabHeight = tabHeight, tab = tab, iconFor = iconFor,
                onClick = { if (page.id == selectedId) onReselect(page) else onSelect(page) },
            )
            }
        }
    }
    }
}

/** #1852 the selected strip tab is neutral: a translucent ink fill and an ink label (bold), never the saturated violet ([ThemeColors.tabSelected] stays the palette token of the other chips). */
internal object SecondRowTone {
    fun selectedFill(p: ThemeColors): androidx.compose.ui.graphics.Color = p.ink.copy(alpha = 0.14f)
    fun selectedInk(p: ThemeColors): androidx.compose.ui.graphics.Color = p.ink
}

/** One tab of a strip: its icon, its name when [named], the selected one a filled rounded rectangle. Shared by every second-row mode. */
@Composable
internal fun SecondRowTab(
    page: NavPage,
    index: Int,
    count: Int,
    on: Boolean,
    named: Boolean,
    palette: ThemeColors,
    tabHeight: Dp,
    tab: androidx.compose.ui.graphics.Shape,
    iconFor: @Composable (NavPage) -> Painter?,
    onClick: () -> Unit,
) {
    val ink = if (on) SecondRowTone.selectedInk(palette) else palette.inkDim
    Row(
        Modifier.defaultMinSize(minWidth = SecondRowSpec.TAB_MIN_WIDTH).height(tabHeight)
            .clip(tab)
            .then(if (on) Modifier.background(SecondRowTone.selectedFill(palette), tab) else Modifier)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics {
                role = Role.Tab
                selected = on
                contentDescription = page.label
                collectionItemInfo = CollectionItemInfo(0, 1, index, 1)
            }
            .padding(horizontal = if (on) SecondRowSpec.SELECTED_PAD_H else SecondRowSpec.IDLE_PAD_H)
            .testTag(SecondRowTags.tab(page.id)),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // #1157 a tab ALWAYS draws its icon: the host's painter, else the declared Material symbol (never a letter).
        val painter = iconFor(page) ?: rememberVectorPainter(SecondRowIcons.vector(page.icon))
        // #1937 a page declared `emoji_only` draws its label alone (the label carries its own emoji): no glyph, so no default globe or link icon
        if (!page.emojiOnly) Icon(painter, null, Modifier.size(SecondRowSpec.ICON).testTag(SecondRowTags.icon(page.id)), tint = ink)
        AnimatedVisibility(
            named || page.emojiOnly, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally(),
        ) {
            Text(
                page.label, Modifier.padding(start = if (page.emojiOnly) 0.dp else 6.dp).testTag(SecondRowTags.label(page.id)),
                color = ink, fontSize = SecondRowSpec.LABEL, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
