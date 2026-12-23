package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.Fragment
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette

/**
 * #648 a content tab: a strip over that tab's DECLARED pages, and one container the
 * selected page's fragment is swapped into.
 *
 * ONE implementation for every paged tab, so adding a page is a build.json edit. The strip
 * is libs:bottomnav's PageTabs over the section's declared pages (#868) — the labels are
 * never spelled here.
 *
 * THE RULE THIS CLASS ENFORCES AT RUNTIME, and the tester at build time: a declared page
 * MUST resolve to a real fragment. [pageFragment] returning null is treated as a
 * programming error and says so on screen, rather than drawing an empty pane that looks
 * like a page with nothing in it. There is deliberately no "not built yet" state to fall
 * back into: a tab the declaration lists is a tab that works, and the only way to keep
 * that true is to declare a page when it is implemented and not before.
 *
 * 2026-10-16 owner decision: all apps must be Compose — the tab is a [KitComposeFragment].
 */
abstract class PagedFragment : KitComposeFragment() {

    /** That tab's declared pages, from build.json::ui.<tab>.pages. */
    abstract fun pages(): List<NavPage>

    /** The real fragment for a declared page id. Null means the declaration is a lie. */
    abstract fun pageFragment(pageId: String): Fragment?

    /**
     * The fragment for a NESTED declared page: [leafId] is a page under the top page [parentId] (build.json `pages` inside a
     * page, drawn as a second strip). Default: the leaf resolves like any page.
     */
    open fun leafFragment(parentId: String, leafId: String): Fragment? = pageFragment(leafId)

    /** The tab's declared section, when it declares page groups (`nav_mode: horizontal_two_rows` + `groups`, #1437). */
    open fun section(): NavSection? = null

    /**
     * #2171 a tab whose selected page draws a body of its own under the grouped rows (Projects > Apps by Proj / Apps by Host: the project row,
     * Topology | Table, Filters and the body of the former Containers tab). The rows themselves stay the shared [NavBarTopSecondRows].
     */
    protected open fun ownBody(): Boolean = false

    @Composable
    protected open fun OwnBody(modifier: Modifier) {}

    /** #2250 what [section] depends on: the grouped rows are read again when it changes (Infra's horizontal parents). */
    protected open fun sectionKey(): Any = Unit

    /** #2182 the section as its grouped rows draw it (a tab may restyle a row's chips; ids, order and rows stay the declaration's). */
    protected open fun rowsSection(section: NavSection): NavSection = section

    /** Pages marked selected in the grouped rows besides the selected page (rows that filter independently: Apps by Proj AND Apps by Host). */
    protected open fun groupSelectedIds(): Set<String> = emptySet()

    /** A pick in the grouped rows a tab answers itself (true = handled); the default selects the page. */
    protected open fun onGroupPick(page: NavPage): Boolean = false

    /** Called with every id [select] resolves (opened by id, a pick or a restore), so a tab with its own body can read its state from it. */
    protected open fun onSelected(id: String?) {}

    /** The nested and deeper page ids under the selected top page, for a tab that draws its own body. */
    protected val selectedDeepId: String? get() = selectedDeep

    /** A row drawn above the tab strip (null = none): the Containers page-wide Filters. */
    @Composable
    open fun AboveStrip() {}

    private var selected by mutableStateOf<String?>(null)

    /** The selected nested page of the selected top page (null when that page declares none). */
    private var selectedSub by mutableStateOf<String?>(null)

    /** #2047 a page id below [selectedSub] (Network > VPN > Topo > Routes): handed to the [NestedPagesFragment] that draws that level. */
    private var selectedDeep by mutableStateOf<String?>(null)

    /** The selected top page and nested page ids, for a tab that draws its own rows (Containers, #1941); [selectLeaf] picks a nested page of the selected top page. */
    protected val selectedTop: String? get() = selected
    protected val selectedLeaf: String? get() = selectedSub
    protected fun selectLeaf(id: String) { selectedSub = id }

