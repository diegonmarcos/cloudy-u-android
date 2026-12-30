package com.diegonmarcos.superapp.navbartop1

import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.gestures.detectTapGestures
import com.diegonmarcos.superapp.bottomnav.navContext
import com.diegonmarcos.superapp.fleetconfigs.platformConfigsRequests
import com.diegonmarcos.superapp.fleetconfigs.FleetInlineConfigs
import com.diegonmarcos.superapp.fleetconfigs.FleetReleases
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
import com.diegonmarcos.superapp.bottomnav.ProfileRoutes
import com.diegonmarcos.superapp.bottomnav.ProfileCover
import com.diegonmarcos.superapp.bottomnav.ProfileAppIcon
import com.diegonmarcos.superapp.bottomnav.LocalAppRelease
import com.diegonmarcos.superapp.bottomnav.AppRelease
import com.diegonmarcos.superapp.bottomnav.AppProfileTags
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import com.diegonmarcos.superapp.uiicons.UiIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.bottomnav.AppTopBarController
import com.diegonmarcos.superapp.bottomnav.LocalNavUiSettings
import com.diegonmarcos.superapp.bottomnav.NavUiDecl
import com.diegonmarcos.superapp.bottomnav.appActionTarget
import com.diegonmarcos.superapp.bottomnav.cleanDrawerModel
import com.diegonmarcos.superapp.bottomnav.currentNavUi
import com.diegonmarcos.superapp.bottomnav.navTopRowFill
import com.diegonmarcos.superapp.bottomnav.AppTopBarLabels
import com.diegonmarcos.superapp.bottomnav.NavChromeScroll
import com.diegonmarcos.superapp.bottomnav.AppTopBarScaffold
import com.diegonmarcos.superapp.bottomnav.TopBarDecl
import com.diegonmarcos.superapp.bottomnav.TopBarSettings
import com.diegonmarcos.superapp.bottomnav.UrlUriBuildConfig
import com.diegonmarcos.superapp.bottomnav.UrlUriDecl
import com.diegonmarcos.superapp.bottomnav.appTopBarLabels
import com.diegonmarcos.superapp.bottomnav.rememberAppTopBarController
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.TopBarTags
import com.diegonmarcos.superapp.bottomnav.DropdownEntryRole
import com.diegonmarcos.superapp.bottomnav.NavTokens
import com.diegonmarcos.superapp.navbartop2.LocalSubPageRequests
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsScreen
import com.diegonmarcos.superapp.fleetconfigs.fleetConfigsEntryLabel
import com.diegonmarcos.superapp.navbartop2.SubPageRequests
import com.diegonmarcos.superapp.navbartop2.SecondRowIcons
import com.diegonmarcos.superapp.fleetconfigs.FleetHomeScreen
import com.diegonmarcos.superapp.fleetconfigs.FleetSettingsPage
import com.diegonmarcos.superapp.fleetconfigs.FleetBackHandler
import com.diegonmarcos.superapp.fleetconfigs.FleetSettingsBar
import com.diegonmarcos.superapp.fleetconfigs.FleetSettingsBody
import com.diegonmarcos.superapp.fleetconfigs.FleetSettingsRoute
import com.diegonmarcos.superapp.fleetconfigs.FleetWebShell
import com.diegonmarcos.superapp.fleetconfigs.appHomeSection
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.themebg.ThemeColors

/** Every number of the first row, in one place; NavBarTopFirstRowTest measures against these. */
public object TopFirstRowSpec {
    public val HEIGHT: Dp = 52.dp
    /** The touch target of each plain icon, and the glyph drawn in it (no circle behind it). */
    public val ICON_TARGET: Dp = 44.dp
    public val ICON: Dp = 24.dp
    /** #1842 the right-side icons (AI, Profile, Configs, the Url-Uri glyph) at the size of Android's own status-bar icons (17dp), the owner's bench being the Claude app's top bar. The touch target stays [ICON_TARGET]. */
    public val ICON_RIGHT: Dp = 17.dp
    public const val ICONS_RIGHT: Int = 3
    /** The right slot (AI, Profile, Configs); the title takes the rest of the row, from the left edge. */
    public val SLOT: Dp = ICON_TARGET * ICONS_RIGHT
    public val ISLAND_RADIUS: Dp = 20.dp
    public val ISLAND_PAD_H: Dp = 14.dp
    public val ISLAND_PAD_V: Dp = 7.dp
    public const val TITLE_SP: Int = 13
    /** The finite height bound the app's actions get inside the dropdown's own scroll: far more than a phone shows, so the dropdown scrolls them, and finite so their own scroll/LazyColumn cannot meet an infinite height. */
    public val ACTIONS_MAX_HEIGHT: Dp = 2000.dp
    public val DROPDOWN_WIDTH: Dp = 280.dp

    /** The widest the title island may be on a row of [rowWidth]: what the right slot leaves. */
    public fun islandMaxWidth(rowWidth: Dp): Dp = (rowWidth - SLOT).coerceAtLeast(0.dp)
}

/**
 * The row's test tags. They are the SAME strings as libs:bottomnav's [TopBarTags] (the row this one replaces), so an
 * app's tests that find the title or an action by [TopBarTags] still find it.
 */
