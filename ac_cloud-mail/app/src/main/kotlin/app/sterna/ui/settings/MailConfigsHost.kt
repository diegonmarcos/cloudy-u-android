package app.sterna.ui.settings

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import app.sterna.container
import app.sterna.core.data.account.StoredAccount
import app.sterna.push.PushController
import app.sterna.push.PushStatus
import app.sterna.ui.inbox.lastSyncAgo
import app.sterna.ui.navigateOnce
import app.sterna.ui.rss.DefaultAlertRssAccount
import app.sterna.ui.theme.MailMetrics

/** True while a page is drawn under the Configs chrome: [DetailScaffold] then draws no bar of its own. */
internal val LocalEmbeddedDetail = staticCompositionLocalOf { false }

/**
 * #2406 the Configs screen: the chrome, then the settings graph. [graph] gets the one "open this route" action (a chip, a page's
 * button) and the modifier that gives it the room left.
 */
@Composable
internal fun MailConfigsHost(
    nav: NavController,
    accountsViewModel: AccountsViewModel,
    onBack: () -> Unit,
    onAccountsChanged: () -> Unit,
    graph: @Composable (open: (String) -> Unit, modifier: Modifier) -> Unit,
) {
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val accounts by accountsViewModel.accounts.collectAsStateWithLifecycle()
    val currentId by accountsViewModel.currentId.collectAsStateWithLifecycle()
    var feed by rememberSaveable { mutableStateOf(false) }
    var lastPageId by rememberSaveable { mutableStateOf(APP_PAGES.first().id) }
    val selected = if (feed) RSS_ACCOUNT_ID else currentId

    // Every page is one tap from every other: the rows' page replaces the one shown, above the hub.
    fun open(target: String) {
        val from = nav.currentBackStackEntry ?: return
        from.navigateOnce {
            if (target == "hub") nav.popBackStack("hub", false)
            else nav.navigate(target) { if (chromeShown(target)) popUpTo("hub"); launchSingleTop = true }
        }
    }

    val shownPage = when (route) {
        "fleet/{id}" -> DEFAULT_PAGES.firstOrNull { it.fleetId == entry?.arguments?.getString("id") }
        "tree/{section}" -> pageForTree(entry?.arguments?.getString("section").orEmpty())
        "noAccount" -> APP_PAGES.firstOrNull { it.id == lastPageId }
        else -> pageForRoute(route)
    }
    val chrome = chromeShown(route) && shownPage != null
    Column(Modifier.fillMaxSize().then(if (chrome) Modifier.statusBarsPadding() else Modifier)) {
        if (chrome && shownPage != null) {
            val context = LocalContext.current
            val container = (context.applicationContext as Application).container
            val monitor by container.mailRepository.monitor.state.collectAsStateWithLifecycle()
            val feeds by container.settingsRepository.rssAccounts.collectAsStateWithLifecycle(emptyList())
            val offlineSync by container.settingsRepository.offlineLastSync.collectAsStateWithLifecycle(0L)
            val channels = DefaultAlertRssAccount.account().channels.size
            val chips = accounts.map { a ->
                val dot = when {
                    container.accountStore.credentials(a.id) == null -> AccountDot.SIGN_IN
                    a.id == currentId && monitor.lastCheckOk == false -> AccountDot.ERROR
                    a.id == currentId && (monitor.lastCheckOk == true || offlineSync > 0) -> AccountDot.OK
                    else -> AccountDot.UNKNOWN
                }
                AccountChip(a.id, a.label(), a.unread, dot)
            } + AccountChip(RSS_ACCOUNT_ID, "RSS", null, if (channels > 0) AccountDot.OK else AccountDot.UNKNOWN)
            val current = accounts.firstOrNull { it.id == currentId }
            val line = when {
                feed -> "RSS · $channels fleet channels, ${feeds.size} own feeds · unread not tracked for feeds"
                current == null -> "no account"
                else -> {
                    val at = monitor.lastCheckMs ?: offlineSync.takeIf { it > 0 }
                    val push = when (PushController.statusFor(context, current.id)) {
                        is PushStatus.ViaUnifiedPush, is PushStatus.ViaRelay, PushStatus.Direct -> "push on"
                        PushStatus.Connecting -> "push connecting"
                        else -> "push off"
                    }
                    "${current.label()} · ${at?.let { "synced " + lastSyncAgo(it) } ?: "not synced yet"} · $push"
                }
            }
            val tall = LocalConfiguration.current.screenHeightDp
            MailConfigsChrome(
                page = shownPage,
                accounts = chips,
                selectedId = selected,
                syncLine = line,
                onBack = { if (route == "hub" || !nav.popBackStack()) onBack() },
                onParent = { p -> lastPageId = firstPageOf(p).id; open(routeFor(firstPageOf(p), selected, accounts)) },
                onPage = { p -> lastPageId = p.id; open(routeFor(p, selected, accounts)) },
                onSelectAccount = { id ->
                    feed = id == RSS_ACCOUNT_ID
                    if (!feed && id != currentId) { accountsViewModel.switchTo(id); onAccountsChanged() }
                    if (parentOf(shownPage) == ConfigParent.APP) open(routeFor(shownPage, id, accounts))
                },
                onOpen = ::open,
                modifier = Modifier.heightIn(max = (tall * 0.6f).dp),
            )
        }
        CompositionLocalProvider(LocalEmbeddedDetail provides chrome) {
            graph(::open, Modifier.weight(1f).then(if (chrome) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier))
        }
    }
}

/** The routes of the pages new with #2406. */
internal fun NavGraphBuilder.configDestinations(
    accountsViewModel: AccountsViewModel,
    viewModel: SettingsViewModel,
    onOpen: (String) -> Unit,
) {
    @Composable
    fun current(): StoredAccount? {
        val accounts by accountsViewModel.accounts.collectAsStateWithLifecycle()
        val id by accountsViewModel.currentId.collectAsStateWithLifecycle()
        return accounts.firstOrNull { it.id == id }
    }
    composable("noAccount") { NoAccountPage() }
    composable("identities") { IdentitiesPage(current(), onOpen) }
    composable("security") { SecurityPage(current()) }
    composable("quota") { QuotaPage(current()) }
    composable("sync") { SyncPage(current(), onOpen) }
    composable("labels") { LabelsPage() }
    composable("blocked") { BlockedPage(current(), onOpen) }
    composable("suppressions") { SuppressionsPage(current()) }
    composable("mailIntel") { MailIntelPage() }
    composable("costModels") { CostModelsPage(onOpen) }
    composable("mcpMail") { McpPage(MailMcp.MAIL) }
    composable("mcpGraph") { McpPage(MailMcp.GRAPH) }
    composable("mcpSemantic") { McpPage(MailMcp.SEMANTIC) }
    composable("mcpAccess") { McpAccessPage() }
    composable("mcpIndex") { IndexStatusPage() }
    composable("swipe") { SwipeScreen(viewModel, onBack = { onOpen("hub") }) }
    composable("density") { DensityScreen(viewModel, onBack = { onOpen("hub") }) }
    composable("pagenav") {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = MailMetrics.s8)) { NavigationModeRows() }
    }
    composable("health") { HealthPage() }
    composable("export") { DataExportPage(current(), onOpen) }
}
