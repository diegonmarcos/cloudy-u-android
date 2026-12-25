package app.sterna.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.sterna.BuildConfig
import app.sterna.R
import app.sterna.core.data.account.StoredAccount
import app.sterna.ui.mailNav
import app.sterna.ui.navigateOnce
import app.sterna.ui.rememberLeaveOnce
import app.sterna.ui.theme.LocalSternaDarkTheme
import app.sterna.ui.theme.MailMetrics
import com.diegonmarcos.superapp.bottomnav.LocalNavModeStore
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import com.diegonmarcos.superapp.bottomnav.rememberNavModePrefs
import com.diegonmarcos.superapp.navbartop2.navModeLabel
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody
import com.diegonmarcos.superapp.fleetconfigs.isFleetConfigsPage

/**
 * The pieces of the Configs graph that are not a page of their own file: the hub (the selected account), the shared fleet pages,
 * the account pickers and the focused account screens, UI > Page nav and the About rows. The layout itself is data (MailConfigs.kt).
 */

/** The sections of one account's detail screen a focus page shows (all of them are on the "Manage accounts" list's full screen too). */
internal const val FOCUS_SERVER = "server"
internal const val FOCUS_SIGNATURES = "signatures"
internal const val FOCUS_FOLDERS = "folders"
internal const val FOCUS_OTHERS = "others"

/** One of the app's own About rows, drawn on the About page. */
internal class AboutEntry(val key: String, val title: Int, val icon: ImageVector)

internal val ABOUT_ROWS: List<AboutEntry> = listOf(
    AboutEntry("version", R.string.settings_about_version, Icons.Filled.Info),
    AboutEntry("source", R.string.settings_about_source, Icons.Filled.Code),
    AboutEntry("license", R.string.settings_about_license, Icons.Filled.Description),
    AboutEntry("author", R.string.settings_about_author, Icons.Filled.Person),
)

/** The route of [accountId] under the focus [focus]: a shared mailbox keeps its own two-setting screen (settingsRouteFor). */
internal fun focusRouteFor(focus: String, accountId: String, accounts: List<StoredAccount>): String =
    if (sharedAccountFor(accountId, accounts) != null) settingsRouteFor(accountId, accounts) else "accountFocus/$focus/$accountId"