public object TopFirstRowTags {
    public const val ROW: String = TopBarTags.BAR
    public const val ISLAND: String = TopBarTags.TITLE
    public const val AI: String = TopBarTags.AI
    /** #2484 the Home button. */
    public const val HOME: String = "navtop1_home"
    /** #2484 the Settings button (Profile and Configs live inside it); the tag the Configs button had, so the nav walk still finds it. */
    public const val SETTINGS: String = TopBarTags.CONFIGS
    public const val DROPDOWN: String = "navtop1_dropdown"
    /** The opaque [topChromeUnderlay] box the scaffold draws the first row on. */
    public const val UNDERLAY: String = "navtop1_underlay"
    /** The chevron that opens the dropdown when a tap on the title does something else (onTitleClick). */
    public const val MORE: String = "navtop1_more"
    public const val SEPARATOR_PAGES: String = "navtop1_sep_pages"
    public const val SEPARATOR_ACTIONS: String = "navtop1_sep_actions"
    /** #1850 the headers of the tree and the related pages, and of the page's own actions. */
    public const val HEADER_TREE: String = "navtop1_header_tree"
    public const val HEADER_SIBLINGS: String = "navtop1_header_siblings"
    public const val HEADER_ACTIONS: String = "navtop1_header_actions"
    public const val ACTIONS: String = "navtop1_actions"
    /** The shared "Configs > General" entry at the end of the dropdown (the nav UI card is a section of General). */
    public const val CONFIGS_GENERAL: String = "navtop1_configs_general"
    /** The shared "Configs > About" entry, after General. */
    public const val CONFIGS_ABOUT: String = "navtop1_configs_about"
    /** The former "Configs > UI" entry: the card moved into Configs > General, so the tag names that entry now. */
    public const val CONFIGS_UI: String = CONFIGS_GENERAL
    public fun crumb(index: Int): String = "navtop1_crumb_$index"
    public fun entry(id: String): String = "navtop1_entry_$id"
}

/**
 * #1850 the sections Parent Pages lists: the bottom pages, then every declared section that is not one yet (an off-bar section such as Tools or
 * Settings), so dropping the old "sections" list loses no destination. A "configs" section is skipped: Settings / Configs reaches it. Pure.
 */
internal fun mergedParentPages(bottom: List<NavSection>, declared: List<NavSection>): List<NavSection> =
    bottom + declared.filter { d -> d.id != "configs" && bottom.none { it.id == d.id } }

/** The ink role of a title-dropdown entry: the current page, an entry indented under the current level, else a parent. */
internal fun dropdownEntryRole(e: HierarchyEntry, currentDepth: Int): DropdownEntryRole = when {
    e.selected -> DropdownEntryRole.Selected
    e.depth > currentDepth -> DropdownEntryRole.Child
    else -> DropdownEntryRole.Parent
}

/** One row of the title dropdown: the bottom page (depth 0) or one of its sub-pages (depth 1..). */
public data class HierarchyEntry(
    val id: String,
    val label: String,
    val depth: Int,
    /** The bottom-nav section this entry belongs to. */
    val sectionId: String,
    /** On the path to the page now shown. */
    val selected: Boolean,
    /** The page itself is a launch hand-off, not a destination. */
    val action: String = "",
)

/**
 * The hierarchy the title dropdown shows: [section] (the bottom page) first, then its sub-pages depth-first, the SAME
 * tree the side menu lists. [currentPageId] marks the path to the page now shown (the section itself when null or
 * unknown). Pure, so the tree is testable without drawing.
 */
public fun titleHierarchy(section: NavSection, currentPageId: String?): List<HierarchyEntry> {
    val onPath = section.path(currentPageId).map { it.id }.toSet()
    val out = ArrayList<HierarchyEntry>()
    out += HierarchyEntry(section.id, section.label, 0, section.id, selected = onPath.isEmpty())
    fun walk(pages: List<NavPage>, depth: Int) {
        for (p in pages) {
            out += HierarchyEntry(p.id, p.label, depth, section.id, selected = p.id in onPath, action = p.action)
            walk(p.pages, depth + 1)
        }
    }
    walk(section.pages, 1)
    return out
}

/**
 * [hierarchy] with the selection moved to the page a strip on screen shows ([shown], from [SubPageRequests.shownIds]), so the title
 * path and the dropdown follow a pick made on a strip or from the dropdown even when the app keeps no sub-page state of its own.
 * The deepest shown page that is in [hierarchy] wins (the LAST of [shown] among equals, which is the strip used last), unless the app already marked a deeper page.
 * #2449 a deeper page on another branch than the page the reader used last (the last of [shown]) is a strip left composed behind the page on screen:
 * the used page wins (Cloud Me: "Pers / Geo / Stats" stayed in the title over Community). Pure.
 */
