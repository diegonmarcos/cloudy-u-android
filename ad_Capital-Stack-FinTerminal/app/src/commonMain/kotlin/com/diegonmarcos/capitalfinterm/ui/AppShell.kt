package com.diegonmarcos.capitalfinterm.ui

import com.diegonmarcos.fleet.platform.fleetContext
import com.diegonmarcos.capitalfinterm.FIN_AGENT
import com.diegonmarcos.capitalfinterm.platformBack
import com.diegonmarcos.capitalfinterm.platformBaked
import com.diegonmarcos.capitalfinterm.platformMeshHttp
import com.diegonmarcos.capitalfinterm.platformSecretBox
import com.diegonmarcos.fleet.platform.FleetDispatchers
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.capitalfinterm.AssetData
import com.diegonmarcos.capitalfinterm.Decl
import com.diegonmarcos.capitalfinterm.FinNavStack
import com.diegonmarcos.capitalfinterm.FinSearchIndex
import com.diegonmarcos.capitalfinterm.FreeStack
import com.diegonmarcos.capitalfinterm.Pages
import com.diegonmarcos.capitalfinterm.FinFunction
import com.diegonmarcos.capitalfinterm.Quote
import com.diegonmarcos.capitalfinterm.QuotesStore
import com.diegonmarcos.capitalfinterm.Terminal
import com.diegonmarcos.capitalfinterm.ui.fin.FinCommandBar
import com.diegonmarcos.capitalfinterm.ui.fin.FinMonitor
import com.diegonmarcos.capitalfinterm.ui.fin.FinMonitorTile
import com.diegonmarcos.capitalfinterm.ui.fin.FinPanel
import com.diegonmarcos.capitalfinterm.ui.fin.FinSearch
import com.diegonmarcos.capitalfinterm.ui.fin.FinStatusLine
import com.diegonmarcos.capitalfinterm.ui.fin.FinTags
import com.diegonmarcos.capitalfinterm.ui.fin.FinType
import com.diegonmarcos.capitalfinterm.ui.fin.LocalFinPalette
import com.diegonmarcos.capitalfinterm.ui.fin.LocalReduceMotion
import com.diegonmarcos.superapp.bottomnav.LocalNavUiDefault
import com.diegonmarcos.superapp.bottomnav.NavUiDecl
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows
import com.diegonmarcos.superapp.themebg.themeBackground

/**
 * The shell (UI spec 4): the shared first row and bottom island from libs, in the mode build.json::ui.nav_ui declares (Clean: the
 * hamburger drawer lists the tab's dashboards, generated from ui.stacks), each tab with its own back stack ([FinNavStack]: the tab's
 * list, the default dashboard, a quote pushed on top), the search overlay, the flat terminal canvas (the fleet gradient only behind
 * About and Config). Which sections exist is build.json::ui through [Decl.nav]; what a section shows is ui.stacks, drawn by [SectionPage].
 */
