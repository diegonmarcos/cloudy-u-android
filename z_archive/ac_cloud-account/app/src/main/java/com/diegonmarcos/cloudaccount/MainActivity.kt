package com.diegonmarcos.cloudaccount

import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.superapp.accountui.AccountUi
import com.diegonmarcos.superapp.accountui.AccountUiHost
import com.diegonmarcos.superapp.accountui.AccountUiPage
import com.diegonmarcos.superapp.fleetdata.FleetDataRouting
import com.diegonmarcos.superapp.fleetdata.ui.FleetDataPage
import com.diegonmarcos.cloudaccount.hub.AppProfilesPage
import com.diegonmarcos.cloudaccount.hub.ConnectionsPage
import com.diegonmarcos.cloudaccount.hub.HubNav
import com.diegonmarcos.cloudaccount.hub.FleetServicesSetupPage
import com.diegonmarcos.cloudaccount.hub.DriveSetupPage
import com.diegonmarcos.cloudaccount.hub.ImportPage
import com.diegonmarcos.cloudaccount.hub.LocalDeviceAuth
import com.diegonmarcos.cloudaccount.hub.SamplePage
import com.diegonmarcos.cloudaccount.hub.SecretsProvidersPage
import com.diegonmarcos.cloudaccount.hub.TokensPage
import com.diegonmarcos.cloudaccount.hub.SystemDeviceAuth
import com.diegonmarcos.superapp.bottomnav.FleetChrome
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.TopBarDrawer
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.rememberSuperAppAiLauncher
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.profile.AccountConnectPage
import com.diegonmarcos.superapp.profile.FleetEndpointsPage
import com.diegonmarcos.superapp.profile.AuthProvidersPage
import com.diegonmarcos.superapp.profile.AccountHost
import com.diegonmarcos.superapp.profile.SignInOwner
import com.diegonmarcos.superapp.profile.AccountModel
import com.diegonmarcos.superapp.profile.AccountPermsPage
import com.diegonmarcos.superapp.profile.AccountPlaceholderPage
import com.diegonmarcos.superapp.profile.AccountSettingsPage
import com.diegonmarcos.superapp.profile.ActivityPage
import com.diegonmarcos.superapp.profile.BackupsPage
import com.diegonmarcos.superapp.profile.DevicesMeshPage
import com.diegonmarcos.superapp.profile.ConnectionsTab
import com.diegonmarcos.superapp.profile.FleetSetupTab
import com.diegonmarcos.superapp.profile.ProfilesDevicesPage
import com.diegonmarcos.superapp.profile.ProfilesDiffPage
import com.diegonmarcos.superapp.profile.ProfilesWorkingPage
import com.diegonmarcos.superapp.profile.GrantsTab
import com.diegonmarcos.superapp.profile.SecretsTab
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.updater.Updater

/**
 * (Reduced to Connect and Sync, the links to Cloud Me > Profile; Configs is the top bar). Cloud Account: the five sections of build.json::ui.bottom_nav (Vault, Config, Connect, Devices, Activity; #1482
 * Vault = IDs, PayCards, Secrets, Autocomplete; Config = the Fleet Config files Android, Desktop, C3; the app's own Configs
 * is General | Perms | About from the top bar), drawn
 * by libs:ui-nav-bars (bar) and libs:ui-nav-bars (strips) from the baked NavDecl. A section's pages are its top strip; a page with pages
 * of its own (Autocomplete, Android, Secrets, Backups, Devices, Status, Authentication providers) gets a second strip
 * under it, so every leaf is at most two taps from the island. Every leaf (section, page) is mapped to ONE composable
 * in [Page]; nothing is drawn in two places. The page starts below the top chrome through the one `statusBarsPadding`
 * of [AccountShell] (the framework's inset, no per-page padding).
 *
 * Links from libs:account pages that still name the old islands ("setup", "account", "settings"), the earlier
 * layouts' ids and an OPEN intent's `section` / `page` extras all go through [HubNav.resolve], so every old page and
 * deep link lands where that page lives now.
 */