public fun hierarchyWithShown(hierarchy: List<HierarchyEntry>, shown: Collection<String>): List<HierarchyEntry> {
    if (shown.isEmpty()) return hierarchy
    val found = shown.mapNotNull { id -> hierarchy.indexOfFirst { it.depth > 0 && it.id == id }.takeIf { it >= 0 } }
    val deepest = found.asReversed().maxByOrNull { hierarchy[it].depth } ?: return hierarchy
    // [deepest] stays when the page used last is it or one of its containers
    var up = deepest
    var level = hierarchy[deepest].depth
    while (up > 0 && up != found.last()) {
        up--
        if (hierarchy[up].depth >= level) { if (up == found.last()) up = 0 } else level = hierarchy[up].depth
    }
    val idx = if (up == found.last()) deepest else found.last()
    val appDepth = hierarchy.filter { it.depth > 0 && it.selected }.maxOfOrNull { it.depth } ?: 0
    if (hierarchy[idx].depth < appDepth) return hierarchy
    val path = HashSet<Int>()
    var depth = hierarchy[idx].depth
    path += idx
    var k = idx - 1
    while (k >= 0 && depth > 1) { if (hierarchy[k].depth < depth) { depth = hierarchy[k].depth; if (depth > 0) path += k }; k-- }
    return hierarchy.mapIndexed { i, e -> if (e.depth == 0) e.copy(selected = false) else e.copy(selected = i in path) }
}

/**
 * #1842 (amendment 7) what the path dropdown needs to carry the Url-Uri structure (A Pages, B Tools): the app's bottom pages, its two slots,
 * what Home opens and the handlers of AI / Profile / Configs / a tools-slot entry. Null on [NavBarTopFirstRow]: the dropdown has no Url-Uri groups.
 */
public class UrlUriMenu(
    public val sections: List<NavSection>,
    public val decl: UrlUriDecl,
    public val defaultSection: String,
    public val onAi: () -> Unit,
    public val onProfile: () -> Unit,
    public val onConfigs: () -> Unit,
    public val onAction: (String) -> Unit,
)

