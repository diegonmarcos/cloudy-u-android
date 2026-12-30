package app.cloudnotes.pro

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.diegonmarcos.superapp.fleetconfigs.appHomeSection
import com.diegonmarcos.superapp.fleetconfigs.FleetHomeGrid
import app.cloudnotes.pro.theme.ThemeMode
import app.cloudnotes.pro.theme.CloudNotesTheme
import androidx.compose.foundation.isSystemInDarkTheme
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.viewinterop.AndroidView
import com.diegonmarcos.superapp.ai.AiFleetChatPanel
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import com.diegonmarcos.superapp.bottomnav.HistoryBarItem
import com.diegonmarcos.superapp.bottomnav.currentNavUi
import com.diegonmarcos.superapp.bottomnav.rememberAppTopBarController
import com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse
import com.diegonmarcos.superapp.bottomnav.LocalNavUiDefault
import com.diegonmarcos.superapp.bottomnav.NavUiDecl
import com.diegonmarcos.superapp.bottomnav.TopBarDrawerWithActions
import com.diegonmarcos.superapp.bottomnav.navEntry
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.navbartop2.NavUiConfigCard
import org.json.JSONArray

/** One page the editor reports for the drawer's tree: its id and title. */
internal data class DrawerDoc(val id: String, val title: String)

/**
 * What the web half pushes into the drawer: `window.CloudNotesHost.setDocs(json)` with
 * `[{"id","title"}, ...]` (see native-nav-bridge.tsx). Malformed JSON leaves the list as it was.
 */
internal object DrawerDocs {
    fun parse(json: String): List<DrawerDoc>? = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            DrawerDoc(o.getString("id"), o.optString("title", "").ifBlank { "Untitled" })
        }
    }.getOrNull()
}

/**
 * Cloud Notes' one shell (#1164), the shared nav scaffold every migrated app uses: the first row (hamburger with the doc tree /
 * section drawer, the section title island with its pages, AI = libs:ai's shared chat, Profile top-right launching Cloud Account,
 * Configs asking the web half to open Cloud Notes's own settings), the second row (the open section's pages), the shared bottom
 * nav (build.json::ui) and the shared page background. The editor WebView (in [Content]'s container) is the content; its scroll (and its inner scrollers')
 * feeds the ONE chrome collapse through [ChromeWebScroll], so reading down hides the first row and compacts the other two.
 * The shell owns every inset: the web half adds no status-bar or system-bar padding of its own (setup.ts).
 */