@Composable
fun AppShell(startDashboard: String? = null) {
    val ctx = fleetContext()
    val nav = Decl.nav
    val dashboards = remember { AssetData.dashboards(ctx) }
    val homeSection = nav.default()?.id ?: Decl.SECTION_ABOUT
    var section by rememberSaveable { mutableStateOf(homeSection) }
    var stacks by rememberSaveable { mutableStateOf(mapOf<String, List<String>>()) }
    var searching by rememberSaveable { mutableStateOf(false) }
    // #1399 every section opens on its Homepage (the stack's `list`); the one-row nav lists Home and every sub-page.
    fun stackOf(sec: String): List<String> = stacks[sec] ?: FinNavStack.initial()
    fun setStack(sec: String, s: List<String>) { stacks = stacks + (sec to s) }
    val stack = stackOf(section)
    val top = stack.last()
    val sec = Decl.shownSection(section)
    // #2465 the declared section whose page is shown: in PM, the row the page or dashboard belongs to
    fun sourceOf(s: String, st: List<String>): String {
        FinNavStack.pageOf(st)?.let { return Decl.owner(s, it) }
        val dash = FinNavStack.dashboardOf(st) ?: return s
        return dashboards.firstOrNull { it.id == dash }?.tab?.takeIf { Decl.rows.host(it) == s } ?: s
    }
    val finNav = remember(section, stacks) {
        object : FinNav {
            override fun openDashboard(id: String) {
                val owner = dashboards.firstOrNull { it.id == id }?.tab?.takeIf { nav.section(it) != null }?.let { Decl.rows.host(it) } ?: section
                section = owner
                setStack(owner, FinNavStack.open(stackOf(owner), id))
            }
            override fun openQuote(symbol: String) { setStack(section, FinNavStack.quote(stackOf(section), symbol)) }
            override fun openIndex(key: String) { setStack(section, FinNavStack.index(stackOf(section), key)) }
            override fun openSources() { section = Decl.SECTION_CONFIG }
            override fun search() { searching = true }
        }
    }
    /** A sub-page of the one-row nav (or a Homepage card): Home, a dashboard (by its slug) or a non-dashboard page. */
    fun openPage(asked: String, id: String) {
        val src = Decl.owner(asked, if (id == Pages.PAGE_HOME) Pages.homeId(asked) else id)
        val host = Decl.rows.host(src)
        val e = Pages.entryOf(Pages.entries(Decl.stacks, src), id)
        section = host
        setStack(host, when {
            // a row's Homepage (e.g. PM > Equity > Home) is a page of its host; the host's own Homepage is the stack's list
            Pages.isHome(src, id) && src != host -> FinNavStack.openPage(Pages.homeId(src))
            Pages.isHome(src, id) || e == null -> FinNavStack.LIST_ONLY
            e.kind == Pages.KIND_DASHBOARD -> FinNavStack.open(stackOf(host), e.dashboard)
            else -> FinNavStack.openPage(id)
        })
    }
    // #1722 the command line: every section and every page that declares a function mnemonic (build.json ui.stacks `fn`), opened by typing it and GO
    val functions = remember { Pages.functions(Decl.stacks, nav.sections.filter { it.pages.isNotEmpty() }.map { it.id to it.label }) }
    fun go(f: FinFunction) {
        if (nav.section(f.section) == null) return
        val host = Decl.rows.host(f.section)
        section = host
        when {
            f.dashboard.isNotEmpty() -> setStack(host, FinNavStack.open(stackOf(host), f.dashboard))
            f.page.isNotEmpty() -> openPage(f.section, f.page)
            else -> openPage(f.section, Pages.PAGE_HOME)
        }
    }
    val terminalDecl = remember { runCatching { Terminal.parse(AssetData.read(ctx, Terminal.FILE)) }.getOrNull() }
    var command by rememberSaveable { mutableStateOf("") }
    var commandMsg by rememberSaveable { mutableStateOf("") }
    var functionsOpen by rememberSaveable { mutableStateOf(false) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    fun runCommand() {
        val word = Pages.commandWord(command)
        if (word.isEmpty()) { functionsOpen = true; return }
        // #1832 a renamed section's old word (MY-PM, now MARKZ) still opens it, through ui.redirects
        val f = Pages.function(functions, word) ?: Pages.redirected(Decl.redirects, word)
        if (f != null) { go(f); command = ""; commandMsg = ""; focus.clearFocus() }
        else commandMsg = Terminal.unknown(terminalDecl, word)
    }
    // the market monitor: the baked snapshot's quotes with what the quote source answered since; asked when the app opens and when the section changes
    // (never on a timer: a symbol asked within the declared TTL is not asked again)
    val baseQuotes = remember { runCatching { QuotesStore.snapshot(ctx).quotes }.getOrDefault(emptyMap()) }
    var monitorQuotes by remember { mutableStateOf<Map<String, Quote>>(baseQuotes) }
    var monitorLive by remember { mutableStateOf(false) }
    LaunchedEffect(section) {
        val tiles = terminalDecl?.monitor.orEmpty()
        if (tiles.isEmpty()) return@LaunchedEffect
        val qd = runCatching { QuotesStore.decl(ctx) }.getOrNull() ?: return@LaunchedEffect
        kotlinx.coroutines.withContext(FleetDispatchers.io) { runCatching { QuotesStore.refresh(qd, tiles.map { it.symbol }, force = false) } }
        val answered = QuotesStore.liveQuotes()
        monitorQuotes = baseQuotes + answered
        monitorLive = tiles.any { it.symbol in answered }
    }
    LaunchedEffect(startDashboard) {
        if (startDashboard == null) return@LaunchedEffect
        // #1399 a removed dashboard's deep link (ui.redirects, e.g. FI Market Monitor) opens its section's Homepage.
        val moved = Pages.redirect(Decl.redirects, startDashboard)
        if (moved != null && nav.section(moved.first) != null) openPage(moved.first, moved.second)
        else if (dashboards.any { it.id == startDashboard }) finNav.openDashboard(startDashboard)
        // a section id (`--es dashboard fi`) opens that section on its Homepage (the CI emulator nav walk)
        else if (nav.section(startDashboard) != null) openPage(startDashboard, Pages.PAGE_HOME)
        // #1722 a sub-page id (`--es dashboard fi-gov-dm`) or a function mnemonic (`--es dashboard GDM`) opens that page
        else (functions.firstOrNull { it.page.isNotEmpty() && it.page == startDashboard } ?: Pages.function(functions, startDashboard))?.let { go(it) }
            // #2490 any other declared page (a Homepage, a page without a mnemonic): the web page's address names it
            ?: nav.sections.firstOrNull { s -> s.pages.any { it.id == startDashboard } }?.let { openPage(it.id, startDashboard) }
    }
    // Back (UI spec 4.4): search -> quote pops -> a sub-page -> the section's Homepage -> the home tab -> exit.
    val back = FinNavStack.back(stack, section == homeSection)
    platformBack(back != null) {
        when (val b = back) {
            null -> Unit
            FinNavStack.HOME -> section = homeSection
            else -> setStack(section, b)
        }
    }
    val terminal = section != Decl.SECTION_ABOUT && section != Decl.SECTION_CONFIG
    val p = LocalFinPalette.current
    val canvas = if (terminal) Modifier.background(p.canvas) else Modifier.themeBackground(dark = true)
    // #1697 the gear opens the fleet Configs strip: {own pages} | Agents, Perms, Logcat, X-Ray App, About (FleetConfigsScreen draws the tail
    // through FleetConfigsExtensions.stripOrder). The app's former Configs target stays one tap away: General > App.
    var fleetConfigsOpen by rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.remember {
        com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.register(com.diegonmarcos.superapp.fleetconfigs.FleetConfigsTab("sources", "Sources", "key") { _ -> androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) { SourcesPanel() } })
        com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.register(com.diegonmarcos.superapp.fleetconfigs.FleetConfigsTab("data_sources", "Data sources", "database") { _ -> androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) { DataSourcesPanel() } })
    }
    if (fleetConfigsOpen) com.diegonmarcos.superapp.fleetconfigs.FleetConfigsScreen(com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage.General, dark = true, onDismiss = { fleetConfigsOpen = false }, onAppConfigs = { section = Decl.SECTION_CONFIG })
    CompositionLocalProvider(LocalNavUiDefault provides NavUiDecl.fromBuildConfig(platformBaked().navUiB64)) {
        Box(Modifier.fillMaxSize().then(canvas).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))) {
            NavBarTopFirstRowScaffold(
                title = sec?.label ?: fleetString("app_name"),
                hierarchy = sec?.let { titleHierarchy(it, FinNavStack.selectedPage(stack, section)) }.orEmpty(),
                onNavigate = { e ->
                    if (e.depth == 0) {
                        // The breadcrumb's tab word: the tab's dashboard list (UI spec 3); another tab: switch to it.
                        if (e.sectionId == section) setStack(section, FinNavStack.LIST_ONLY) else section = e.sectionId
                    } else openPage(e.sectionId, e.id)
                },
                onAccount = rememberAccountLauncher(),
                onConfigs = { fleetConfigsOpen = true },
                dark = true,
                sections = Decl.barNav.sections,
                leaf = FinNavStack.symbolOf(top) ?: FinNavStack.indexOf(top)?.let { k -> dashboards.flatMap { it.breakdown }.firstOrNull { it.key == k }?.label ?: k },
            ) {
                NavBarBottomHost(
                    entries = nav.islandEntries(),
                    selectedId = section,
                    onSelect = { section = it.id },
                    modifier = Modifier.testTag(Tags.SHELL),
                ) {
                    val still = LocalReduceMotion.current
                    Column(Modifier.fillMaxSize()) {
                    // #1399 the fleet nav lib's one-row mode: ONE horizontally scrollable row of the section's sub-pages, Home first.
                    if (sec != null && sec.pages.isNotEmpty()) NavBarTopSecondRows(sec, FinNavStack.selectedPage(stack, section), onSelect = { openPage(section, it.id) }, underTopChrome = false)
                    // #1722 the terminal chrome on every terminal page: the command line (amber field + GO, the red function-menu buttons, the clock),
                    // the market monitor and the status line
                    if (terminal) {
                        FinCommandBar(
                            value = command, hint = terminalDecl?.commandWord("hint").orEmpty(), message = commandMsg,
                            menu = terminalDecl?.menu.orEmpty().map { Triple(it.id, it.number, it.label) },
                            onValue = { command = it; commandMsg = "" }, onGo = { runCommand() },
                            onMenu = { id ->
                                when (id) {
                                    Terminal.MENU_FUNCTIONS -> functionsOpen = true
                                    Terminal.MENU_SEARCH -> searching = true
                                    Terminal.MENU_SOURCES -> section = Decl.SECTION_CONFIG
                                }
                            },
                        )
                        val tiles = terminalDecl?.monitor.orEmpty()
                        if (tiles.isNotEmpty()) FinMonitor(tiles.map { t -> monitorQuotes[t.symbol].let { q -> FinMonitorTile(t.symbol, t.label, Terminal.price(q, t.decimals), q?.pct) } }) { }
                        val live = monitorLive
                        FinStatusLine(
                            live, terminalDecl?.statusWord(if (live) "live" else "waiting").orEmpty(),
                            listOf(
                                terminalDecl?.statusWord("pricing").orEmpty() to terminalDecl?.statusWord("pricing_value").orEmpty(),
                                terminalDecl?.statusWord("currency").orEmpty() to terminalDecl?.statusWord("currency_value").orEmpty(),
                                terminalDecl?.statusWord("functions").orEmpty() to functions.size.toString(),
                                "Build" to platformBaked().gitShortSha,
                            ).filter { it.first.isNotEmpty() },
                        )
                    }
                    AnimatedContent(
                        targetState = section to top,
                        transitionSpec = {
                            val pushQuote = (FinNavStack.symbolOf(targetState.second) != null || FinNavStack.indexOf(targetState.second) != null) && targetState.first == initialState.first
                            if (still || !pushQuote) fadeIn(androidx.compose.animation.core.tween(100)) togetherWith fadeOut(androidx.compose.animation.core.tween(100))
                            else slideInHorizontally(androidx.compose.animation.core.tween(200)) { it } togetherWith fadeOut(androidx.compose.animation.core.tween(200))
                        },
                        label = "screen",
                        modifier = Modifier.weight(1f),
                    ) { (s, _) ->
                        if (s == Decl.SECTION_START) StartPage { id ->
                            if (id == Decl.SECTION_ABOUT || id == Decl.SECTION_CONFIG) section = id
                            else Decl.nav.sections.firstOrNull { n -> n.pages.any { it.id == id } }?.let { openPage(it.id, id) }
                        } else {
                            val st = stackOf(s)
                            val src = sourceOf(s, st)
                            SectionPage(src, st, finNav, onSelectList = { id -> setStack(s, FinNavStack.open(stackOf(s), id)) }, onOpenConfig = { section = Decl.SECTION_CONFIG },
                                onOpenPage = { id -> openPage(src, id) })
                        }
                    }
                    }
                }
            }
        }
    }
    if (functionsOpen) {
        FunctionsDialog(functions, terminalDecl?.commandWord("functions_title").orEmpty().ifEmpty { "Functions" }, terminalDecl?.commandWord("functions_meta").orEmpty(),
            terminalDecl?.commandWord("home").orEmpty().ifEmpty { "Homepage" }, sectionLabel = { id -> nav.section(id)?.label ?: id }, onDismiss = { functionsOpen = false }) { f ->
            functionsOpen = false; command = ""; commandMsg = ""; go(f)
        }
    }
    if (searching) {
        val catalogue = remember(searching) {
            val box = platformSecretBox(ctx)
            searchCatalogue(dashboards, com.diegonmarcos.capitalfinterm.Alerts.watchlist(box.get(KEY_WATCHLIST)))
        }
        // the declared remote symbol list (sec_edgar paths.tickers, key-free), fetched once per process and searched in memory
        val tickersUrl = remember { AssetData.sources(ctx).firstOrNull { it.id == "sec_edgar" }?.paths?.get("tickers") }
        val remote: (suspend (String) -> List<FinSearchIndex.Item>)? = tickersUrl?.let { url ->
            { q ->
                // SEC refuses a bare agent: the declared fleet contact (universe.json free_stack.contact) rides in the User-Agent
                val contact = runCatching { FreeStack.parse(AssetData.read(ctx, AssetData.UNIVERSE)).contact }.getOrDefault("")
                val list = RemoteTickers.get { platformMeshHttp(10_000, 30_000, emptySet()).send(url, mapOf("User-Agent" to FIN_AGENT + (if (contact.isEmpty()) "" else " ($contact)")), null) }
                FinSearchIndex.remote(list, q)
            }
        }
        FinSearch(catalogue, onDismiss = { searching = false }, remote = remote) { item ->
            searching = false
            if (item.kind == FinSearchIndex.KIND_DASHBOARD) finNav.openDashboard(item.target) else finNav.openQuote(item.symbol)
        }
    }
}