/**
 * THE first row of every app (#1154): no hamburger; the title at the LEFT as a breadcrumb path ("{App} / {Section} / {Page}",
 * [titleNav]) in a rounded darker-gray box, truncated from the left with an ellipsis when long; a tap opens the dropdown:
 * the path with each segment tappable, a separator, the siblings and children of the page shown, and (second separator)
 * whatever the page declared through [extra] (the app's non-navigation actions); and plain Home, AI (sparkles) and Settings
 * icons at the right (#2484: "Url | Home AI Settings"). No icon sits inside a circle.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
public fun NavBarTopFirstRow(
    title: String,
    colors: ThemeColors,
    labels: AppTopBarLabels,
    hierarchy: List<HierarchyEntry>,
    onNavigate: (HierarchyEntry) -> Unit,
    onAi: () -> Unit,
    onHome: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    /** #1164 a host whose title IS an input (Cloud Browser's address): a tap on the title calls this and shows the title as is; a chevron beside it opens the dropdown. */
    onTitleClick: (() -> Unit)? = null,
    /** The app's name, the first segment of the path (default: the installed app's label). */
    appName: String = defaultAppName(),
    /** The app's bottom sections: the siblings of a section, and where the app segment goes (its first). */
    sections: List<NavSection> = emptyList(),
    /** A last path segment that is not a page, e.g. the open message's subject. */
    leaf: String? = null,
    /** Non-navigation actions of the app, listed under the dropdown's second separator. */
    extra: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
    /** Non-null: the dropdown ends with the shared "Configs > General" entry (Perms, Battery, Storage, Notifications, UI, Language), which calls this. */
    onConfigsUi: (() -> Unit)? = null,
    /** Non-null: a "Configs > About" entry follows General. */
    onConfigsAbout: (() -> Unit)? = null,
    /** #1842 the far-left control (the Url-Uri dropdown, [UrlUriDropdown]); the scaffold fills it for every app. */
    leading: (@Composable () -> Unit)? = null,
    /** #1842 the Url-Uri groups of the merged path dropdown (the chain-link button is gone from this row); null = none. */
    urlUri: UrlUriMenu? = null,
) {
    var open by remember { mutableStateOf(false) }
    val nav = remember(appName, title, hierarchy, sections, leaf) { titleNav(appName, title, hierarchy, sections, leaf) }
    Row(
        modifier.platformTestTagsAsResourceId().fillMaxWidth().height(TopFirstRowSpec.HEIGHT).testTag(TopFirstRowTags.ROW),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Box(Modifier.weight(1f).padding(start = TopFirstRowSpec.ISLAND_PAD_H / 2), contentAlignment = Alignment.CenterStart) {
            val shape = RoundedCornerShape(TopFirstRowSpec.ISLAND_RADIUS)
            val anchor = rememberDropdownAnchor()
            Box(Modifier.dropdownAnchor(anchor)) {
                // The title box has NO fill and NO outline (NavTokens.topRowFill, transparent): the app's own background shows through.
                Row(
                    Modifier.clip(shape).background(navTopRowFill(), shape)
                        .clickable(role = Role.Button) { if (onTitleClick != null) onTitleClick() else open = true }
                        .padding(horizontal = TopFirstRowSpec.ISLAND_PAD_H, vertical = TopFirstRowSpec.ISLAND_PAD_V)
                        .testTag(TopFirstRowTags.ISLAND)
                        .semantics { heading() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onTitleClick != null) {
                        Text(title, color = colors.onIsland, fontSize = TopFirstRowSpec.TITLE_SP.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start)
                        Icon(
                            UiIcons.filled("ArrowDropDown"), contentDescription = labels.drawer, tint = colors.onIsland,
                            modifier = Modifier.size(TopFirstRowSpec.ICON).clickable(role = Role.Button) { open = true }.testTag(TopFirstRowTags.MORE),
                        )
                    } else {
                        BreadcrumbText(nav.labels, colors.onIsland)
                    }
                }
                // A Popup, not material's DropdownMenu: that sizes its content by INTRINSIC width, which a page's actions
                // (a LazyColumn, BoxWithConstraints) cannot answer, and it crashed them.
                if (open) Popup(
                    popupPositionProvider = dropdownBottomReservePx().let { r -> remember(r) { BelowAnchorFit(r) } },
                    onDismissRequest = { open = false },
                    properties = PopupProperties(focusable = true),
                ) {
                  // The popup is its own window: the runtime nav walk (cloud-android-nav-walk.py) finds the entries by tag.
                  Box(Modifier.platformTestTagsAsResourceId()) {
                  Surface(
                    // contentColor: a page's own rows (the `extra` slot) inherit the on-surface ink, never the window's dark default.
                    color = colors.island, contentColor = NavTokens().dropdownOnSurface, shape = RoundedCornerShape(12.dp), shadowElevation = 8.dp,
                    modifier = Modifier.width(TopFirstRowSpec.DROPDOWN_WIDTH).heightIn(max = dropdownMaxHeight(anchor)).testTag(TopFirstRowTags.DROPDOWN),
                  ) {
                  // the Url-Uri dropdown's own container tag stays on the merged dropdown's content (#1842 amendment 7)
                  Box(if (urlUri != null) Modifier.testTag(UrlUriTags.DROPDOWN) else Modifier) {
                  Column(Modifier.verticalScroll(rememberScrollState())) {
                    // 1 the tree of parents (#1850 header "Parents Tree"): the app, then each ancestor down to the current page, indented by depth, each a tap; the current one highlighted
                    if (nav.crumbs.isNotEmpty()) Header("Parents Tree", TopFirstRowTags.HEADER_TREE, colors)
                    nav.crumbs.forEachIndexed { i, c ->
                        val target = c.target
                        val here = i == nav.crumbs.lastIndex
                        Text(
                            c.label,
                            // the indent is OUTSIDE the clickable and the tag, so the node itself moves right by depth (its bounds, not just its text)
                            Modifier.padding(start = 12.dp * i).fillMaxWidth()
                                .then(if (target != null) Modifier.clickable(role = Role.Button) { open = false; onNavigate(target) } else Modifier)
                                .heightIn(min = 36.dp)
                                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
                                .testTag(TopFirstRowTags.crumb(i)),
                            color = if (here) colors.accentOnIsland else colors.onIsland,
                            fontSize = TopFirstRowSpec.TITLE_SP.sp,
                            fontWeight = if (here) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (nav.related.isNotEmpty()) {
                        HorizontalDivider(Modifier.testTag(TopFirstRowTags.SEPARATOR_PAGES), color = colors.islandBorder)
                        Header("Siblings", TopFirstRowTags.HEADER_SIBLINGS, colors)
                    }
                    nav.related.forEach { e ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    e.label,
                                    Modifier.padding(start = 16.dp * (e.depth - nav.currentDepth).coerceAtLeast(0)),
                                    fontWeight = if (e.selected) FontWeight.Bold else FontWeight.Normal,
                                    color = NavTokens().dropdownInk(dropdownEntryRole(e, nav.currentDepth)),
                                )
                            },
                            onClick = { open = false; onNavigate(e) },
                            modifier = Modifier.testTag(TopFirstRowTags.entry(e.id)),
                        )
                    }
                    // 3 A Parent Pages (Url-Uri), 4 the page's own actions (#1850: not the generic page drawer), 5 B Tools (Url-Uri)
                    // #1850 the removed "sections" list is carried by Parent Pages: every declared section that is not a bottom page joins it (Configs is Settings / Configs).
                    val uu = urlUri?.let { m -> rememberUrlUriContent(hierarchy, mergedParentPages(m.sections, sections), m.decl, m.defaultSection, onNavigate, m.onAi, m.onProfile, m.onConfigs, m.onAction) }
                    if (uu != null) {
                        HorizontalDivider(color = colors.islandBorder)
                        UrlUriPagesGroup(uu, colors) { open = false }
                    }
                    if (extra != null) {
                        HorizontalDivider(Modifier.testTag(TopFirstRowTags.SEPARATOR_ACTIONS), color = colors.islandBorder)
                        // The popup's column scrolls (infinite height), so a page's actions get a FINITE bound: its own verticalScroll /
                        // LazyColumn then measures instead of crashing, and the popup's scroll reaches all of it.
                        Header("Actions", TopFirstRowTags.HEADER_ACTIONS, colors)
                        Column(Modifier.heightIn(max = TopFirstRowSpec.ACTIONS_MAX_HEIGHT).testTag(TopFirstRowTags.ACTIONS)) { extra { open = false } }
                    }
                    if (uu != null) {
                        HorizontalDivider(Modifier.testTag(UrlUriTags.SEPARATOR), color = colors.islandBorder)
                        UrlUriToolsGroup(uu, colors) { open = false }
                    }
                    // 6 Configs
                    if (onConfigsUi != null || onConfigsAbout != null) HorizontalDivider(color = colors.islandBorder)
                    if (onConfigsUi != null) {
                        DropdownMenuItem(
                            text = { Text(fleetConfigsEntryLabel(FleetConfigsPage.General), color = NavTokens().dropdownInk(DropdownEntryRole.Parent)) },
                            onClick = { open = false; onConfigsUi() },
                            modifier = Modifier.testTag(TopFirstRowTags.CONFIGS_GENERAL),
                        )
                    }
                    if (onConfigsAbout != null) {
                        DropdownMenuItem(
                            text = { Text(fleetConfigsEntryLabel(FleetConfigsPage.About), color = NavTokens().dropdownInk(DropdownEntryRole.Parent)) },
                            onClick = { open = false; onConfigsAbout() },
                            modifier = Modifier.testTag(TopFirstRowTags.CONFIGS_ABOUT),
                        )
                    }
                  }
                  }
                  }
                  }
                }
            }
        }
        Row(Modifier.width(TopFirstRowSpec.SLOT), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            PlainIcon(SecondRowIcons.vector("home"), "Home", TopFirstRowTags.HOME, colors, onHome)
            PlainIcon(UiIcons.filled("AutoAwesome"), labels.ai, TopFirstRowTags.AI, colors, onAi)
            PlainIcon(UiIcons.filled("Settings"), labels.settings, TopFirstRowTags.SETTINGS, colors, onSettings)
        }
    }
}

