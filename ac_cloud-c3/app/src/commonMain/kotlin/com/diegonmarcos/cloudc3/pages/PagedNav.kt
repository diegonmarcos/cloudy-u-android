package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import com.diegonmarcos.superapp.bottomnav.SideMenuPresence
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows
import com.diegonmarcos.superapp.navbartop2.NavSideMenu

/*
 * #2358 the paged navigation of a tab, shared by the APK (PagedFragment hosts a Fragment per page) and the web page (a composable per page): the selection
 * rules, the grouped rows, the strips and the parent row are written once here; only the page itself differs per target.
 */

/** #2047 pure helpers over the declared page tree (the JVM suite runs them). */
object NestedPages {
    /** True when [id] is one of [pages] or a page anywhere below them. */
    fun holds(pages: List<NavPage>, id: String?): Boolean = id != null && pages.any { it.id == id || holds(it.pages, id) }

    /** The child of [pages] that is [id] or holds it; null when none does. */
    fun childToward(pages: List<NavPage>, id: String?): NavPage? = pages.firstOrNull { it.id == id || holds(it.pages, id) }
}

/** The selection of a paged tab: a top page, its nested page and one deeper (#2047). [onSelected] hears every id [select] resolves. */
class C3PageState(private val pages: () -> List<NavPage>, private val onSelected: (String?) -> Unit = {}) {
    var selected by mutableStateOf<String?>(null)
        private set

    /** The selected nested page of the selected top page (null when that page declares none). */
    var sub by mutableStateOf<String?>(null)
        private set

    /** #2047 a page id below [sub] (Network > VPN > Topo > Routes): handed to the nested strip that draws that level. */
    var deep by mutableStateOf<String?>(null)
        private set

    /** The deepest selected id: what a restore asks for. */
    val current: String? get() = deep ?: sub ?: selected

    /**
     * [id] as (top page, nested page, deeper page): a top page id gives its first nested page, a nested id its parent; #2047 an id
     * any level further down (a page of a nested page) gives the nested page that holds it, and itself as the deeper page. Null when undeclared.
     */
    private fun locate(id: String?): Triple<String, String?, String?>? {
        val top = pages().firstOrNull { it.id == id } ?: pages().firstOrNull { p -> NestedPages.holds(p.pages, id) } ?: return null
        val child = top.pages.firstOrNull { it.id == id } ?: top.pages.firstOrNull { NestedPages.holds(it.pages, id) } ?: top.pages.firstOrNull()
        val below = id.takeIf { child != null && it != child.id && NestedPages.holds(child.pages, it) }
        return Triple(top.id, child?.id, below)
    }

    fun has(id: String): Boolean = locate(id) != null

    /** An id the tab does not declare is ignored. */
    fun select(id: String?) {
        val at = locate(id) ?: return
        onSelected(id)
        selected = at.first
        sub = at.second
        deep = at.third
    }

    fun selectLeaf(id: String) { sub = id }

    /** A pick on the second strip. */
    fun pickSub(id: String) { sub = id; deep = null }
}

/** The section when it draws grouped rows (`nav_mode: horizontal_two_rows` + `groups`, #1437), else null. */
fun NavSection?.asRows(): NavSection? = this?.takeIf { it.rows == SecondRowMode.ManyRows && it.groups.isNotEmpty() }

/** #2469 the section when its groups are a left side menu (`nav_mode: vertical_side_menu`), else null. */
fun NavSection?.asSide(): NavSection? = this?.takeIf { it.rows == SecondRowMode.SideMenu && it.groups.isNotEmpty() }

/**
 * The strips of a paged tab and, under them, its page. [page] draws the selected (top, nested, nested page, deeper) page; [own] replaces it for a tab that
 * draws a body of its own (#2171).
 */