class MainActivity : AppCompatActivity() {
    // Reveal / copy of a secret: the keyguard confirm screen on phones older than BiometricPrompt-with-PIN (API 29).
    private var pendingConfirm: ((Boolean) -> Unit)? = null
    private val confirmLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val done = pendingConfirm; pendingConfirm = null
        done?.invoke(r.resultCode == RESULT_OK)
    }
    private val deviceAuth by lazy { SystemDeviceAuth(this) { intent, done -> pendingConfirm = done; confirmLauncher.launch(intent) } }

    /** The place an OPEN intent asked for (extras [EXTRA_SECTION] / [EXTRA_PAGE], old ids welcome); null = the default. */
    private val requested = mutableStateOf<Pair<String, String?>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AccountUiHost.current = AccountUiHostImpl   // #1439 libs:account-ui's host hooks
        FleetChrome.apply(this)
        // #2091 Cloud Me is the sign-in owner: an OPEN intent for one of the sign-in pages (what every other app's sign-in row sends) is handed to it
        if (forwardToOwner(intent)) { finish(); return }
        requested.value = deepLink(intent)
        setContent {
            CloudKitTheme(AccountHost.palette(this)) {
                CompositionLocalProvider(LocalDeviceAuth provides deviceAuth) {
                    Surface(Modifier.fillMaxSize()) { AccountShell() }
                }
            }
        }
        Updater.start(this)   // #1502 Account: cancels, never schedules (BackgroundGate.never)
        AccountForeground.onForeground(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (forwardToOwner(intent)) return
        deepLink(intent)?.let { requested.value = it }
    }

    /** The OPEN intent asks for a page of the old Account tree (sign-in or any other section/page id): open the Cloud Me page that took it over; false when it asks for Account's own Configs or an unknown id or Cloud Me is not installed (then the page here links to it). */
    private fun forwardToOwner(intent: Intent?): Boolean {
        val s = intent?.getStringExtra(EXTRA_SECTION)?.trim().orEmpty()
        val p = intent?.getStringExtra(EXTRA_PAGE)?.trim()?.ifEmpty { null }
        if (s.isEmpty()) return false
        // owner correction: Account's bottom nav is Connect | Sync; an OPEN for the Sync section is the link to Cloud Me > Profile > Sync
        if (s == "sync") return ConnectLink.open(this, "sync")
        // #2091 step 4 Account's own Configs pages stay here; an id no layout ever had lands on the link page
        if (s == "configs" && (p == null || com.diegonmarcos.superapp.fleetconfigs.isFleetConfigsPage(p))) return false
        if (s !in HubNav.KNOWN && HubNav.LEGACY[s to ""] == null) return false
        val place = HubNav.resolve(section = s, page = p)
        return SignInOwner.forward(this, place.first, place.second)
    }

    @Composable
    private fun AccountShell() {
        var selected by remember { mutableStateOf<String?>(NAV.default()?.id) }
        var selectedPage by remember { mutableStateOf<String?>(null) }
        // libs:account pages still link with the old island ids; HubNav maps them to where the page lives now.
        val go: (String, String) -> Unit = { s, p -> HubNav.resolve(s, p).let { (ns, np) -> selected = placeOf(ns); selectedPage = np.takeIf { NAV.section(selected)?.page(np)?.id == np } } }
        val asked = requested.value
        LaunchedEffect(asked) { if (asked != null) { selected = placeOf(asked.first); selectedPage = asked.second.takeIf { NAV.section(selected)?.page(it)?.id == it }; requested.value = null } }
        val openSection = NAV.section(selected)
        val ai = rememberSuperAppAiLauncher()
        // #1154 the first row: AI hands over to the SuperApp, Profile opens Devices > Me, Configs the app's own General | Perms | About.
        NavBarTopFirstRowScaffold(
            title = openSection?.label ?: getString(R.string.app_name),
            hierarchy = openSection?.let { titleHierarchy(it, selectedPage) }.orEmpty(),
            // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
            sections = NAV.sections,
            onNavigate = { e -> selected = e.sectionId; selectedPage = e.id.takeIf { e.depth > 0 } },
            onAccount = { selected = "connect"; selectedPage = null },
            onConfigs = { selected = "configs"; selectedPage = null },
            onAi = ai,
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
        ) {
            TopBarDrawer { close ->
                NAV.bottomSections().forEach { sec ->
                    androidx.compose.material3.Text(
                        sec.label,
                        Modifier.fillMaxWidth().clickable { selected = sec.id; selectedPage = null; close() }.padding(horizontal = 20.dp, vertical = 14.dp),
                    )
                }
            }
            NavBarBottomHost(
                entries = NAV.islandEntries(),
                selectedId = selected,
                onSelect = { selected = it.id; selectedPage = null; ConnectLink.open(this@MainActivity, it.id) },   // Connect | Sync are links: the tap opens Cloud Me, the page here stays when it is not installed
            ) {
                Column(Modifier.fillMaxSize()) {
                    val section = NAV.section(selected)
                    val path = if (section == null) emptyList() else section.path(section.page(selectedPage)?.id)
                    // #1630 Agents / Logcat / X-Ray App are not declared pages: the selected id is kept as it is.
                    val tailTab = section?.id == "configs" && com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.isOptInTail(selectedPage)
                    val leaf = if (tailTab) selectedPage.orEmpty() else path.lastOrNull()?.leaf()?.id.orEmpty()
                    if (section != null) Strips(section, path, if (tailTab) selectedPage else null) { selectedPage = it }
                    ConnectLinkRow(section?.id)   // #2091 P7 (the Sync section draws the Sync link)
                    Page(selected.orEmpty(), leaf, go)
                }
            }
        }
    }

    /**
     * The section's top strip and, under a container page, its second strip. A tap on a container pill opens
     * its first leaf; each strip's surface is the declared background (build.json ui.sections[].background)
     * through NavDecl.stripSurface, never a colour of this app's.
     */
    @Composable
    private fun Strips(section: NavSection, path: List<NavPage>, tailSelected: String?, select: (String) -> Unit) {
        if (section.pages.size > 1) {
            NavBarTopSecondRow(
                // #1630 Configs ends with the fleet-default tail: {own tabs} | Agents, Perms, Logcat, X-Ray App, About.
                pages = if (section.id == "configs") com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.withTail(section.pages) else section.pages,
                selectedId = tailSelected ?: path.firstOrNull()?.id,
                onSelect = { p -> select(p.leaf().id) },
                underTopChrome = false,
                surface = NAV.stripSurface(section.id, darkTheme = true),
            )
        }
        val container = path.firstOrNull()?.takeIf { it.pages.size > 1 } ?: return
        NavBarTopSecondRow(
            pages = container.pages,
            selectedId = path.getOrNull(1)?.id ?: container.leaf().id,
            onSelect = { p -> select(p.leaf().id) },
            underTopChrome = false,
            surface = NAV.stripSurface(section.id, darkTheme = true, pageId = container.id),
        )
    }

    /**
     * (section, leaf page) → its composable. #2091 step 4: Cloud Account draws the links to Cloud Me > Profile > Connect and > Sync (the bottom nav: `connect` and `sync` sections; the
     * `connect` section; every id of the pre-reduction tree, old or current, also lands here: those pages are Cloud Me's, one per row of its
     * `ui.account_parity`) and its own Configs, off the bar and reached from the top bar's Configs icon (General | Perms | About, the shared pages of libs:ui-nav-bars). Ids are build.json::ui.sections'.
     */
    @Composable
    private fun Page(section: String, page: String, go: (String, String) -> Unit) {
        // #1443 the app's own Configs is General | Perms | About, the shared pages of libs:ui-nav-bars.
        if (section == "configs" && com.diegonmarcos.superapp.fleetconfigs.isFleetConfigsPage(page)) {
            com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody(page, onAppConfigs = { go("connect", "cloud-me") })
            return
        }
        when (section) {
            "connect" -> ConnectLinkPage()
            "sync" -> ConnectLinkPage()
            "configs" -> Unit   // the app's own Configs: drawn above by FleetConfigsPageBody (General | Perms | About)
            else -> ConnectLinkPage()
        }
    }

    /** The one page besides About: what moved and where (the link row above it opens Cloud Me at Profile > Connect or Profile > Sync). */
    @Composable
    private fun ConnectLinkPage() {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            androidx.compose.material3.Text("Vault, Config, Connect, Devices and Activity are Cloud Me's pages now (Profile > Connect and Sync, Secrets, Devices). Cloud Account keeps the fleet wire (sign-in status and sessions, the OPEN intent forward) and its own Configs.")
        }
    }

    /** A section id of the pre-reduction tree (or an unknown one) resolves to the link; the two declared sections stay themselves. */
    private fun placeOf(section: String): String = if (NAV.section(section) != null) section else "connect"

    companion object {
        /** OPEN intent extras: a section id and, optionally, a page id; old ids are translated by [HubNav]. */
        const val EXTRA_SECTION = "section"
        const val EXTRA_PAGE = "page"

        /** build.json::ui as baked into BuildConfig: the island's items and the section ids. */
        val NAV: NavDecl by lazy {
            NavDecl.fromBuildConfig(BuildConfig.UI_SECTIONS_B64, BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION)
        }

        /** The (section, page) an intent asks for, resolved to a current place; null when it asks for none. */
        fun deepLink(intent: Intent?): Pair<String, String?>? {
            val s = intent?.getStringExtra(EXTRA_SECTION)?.trim().orEmpty()
            if (s.isEmpty()) return null
            return HubNav.resolve(s, intent?.getStringExtra(EXTRA_PAGE)?.trim()?.ifEmpty { null })
        }

    }
}
