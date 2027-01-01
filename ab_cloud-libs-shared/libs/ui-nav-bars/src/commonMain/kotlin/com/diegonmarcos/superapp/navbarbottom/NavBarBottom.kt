package com.diegonmarcos.superapp.navbarbottom

import com.diegonmarcos.superapp.fleetconfigs.fleetViewMode
import com.diegonmarcos.superapp.fleetconfigs.fleetPlacement
import com.diegonmarcos.superapp.fleetconfigs.FleetViewMode
import com.diegonmarcos.superapp.fleetconfigs.FleetNavPlacement
import com.diegonmarcos.superapp.fleetconfigs.FleetSettingsRoute
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.movableContentOf
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import com.diegonmarcos.superapp.bottomnav.NavContext
import com.diegonmarcos.superapp.bottomnav.navContext
import com.diegonmarcos.superapp.bottomnav.ProfileRoutes
import com.diegonmarcos.superapp.bottomnav.LocalProfileRoute
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.DisposableEffect
import com.diegonmarcos.superapp.navbartop1.platformTestTagsAsResourceId
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.unit.IntOffset
import com.diegonmarcos.superapp.bottomnav.NavBarPages
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.wrapContentWidth
import com.diegonmarcos.superapp.bottomnav.BottomNavEntry
import com.diegonmarcos.superapp.bottomnav.BottomNavTags
import com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility
import com.diegonmarcos.superapp.bottomnav.ChromeScrollPolicy
import com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse
import com.diegonmarcos.superapp.bottomnav.LocalNavBottomClearance
import com.diegonmarcos.superapp.bottomnav.LocalNavTokens
import com.diegonmarcos.superapp.bottomnav.NavTokens
import com.diegonmarcos.superapp.bottomnav.NavUiDecl
import com.diegonmarcos.superapp.bottomnav.currentNavUi
import com.diegonmarcos.superapp.bottomnav.currentScrollPolicy
import com.diegonmarcos.superapp.bottomnav.SearchHtmlTokens
import com.diegonmarcos.superapp.bottomnav.bottomNavInsets
import com.diegonmarcos.superapp.bottomnav.chromeScroll
import com.diegonmarcos.superapp.bottomnav.navHiddenByIme
import com.diegonmarcos.superapp.bottomnav.rememberBottomNavCollapse
import com.diegonmarcos.superapp.themebg.themeBackground
import com.diegonmarcos.superapp.themebg.ThemeBackground
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.requiredSize

/**
 * The bottom nav's numbers and colours (#1154): Cloud Search's look (glass pill, hairline, accent-coloured selection
 * with a lifted icon and a label that appears) at the fleet's cell size. The second row is sized against these
 * (see libs:ui-nav-bars), so they are the reference of "clearly smaller".
 */
public object BottomSpec {
    public val CELL: Dp = 56.dp
    public val ICON: Dp = 24.dp
    public val LABEL: TextUnit = 12.sp
    public val HEIGHT: Dp = 64.dp
    public val RADIUS: Dp = 32.dp
    /** Scrolled down (#1159): the labels of the non-selected items fold away and the bar and its cells shrink; the selected item keeps its label. */
    public val COLLAPSED_HEIGHT: Dp = 52.dp
    public val COLLAPSED_CELL: Dp = 44.dp
    public val SIDE_GUTTER: Dp = SearchHtmlTokens.sideGutter
    public val BOTTOM_MARGIN: Dp = SearchHtmlTokens.bottomMargin
    public val MAX_WIDTH: Dp = 440.dp
    public val INNER_PAD: Dp = SearchHtmlTokens.innerPad
    public val LIFT: Dp = 6.dp
    public val LABEL_BOTTOM: Dp = 4.dp
    /** #2400 the raised centre item (nav decl `center_emphasis`): how far its bubble stands above the bar, its size, ring, glyph and gradient. */
    public val EMPHASIS_RAISE: Dp = 22.dp
    public val EMPHASIS_BUBBLE: Dp = 56.dp
    public val EMPHASIS_BUBBLE_COLLAPSED: Dp = 44.dp
    public val EMPHASIS_RING: Dp = 3.dp
    public val EMPHASIS_ICON: Dp = 28.dp
    public val EMPHASIS_FROM: Color = Color(0xFF339AF0)
    public val EMPHASIS_TO: Color = Color(0xFF845EF7)
    /** #1698 the smallest a label may shrink to so that it fits its cell whole (never an ellipsis: "Mediab…" was unreadable). */
    public val LABEL_MIN: TextUnit = 9.sp
    /** Average glyph advance of the Medium label face, in ems (a deliberately generous estimate so a fitted label is whole). */
    private const val EM_ADVANCE = 0.58f
    /**
     * #1698 the label's size: [LABEL] when [label] fits [room] (the cell plus its share of the free space), else shrunk to fit,
     * never below [LABEL_MIN]. Pure, so every app's labels are testable without drawing.
     */
    public fun labelSize(label: String, room: Dp): TextUnit {
        val need = label.length * EM_ADVANCE * LABEL.value
        if (label.isEmpty() || need <= room.value) return LABEL
        return maxOf(LABEL_MIN.value, room.value / (label.length * EM_ADVANCE)).sp
    }