internal class NotesShell(
    val nav: NativeNav,
    private val gatewayUrl: String,
    private val run: (String) -> Unit,
) {
    /** The editor's pages, newest first, as the web half last reported them. */
    private var docs by mutableStateOf(emptyList<DrawerDoc>())

    /**
     * #1369 the theme the web half resolved (CloudNotesTheme.onThemeChanged -> MainActivity -> [setDark]); the whole shell wears
     * Obsidian's light or dark theme with it. Starts on the system's until the web half reports.
     */
    private var darkState by mutableStateOf<Boolean?>(null)

    fun setDark(dark: Boolean) { darkState = dark }

    /**
     * #1717 true while the Vault view is shown with its own bars: the content fills the screen, the shared bars are not drawn.
     * The app STARTS in the vault (build.json::ui.default_section is pages, whose first page is Vault), so this starts true: the
     * old bars are never drawn for a frame before the web half reports. The web half clears it when it leaves the vault route.
     */
    private var vaultChrome by mutableStateOf(true)

    /** Configs > UI (the shared nav UI card) is open; its "All settings" opens the web half's own settings. */
    private var configsOpen by mutableStateOf(false)

    /** #1697 the gear opens the fleet Configs strip (General | Agents, Perms, Logcat, X-Ray App, About); General > App opens Configs > UI above. */
    private var fleetConfigsOpen by mutableStateOf(false)

    /** #1717 the tab of the fleet Configs strip to open first (agents, logcat, xray, perms, about, general), or null for General. */
    private var fleetConfigsStart by mutableStateOf<String?>(null)

    /** The object registered on the WebView as `CloudNotesHost`; the bridge thread may write the state. */
    inner class Host {
        @JavascriptInterface
        fun setDocs(json: String) {
            DrawerDocs.parse(json)?.let { docs = it }
        }

        /**
         * #1717 the Vault view draws its own Obsidian-style top bar and bottom pill; while it is shown ([on]) the app's bars
         * step aside so there is one set of bars, and they return when the vault closes or the user asks for them
         * (vault menu > Show app navigation bars).
         */
        @JavascriptInterface
        fun setVaultChrome(on: Boolean) {
            vaultChrome = on
        }

        /** #1717 the vault menu's way out: open a section exactly as the bottom nav would. */
        @JavascriptInterface
        fun openSection(id: String) {
            vaultChrome = false
            nav.open(id)
        }

        /** #1717 the vault's App pages (gear, command palette, menu): open `<section>/<page>` exactly as the second row would. */
        @JavascriptInterface
        fun openPage(section: String, page: String) {
            vaultChrome = false
            nav.openPage(section, page)
        }

        /** #1717 the vault's App pages: the fleet Configs strip (General, Agents, Perms, Logcat, X-Ray App, About). */
        @JavascriptInterface
        fun openFleetConfigs() {
            fleetConfigsStart = null
            fleetConfigsOpen = true
        }

        /** #1717 the vault's Settings screen lists the shared strip's tabs; a tap opens the strip on that tab. */
        @JavascriptInterface
        fun openFleetConfigsPage(id: String) {
            fleetConfigsStart = id.takeIf { it.isNotBlank() }
            fleetConfigsOpen = true
        }

        /** #1717 the vault's App pages: Configs > UI (the shared nav card). */
        @JavascriptInterface
        fun openConfigsUi() {
            configsOpen = true
        }

        /** #1717 an entry point (Open with, a deep link) lands in the vault: its own bars, the section state follows. */
        @JavascriptInterface
        fun showVault() {
            vaultChrome = true
            nav.openPage("pages", "vault")
        }
    }

    fun host(): Host = Host()

    @Composable
    fun Content(container: ViewGroup, web: WebView) {
        val dark = darkState ?: isSystemInDarkTheme()
        val section = nav.decl.section(nav.sectionId)
        val sectionEntries = nav.decl.bottomSections().map { navEntry(it.id, it.label, it.icon) }
        // #1369 build.json::ui.nav_ui.bottom = "history": in Clean mode the SAME bottom nav holds Obsidian mobile's history bar.
        val historyEntries = HistoryBarItem.entries.map { navEntry(it.id, it.label, it.icon) }
        val topBar = rememberAppTopBarController()
        // The nav mode Cloud Notes starts in is build.json::ui.nav_ui (CLEAN); the user's own choice in Configs > UI wins.
        CompositionLocalProvider(LocalNavUiDefault provides NavUiDecl.fromBuildConfig(BuildConfig.UI_NAV_UI_B64)) {
        CloudNotesTheme(if (dark) ThemeMode.Dark else ThemeMode.Light) {
            if (configsOpen) ConfigsUi(dark)
            if (fleetConfigsOpen) com.diegonmarcos.superapp.fleetconfigs.FleetConfigsScreen(com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage.General, dark = dark, onDismiss = { fleetConfigsOpen = false; fleetConfigsStart = null }, onAppConfigs = { configsOpen = true }, startId = fleetConfigsStart)
            if (vaultChrome) {
                // #1717 the vault is its own shell (sidebar toggle, breadcrumb, mode switch, bottom pill): the editor fills the screen
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AndroidView(
                        factory = { (container.parent as? ViewGroup)?.removeView(container); container },
                        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().testTag("notes_vault_chrome"),
                        update = { ChromeWebScroll.attach(web, null) },
                    )
                }
            } else NavBarTopFirstRowScaffold(
                title = section?.label ?: nav.sectionId,
                hierarchy = section?.let { titleHierarchy(it, nav.pageId) }.orEmpty(),
                onNavigate = { e -> if (e.depth > 0) nav.openPage(e.sectionId, e.id) else nav.open(e.sectionId) },
                onAccount = rememberAccountLauncher(),
                onConfigs = { fleetConfigsOpen = true },
                aiPanel = { AiFleetChatPanel(gatewayUrl) },
                sections = nav.decl.sections,  // #1483 every declared section, bar and off-bar
                configsUi = false, // Configs opens Configs > UI itself (ConfigsUi below)
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                dark = dark,
                controller = topBar,
            ) {
                TopBarDrawerWithActions { close -> Drawer(close) }
                val history = currentNavUi().historyBar
                NavBarBottomHost(
                    entries = if (history) historyEntries else sectionEntries,
                    selectedId = if (history) null else nav.sectionId,
                    onSelect = { e ->
                        when (HistoryBarItem.of(e.id).takeIf { history }) {
                            HistoryBarItem.Back -> if (web.canGoBack()) web.goBack()
                            HistoryBarItem.Forward -> if (web.canGoForward()) web.goForward()
                            HistoryBarItem.New -> nav.openPage("pages", "new")
                            HistoryBarItem.Tabs -> nav.open("pages")
                            HistoryBarItem.Menu -> topBar.openDrawer()
                            null -> nav.open(e.id)
                        }
                    },
                    dark = dark,
                ) {
                    Column(Modifier.fillMaxSize()) {
                        NavBarTopSecondRow(
                            pages = section?.pages.orEmpty(),
                            selectedId = nav.pageId,
                            onSelect = { nav.openPage(it) },
                            dark = dark,
                            underTopChrome = false,
                            surface = nav.decl.stripSurface(nav.sectionId, dark),
                        )
                        // #2499 Home: the generated grid of every declared page above the web half's own Recent / Daily
                        if (section != null && section.id == appHomeSection(nav.decl.sections)?.id) {
                            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                                FleetHomeGrid(nav.decl.sections, dark) { t -> if (t.page == t.section) nav.open(t.section) else nav.openPage(t.section, t.page) }
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            val collapse = LocalNavChromeCollapse.current
                            AndroidView(
                                factory = { (container.parent as? ViewGroup)?.removeView(container); container },
                                modifier = Modifier.fillMaxSize(),
                                update = { ChromeWebScroll.attach(web, collapse) },
                            )
                            // Search > Ask: the fleet's shared AI chat (libs:ai) over the editor, between the second row and the bottom nav.
                            if (nav.askShown) {
                                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { AiFleetChatPanel(gatewayUrl) }
                            }
                        }
                    }
                }
            }
        }
        }
    }

    /** Configs > UI: the shared nav card (mode Classic / Clean, scroll-hide), and the way on to the web half's own settings. */
    @Composable
    private fun ConfigsUi(dark: Boolean) {
        Dialog(onDismissRequest = { configsOpen = false }) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(16.dp).testTag("notes_configs_ui")) {
                    Text("Configs \u25B8 UI", color = MaterialTheme.colorScheme.onSurface)
                    NavUiConfigCard(Modifier.padding(vertical = 12.dp), dark = dark)
                    TextButton(onClick = { configsOpen = false; run(NativeNavScript.openSettings()) }) { Text("All settings") }
                }
            }
        }
    }

    @Composable
    private fun ColumnScope.Drawer(close: () -> Unit) {
        Eyebrow("Notes")
        nav.decl.bottomSections().forEach { s ->
            NavigationDrawerItem(
                label = { Text(s.label) },
                selected = s.id == nav.sectionId,
                onClick = { nav.open(s.id); close() },
                modifier = Modifier.padding(horizontal = 12.dp).testTag("notes_drawer_section_${s.id}"),
            )
        }
        Eyebrow("Pages")
        if (docs.isEmpty()) {
            Text(
                "No pages yet",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
            )
        }
        docs.forEach { d ->
            NavigationDrawerItem(
                label = { Text(d.title, maxLines = 1) },
                selected = false,
                onClick = { run(NativeNavScript.openDoc(d.id)); close() },
                modifier = Modifier.padding(horizontal = 12.dp).testTag("notes_drawer_doc_${d.id}"),
            )
        }
    }

    @Composable
    private fun Eyebrow(text: String) {
        Text(
            text.uppercase(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
        )
    }
}