@Composable
fun ColumnScope.C3PagedRows(
    declared: List<NavPage>,
    state: C3PageState,
    grouped: NavSection?,
    side: NavSection? = null,
    ownBody: Boolean = false,
    groupSelectedIds: Set<String> = emptySet(),
    onGroupPick: (NavPage) -> Boolean = { false },
    own: @Composable (Modifier) -> Unit = {},
    page: @Composable (top: String, leaf: String?, leafPage: NavPage?, deep: String?, modifier: Modifier) -> Unit,
) {
    // A single declared page needs no strip: the tab IS that page, and a one-item
    // picker is chrome that cannot be used. #868 the strip is libs:bottomnav's; the
    // section sits under the shell's own inset padding, so the strip adds none.
    if (side != null && !ownBody) {
        // #2469 the groups and their pages down the left, the page beside them; drawn by libs:ui-nav-bars, the menu folds to its rail
        var expanded by rememberSaveable { mutableStateOf(true) }
        val shown = state.selected
        Row(Modifier.weight(1f)) {
            NavSideMenu(side, shown, { state.select(it.id) }, if (expanded) SideMenuPresence.Expanded else SideMenuPresence.Rail, { expanded = !expanded })
            if (shown != null) page(shown, state.sub, null, state.deep, Modifier.weight(1f).fillMaxHeight())
        }
        return
    }
    if (grouped != null) {
        // One row per declared group (Bare | Personal | Domains), drawn by libs:ui-nav-bars, never a fork.
        NavBarTopSecondRows(
            section = grouped,
            selectedId = if (ownBody) null else state.selected,
            onSelect = { if (!onGroupPick(it)) state.select(it.id) },
            underTopChrome = false,
            selectedIds = groupSelectedIds,
        )
    } else if (!ownBody && declared.size > 1) {
        NavBarTopSecondRow(
            pages = declared,
            selectedId = state.selected,
            onSelect = { state.select(it.id) },
            underTopChrome = false,
        )
    }
    val id = state.selected
    if (ownBody) { own(Modifier.weight(1f)); return }
    // A page that declares pages of its own (Containers: a project, then Topology | Table) draws a second strip.
    val subs = declared.firstOrNull { it.id == id }?.pages.orEmpty()
    if (subs.size > 1) {
        NavBarTopSecondRow(
            pages = subs,
            selectedId = state.sub,
            onSelect = { state.pickSub(it.id) },
            underTopChrome = false,
        )
    }
    if (id != null) {
        // #2047 a nested page that declares pages of its own (Network > VPN > Topo) is a further strip ([C3NestedRows]).
        val leaf = state.sub
        page(id, leaf, subs.firstOrNull { it.id == leaf }, state.deep, Modifier.weight(1f))
    }
}

/** #2047 one more strip under a nested page that declares pages of its own, to any depth; [deep] is a page id below it to open on (a deep link). */
@Composable
fun C3NestedRows(kids: List<NavPage>, pageId: String, deep: String?, onShown: (String) -> Unit, page: @Composable (NavPage, Modifier) -> Unit) {
    var sel by rememberSaveable(pageId) { mutableStateOf((NestedPages.childToward(kids, deep) ?: kids.firstOrNull())?.id.orEmpty()) }
    LaunchedEffect(sel) { if (sel.isNotBlank()) onShown(sel) }
    Column(Modifier.fillMaxSize()) {
        if (kids.size > 1) NavBarTopSecondRow(pages = kids, selectedId = sel, onSelect = { sel = it.id }, underTopChrome = false)
        val cur = kids.firstOrNull { it.id == sel }
        if (cur != null) page(cur, Modifier.weight(1f))
    }
}

/** #2250 the horizontal parents of a section (Infra: Bare | Services | Diagrams): which one is picked, what rows it shows and what it hosts. */
class C3ParentRows(private val id: String) {
    private val parents = Declarations.hierarchy.parentsOf(id)
    var selected by mutableStateOf(parents.firstOrNull()?.id.orEmpty())
        private set

    /** The page of the hosted section a deep link or a restore asked for ("" = its first). */
    var hostedPage = ""
        private set

    private val current get() = parents.firstOrNull { it.id == selected }

    /** The section the picked parent draws whole, "" = it shows rows of this section. */
    val hosts: String get() = current?.hosts.orEmpty()

    /** What a restore of a hosting parent asks for. */
    val saved: String get() = hostedPage.ifBlank { selected }

    private val declared get() = Declarations.nav.section(id)

    /** The section as the picked parent shows it: only its groups. A section without parents is itself. */
    fun section(): NavSection? = declared?.let { s ->
        if (parents.isEmpty()) return@let s
        val groups = s.groups.filter { it.id in current?.groups.orEmpty() }
        s.copy(groups = groups, pages = groups.flatMap { it.pages })
    }

    private fun firstPage(group: String?) = declared?.groups?.firstOrNull { it.id == group }?.pages?.firstOrNull()

    /** A selected page picks the parent that holds its group. */
    fun follow(page: String?) {
        val group = declared?.groups?.firstOrNull { g -> g.pages.any { it.id == page } } ?: return
        parents.firstOrNull { group.id in it.groups }?.let { selected = it.id }
    }

    /** [want] names a parent, or a page of a hosted section. */
    fun restore(want: String, hasSelection: Boolean, open: (String) -> Unit) {
        val hosting = parents.firstOrNull { p -> p.hosts.isNotBlank() && Declarations.nav.section(p.hosts)?.allPages()?.any { it.id == want } == true }
        val parent = parents.firstOrNull { it.id == want } ?: hosting ?: return
        if (hosting != null) hostedPage = want
        // a parent picked by itself (drawer, title dropdown) shows the first page of its own first row, never another parent's
        if (!hasSelection) open((firstPage(parent.groups.firstOrNull()) ?: declared?.pages?.firstOrNull())?.id.orEmpty())
        selected = parent.id
    }

    /** The parents, drawn by the shared second row. */
    @Composable
    fun Strip(open: (String) -> Unit) {
        if (parents.isEmpty()) return
        NavBarTopSecondRow(
            pages = parents.map { NavPage(it.id, it.label, it.icon) },
            selectedId = selected,
            onSelect = { pick ->
                parents.firstOrNull { it.id == pick.id }?.let { p ->
                    firstPage(p.groups.firstOrNull())?.let { open(it.id) }
                    selected = p.id
                }
            },
            underTopChrome = false,
        )
    }
}