/** The installed app's label: the first segment of the path unless the host names it. */
@Composable
public fun defaultAppName(): String {
    val ctx = navContext()
    return remember(ctx) { com.diegonmarcos.superapp.fleetconfigs.platformAppLabel(ctx) }
}

/** The path on one line, cut from the LEFT ("... / Inbox / Subject") to the width the row leaves it. */
@Composable
private fun BreadcrumbText(labels: List<String>, color: androidx.compose.ui.graphics.Color) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontSize = TopFirstRowSpec.TITLE_SP.sp, fontWeight = FontWeight.SemiBold)
    BoxWithConstraints {
        val maxPx = constraints.maxWidth
        val line = if (constraints.hasBoundedWidth) {
            fitCrumbs(labels) { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= maxPx }
        } else labels.joinToString(" / ")
        Text(line, color = color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start)
    }
}

/** A bare glyph in a [TopFirstRowSpec.ICON_TARGET] touch target: no circle, no fill. */
@Composable
private fun PlainIcon(icon: ImageVector, label: String, tag: String, colors: ThemeColors, onClick: () -> Unit) {
    Box(
        Modifier.size(TopFirstRowSpec.ICON_TARGET).testTag(tag)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = colors.ink, modifier = Modifier.size(TopFirstRowSpec.ICON_RIGHT))
    }
}

