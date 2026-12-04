package com.diegonmarcos.cloudme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.navEntry
import com.diegonmarcos.superapp.bottomnav.rememberBottomNavCollapse
import com.diegonmarcos.superapp.navbarbottom.LocalNavBarPageStore
import com.diegonmarcos.superapp.navbarbottom.NavBarBottom
import com.diegonmarcos.superapp.navbarbottom.NavBarPageStore
import com.diegonmarcos.superapp.navbarbottom.PAGE_PREFS

/**
 * Cloud Me's bottom nav: libs:ui-nav-bars's bar (#1154, Cloud Search's coloured selection) fed from [Sections.bottom] (#531).
 *
 * The stock Material BottomNavigationView is gone; the bar is the fleet's one Compose island.
 * What stays Cloud Me's own is small: WHICH sections (the bar sections of build.json, in
 * `order`) and what a tap on a launch section does (it leaves the app and the pill stays on the
 * page you are still on). The island's look and its system-bar clearance are the lib's.
 *
 * 2026-10-16 owner decision: all apps must be Compose. [MeBody] is the shell's content-above-island
 * column, shared by MainActivity and MeBottomNavTest so the test measures the bar the app shows.
 */
object MeBottomNav {

    /** Test tag of the content slot [MeBody] lays out ABOVE the island. */
    const val CONTENT_TAG = "me:content"

    /** The section whose item the pill sits on: a bar section lights its item, an off-bar section
     *  (reached from the Settings entries, a tile or restored state) leaves none lit. */
    fun pillFor(sectionId: String?): String? =
        sectionId?.takeIf { id -> Sections.bottom().any { it.id == id } }

    /**
     * #2050 the bar's remembered page, kept with the section that was selected when it was stored (same file as the lib's own store,
     * [PAGE_PREFS]). The bar opens on the remembered page only while that section is still the selected one; a different selection
     * (a deep link such as page:buro/ids opening ID on the Vault page, a cold start on another section) opens on the selection's
     * page instead, so the lit item is always on screen. A swipe without a new selection is still remembered (#2043).
     */
    class SelectionPageStore(ctx: android.content.Context, private val selected: () -> String?) : NavBarPageStore {
        private val prefs = ctx.getSharedPreferences(PAGE_PREFS, android.content.Context.MODE_PRIVATE)
        override fun read(key: String): Int? =
            if (!prefs.contains(key) || prefs.getString(key + SEL, null) != selected()) null else prefs.getInt(key, 0)
        override fun write(key: String, page: Int) { prefs.edit().putInt(key, page).putString(key + SEL, selected()).apply() }
        companion object { const val SEL = "#selected" }
    }
}

/**
 * The island over build.json's bar sections. [onOpen] shows a section inside the app, [onTarget]
 * launches a section's `target`. Opening moves the pill; launching does not, so the bar keeps
 * pointing at the page the user comes back to.
 */
@Composable
fun MeBottomBar(
    selectedSectionId: String?,
    onOpen: (String) -> Unit,
    onTarget: (String) -> Unit,
    modifier: Modifier = Modifier,
    collapsed: Boolean = false,
) {
    val entries = Sections.bottom().map { navEntry(it.id, it.label, it.icon) }
    val pill by androidx.compose.runtime.rememberUpdatedState(MeBottomNav.pillFor(selectedSectionId))
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // #2050 a test hands in its own store; the app keeps the page with the selection it was stored for (MeBottomNav.SelectionPageStore)
    val store = LocalNavBarPageStore.current ?: androidx.compose.runtime.remember(ctx) { MeBottomNav.SelectionPageStore(ctx.applicationContext) { pill } }
    androidx.compose.runtime.CompositionLocalProvider(LocalNavBarPageStore provides store) {
    NavBarBottom(
        entries = entries,
        selectedId = MeBottomNav.pillFor(selectedSectionId),
        onSelect = { e ->
            val section = Sections.byId(e.id)
            when {
                section == null -> Unit
                section.target.isNotBlank() -> onTarget(section.target)
                else -> onOpen(e.id)
            }
        },
        dark = true,
        modifier = modifier,
        collapsed = collapsed,
        // #2043 build.json::ui.bottom_nav_paging: the bar in pages, a swipe on the bar turns the page; #2050 Lnktree (Prof, Lnktree, Pers) |
        // Buro (Inventory, Buro, LLC) | Vault (ID, Secrets, Money) | Configs; the pages wrap around and a swipe up shows every page by name
        pages = Sections.bottomPages(),
        pageNames = Sections.bottomPageNames(),
        wrap = Sections.bottomPagesWrap(),
    )
    }
}

/**
 * The shell's body: [content] above the island, ending where the island's clearance begins so
 * nothing the page draws can hide under the bar. Scrolling the content collapses the island to
 * icons (#673) and scrolling back up restores the labels: the content slot carries the nested-scroll
 * connection, so any scrolling page inside it drives the bar.
 */
@Composable
fun MeBody(
    selectedSectionId: String?,
    onOpen: (String) -> Unit,
    onTarget: (String) -> Unit,
    modifier: Modifier = Modifier,
    collapse: BottomNavCollapse = rememberBottomNavCollapse(),
    content: @Composable () -> Unit,
) {
    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth().nestedScroll(collapse).testTag(MeBottomNav.CONTENT_TAG)) {
            content()
        }
        MeBottomBar(selectedSectionId, onOpen, onTarget, collapsed = collapse.collapsed)
    }
}
