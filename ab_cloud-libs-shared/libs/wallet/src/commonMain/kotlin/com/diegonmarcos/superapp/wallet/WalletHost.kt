package com.diegonmarcos.superapp.wallet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection

/**
 * Contract the host activity implements so the wallet lib can ask
 * for cross-surface navigation without depending on app/.
 *
 * Today: only [onOpenVcard] (handled by MainActivity by pushing the
 * existing BusinessCardFragment onto the back-stack). Future
 * cross-surface entries — open the Virtual Business Card, open a
 * Maps activity, share a pass — land here too.
 */
interface WalletHost {
    /** User tapped the pinned vCard at the top of the deck — host
     *  should open the canonical Virtual Business Card surface. */
    fun onOpenVcard()
    /** User tapped "Check for updates" in Wallet Config — host triggers
     *  the self-update pipeline (Updater.checkNow). */
    fun onCheckForUpdates()
    /** #868 build.json::ui as the host baked it (NavDecl.fromBuildConfig): the bottom bar's items
     *  and the Events strip's pages. A host that declares none gets a wallet with no bar. */
    val nav: NavDecl get() = NavDecl.EMPTY
    /** #868 Draws [pages] (the Events section's) as the fleet's page-tab strip, [selectedId] lit. The HOST
     *  draws it - with libs:bottomnav's PageTabs - so the strip is in the source the nav-shape guard (N5)
     *  reads for the app; the wallet only says which pages and what a tap does. */
    @Composable
    fun PageStrip(pages: List<NavPage>, selectedId: String?, onSelect: (NavPage) -> Unit)
    /** #1352 drawn at the top of the Config tab: the standalone Cloud Wallet puts its Configs ▸ General / ▸ About entries
     *  there (libs:ui-nav-bars); a host without them (the SuperApp) draws nothing. */
    @Composable
    fun ConfigExtra() {}
    /** #2489 the VCards Cloud Me's Lnktree > Connect pages declare. */
    val linkVcards: List<LinkVcard> get() = emptyList()
    /** #2489 the Home tab: the #2484 icon grid of [sections], drawn by the host (libs:ui-nav-bars). */
    @Composable
    fun HomeGrid(sections: List<NavSection>, onOpen: (section: String, page: String) -> Unit) {}

    /** #2499 the host's chrome around the wallet: the fleet's first row (Url | Home AI Settings), which carries Home now that the bar does
     *  not. [current] is the section shown, [open] shows one. A host that draws no chrome keeps the default. */
    @Composable
    fun Frame(current: String, open: (section: String) -> Unit, content: @Composable () -> Unit) { content() }
}

/** The host of the composition, for the screens below WalletScreen. */
val LocalWalletHost = staticCompositionLocalOf<WalletHost?> { null }