    /** #2043 a PAGED bar (2+ pages): the room below the icons, inside the bar, that holds the page dots. A one-page bar has none. */
    public val PAGER_ROOM: Dp = 8.dp
    /** #2043 one page dot (the approved mockup: 5 px dots 5 px apart, centred below the icons). */
    public val DOT: Dp = 5.dp
    public val DOT_GAP: Dp = 5.dp
    public val DOT_BOTTOM: Dp = 3.dp
    /** #2043 the current page's dot is drawn this much larger as well as brighter. */
    public const val DOT_ON_SCALE: Float = 1.15f
    /** #2050 the EXPANDED bar (a swipe up, [NavBarBottom] `pageNames`): one row per page, its name as a subtitle above its icons. */
    public val EXPANDED_NAME: TextUnit = 11.sp
    public val EXPANDED_NAME_ROOM: Dp = 16.dp
    public val EXPANDED_PAD: Dp = 8.dp
    /** #2050 the swipe-up cue of a bar with page names: a grabber (the bottom-sheet handle) centred at the top of the bar, inside it. */
    public val HANDLE_ROOM: Dp = 10.dp
    public val HANDLE_WIDTH: Dp = 32.dp
    public val HANDLE_HEIGHT: Dp = 4.dp
    /** #2050 the grabber's touch target (a tap also expands or folds the bar). */
    public val HANDLE_TOUCH_WIDTH: Dp = 64.dp
    /** #2050 the grabber's ink: the idle ink at 60%, visible on the glass bar without competing with the icons. */
    public fun handleInk(dark: Boolean): Color = idleInk(dark).copy(alpha = 0.6f)
    /** #2050 a page's subtitle ink in the expanded bar: the idle ink, the page holding the selection in the accent. */
    public fun nameInk(dark: Boolean, current: Boolean): Color = if (current) selectedInk(dark) else idleInk(dark)
    /** #2043 a page dot's ink: the current page's bright, the others faint (the mockup's #ffffffc0 / #ffffff38 on the dark bar). */
    public fun dotInk(dark: Boolean, current: Boolean): Color =
        (if (dark) Color.White else Color.Black).copy(alpha = if (current) 0xC0 / 255f else 0x38 / 255f)

    /** The width of one cell on a bar of [barWidth] holding [count] items: [CELL], or less when the bar is crowded. */
    public fun cellWidth(barWidth: Dp, count: Int): Dp =
        if (count <= 0) CELL else minOf(CELL, (barWidth - INNER_PAD * 2) / count)

    /** Cloud Search's coloured selection: the accent for the selected item, the slate idle ink for the rest. */
    public fun selectedInk(dark: Boolean): Color = SearchHtmlTokens.accent(dark)
    public fun idleInk(dark: Boolean): Color = SearchHtmlTokens.idle(dark)
    public fun fill(dark: Boolean): Color = SearchHtmlTokens.fill(dark)
    public fun border(dark: Boolean): Color = SearchHtmlTokens.border(dark)
}

/** The bar's test tags: the SAME strings as libs:bottomnav's [BottomNavTags] island, so an app's tests that find an item by them still do. */
public object BottomTags {
    public const val BAR: String = BottomNavTags.ISLAND
    public fun item(id: String): String = BottomNavTags.item(id)
    public fun icon(id: String): String = BottomNavTags.icon(id)
    public fun label(id: String): String = BottomNavTags.label(id)
    /** #2043 the page dots of a paged bar (absent on a one-page bar). */
    public const val PAGER: String = "bottomnav_pager"
    /** #2400 the raised bubble of the emphasised item (absent on a bar without one). */
    public fun bubble(id: String): String = "bottomnav_bubble_$id"
    /** #2043 page [index]'s row of a paged bar. */
    public fun page(index: Int): String = "bottomnav_page_$index"
    /** #2043 page [index]'s dot. */
    public fun dot(index: Int): String = "bottomnav_page_dot_$index"
    /** #2050 the expanded bar (every page, one row each); absent while the bar shows one page. */
    public const val EXPANDED: String = "bottomnav_expanded"
    /** #2050 page [index]'s row in the expanded bar. */
    public fun expandedPage(index: Int): String = "bottomnav_expanded_page_$index"
    /** #2050 the swipe-up cue (grabber handle) of a bar with page names; absent on every other bar. */
    public const val HANDLE: String = "bottomnav_handle"
    /** #2050 page [index]'s name (subtitle) in the expanded bar. */
    public fun pageName(index: Int): String = "bottomnav_page_name_$index"
}

/** #2050 true while the paged bar is expanded to every page (a test reads it on [BottomTags.BAR] / [BottomTags.EXPANDED]). */
public val NavBarExpanded: SemanticsPropertyKey<Boolean> = SemanticsPropertyKey("NavBarExpanded")
private var SemanticsPropertyReceiver.barExpanded by NavBarExpanded

