package com.diegonmarcos.cloudc3

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.superapp.themebg.themeBackground
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.cloudc3.cloud.C3MeshFragment
import com.diegonmarcos.cloudc3.cloud.C3StackFragment
import com.diegonmarcos.cloudc3.pages.AgiFragment
import com.diegonmarcos.cloudc3.pages.C3FragmentHost
import com.diegonmarcos.cloudc3.pages.ConfigsFragment
import com.diegonmarcos.cloudc3.pages.TopologyFragment
import com.diegonmarcos.cloudc3.pages.HomeFragment
import com.diegonmarcos.cloudc3.pages.InfraFragment
import com.diegonmarcos.cloudc3.pages.StoresFragment
import com.diegonmarcos.cloudc3.pages.NetworkFragment
import com.diegonmarcos.cloudc3.pages.OpsFragment
import com.diegonmarcos.cloudc3.pages.AppsFragment
import com.diegonmarcos.cloudc3.pages.ProjectsFragment
import com.diegonmarcos.cloudc3.pages.UiSourceHost
import com.diegonmarcos.cloudc3.pages.UiSourceNoWasm
import com.diegonmarcos.cloudc3.pages.UiSourceStore
import com.diegonmarcos.cloudc3.pages.UiSourceStrip
import com.diegonmarcos.cloudc3.pages.UiSourceWeb
import com.diegonmarcos.cloudc3.pages.PagedFragment
import com.diegonmarcos.cloudc3.pages.c3KitPalette
import com.diegonmarcos.superapp.ai.AiFleetChatPanel
import com.diegonmarcos.superapp.bottomnav.FleetChrome
import com.diegonmarcos.superapp.bottomnav.TopBarSettings
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitFragmentHostState

/**
 * #648 the app's one Activity: a FRAGMENT HOST above the fleet's bottom-nav island.
 *
 * The pages are the SuperApp's C3 pages and they are Fragments, so the shell hosts
 * fragments rather than asking them to become something else.
 *
 * 2026-10-16 owner decision: all apps must be Compose. The shell is a Compose screen under
 * CloudKitTheme: the tab's fragment sits in a [C3FragmentHost] and the island is libs:bottomnav's
 * BottomNavIsland composable (through [C3BottomNav]).
 *
 * THE TOP-OVERFLOW FIX (#407/#477). Content was drawing under the status bar and the
 * camera cutout. The fix reads the REAL inset and pads with it:
 *
 *  - [FleetChrome.apply] means this window lays out behind the system bars, which is what
 *    lets the island sit against the bottom edge.
 *  - the content column pads with systemBars UNION displayCutout, because on this device the
 *    cutout is taller than the status bar and either one alone leaves the other clipped
 *    (#407 replaced a tuned margin with exactly this reading).
 *  - it pads the top and the sides ONLY, so the bottom inset is left for the island, which
 *    reads it itself. Consuming it is the #477 bug: a strip that consumed the inset starved
 *    every view below it.
 *  - there is no hardcoded top margin. Nothing here is tuned to a device.
 */