/**
 * The fleet's top-bar scaffold with THIS row drawn in it (#1154): libs:bottomnav's scaffold keeps the AI popup and the hide-on-scroll slot (there is no hamburger: what a page
 * puts in TopBarDrawer is listed at the end of the title dropdown); the row is [NavBarTopFirstRow]. [onAi] null opens
 * the scaffold's own AI popup ([aiPanel]); otherwise it is the host's. Profile and Configs are the host's ([onAccount], [onConfigs]).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
public fun NavBarTopFirstRowScaffold(
    title: String,
    hierarchy: List<HierarchyEntry>,
    onNavigate: (HierarchyEntry) -> Unit,
    onAccount: () -> Unit,
    onConfigs: () -> Unit,
    modifier: Modifier = Modifier,
    labels: AppTopBarLabels = appTopBarLabels(),
    controller: AppTopBarController = rememberAppTopBarController(),
    onAi: (() -> Unit)? = null,
    aiPanel: @Composable (close: () -> Unit) -> Unit = {},
    barVisible: Boolean = true,
    /** Kept for source compatibility: #2484 the Profile button moved into Settings. */
    @Suppress("UNUSED_PARAMETER") avatar: (@Composable () -> Unit)? = null,
    /** The app's light/dark mode: picks the shared palette (libs:theme-background). An app passes no colour. */
    dark: Boolean = true,
    /** #1164 see [NavBarTopFirstRow]'s onTitleClick. */
    onTitleClick: (() -> Unit)? = null,
    /** The first path segment (default: the installed app's label). */
    appName: String = defaultAppName(),
    /** The app's bottom sections: siblings of a section, and where a tap on the app segment goes. */
    sections: List<NavSection> = emptyList(),
    /** A last path segment that is not a page; a page may also set it with [BreadcrumbLeaf]. */
    leaf: String? = null,
    /** Kept for source compatibility: the nav UI card is now a section of Configs > General, which every app gets. */
    @Suppress("UNUSED_PARAMETER") configsUi: Boolean = true,
    /**
     * #1415 non-null: the app has ONE Configs of its own whose tabs include General and About (Cloud Dialer's
     * DialerConfigsActivity); the dropdown's and the Clean drawer's Configs ▸ General / About open that page of it instead of
     * the scaffold's own dialog, so the app never shows a second, parallel Configs.
     */
    onConfigsPage: ((FleetConfigsPage) -> Unit)? = null,
    /** #1842 the Url-Uri dropdown's app slots (build.json::ui.url_uri, [UrlUriDecl.fromBuildConfig]); empty is fine, the dropdown is in every app. */
    urlUri: UrlUriDecl? = null,
    /** #1842 the app's default section (build.json::ui.default_section): what Home opens; null reads the app's BuildConfig, blank = the first bottom page. */
    defaultSection: String? = null,
    /** #1842 the Pages list's bottom-nav parent pages; null reads the app's BuildConfig (ui.bottom_nav over ui.sections), else [sections]. */
    bottomPages: List<NavSection>? = null,
    /** #1842 an entry of the app's own Tools slot was tapped (its declared id). */
    onUrlUriAction: (String) -> Unit = {},
    content: @Composable () -> Unit,
) {
    // Configs > General and Configs > About (libs:ui-nav-bars fleetconfigs): the same two pages in every app, from build.json::configs_pages.
    var configsPage by remember { mutableStateOf<FleetConfigsPage?>(null) }
    configsPage?.let { p -> FleetConfigsScreen(p, dark, onDismiss = { configsPage = null }, onAppConfigs = onConfigs) }
    fun openConfigsPage(p: FleetConfigsPage) {
        if (onConfigsPage != null) onConfigsPage(p) else configsPage = p
    }
    val openGeneral: () -> Unit = { openConfigsPage(FleetConfigsPage.General) }
    val openAbout: () -> Unit = { openConfigsPage(FleetConfigsPage.About) }
    // #2326 the Profile page: while open the row reads "{App} / Profile" with Back and the app's icon; any navigation leaves it.
    val profileOpen = ProfileRoutes.of(onAccount)?.isOpen == true
    val configs: () -> Unit = { ProfileRoutes.closeAll(); onConfigs() }
    val hostAi: (() -> Unit)? = onAi?.let { ai -> { ProfileRoutes.closeAll(); FleetSettingsRoute.close(); ai() } }
    val toolAction: (String) -> Unit = { id -> ProfileRoutes.closeAll(); onUrlUriAction(id) }
    // a section the app opened on its own (a deep link, its own Back) leaves the page too
    val openSection = hierarchy.firstOrNull { it.depth == 0 }?.sectionId.orEmpty()
    var seenSection by rememberSaveable { mutableStateOf(openSection) }
    LaunchedEffect(openSection) {
        if (openSection != seenSection) ProfileRoutes.closeAll()
        seenSection = openSection
    }
    val release: suspend () -> AppRelease = remember {
        { FleetReleases.load(FleetConfigs.current).let { AppRelease(it.latestSha, it.error) } }
    }
    // Classic or Clean (NavUiMode): the user's choice in this app's Configs > UI over the app's declared default; every bar below reads the same.
    val ui = currentNavUi()
    val plan = NavUiDecl.plan(ui.mode)
    val requests = remember { SubPageRequests() }
    val leafState = remember { BreadcrumbLeafState() }
    // A pick below the bottom page asks the strips of the page it opens to select it (the app only switches the page).
    val navigate: (HierarchyEntry) -> Unit = { e -> ProfileRoutes.closeAll(); FleetSettingsRoute.close(); if (e.depth > 0) requests.request(e.id); onNavigate(e) }
    // The title path follows the page the strips show (a pick from a strip or the dropdown), not only the app's own state.
    val followed = hierarchyWithShown(hierarchy, requests.shownIds())
    // The Clean drawer: the page dropdown, the AI / Profile / Settings icons and the child-page dropdown (cleanDrawerModel).
    val here = followed.firstOrNull { it.depth == 0 }
    val bottom = sections.ifEmpty { listOfNotNull(here?.let { NavSection(it.sectionId, it.label, "") }) }
    val current = sections.firstOrNull { it.id == here?.sectionId }
    val cleanModel = cleanDrawerModel(bottom, current, followed.lastOrNull { it.depth > 0 && it.selected }?.id, actionsInDrawer = ui.actionsInDrawer)
    val hostCtx = navContext()
    val urlUriDecl = urlUri ?: remember(hostCtx) { UrlUriBuildConfig.decl(hostCtx) }
    val urlUriHome = defaultSection ?: remember(hostCtx) { UrlUriBuildConfig.defaultSection(hostCtx) }
    val urlUriPages = bottomPages ?: remember(hostCtx, bottom) { UrlUriBuildConfig.bottomPages(hostCtx).ifEmpty { bottom } }
    // #2484 Home: the app's own Home section when it declares one, else the grid generated from its declared pages.
    var homeOpen by rememberSaveable { mutableStateOf(false) }
    val homePages = mergedParentPages(urlUriPages, sections)
    val openHome: () -> Unit = {
        ProfileRoutes.closeAll()
        FleetSettingsRoute.close()
        val own = appHomeSection(homePages)
        if (own != null) navigate(HierarchyEntry(own.id, own.label, 0, own.id, selected = false)) else homeOpen = true
    }
    // #2484 Settings is a state of this page, not a screen: the same first row, the parents on the same page bar, the pages inline.
    var settingsAt by rememberSaveable { mutableStateOf<FleetSettingsPage?>(null) }
    var settingsSection by rememberSaveable { mutableStateOf<String?>(null) }
    DisposableEffect(hostCtx) {
        FleetSettingsRoute.host(hostCtx)
        onDispose { FleetSettingsRoute.unhost(hostCtx) }
    }
    val inlineConfigs = FleetSettingsRoute.inline
    // a section change after the pick (a bottom bar tap, a dropdown pick, a deep link) leaves Settings
    LaunchedEffect(settingsAt, openSection) {
        if (settingsAt == null) settingsSection = null
        else if (settingsSection == null) settingsSection = openSection
        else if (openSection != settingsSection) settingsAt = null
    }
    var seenCloses by remember { mutableStateOf(FleetSettingsRoute.closes) }
    LaunchedEffect(FleetSettingsRoute.closes) {
        if (FleetSettingsRoute.closes != seenCloses) settingsAt = null
        seenCloses = FleetSettingsRoute.closes
    }
    val pick: (FleetSettingsPage) -> Unit = { p ->
        // the app's own Configs already on screen is left as it is
        if (!(p == FleetSettingsPage.AppsConfigs && settingsAt == p && inlineConfigs != null)) {
            FleetSettingsRoute.closeInline()
            settingsSection = null
            settingsAt = p
            when (p) {
                FleetSettingsPage.Profile -> onAccount()
                FleetSettingsPage.AppsConfigs -> configs()
                else -> ProfileRoutes.closeAll()
            }
        }
    }
    val openSettings: () -> Unit = { pick(FleetSettingsPage.DefaultConfigs) }
    // #2484 a launcher shortcut or a page's button asked for a shared Configs tab: it opens here, under Settings
    platformConfigsRequests(hostCtx)
    LaunchedEffect(FleetSettingsRoute.pending) {
        val asked = FleetSettingsRoute.pending ?: return@LaunchedEffect
        FleetSettingsRoute.pending = null
        ProfileRoutes.closeAll()
        homeOpen = false
        settingsAt = null
        val page = FleetConfigsPage.entries.firstOrNull { it.id == asked } ?: FleetConfigsPage.General
        FleetSettingsRoute.inline = FleetInlineConfigs(page, asked, {}, { pick(FleetSettingsPage.AppsConfigs) })
    }
    // what the parents bar marks; the app's own "configs" section and Profile are Settings subpages however they were reached
    val subpage = when {
        profileOpen -> FleetSettingsPage.Profile
        settingsAt != null -> settingsAt
        inlineConfigs != null -> FleetSettingsPage.DefaultConfigs
        openSection == "configs" -> FleetSettingsPage.AppsConfigs
        else -> null
    }
    val inSettings = !profileOpen && (inlineConfigs != null || subpage == FleetSettingsPage.DefaultConfigs ||
        subpage == FleetSettingsPage.Source || subpage == FleetSettingsPage.Ui)
    if (inSettings) FleetBackHandler { FleetSettingsRoute.closeInline(); settingsAt = null }
    if (homeOpen) FleetHomeScreen(homePages, dark, onDismiss = { homeOpen = false }) { t ->
        homeOpen = false
        navigate(HierarchyEntry(t.page, t.label, if (t.page == t.section) 0 else 1, t.section, selected = false))
    }
    FleetWebShell(dark)
    val cleanDrawerBody: @Composable ColumnScope.(close: () -> Unit) -> Unit = { close ->
        CleanDrawerContent(
            model = cleanModel, labels = labels,
            onPage = { e -> navigate(HierarchyEntry(e.id, e.label, 0, e.id, selected = e.selected)) },
            onSubPage = { e -> navigate(HierarchyEntry(e.id, e.label, e.depth + 1, here?.sectionId ?: "", selected = e.selected)) },
            onAi = { if (hostAi != null) hostAi() else controller.toggleAi() },
            onHome = openHome, onSettings = openSettings, close = close,
            onConfigsUi = openGeneral, onConfigsAbout = openAbout,
            // #1369 an action runs as its launch page does: the app opens <section>/<page> (a launch page creates, the strip stays).
            onAppAction = { e -> appActionTarget(e.id)?.let { (sec, page) -> onNavigate(HierarchyEntry(page, e.label, 1, sec, selected = false)) } },
        )
    }
    // #1157 scrolling the page down hides this row and compacts the second row and the bottom nav; up restores all three.
    // Scroll-hide (Configs > UI, on by default): a downward scroll hides ALL of them until an upward scroll reveals them again.
    CompositionLocalProvider(LocalNavUiSettings provides ui, LocalAppRelease provides release) {
    NavChromeScroll { collapse ->
      // The first row is transparent (NavTokens.topRowFill), so without an underlay it showed the HOST WINDOW's background: a
      // WebView app (Cloud Contacts, Cloud Me) leaves the default light Material window there, and the row's white ink and the
      // status icons went white-on-white, worst with the page dropdown open. The scaffold paints [topChromeUnderlay] behind the
      // status-bar band (the window's top inset, inside or above these bounds) and behind the first row; the page
      // area keeps whatever the app paints.
      val underlay = if (profileOpen) ProfileCover.Base else topChromeUnderlay(dark)
      val statusTop = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
      // The band is the WINDOW's top statusTop px, wherever this box sits: a host padding inside the modifier puts the box at 0, one padding outside puts it below the band.
      var windowY by remember { mutableStateOf(0f) }
      Box(
          Modifier.onGloballyPositioned { windowY = it.positionInWindow().y }
              .drawBehind { if (statusTop > 0f) drawRect(underlay, Offset(0f, -windowY), Size(size.width, statusTop)) },
          propagateMinConstraints = true,
      ) {
        AppTopBarScaffold(
            decl = TopBarDecl(drawer = plan.hamburger, settings = TopBarSettings.KNOWN, inlineActions = true),
            drawerOverride = if (plan.hamburger) cleanDrawerBody else null,
            title = title,
            onAccount = onAccount,
            onConfigs = configs,
            // Every test tag under the scaffold (the bars and the page) is a resource id for UiAutomator: the runtime nav walk reads them.
            modifier = modifier.platformTestTagsAsResourceId(),
            controller = controller,
            labels = labels,
            onAi = hostAi,
            aiPanel = aiPanel,
            barVisible = barVisible && !collapse.collapsed,
            topRow = { c ->
                val slot = c.actionsContent
                Column((if (profileOpen) Modifier.background(ProfileCover.Top) else Modifier.background(underlay))) {
                Box(Modifier.testTag(TopFirstRowTags.UNDERLAY)) {
                val urlUriAi: () -> Unit = { if (hostAi != null) hostAi() else c.toggleAi() }
                // The Clean row (no path popup) keeps the Url-Uri button; the Classic row's path dropdown carries the same groups (amendment 7).
                val urlUriControl: @Composable () -> Unit = {
                    UrlUriDropdown(
                        ThemeBackground.colors(dark), followed, urlUriPages, urlUriDecl, urlUriHome, navigate,
                        onAi = urlUriAi, onProfile = onAccount, onConfigs = configs, onAction = toolAction,
                    )
                }
                if (plan.hamburger && !profileOpen) NavBarTopCleanRow(ThemeBackground.colors(dark), labels, c, leading = urlUriControl) else NavBarTopFirstRow(
                    if (profileOpen) "Profile" else if (inSettings) "Settings" else title, ThemeBackground.colors(dark), labels, if (profileOpen || inSettings) emptyList() else followed, navigate,
                    onAi = { if (hostAi != null) hostAi() else c.toggleAi() },
                    onHome = openHome, onSettings = openSettings, onTitleClick = if (profileOpen) null else onTitleClick,
                    appName = appName, sections = sections, leaf = if (profileOpen || inSettings) null else leaf ?: leafState.text,
                    urlUri = UrlUriMenu(urlUriPages, urlUriDecl, urlUriHome, urlUriAi, onAccount, configs, toolAction),
                    extra = if (slot != null && !profileOpen) ({ close -> slot(close) }) else null,
                    leading = if (profileOpen) ({ ProfileLeading(ThemeBackground.colors(dark)) }) else null,
                    onConfigsUi = openGeneral, onConfigsAbout = openAbout,
                )
                }
                if (subpage != null) FleetSettingsBar(subpage, dark, pick)
                }
            },
            content = {
                Box(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalSubPageRequests provides requests, LocalBreadcrumbLeaf provides leafState, content = content)
                    if (inSettings) SettingsLayer {
                        FleetSettingsBody(subpage ?: FleetSettingsPage.DefaultConfigs, inlineConfigs, homePages, dark, onAppConfigs = { pick(FleetSettingsPage.AppsConfigs) })
                    }
                }
            },
        )
      }
    }
    }
}