/** #2043 true on the dot of the page the bar shows (a test reads it; the dot carries no text and nothing TalkBack reads). */
public val NavBarPageDotCurrent: SemanticsPropertyKey<Boolean> = SemanticsPropertyKey("NavBarPageDotCurrent")
private var SemanticsPropertyReceiver.pageDotCurrent by NavBarPageDotCurrent

/**
 * #2043 where a paged bar remembers the page it shows, per split ([NavBarPages.key]), so the bar comes back on that page after
 * the screen or the app is recreated. Default: the app's own SharedPreferences ([LocalNavBarPageStore] null); a test provides one.
 */
public interface NavBarPageStore {
    public fun read(key: String): Int?
    public fun write(key: String, page: Int)
}

/** #2043 test seam of the remembered page; null (the default) = the app's SharedPreferences [PAGE_PREFS]. */
public val LocalNavBarPageStore: androidx.compose.runtime.ProvidableCompositionLocal<NavBarPageStore?> = staticCompositionLocalOf { null }

/** #2043 the SharedPreferences file a paged bar remembers its page in. */
public const val PAGE_PREFS: String = "navbar_bottom_pages"

/** #2043 the app's own page memory: SharedPreferences [PAGE_PREFS] on Android, localStorage in a browser. */
internal expect fun platformNavBarPageStore(ctx: NavContext): NavBarPageStore

/** The page handle's TalkBack words (Android: values, values-es). */
@Composable
internal expect fun platformShowPagesLabel(): String

@Composable
internal expect fun platformShowOnePageLabel(): String

@Composable
internal expect fun platformPageLabel(number: Int): String

