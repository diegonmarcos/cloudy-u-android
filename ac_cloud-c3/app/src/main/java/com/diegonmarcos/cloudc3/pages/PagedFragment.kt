package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.fragment.app.Fragment
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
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
    protected val selectedDeepId: String? get() = state.deep

    /** A row drawn above the tab strip (null = none): the Containers page-wide Filters. */
    @Composable
    open fun AboveStrip() {}

    /** #2358 the selection rules are commonMain's ([C3PageState]), the same the web page runs. */
    private val state = C3PageState(::pages) { onSelected(it) }

    /** The selected top page and nested page ids, for a tab that draws its own rows (Containers, #1941); [selectLeaf] picks a nested page of the selected top page. */
    protected val selectedTop: String? get() = state.selected
    protected val selectedLeaf: String? get() = state.sub
    protected fun selectLeaf(id: String) = state.selectLeaf(id)

    /** Show a declared page of this tab (a pivot link from one page to a sibling); an id the tab does not declare is ignored. */
    fun openPage(pageId: String) = state.select(pageId)

    /** True when [pageId] is a top or nested page of THIS tab (a pivot to another tab goes through the host instead). */
    fun hasPage(pageId: String) = state.has(pageId)

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val restored = savedInstanceState?.getString(STATE_PAGE) ?: arguments?.getString(ARG_PAGE)
        state.select(restored ?: pages().firstOrNull()?.id)
    }

    @Composable
    override fun Content() {
        val declared = remember { pages() }
        // Tell the shell which page this tab shows, so its drawer marks it (the shell does not own the strip).
        LaunchedEffect(state.selected, state.sub) {
            val tab = arguments?.getString(ARG_TAB)
            val page = state.sub ?: state.selected
            if (tab != null && page != null) (activity as? PageListener)?.onPageShown(tab, page)
        }
        Column(Modifier.fillMaxSize()) {
            AboveStrip()
            val grouped = remember(sectionKey()) { section().asRows()?.let { rowsSection(it) } }
            val side = remember(sectionKey()) { section().asSide() }
            C3PagedRows(
                declared = declared, state = state, grouped = grouped, side = side, ownBody = ownBody(),
                groupSelectedIds = if (grouped != null) groupSelectedIds() else emptySet(),
                onGroupPick = ::onGroupPick,
                own = { OwnBody(it) },
            ) { id, leaf, leafPage, deep, modifier ->
                C3FragmentHost(
                    fm = childFragmentManager,
                    containerId = R.id.page_container,
                    key = (leaf ?: id) + (deep?.let { "|$it" }.orEmpty()),
                    modifier = modifier,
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
        outState.putString(STATE_PAGE, state.current)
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
        C3NestedRows(kids, pageId, deep, onShown = { (activity as? PagedFragment.PageListener)?.onPageShown(tab, it) }) { cur, modifier ->
            C3FragmentHost(fm = childFragmentManager, containerId = R.id.page_container, key = cur.id, modifier = modifier) {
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