internal fun NavGraphBuilder.settingsTreeDestinations(
    nav: NavController,
    accountsViewModel: AccountsViewModel,
    onBack: () -> Unit,
    onAccountsChanged: () -> Unit,
    onOpen: (String) -> Unit,
) {
    // #2406 the hub is the first page of Cloud Mail configs: the selected account under the Accounts row.
    composable("hub") {
        val accounts by accountsViewModel.accounts.collectAsStateWithLifecycle()
        val currentId by accountsViewModel.currentId.collectAsStateWithLifecycle()
        AccountSummaryPage(accounts.firstOrNull { it.id == currentId }, onOpen)
    }
    // An old deep link to a section of the former tree: the page that section starts on now.
    composable("tree/{section}") { entry ->
        when (pageForTree(entry.arguments?.getString("section").orEmpty()).id) {
            "textAiRouting" -> MailAiRoutingScreen(onBack = { onOpen("hub") })
            "appearance" -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { NavigationModeRows() }
            "general" -> FleetConfigsPageBody(id = "general", dark = LocalSternaDarkTheme.current, onAppConfigs = { onOpen("hub") })
            else -> {
                val accounts by accountsViewModel.accounts.collectAsStateWithLifecycle()
                val currentId by accountsViewModel.currentId.collectAsStateWithLifecycle()
                AccountSummaryPage(accounts.firstOrNull { it.id == currentId }, onOpen)
            }
        }
    }
    composable("accountPage/{focus}") { entry ->
        val focus = entry.arguments?.getString("focus").orEmpty()
        val title = APP_PAGES.firstOrNull { it.route == "accountFocus/$focus/{id}" }?.label
        AccountsScreen(
            viewModel = accountsViewModel,
            title = title,
            onBack = { entry.navigateOnce { nav.popBackStack() } },
            onOpenAccount = { id -> entry.navigateOnce { nav.navigate(focusRouteFor(focus, id, accountsViewModel.accounts.value)) } },
            onAddAccount = { entry.navigateOnce { nav.navigate("addAccount") } },
            onAccountsChanged = onAccountsChanged,
        )
    }
    composable("accountFocus/{focus}/{id}") { entry ->
        val id = entry.arguments?.getString("id").orEmpty()
        val focus = entry.arguments?.getString("focus").orEmpty()
        val accounts by accountsViewModel.accounts.collectAsStateWithLifecycle()
        if (sharedAccountFor(id, accounts) != null) {
            SharedAccountScreen(
                accountId = id,
                viewModel = accountsViewModel,
                onBack = { entry.navigateOnce { if (!nav.popBackStack()) onBack() } },
                onAccountsChanged = onAccountsChanged,
            )
        } else {
            AccountDetailScreen(
                accountId = id,
                viewModel = accountsViewModel,
                onBack = { entry.navigateOnce { if (!nav.popBackStack()) onBack() } },
                onSignedOut = {
                    onAccountsChanged()
                    entry.navigateOnce { nav.popBackStack() }
                },
                onAccountsChanged = onAccountsChanged,
                focus = focus,
            )
        }
    }
    // The shared Configs pages (General, Agents, Perms, Logcat, X-Ray App, About) of the fleet strip, drawn by the lib's own page body.
    composable("fleet/{id}") { entry ->
        val id = entry.arguments?.getString("id").orEmpty()
        val context = LocalContext.current
        val leaveOnce = rememberLeaveOnce(entry)
        DetailScaffold(title = DEFAULT_PAGES.firstOrNull { it.fleetId == id }?.label ?: id, onBack = { entry.navigateOnce { nav.popBackStack() } }) { padding ->
            if (isFleetConfigsPage(id)) {
                Column(Modifier.fillMaxSize().padding(padding)) {
                    // #1828 the merged About: the app's own rows first, then the fleet's About body.
                    if (id == "about") {
                        SettingsSection(stringResource(R.string.settings_about_section)) {
                            ABOUT_ROWS.forEach { AboutRow(it) { url -> leaveOnce { openUrl(context, url) } } }
                        }
                    }
                    FleetConfigsPageBody(
                        id = id,
                        dark = LocalSternaDarkTheme.current,
                        // General's "Open Cloud Mail configs" goes to the first page of that parent.
                        onAppConfigs = { onOpen("hub") },
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Box(Modifier.fillMaxSize().padding(padding))
            }
        }
    }
}

/**
 * #1828 UI ▸ Navigation in the page's own style: one choice row per section with child pages (the same data and store the
 * fleet's NavModeConfigCard uses: every section with more than one page, plus Mail's run-time folder section), each offering
 * One row, Two rows and Side menu with the declared one marked "(default)"; choosing the default clears the override.
 */
@Composable
internal fun NavigationModeRows() {
    val store = LocalNavModeStore.current ?: rememberNavModePrefs()
    Text(
        stringResource(R.string.settings_navigation_child_pages),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = MailMetrics.s16, vertical = MailMetrics.s4),
    )
    mailNav.sections.filter { it.allPages().size > 1 || it.id in NAV_DYNAMIC_SECTIONS }.forEach { section ->
        val declared = section.rows
        val default = stringResource(R.string.settings_navigation_default)
        SettingChoiceRow(
            title = section.label,
            options = SecondRowMode.entries,
            selected = store.mode(section.id) ?: declared,
            optionLabel = { m -> navModeLabel(m) + if (m == declared) " ($default)" else "" },
            onSelect = { m -> store.setMode(section.id, if (m == declared) null else m) },
        )
    }
}

/** Sections whose child pages come from the app's data at run time (Mail's folders and labels), offered whatever the declaration lists. */
internal val NAV_DYNAMIC_SECTIONS = setOf("mail")

/** The About rows hand a URL to the app's browser through [onOpenUrl] (the double-tap guard); no Context here. */
@Composable
internal fun AboutRow(n: AboutEntry, onOpenUrl: (String) -> Unit) {
    val (summary, url) = when (n.key) {
        "version" -> "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${BuildConfig.VERSION_DATE}" to "$REPO_URL/releases"
        "source" -> REPO_URL.removePrefix("https://") to REPO_URL
        "license" -> "GPL-3.0-only" to "$REPO_URL/src/branch/main/LICENSE"
        else -> "emon" to "https://codeberg.org/emon"
    }
    SettingsCategoryRow(n.icon, stringResource(n.title), summary) { onOpenUrl(url) }
}