/**
 * THE bottom nav of every app (#1154). Selection is Cloud Search's: the selected item's icon and label take the
 * accent colour, the icon lifts and the label rises in; the others stay in the idle ink. There is no gray circle.
 * The bar is a rounded glass pill; its cells shrink evenly when more than fit at [BottomSpec.CELL]. [collapsed] drops
 * the labels (the scroll-collapse of the old island).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
public fun NavBarBottom(
    entries: List<BottomNavEntry>,
    selectedId: String?,
    onSelect: (BottomNavEntry) -> Unit,
    dark: Boolean,
    modifier: Modifier = Modifier,
    /** Scrolled down (BottomNavCollapse, #1159): the non-selected labels fold away and the bar shrinks; the selected label stays. */
    collapsed: Boolean = LocalNavChromeCollapse.current?.collapsed ?: false,
    /** HIDDEN scroll state (a downward drag in progress): the whole bar is away. Default: the chrome's shared state. */
    hidden: Boolean = com.diegonmarcos.superapp.bottomnav.chromeHidden(),
    /**
     * #2043 the bar's PAGES of icons, entry ids in display order (NavDecl.bottomPageIds(), from build.json::ui.bottom_nav_paging).
     * Two or more pages that name every entry exactly once: one page is shown, a horizontal swipe on the bar turns it, dots below
     * the icons show which. Anything else (the default: none) = the bar as it always was, one row, the same pixels.
     */
    pages: List<List<String>> = emptyList(),
    /**
     * #2050 the name of each page (NavDecl.bottomPageNames(), from build.json::ui.bottom_nav_paging.names; "" = unnamed). Any name turns
     * on the EXPANDED bar: a swipe up on a paged bar shows every page, one row per page, its name as a subtitle; a swipe down, or a
     * tap on an icon, folds it back. None (the default) = no expansion, the bar as before.
     */
    pageNames: List<String> = emptyList(),
    /** #2050 the pages wrap around: a swipe left on the last page shows the first, a swipe right on the first the last (NavDecl.bottomPagesWrap()). */
    wrap: Boolean = false,
    /** #2528 the raised bubble's gradient on the one-row bar, for an app whose design colours it (default: the fleet's). */
    emphasis: List<Color> = listOf(BottomSpec.EMPHASIS_FROM, BottomSpec.EMPHASIS_TO),
) {
    // #1160 the keyboard HIDES the bar (it used to be lifted above it); the host gives the room back to the content.
    if (navHiddenByIme()) return
    // #2326 a tap on the bar leaves the Profile page; the bar says where it starts, so the page ends above it.
    val profile = LocalProfileRoute.current
    DisposableEffect(profile) { onDispose { profile?.barTop = Float.NaN } }
    val select: (BottomNavEntry) -> Unit = { e -> ProfileRoutes.closeAll(); FleetSettingsRoute.close(); onSelect(e) }
    DisposableEffect(Unit) { onDispose { FleetSettingsRoute.barTop = Float.NaN } }
    // Clean mode (NavUiMode): compact and icons only, a smaller bar, so the reading area gets the room (sizes: NavTokens.clean*).
    val clean = !NavUiDecl.plan(currentNavUi().mode).bottomLabels
    val tokens = LocalNavTokens.current ?: NavTokens()
    // #2400 a one-row bar with an emphasised item keeps room above itself for the bubble; every other bar measures as before.
    val raised = !clean && entries.any { it.emphasized } && NavBarPages.group(entries.map { it.id }, pages) == null
    ChromeBarVisibility(hidden = hidden) {
    Box(
        // the bar exposes its tags as resource ids wherever it is hosted (the runtime nav walk, cloud-android-nav-walk.py, reads them)
        modifier.platformTestTagsAsResourceId().fillMaxWidth()
            .onGloballyPositioned { profile?.barTop = it.positionInWindow().y; FleetSettingsRoute.barTop = it.positionInWindow().y }
            .windowInsetsPadding(bottomNavInsets().only(WindowInsetsSides.Bottom))
            .padding(bottom = if (clean) tokens.cleanBottomMargin else BottomSpec.BOTTOM_MARGIN, start = BottomSpec.SIDE_GUTTER, end = BottomSpec.SIDE_GUTTER)
            .padding(top = if (raised) BottomSpec.EMPHASIS_RAISE else 0.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val shape = RoundedCornerShape(BottomSpec.RADIUS)
        BoxWithConstraints(Modifier.widthIn(max = BottomSpec.MAX_WIDTH).fillMaxWidth()) {
            // #2043 a declared split that names every entry once is drawn paged; anything else is the one row below, unchanged.
            val groups = NavBarPages.group(entries.map { it.id }, pages)
            if (groups != null) {
                PagedBar(entries, groups, selectedId, select, dark, clean, collapsed, tokens, shape, maxWidth, pageNames, wrap)
                return@BoxWithConstraints
            }
            val cell = BottomSpec.cellWidth(maxWidth, entries.size)
            // #1698 each label's room: its share of the bar (at least the cell)
            val labelRoom = maxOf(cell, maxWidth / maxOf(1, entries.size))
            val barHeight by animateDpAsState(
                if (clean) tokens.cleanBarHeight else if (collapsed) BottomSpec.COLLAPSED_HEIGHT else BottomSpec.HEIGHT, label = "navbottom_height",
            )
            val cellHeight = if (clean) tokens.cleanCellHeight else if (collapsed) BottomSpec.COLLAPSED_CELL else BottomSpec.CELL
            Row(
                Modifier.fillMaxWidth().height(barHeight).testTag(BottomTags.BAR)
                    // #2400 a raised bar paints its pill without clipping, so the bubble may stand above it
                    .then(if (raised) Modifier.background(BottomSpec.fill(dark), shape) else Modifier.clip(shape).background(BottomSpec.fill(dark)))
                    .border(1.dp, BottomSpec.border(dark), shape)
                    .padding(horizontal = BottomSpec.INNER_PAD)
                    .selectableGroup()
                    .semantics { collectionInfo = CollectionInfo(rowCount = 1, columnCount = entries.size) },
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                entries.forEachIndexed { index, e ->
                    BarCell(e, index, e.id == selectedId, select, dark, clean, collapsed, cell, cellHeight, labelRoom, tokens, emphasis)
                }
            }
        }
    }
    }
}

/**
 * One item of the bar: the cell, its icon (lifted while labelled) and its label. The one-page row and every page of a paged bar
 * (#2043) draw this same cell, so paging changes where a cell sits and nothing about how it looks.
 */
@Composable
private fun BarCell(
    e: BottomNavEntry, index: Int, on: Boolean, onSelect: (BottomNavEntry) -> Unit, dark: Boolean, clean: Boolean, collapsed: Boolean,
    cell: Dp, cellHeight: Dp, labelRoom: Dp, tokens: NavTokens,
    emphasis: List<Color> = listOf(BottomSpec.EMPHASIS_FROM, BottomSpec.EMPHASIS_TO),
) {
    val ink = if (on) BottomSpec.selectedInk(dark) else BottomSpec.idleInk(dark)
    // #1159 at rest EVERY item shows its label; scrolled down only the selected one does.
    val labelled = !clean && (!collapsed || on)
    val lift by animateDpAsState(if (labelled) -BottomSpec.LIFT else 0.dp, label = "navbottom_lift")
    val show by animateFloatAsState(if (labelled) 1f else 0f, label = "navbottom_label")
    Box(
        // #1415 no clip: a CircleShape clip cut the label's ends ("Contacts" on a six-item bar). The touch
        // feedback keeps its circle as an unbounded ripple of the cell's radius.
        Modifier.size(cell, cellHeight).testTag(BottomTags.item(e.id))
            .selectable(
                selected = on, interactionSource = null,
                indication = androidx.compose.material3.ripple(bounded = false, radius = minOf(cell, cellHeight) / 2),
                role = Role.Tab, onClick = { onSelect(e) },
            )
            .semantics { collectionItemInfo = CollectionItemInfo(0, 1, index, 1); if (clean) contentDescription = e.label },
        contentAlignment = Alignment.Center,
    ) {
        if (e.emphasized && !clean) {
            // #2400 the raised bubble: gradient disc ringed in the page colour, its top EMPHASIS_RAISE above the bar
            val bubble = if (collapsed) BottomSpec.EMPHASIS_BUBBLE_COLLAPSED else BottomSpec.EMPHASIS_BUBBLE
            Box(
                Modifier.align(Alignment.TopCenter).offset(y = -BottomSpec.EMPHASIS_RAISE).requiredSize(bubble).testTag(BottomTags.bubble(e.id))
                    .clip(CircleShape).background(Brush.linearGradient(emphasis))
                    .border(BottomSpec.EMPHASIS_RING, ThemeBackground.colors(dark).island, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(e.icon, contentDescription = null, tint = if (e.tinted) Color.White else Color.Unspecified, modifier = Modifier.size(BottomSpec.EMPHASIS_ICON).testTag(BottomTags.icon(e.id)))
            }
        } else Box(Modifier.offset(y = lift)) {
            Icon(e.icon, contentDescription = null, tint = if (e.tinted) ink else Color.Unspecified, modifier = Modifier.size(if (clean) tokens.cleanIconSize else BottomSpec.ICON).testTag(BottomTags.icon(e.id)))
        }
        // The label fades with the state and leaves the tree once faded out (a hidden label is not a node).
        if (show > 0f) Text(
            // #1698 a long label shrinks to fit (BottomSpec.labelSize) and is never cut: unbounded width, no ellipsis.
            e.label, color = ink, fontSize = BottomSpec.labelSize(e.label, labelRoom), fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
            modifier = Modifier.align(Alignment.BottomCenter).wrapContentWidth(unbounded = true).padding(bottom = BottomSpec.LABEL_BOTTOM)
                .testTag(BottomTags.label(e.id))
                .graphicsLayer { alpha = show },
        )
    }
}

/**
 * #2043 a bar in PAGES of icons ([groups]: the entry indexes of each page, in display order, from [NavBarPages.group]).
 *
 * One page fills the bar at a time. A horizontal drag on the bar slides the whole row with the finger (past the first or the last
 * page at a third of the travel, the rubber band) and on release it SNAPS: to the next or previous page when the drag passed
 * [NavBarPages.TURN_FRACTION] of the width or was flung, else back ([NavBarPages.settle]); it never rests between two pages, so
 * half an icon is never shown. Below the icons, inside the bar, one small dot per page in a centred row, the current page's dot
 * brighter; no text. Taps, labels, the selected state and the scroll collapse/hide are the one-page bar's: every cell is [BarCell].
 * A selection that lands on another page turns the bar to it; the shown page is remembered per split ([NavBarPageStore]).
 */
@Composable
private fun PagedBar(
    entries: List<BottomNavEntry>,
    groups: List<List<Int>>,
    selectedId: String?,
    onSelect: (BottomNavEntry) -> Unit,
    dark: Boolean,
    clean: Boolean,
    collapsed: Boolean,
    tokens: NavTokens,
    shape: RoundedCornerShape,
    maxWidth: Dp,
    pageNames: List<String> = emptyList(),
    wrap: Boolean = false,
) {
    val pages = groups.map { g -> g.map { entries[it].id } }
    val count = groups.size
    // every page draws cells of the fullest page's size, so the icons do not change size from page to page
    val perPage = groups.maxOf { it.size }
    val cell = BottomSpec.cellWidth(maxWidth, perPage)
    val labelRoom = maxOf(cell, maxWidth / maxOf(1, perPage))
    val barHeight by animateDpAsState(
        if (clean) tokens.cleanBarHeight else if (collapsed) BottomSpec.COLLAPSED_HEIGHT else BottomSpec.HEIGHT, label = "navbottom_height",
    )
    val cellHeight = if (clean) tokens.cleanCellHeight else if (collapsed) BottomSpec.COLLAPSED_CELL else BottomSpec.CELL

    val ctx = navContext()
    val store = LocalNavBarPageStore.current ?: remember(ctx) { platformNavBarPageStore(ctx) }
    val key = NavBarPages.key(pages)
    var page by rememberSaveable(key) { mutableIntStateOf(NavBarPages.initial(pages, store.read(key), selectedId)) }
    // where the row is, in pages (animated between them), and the finger's travel of the drag in progress, in px
    val pos = remember(key) { Animatable(page.toFloat()) }
    var drag by remember(key) { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val widthPx = with(density) { maxWidth.toPx() }
    val flingPx = with(density) { NavBarPages.FLING_DP_PER_S.dp.toPx() }
    val settleSpec = tween<Float>(NavBarPages.SETTLE_MS, easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f))
    // #2050 the expanded bar: only with declared page names; a vertical swipe on the bar opens (up) and folds (down) it
    val names = List(count) { pageNames.getOrNull(it).orEmpty() }
    val expandable = names.any { it.isNotBlank() }
    var expanded by rememberSaveable(key) { mutableStateOf(false) }
    var vdrag by remember(key) { mutableFloatStateOf(0f) }
    val heightPx = with(density) { barHeight.toPx() }

    // a selection that lands on another page (a tap there, a deep link, a restored section) turns the bar to that page
    var seen by remember(key) { mutableStateOf(selectedId) }
    LaunchedEffect(selectedId, key) {
        if (selectedId == seen) return@LaunchedEffect
        seen = selectedId
        val target = NavBarPages.pageOf(pages, selectedId)
        if (target >= 0 && target != page) {
            page = target
            store.write(key, target)
            pos.snapTo(NavBarPages.nearest(pos.value, page, count, wrap))   // #2050 the short way round on a wrapping bar
            pos.animateTo(page.toFloat(), settleSpec)
        }
    }

    val dragState = rememberDraggableState { delta -> drag += delta }
    val vdragState = rememberDraggableState { delta -> vdrag += delta }
    val showAll = platformShowPagesLabel()
    val showOne = platformShowOnePageLabel()
    // #2050 the swipe-up cue: a grabber centred at the top of a bar with page names (the bottom-sheet handle); a tap toggles the bar too.
    // TalkBack reads it as a button "Show all pages" / "Show one page" (values, values-es). Bars without names draw none (same pixels).
    val handleRoom = if (expandable) BottomSpec.HANDLE_ROOM else 0.dp
    val handle: @Composable (Modifier) -> Unit = { m ->
        Box(
            m.size(BottomSpec.HANDLE_TOUCH_WIDTH, BottomSpec.HANDLE_ROOM).testTag(BottomTags.HANDLE)
                .clickable(onClickLabel = if (expanded) showOne else showAll, role = Role.Button) { expanded = !expanded }
                .semantics { contentDescription = if (expanded) showOne else showAll },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(BottomSpec.HANDLE_WIDTH, BottomSpec.HANDLE_HEIGHT).clip(CircleShape).background(BottomSpec.handleInk(dark)))
        }
    }
    Box(
        Modifier.fillMaxWidth().animateContentSize().testTag(BottomTags.BAR)
            .clip(shape).background(BottomSpec.fill(dark)).border(1.dp, BottomSpec.border(dark), shape)
            .then(if (!expandable) Modifier else Modifier.draggable(
                vdragState, Orientation.Vertical,
                onDragStarted = { vdrag = 0f },
                onDragStopped = { velocity -> expanded = NavBarPages.expandSettle(expanded, vdrag, velocity, heightPx, flingPx); vdrag = 0f },
            ))
            .then(if (expanded) Modifier else Modifier.draggable(
                dragState, Orientation.Horizontal,
                onDragStarted = { scope.launch(start = CoroutineStart.UNDISPATCHED) { pos.stop() } },
                onDragStopped = { velocity ->
                    val from = page
                    val target = NavBarPages.settle(from, drag, velocity, widthPx, flingPx, count, wrap)
                    // hand the finger's offset over to the animation without a jump (all before the next frame), then settle on a whole page;
                    // #2050 on a wrapping bar the position is first moved by whole turns next to the target (the same picture), so the row
                    // goes one page on across the seam instead of back across every page
                    val shown = NavBarPages.nearest(if (widthPx > 0f) pos.value - NavBarPages.dragOffset(from, drag, widthPx, count, wrap) / widthPx else pos.value, target, count, wrap)
                    if (target != page) { page = target; store.write(key, target) }
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        pos.snapTo(shown)
                        drag = 0f
                        pos.animateTo(target.toFloat(), settleSpec)
                    }
                },
            ))
            .selectableGroup()
            .semantics {
                collectionInfo = CollectionInfo(rowCount = if (expanded) count else 1, columnCount = if (expanded) perPage else entries.size)
                if (expandable) {
                    barExpanded = expanded
                    customActions = listOf(CustomAccessibilityAction(if (expanded) showOne else showAll) { expanded = !expanded; true })
                }
            },
    ) {
        // a cell's tab position (TalkBack's "n of N") is where it is drawn: page 1 left to right, then page 2
        val shownAt = groups.flatten().withIndex().associate { (at, i) -> i to at }
        if (expanded) {
            // #2050 every page, one row each, its name as a subtitle above its icons; a tap selects and folds the bar back
            Column(Modifier.fillMaxWidth().padding(bottom = BottomSpec.EXPANDED_PAD).testTag(BottomTags.EXPANDED).semantics { barExpanded = true }) {
                handle(Modifier.align(Alignment.CenterHorizontally))
                groups.forEachIndexed { p, g ->
                    val current = selectedId != null && selectedId in pages[p]
                    Text(
                        names[p].ifBlank { platformPageLabel(p + 1) },
                        color = BottomSpec.nameInk(dark, current), fontSize = BottomSpec.EXPANDED_NAME, fontWeight = FontWeight.Medium, maxLines = 1,
                        modifier = Modifier.padding(horizontal = BottomSpec.INNER_PAD * 2).height(BottomSpec.EXPANDED_NAME_ROOM).testTag(BottomTags.pageName(p)),
                    )
                    Row(
                        Modifier.fillMaxWidth().height(barHeight).testTag(BottomTags.expandedPage(p)).padding(horizontal = BottomSpec.INNER_PAD),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        g.forEach { i ->
                            BarCell(entries[i], shownAt.getValue(i), entries[i].id == selectedId, { e -> expanded = false; onSelect(e) }, dark, clean, collapsed, cell, cellHeight, labelRoom, tokens)
                        }
                    }
                }
            }
            return@Box
        }
        Box(Modifier.fillMaxWidth().height(handleRoom + barHeight + BottomSpec.PAGER_ROOM)) {
        if (expandable) handle(Modifier.align(Alignment.TopCenter))
        groups.forEachIndexed { p, g ->
            Row(
                Modifier.align(Alignment.TopStart).padding(top = handleRoom).fillMaxWidth().height(barHeight)
                    // physical, not mirrored: the finger's travel and the row's are the same direction in any layout direction;
                    // #2050 on a wrapping bar each page is drawn the short way round (the last page left of the first)
                    .absoluteOffset {
                        // the position the row shows, in pages (fractional while a finger drags or the row settles), read at layout
                        val shownPos = if (widthPx > 0f) pos.value - NavBarPages.dragOffset(page, drag, widthPx, count, wrap) / widthPx else pos.value
                        IntOffset((NavBarPages.rowOffset(p, shownPos, count, wrap) * widthPx).roundToInt(), 0)
                    }
                    .testTag(BottomTags.page(p))
                    .padding(horizontal = BottomSpec.INNER_PAD),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                g.forEach { i -> BarCell(entries[i], shownAt.getValue(i), entries[i].id == selectedId, onSelect, dark, clean, collapsed, cell, cellHeight, labelRoom, tokens) }
            }
        }
        // the indicator: one dot per page, centred below the icons, the current one brighter (and a touch larger); no text
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = BottomSpec.DOT_BOTTOM).testTag(BottomTags.PAGER),
            horizontalArrangement = Arrangement.spacedBy(BottomSpec.DOT_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(count) { i ->
                val current = i == page
                val grow by animateFloatAsState(if (current) BottomSpec.DOT_ON_SCALE else 1f, label = "navbottom_dot")
                Box(
                    Modifier.size(BottomSpec.DOT).graphicsLayer { scaleX = grow; scaleY = grow }
                        .clip(CircleShape).background(BottomSpec.dotInk(dark, current))
                        .testTag(BottomTags.dot(i))
                        .semantics { pageDotCurrent = current },
                )
            }
        }
        }
    }
}