/** #2484 the inline Settings pages over the host's page, down to the bottom bar's top edge. */
@Composable
private fun BoxScope.SettingsLayer(body: @Composable () -> Unit) {
    var top by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    Box(Modifier.matchParentSize().onGloballyPositioned { top = it.positionInWindow().y; height = it.size.height.toFloat() }) {
        val room = FleetSettingsRoute.barTop - top
        Box(
            (if (room > 0f && room < height) Modifier.fillMaxWidth().height(with(density) { room.toDp() }) else Modifier.fillMaxSize())
                // the host's page under it takes no touch
                .pointerInput(Unit) { detectTapGestures { } },
        ) { body() }
    }
}

/** #2326 the far left of the row on the Profile page: Back, then the app's own icon. */
@Composable
private fun ProfileLeading(colors: ThemeColors) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(TopFirstRowSpec.ICON_TARGET).testTag(AppProfileTags.BACK)
                .clickable(role = Role.Button) { ProfileRoutes.closeAll() }
                .semantics { contentDescription = "Back" },
            contentAlignment = Alignment.Center,
        ) { Icon(UiIcons.filledMirrored("ArrowBack"), contentDescription = null, tint = colors.ink, modifier = Modifier.size(TopFirstRowSpec.ICON_RIGHT)) }
        ProfileAppIcon(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)))
    }
}

/**
 * What the scaffold paints behind the transparent first row and the status-bar band: the palette's OPAQUE island, the same
 * surface the title dropdown is drawn on, so the row's [ThemeColors.onIsland] ink and the light status icons stay readable
 * whatever window background the host left (a WebView app's default light window turned the bar white-on-white). Pure.
 */
public fun topChromeUnderlay(dark: Boolean): Color = ThemeBackground.colors(dark).island

/** The path's last, page-less segment (an open message's subject), set by whichever page shows it. */
public class BreadcrumbLeafState {
    public var text: String? by mutableStateOf(null)
}

public val LocalBreadcrumbLeaf: ProvidableCompositionLocal<BreadcrumbLeafState> = compositionLocalOf { BreadcrumbLeafState() }

/** Call from a page while it shows [text] (e.g. the open message's subject): the title path ends with it, and it clears when the page leaves. */
@Composable
public fun BreadcrumbLeaf(text: String?) {
    val state = LocalBreadcrumbLeaf.current
    DisposableEffect(state, text) {
        state.text = text
        onDispose { if (state.text == text) state.text = null }
    }
}