class MainActivity : AppCompatActivity(),
    C3HealthFragment.UrlClickListener,
    C3StackFragment.TargetListener,
    PagedFragment.PageListener,
    UiSourceHost {

    /** Where the shell is: the tab on the island (or Configs, off it), the page inside it, and a serial that re-keys the host. */
    private var currentTab by mutableStateOf<String?>(null)
    private var currentPage by mutableStateOf<String?>(null)
    private var hostSerial by mutableIntStateOf(0)
    private var cameFrom: String? = null

    // #2472 Configs > Source: who draws the whole UI, and where the html page is.
    private lateinit var sources: UiSourceState
    private var sourceDecl = UiSourceDecl.NONE
    private var sourceUrl: String? = null
    /** A link that arrived over the html source: opened once the native shell is composed again. */
    private var pendingLink by mutableStateOf<String?>(null)

    override val uiSource: UiSource get() = sources.source

    override fun chooseSource(source: UiSource) {
        sourceUrl = null
        sources.choose(source)
        UiSourceStore.save(this, source)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.diegonmarcos.cloudc3.cloud.C3Clock.offsetMs = { at -> java.util.TimeZone.getDefault().getOffset(at).toLong() }   // #2207 the pure clock texts read the device zone through this
        // The tab's fragment is re-added by the Compose host once it has a container for it.
        super.onCreate(KitFragmentHostState.withoutFragments(savedInstanceState))
        FleetChrome.apply(this)
        // #1693 the Dagu bearer token is typed in Cloud Account (App credentials): the Dagu page reads it over the provider.
        com.diegonmarcos.superapp.ops.OpsCredentials.read = { c, id ->
            val x = com.diegonmarcos.superapp.fleetendpoints.android.AccountClient.credential(c, id)
            com.diegonmarcos.superapp.ops.OpsCredentials.Cred(x.value, x.line)
        }
        com.diegonmarcos.superapp.ops.OpsCredentials.open = { c -> com.diegonmarcos.superapp.fleetendpoints.android.AccountClient.openCredentials(c) }

        sources = UiSourceState(UiSourceStore.load(this))
        // The app opens on ui.default_section (Home); a saved tab (or an old id) is resolved through ui.aliases.
        C3Nav.start(Declarations.nav, Declarations.aliases, savedInstanceState?.getString(STATE_TAB))
            ?.let { openPlace(it) }
        // after the first openPlace, which closes a source asked for over Configs
        sources.opened = savedInstanceState?.getBoolean(STATE_SOURCE_OPENED) == true
        sources.apkForLink = savedInstanceState?.getBoolean(STATE_SOURCE_LINK) == true
        setContent { CloudKitTheme(c3KitPalette(this)) { if (sources.shown(currentTab)) SourceShell() else Shell() } }
        if (savedInstanceState == null) handleDeepLink(intent)
    }

    @Composable
    private fun Shell() {
        LaunchedEffect(pendingLink) { pendingLink?.let { pendingLink = null; onTargetClicked(it) } }
        Column(
            Modifier.fillMaxSize().themeBackground(dark = true)
                // READ, never consume (#477): top and sides only; the island takes the bottom.
                .windowInsetsPadding(
                    WindowInsets.systemBars.union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                ),
        ) {
            // The fleet's shared first row (AppTopBarScaffold, ui.top_bar) over the page and the island.
            val tab = currentTab
            // Configs is off the island: Back from it returns to where the user came from.
            // #2499 the opening section (Home) is off the bar: Back there leaves the app
            BackHandler(enabled = tab != null && tab !in Declarations.nav.bottomNav && tab != Declarations.defaultTab) { openPlace(cameFromTarget()) }
            C3Chrome(
                selectedTab = tab,
                selectedPage = currentPage,
                onOpen = { openPlace(it) },
                onAccount = rememberAccountLauncher(),
                onConfigs = { openPlace(C3Nav.Target(TopBarSettings.CONFIGS)) },
                appName = stringResource(R.string.app_name),
                aiPanel = { AiFleetChatPanel(BuildConfig.AI_GATEWAY_URL) },
            ) {
                // The page. Every tab replaces this one container, the way the SuperApp's shell
                // does, so a page arrives as the Fragment it already is.
                if (tab != null) {
                    C3FragmentHost(
                        fm = supportFragmentManager,
                        containerId = R.id.fragment_container,
                        key = "$tab#$hostSerial",
                        modifier = Modifier.fillMaxSize(),
                    ) { fragmentFor(tab, requestedPage) ?: Fragment() }
                }
            }
        }
    }

    /** #2472 the html source in place of the whole UI, under the native strip. System Back and "< Configs" return to Configs > Source. */
    @Composable
    private fun SourceShell() {
        BackHandler { leaveToConfigs() }
        sourceDecl = remember(sources.source) { UiSourceWeb.decl(this) }
        Column(
            Modifier.fillMaxSize().themeBackground(dark = true)
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
        ) {
            UiSourceStrip(sources.source, onConfigs = ::leaveToConfigs, onSelect = ::switchFromStrip)
            if (sources.source == UiSource.WASM) UiSourceNoWasm(sourceDecl.wasmWhy)
            else UiSourceWeb.Page(sourceDecl.route(currentTab), { sourceUrl = it }, Modifier.fillMaxSize())
        }
    }

    /** The native shell moves to the section the html page is on. */
    private fun followSource() {
        sourceDecl.section(sourceUrl)?.let { openPlace(C3Nav.Target(it)) }
    }

    private fun leaveToConfigs() {
        followSource()
        openPlace(C3Nav.Target(TopBarSettings.CONFIGS, "source"))
        sources.opened = false
    }

    private fun switchFromStrip(to: UiSource) {
        if (to == sources.source) return
        followSource()
        chooseSource(to)
    }

    private var requestedPage: String? = null

    private fun cameFromTarget(): C3Nav.Target =
        C3Nav.start(Declarations.nav, Declarations.aliases, cameFrom) ?: C3Nav.Target(Declarations.defaultTab)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
    }

    /**
     * The fleet's launcher deep-link contract (the string extra [EXTRA_TARGET], same name the
     * SuperApp's shortcuts use): a sibling app opens a page here by sending its `page:` id, e.g.
     * Cloud Mail's Home "Workflows" sends `page:c3/dagu`. The target goes through the same seam
     * a stack tile uses, so an id this app does not ship is stated, not ignored.
     */
    private fun handleDeepLink(intent: Intent?) {
        // #2328 `c3://<section>/<page path>` is the same id as `page:<section>/<page path>`
        val uri = intent?.data?.takeIf { it.scheme == "c3" }
        val target = uri?.let { "page:${it.host.orEmpty()}${it.path.orEmpty()}" } ?: intent?.getStringExtra(EXTRA_TARGET)?.takeIf { it.startsWith("page:") } ?: return
        intent?.data = null
        intent?.removeExtra(EXTRA_TARGET)
        val overSource = sources.shown(currentTab)
        sources.apkForLink = true
        if (overSource) pendingLink = target else onTargetClicked(target)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, currentTab)
        outState.putBoolean(STATE_SOURCE_OPENED, sources.opened)
        outState.putBoolean(STATE_SOURCE_LINK, sources.apkForLink)
    }

    /**
     * Open a place: a tab, and optionally a page inside it. The island's pill moves with [currentTab] (a tab off
     * the bar, Configs, lights none) and the host swaps the page in. Re-opening the tab and page already shown
     * rebuilds nothing.
     */
    private fun openPlace(to: C3Nav.Target) {
        val target = NavHierarchy.place(Declarations.hierarchy, to)   // #2250 Topology opens under Infra > Diagrams
        sources.opened = false
        if (target.section == currentTab && (target.page == null || target.page == currentPage)) return
        if (Declarations.nav.section(target.section) == null) return
        if (currentTab != null && currentTab in Declarations.nav.bottomNav) cameFrom = currentTab
        currentTab = target.section
        requestedPage = target.page
        currentPage = target.page
        hostSerial++
    }

    /** The tab's strip told us which page it shows, so the drawer can mark it. */
    override fun onPageShown(tab: String, page: String) {
        if (tab == currentTab) currentPage = page
    }

    /**
     * The tab's page. THE ONE PLACE Kotlin names a tab id - the tester diffs this dispatch against
     * build.json::ui.sections in BOTH directions, so a declared tab with no page and a page no
     * declaration reaches are each a build failure. There is deliberately no companion list of these ids.
     */
    private fun fragmentFor(tabId: String, page: String?): Fragment? {
        val fragment = when (tabId) {
            "infra" -> InfraFragment()
            "network" -> NetworkFragment()
            "projects" -> ProjectsFragment()
            "containers" -> AppsFragment()   // #2219 the hidden Containers section (Apps by Proj | Apps by Host): a deep link opens it whole, Obsv > Health hosts one row of it in each of its two pages
            "topology" -> TopologyFragment()
            "stores" -> StoresFragment()
            "home" -> HomeFragment()
            "agi" -> AgiFragment()
            "ops" -> OpsFragment()
            "configs" -> ConfigsFragment()
            else -> return null
        }
        if (fragment is PagedFragment) fragment.arguments = PagedFragment.args(tabId, page)
        return fragment
    }

    /** A service row's own web UI. The estate tables are the one place this happens. */
    override fun onUrlClicked(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    /**
     * #648 the stack pages' navigation seam — the role the SuperApp's tile dispatcher
     * played, sized to the targets the carried c3 stacks actually declare:
     *
     *   http(s)://…       → the system browser, same as a health row's tap.
     *   extapp:<id>       → launch the sibling APK ui.external_apps names; a missing app
     *                       is stated, never a tap that does nothing.
     *   page:<sec>/<id>   → the page's own fragment where one exists in this app, pushed
     *                       full-screen with Back returning to the stack that sent it.
     *                       page:c3/health, page:c3/dagu and page:wg/status ARE here; the
     *                       SuperApp's sample-stub pages (reports, stack, workflows, vms,
     *                       logs, gha) are not shipped in this app and the tap SAYS SO —
     *                       the same honest verdict everywhere else on these pages.
     */
    override fun onTargetClicked(target: String) {
        when {
            target.isBlank() -> Unit
            target.startsWith("http") -> onUrlClicked(target)
            target.startsWith("extapp:") -> {
                val id = target.removePrefix("extapp:").substringBefore('#').substringBefore('/')
                val app = Declarations.externalApps.firstOrNull { it.id == id }
                val intent = app?.let {
                    runCatching { packageManager.getLaunchIntentForPackage(it.packageName) }.getOrNull()
                }
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { startActivity(intent) }
                } else {
                    Toast.makeText(this,
                        getString(R.string.apps_launch_failed, app?.display ?: id),
                        Toast.LENGTH_SHORT).show()
                }
            }
            target.startsWith("page:") -> {
                // The page id, its `#anchor` suffix dropped: the three pages this app
                // ships carry no in-page anchors of their own.
                val page = target.removePrefix("page:").substringBefore('#')
                val fragment: Fragment? = when (page) {
                    "c3/health" -> C3HealthFragment.newInstance(C3HealthFragment.SCOPE_ALL)
                    "c3/dagu" -> com.diegonmarcos.superapp.ops.dagu.DaguFragment.newInstance()
                    "wg/status" -> C3MeshFragment.newInstance()
                    else        -> null
                }
                // A page that MOVED (ui.aliases) or any declared page/section id opens in its tab.
                com.diegonmarcos.cloudc3.pages.DeployContainers.request(page)
                val place = if (fragment == null) C3Nav.resolvePath(Declarations.nav, Declarations.aliases, page) else null
                if (place != null) {
                    openPlace(place)
                } else if (fragment != null) {
                    supportFragmentManager.commit {
                        setReorderingAllowed(true)
                        add(R.id.fragment_container, fragment)
                        addToBackStack(target)
                    }
                } else {
                    Toast.makeText(this,
                        getString(R.string.stack_page_not_here, target),
                        Toast.LENGTH_SHORT).show()
                }
            }
            else -> Toast.makeText(this,
                getString(R.string.stack_page_not_here, target),
                Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val STATE_TAB = "c3_selected_tab"
        const val STATE_SOURCE_OPENED = "c3_source_opened"
        const val STATE_SOURCE_LINK = "c3_source_link"
        const val EXTRA_TARGET = "shortcut_action"
    }
}