    /**
     * [id] as (top page, nested page, deeper page): a top page id gives its first nested page, a nested id its parent; #2047 an id
     * any level further down (a page of a nested page) gives the nested page that holds it, and itself as the deeper page. Null when undeclared.
     */
    private fun locate(id: String?): Triple<String, String?, String?>? {
        val top = pages().firstOrNull { it.id == id } ?: pages().firstOrNull { p -> NestedPages.holds(p.pages, id) } ?: return null
        val sub = top.pages.firstOrNull { it.id == id } ?: top.pages.firstOrNull { NestedPages.holds(it.pages, id) } ?: top.pages.firstOrNull()
        val deep = id.takeIf { sub != null && it != sub.id && NestedPages.holds(sub.pages, it) }
        return Triple(top.id, sub?.id, deep)
    }

    private fun select(id: String?) {
        val at = locate(id) ?: return
        onSelected(id)
        selected = at.first
        selectedSub = at.second
        selectedDeep = at.third
    }

    /** Show a declared page of this tab (a pivot link from one page to a sibling); an id the tab does not declare is ignored. */
    fun openPage(pageId: String) = select(pageId)

    /** True when [pageId] is a top or nested page of THIS tab (a pivot to another tab goes through the host instead). */
    fun hasPage(pageId: String) = locate(pageId) != null

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val declared = pages()
        val restored = savedInstanceState?.getString(STATE_PAGE) ?: arguments?.getString(ARG_PAGE)
        select(restored ?: declared.firstOrNull()?.id)
    }

    @Composable
    override fun Content() {
        val declared = remember { pages() }
        // Tell the shell which page this tab shows, so its drawer marks it (the shell does not own the strip).
        LaunchedEffect(selected, selectedSub) {
            val tab = arguments?.getString(ARG_TAB)
            val page = selectedSub ?: selected
            if (tab != null && page != null) (activity as? PageListener)?.onPageShown(tab, page)
        }
        Column(Modifier.fillMaxSize()) {
            AboveStrip()
            // A single declared page needs no strip: the tab IS that page, and a one-item
            // picker is chrome that cannot be used. #868 the strip is libs:bottomnav's; the
            // section sits under the shell's own inset padding, so the strip adds none.
            val grouped = remember(sectionKey()) { section()?.takeIf { it.rows == SecondRowMode.ManyRows && it.groups.isNotEmpty() }?.let { rowsSection(it) } }
            if (grouped != null) {
                // One row per declared group (Bare | Personal | Domains), drawn by libs:ui-nav-bars, never a fork.
                NavBarTopSecondRows(
                    section = grouped,
                    selectedId = if (ownBody()) null else selected,
                    onSelect = { if (!onGroupPick(it)) select(it.id) },
                    underTopChrome = false,
                    selectedIds = groupSelectedIds(),
                )
            } else if (!ownBody() && declared.size > 1) {
                NavBarTopSecondRow(
                    pages = declared,
                    selectedId = selected,
                    onSelect = { select(it.id) },
                    underTopChrome = false,
                )
            }
            val id = selected
            if (ownBody()) { OwnBody(Modifier.weight(1f)); return@Column }
            // A page that declares pages of its own (Containers: a project, then Topology | Table) draws a second strip.
            val subs = declared.firstOrNull { it.id == id }?.pages.orEmpty()
            if (subs.size > 1) {
                NavBarTopSecondRow(
                    pages = subs,
                    selectedId = selectedSub,
                    onSelect = { selectedSub = it.id; selectedDeep = null },
                    underTopChrome = false,
                )
            }
            if (id != null) {
                val leaf = selectedSub
                val deep = selectedDeep
                // #2047 a nested page that declares pages of its own (Network > VPN > Topo) is a further strip: NestedPagesFragment draws it
                // and resolves each of its pages through this tab's leafFragment, so the dispatch stays in one place.
                val leafPage = subs.firstOrNull { it.id == leaf }
                C3FragmentHost(
                    fm = childFragmentManager,
                    containerId = R.id.page_container,
                    key = (leaf ?: id) + (deep?.let { "|$it" }.orEmpty()),
                    modifier = Modifier.weight(1f),
                ) {
                    // A declared page with no fragment. Stated, not drawn blank.
                    (if (leaf != null && leafPage != null && leafPage.pages.isNotEmpty()) NestedPagesFragment.newInstance(arguments?.getString(ARG_TAB).orEmpty(), leaf, deep)
                        else if (leaf != null) leafFragment(id, leaf) else pageFragment(id)) ?: UndeclaredPageFragment.newInstance(leaf ?: id)
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PAGE, selectedDeep ?: selectedSub ?: selected)
    }

    /** The host that wants to know which page a tab is showing. */
    interface PageListener {
        fun onPageShown(tab: String, page: String)
    }

    companion object {
        private const val STATE_PAGE = "c3_selected_page"
        const val ARG_TAB = "c3_tab"
        const val ARG_PAGE = "c3_page"

        /** The arguments that open [tab] on [page] (null = its first page). */
        fun args(tab: String, page: String?) = Bundle().apply {
            putString(ARG_TAB, tab)
            if (page != null) putString(ARG_PAGE, page)
        }
    }
}

/** #2047 pure helpers over the declared page tree (the JVM suite runs them). */
object NestedPages {
    /** True when [id] is one of [pages] or a page anywhere below them. */
    fun holds(pages: List<NavPage>, id: String?): Boolean = id != null && pages.any { it.id == id || holds(it.pages, id) }

    /** The child of [pages] that is [id] or holds it; null when none does. */
    fun childToward(pages: List<NavPage>, id: String?): NavPage? = pages.firstOrNull { it.id == id || holds(it.pages, id) }
}

/**
 * #2047 one more strip under a nested page that declares pages of its own (Network > VPN > Topo: Mesh WG WS CF1 | Routes | Security;
 * Projects > a project > Services > a service ...), to any depth. The strip is libs:ui-nav-bars' NavBarTopSecondRow over the DECLARED pages
 * (build.json), never a list of its own; each page resolves through the owning tab's [PagedFragment.leafFragment] (parent = this page),
 * and a page that nests further is another NestedPagesFragment. [ARG_DEEP] is a page id below this one to open on (a deep link).
 */
class NestedPagesFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    private fun owner(): PagedFragment? {
        var f: Fragment? = parentFragment
        while (f != null && f !is PagedFragment) f = f.parentFragment
        return f as? PagedFragment
    }

    @Composable
    override fun Content() {
        val tab = remember { arguments?.getString(ARG_TAB).orEmpty() }
        val pageId = remember { arguments?.getString(ARG_PAGE_ID).orEmpty() }
        val deep = remember { arguments?.getString(ARG_DEEP) }
        val page = remember { com.diegonmarcos.cloudc3.Declarations.nav.section(tab)?.path(pageId)?.lastOrNull() }
        val kids = page?.pages.orEmpty()
        var sel by androidx.compose.runtime.saveable.rememberSaveable(pageId) { mutableStateOf((NestedPages.childToward(kids, deep) ?: kids.firstOrNull())?.id.orEmpty()) }
        LaunchedEffect(sel) { if (sel.isNotBlank()) (activity as? PagedFragment.PageListener)?.onPageShown(tab, sel) }
        Column(Modifier.fillMaxSize()) {
            if (kids.size > 1) NavBarTopSecondRow(pages = kids, selectedId = sel, onSelect = { sel = it.id }, underTopChrome = false)
            val cur = kids.firstOrNull { it.id == sel }
            if (cur != null) C3FragmentHost(fm = childFragmentManager, containerId = R.id.page_container, key = cur.id, modifier = Modifier.weight(1f)) {
                (if (cur.pages.isNotEmpty()) newInstance(tab, cur.id, deep?.takeIf { NestedPages.holds(cur.pages, it) })
                    else owner()?.leafFragment(pageId, cur.id)) ?: UndeclaredPageFragment.newInstance(cur.id)
            }
        }
    }

    companion object {
        private const val ARG_TAB = "nested_tab"
        private const val ARG_PAGE_ID = "nested_page"
        private const val ARG_DEEP = "nested_deep"
        fun newInstance(tab: String, pageId: String, deep: String? = null) = NestedPagesFragment().apply {
            arguments = Bundle().apply { putString(ARG_TAB, tab); putString(ARG_PAGE_ID, pageId); deep?.let { putString(ARG_DEEP, it) } }
        }
    }
}