/**
 * #1722 the function list (the command line's 96) button, or GO on an empty line): every mnemonic with the page it opens and where that page lives
 * (section, group), in the declared order; a tap opens the page.
 */
@Composable
private fun FunctionsDialog(
    functions: List<FinFunction>, title: String, meta: String, homeWord: String, sectionLabel: (String) -> String, onDismiss: () -> Unit, onPick: (FinFunction) -> Unit,
) {
    val p = LocalFinPalette.current
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        FinPanel("96)", title, Modifier.testTag(FinTags.FUNCTIONS), meta = meta) {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                items(functions.size) { i ->
                    val f = functions[i]
                    val isSection = f.dashboard.isEmpty() && f.page.isEmpty()
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth().height(28.dp).background(if (isSection) p.head2 else if (i % 2 == 1) p.zebra else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { onPick(f) }.padding(horizontal = 8.dp).testTag(FinTags.function(f.fn)),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.Text(f.fn, Modifier.width(64.dp), color = p.accent, style = FinType.code, maxLines = 1)
                        androidx.compose.material3.Text(if (isSection) f.title + " " + homeWord else f.title, Modifier.weight(1f), color = if (isSection) p.yellow else p.text, style = FinType.body, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        if (!isSection) androidx.compose.material3.Text(sectionLabel(f.section) + (if (f.group.isNotEmpty()) " \u203A " + f.group else ""), Modifier.padding(start = 8.dp), color = p.text2,
                            style = FinType.caption, maxLines = 1)
                    }
                }
            }
        }
    }
}