/** The content slot of [NavBarBottomHost]: the SAME tag libs:bottomnav's BottomNavHost gives its content. */
public const val NAV_BAR_BOTTOM_CONTENT_TAG: String = "bottomnav_content"

/** #1257 the bar's slot under the content: it keeps the bar's EXPANDED height while the bar collapses or hides. */
public const val NAV_BAR_BOTTOM_SLOT_TAG: String = "bottomnav_slot"

/** #1257 the slot re-measures only while the bar is fully expanded (rest state), so a collapse or a hide never shrinks it. */
public fun navBottomSlotShouldMeasure(collapsed: Boolean, hidden: Boolean): Boolean = !collapsed && !hidden

/**
 * The fleet's bottom-nav host (#1154), the successor of libs:bottomnav's BottomNavHost: [content] above the bar on the shared
 * page gradient (libs:theme-background), ending where the bar's clearance begins, and scrolling the content collapses the bar
 * to icons ([BottomNavCollapse], consuming nothing). What a tap does is the app's. [dark] picks the shared palette; the fleet's
 * apps are dark launchers, so it defaults to dark.
 */
@Composable
public fun NavBarBottomHost(
    entries: List<BottomNavEntry>,
    selectedId: String?,
    onSelect: (BottomNavEntry) -> Unit,
    modifier: Modifier = Modifier,
    dark: Boolean = true,
    /** #2043 the bar's pages of icons (see [NavBarBottom]); none = one page, the bar as it always was. */
    pages: List<List<String>> = emptyList(),
    /** #2050 the pages' names (see [NavBarBottom]); none = no expanded bar. */
    pageNames: List<String> = emptyList(),
    /** #2050 the pages wrap around (see [NavBarBottom]). */
    wrap: Boolean = false,
    content: @Composable () -> Unit,
) {
    // #1157 one connection for the whole chrome: an outer scaffold's, else this host's own (provided to everything inside).
    val inherited = LocalNavChromeCollapse.current
    val own = rememberBottomNavCollapse()
    // scroll-hide on (the default) hides EVERY bar on a downward scroll until an upward one; off pins them.
    own.policy = currentScrollPolicy()
    val collapse = inherited ?: own
    if (inherited == null) com.diegonmarcos.superapp.bottomnav.PublishChromeHide(own)   // #2099 fragment pages' chrome follows
    val insets = bottomNavInsets()
    // #1257 THE BAR'S SLOT KEEPS THE BAR'S EXPANDED HEIGHT (its own measure: cell height + margin + the bottom system-bar inset).
    // The bar used to leave the column while a drag was in progress (HIDDEN) and shrink when collapsed, so the content's
    // viewport grew during the drag and shrank again on release: a list scrolled to its end lost its last rows below the
    // new bottom edge every time the owner reached for them. With a constant slot the viewport never changes size; the bar
    // collapses and hides INSIDE its slot. The slot's height is published as LocalNavBottomClearance (read by pages, never typed).
    val density = androidx.compose.ui.platform.LocalDensity.current
    var expandedPx by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val ime = navHiddenByIme()
    // scroll-hide (the Hide policy): a hidden bar gives its room back, the page reads over it; every other policy keeps the slot (#1257)
    val slotGivenBack = collapse.policy == ChromeScrollPolicy.Hide && collapse.hidden
    val slot = if (ime || slotGivenBack) 0.dp else with(density) { expandedPx.toDp() }
    // #2484 Settings > UI: the bar at the bottom (default), at the top, or a rail on the left. The page moves with it, keeping its state.
    val placement = fleetPlacement().value
    val view = fleetViewMode().value
    val latest by rememberUpdatedState(content)
    val page = remember { movableContentOf { latest() } }
    val atBottom = placement == FleetNavPlacement.Bottom
    androidx.compose.runtime.CompositionLocalProvider(LocalNavChromeCollapse provides collapse, LocalNavBottomClearance provides if (atBottom) slot else 0.dp) {
    if (placement == FleetNavPlacement.Left) {
        Row(modifier.fillMaxSize().themeBackground(dark)) {
            NavSideRail(entries, selectedId, onSelect, dark, labelled = view == FleetViewMode.Desktop)
            Box(Modifier.weight(1f).fillMaxHeight().testTag(NAV_BAR_BOTTOM_CONTENT_TAG)) { page() }
        }
    } else if (placement == FleetNavPlacement.Top) {
        Column(modifier.fillMaxSize().themeBackground(dark)) {
            Box(Modifier.fillMaxWidth().consumeWindowInsets(insets.only(WindowInsetsSides.Bottom))) {
                NavBarBottom(entries, selectedId, onSelect, dark, collapsed = false, hidden = false, pages = pages, pageNames = pageNames, wrap = wrap)
            }
            Box(Modifier.weight(1f).fillMaxWidth().testTag(NAV_BAR_BOTTOM_CONTENT_TAG)) { page() }
        }
    } else Column(modifier.fillMaxSize().themeBackground(dark)) {
        // The bar clears the bottom system bar itself, so the content must not clear it a second time (consumed for the content ONLY).
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .then(if (ime) Modifier else Modifier.consumeWindowInsets(insets.only(WindowInsetsSides.Bottom)))
                .then(if (inherited == null) Modifier.chromeScroll(own) else Modifier)
                .testTag(NAV_BAR_BOTTOM_CONTENT_TAG),
        ) { page() }
        Box(Modifier.fillMaxWidth().heightIn(min = slot).testTag(NAV_BAR_BOTTOM_SLOT_TAG), contentAlignment = Alignment.BottomCenter) {
            NavBarBottom(entries, selectedId, onSelect, dark, collapsed = collapse.collapsed, pages = pages, pageNames = pageNames, wrap = wrap,
                modifier = Modifier.onSizeChanged { sz -> if (navBottomSlotShouldMeasure(collapse.collapsed, collapse.hidden)) expandedPx = sz.height })
        }
    }
    }
}

/** #2484 the same entries as a rail down the left side (tablet and desktop view): icons, or icons with their names when [labelled]. */
@Composable
public fun NavSideRail(entries: List<BottomNavEntry>, selectedId: String?, onSelect: (BottomNavEntry) -> Unit, dark: Boolean, labelled: Boolean) {
    val profile = LocalProfileRoute.current
    Column(
        Modifier.fillMaxHeight().width(if (labelled) 168.dp else 64.dp).platformTestTagsAsResourceId().background(BottomSpec.fill(dark))
            .windowInsetsPadding(bottomNavInsets().only(WindowInsetsSides.Bottom)).verticalScroll(rememberScrollState())
            .selectableGroup().testTag(BottomTags.BAR).padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        profile?.barTop = Float.NaN
        entries.forEach { e ->
            val on = e.id == selectedId
            val ink = if (on) BottomSpec.selectedInk(dark) else BottomSpec.idleInk(dark)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = on, role = Role.Tab) { ProfileRoutes.closeAll(); FleetSettingsRoute.close(); onSelect(e) }
                    .testTag(BottomTags.item(e.id)).semantics { contentDescription = e.label }.padding(horizontal = if (labelled) 14.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (labelled) Arrangement.spacedBy(10.dp) else Arrangement.Center,
            ) {
                Icon(e.icon, contentDescription = null, tint = if (e.tinted) ink else Color.Unspecified, modifier = Modifier.size(24.dp))
                if (labelled) Text(e.label, color = ink, fontSize = 12.sp, maxLines = 2)
            }
        }
    }
}
