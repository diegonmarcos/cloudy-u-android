package com.diegonmarcos.capitalfinterm.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.capitalfinterm.AssetData
import com.diegonmarcos.capitalfinterm.BuildConfig
import com.diegonmarcos.capitalfinterm.DashStatus
import com.diegonmarcos.capitalfinterm.Dashboards
import com.diegonmarcos.capitalfinterm.Decl
import com.diegonmarcos.capitalfinterm.Entry
import com.diegonmarcos.capitalfinterm.FinNavStack
import com.diegonmarcos.capitalfinterm.Pages
import com.diegonmarcos.capitalfinterm.HomeCard
import com.diegonmarcos.superapp.navbartop2.SecondRowIcons
import com.diegonmarcos.capitalfinterm.R
import com.diegonmarcos.capitalfinterm.ui.fin.FinDim
import com.diegonmarcos.capitalfinterm.ui.fin.FinPanelHead
import com.diegonmarcos.capitalfinterm.ui.fin.FinType
import com.diegonmarcos.capitalfinterm.ui.fin.FinUi
import com.diegonmarcos.capitalfinterm.ui.fin.LocalFinPalette
import com.diegonmarcos.superapp.uikit.GroupTitle
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.KitSettingsRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * A section's page (UI spec 3, 4.5). Its stack's top decides: the tab's list (a search field, the dashboards as a 2-column grid of
 * tiles with a LIVE / PARTLY / KEY pill, then the other declared entries), a dashboard, or a quote. From 600dp wide a tab with
 * dashboards draws two panes: the list as 56dp rows at the left (360dp, or 40 % up to 480dp), the selected dashboard or quote at
 * the right. Nothing here is typed text: the words are build.json's.
 */
@Composable
fun SectionPage(sectionId: String, stack: List<String>, nav: FinNav, onSelectList: (String) -> Unit, onOpenConfig: () -> Unit, onOpenPage: (String) -> Unit = {}) {
    val entries = remember(sectionId) { Pages.entries(Decl.stacks, sectionId) }
    // #1399 a section that declares its sub-pages opens on its Homepage: every sub-page as a card (icon, name, one line).
    val cards = remember(sectionId) { Pages.homeCards(Decl.pages(sectionId), entries) }
    // #1786 a section whose Homepage is one of its sub-pages (PM opens on Performance); its card grid stays reachable as the sub-page Index
    val home = remember(sectionId) { Pages.homeOverride(entries) }
    val page = FinNavStack.pageOf(stack)?.let { Pages.entryOf(entries, it) }
    val top = stack.lastOrNull() ?: FinNavStack.LIST
    val hasDash = entries.any { it.kind == Pages.KIND_DASHBOARD }
    val p = LocalFinPalette.current
    BoxWithConstraints(Modifier.fillMaxSize().testTag(Tags.PAGE + ":" + sectionId)) {
        val two = hasDash && maxWidth >= FinDim.twoPane
        if (two) {
            val listW = if (maxWidth < 840.dp) 360.dp else (maxWidth * 0.4f).coerceAtMost(480.dp)
            val selected = FinNavStack.dashboardOf(stack)
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(listW).fillMaxHeight()) { TabList(sectionId, entries, compact = true, selected = selected, nav = nav, onOpen = onSelectList, onOpenConfig = onOpenConfig) }
                Box(Modifier.width(1.dp).fillMaxHeight().background(p.hairline))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val sym = FinNavStack.symbolOf(top)
                    val idx = FinNavStack.indexOf(top)
                    when {
                        idx != null -> IndexBreakdownPage(idx) { selected?.let(onSelectList) }
                        sym != null -> QuotePage(sym, nav)
                        selected != null -> DashboardPage(selected, nav)
                        page?.kind == Pages.KIND_HOME_GRID -> HomeGrid(sectionId, cards, entries, nav, onOpenPage)
                        page != null -> EntryPage(page, nav, onOpenPage)
                        home != null -> EntryPage(home, nav, onOpenPage)
                        cards.isNotEmpty() -> HomeGrid(sectionId, cards, entries, nav, onOpenPage)
                        else -> Box(Modifier.fillMaxSize().background(p.canvas))
                    }
                }
            }
        } else {
            val sym = FinNavStack.symbolOf(top)
            val idx = FinNavStack.indexOf(top)
            when {
                // #1663 an index's holdings breakdown (table + treemap); its back line returns to the dashboard under it
                idx != null -> IndexBreakdownPage(idx) { FinNavStack.dashboardOf(stack)?.let(onSelectList) }
                sym != null -> QuotePage(sym, nav)
                top.startsWith("dash:") -> DashboardPage(top.removePrefix("dash:"), nav)
                page?.kind == Pages.KIND_HOME_GRID -> HomeGrid(sectionId, cards, entries, nav, onOpenPage)
                page != null -> EntryPage(page, nav, onOpenPage)
                home != null -> EntryPage(home, nav, onOpenPage)
                cards.isNotEmpty() -> HomeGrid(sectionId, cards, entries, nav, onOpenPage)
                else -> TabList(sectionId, entries, compact = false, selected = null, nav = nav, onOpen = onSelectList, onOpenConfig = onOpenConfig)
            }
        }
    }
}

/** The tab's list screen: dashboards as tiles (or 56dp rows in the two-pane list), then the other declared entries. */
@Composable
private fun TabList(sectionId: String, entries: List<Entry>, compact: Boolean, selected: String?, nav: FinNav, onOpen: (String) -> Unit, onOpenConfig: () -> Unit) {
    val ctx = LocalContext.current
    val sources = remember { AssetData.sources(ctx) }
    val dashboards = remember { AssetData.dashboards(ctx) }
    val dashEntries = entries.filter { it.kind == Pages.KIND_DASHBOARD }
    val others = entries.filter { it.kind != Pages.KIND_HOME_PAGE && it.kind != Pages.KIND_HOME_GRID && it.kind != Pages.KIND_DASHBOARD && it.kind != Pages.KIND_PM_TABLE && it.kind != Pages.KIND_CB_TABLE && it.kind != Pages.KIND_QUOTE_BOARD && it.kind != Pages.KIND_FUTURES_BOARD && it.kind != Pages.KIND_HEDGE_CALC && it.kind != Pages.KIND_PERF_PORTFOLIO && it.kind != Pages.KIND_MARKZ && it.kind != Pages.KIND_CALC }
    fun status(e: Entry): DashStatus? = dashboards.firstOrNull { it.id == e.dashboard }?.let { Dashboards.status(it, sources) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = FinDim.screenPad, end = FinDim.screenPad, top = FinDim.gap, bottom = FinDim.bottomInset),
        verticalArrangement = Arrangement.spacedBy(FinDim.gap),
    ) {
        if (dashEntries.isNotEmpty()) item(key = "search") { FinSearchField(onClick = { nav.search() }) }
        if (sectionId == Decl.SECTION_CONFIG) item(key = "cvd") { CvdRow() }
        if (compact) {
            dashEntries.forEach { e -> item(key = "d:" + e.dashboard) { DashRow(e, status(e), e.dashboard == selected) { onOpen(e.dashboard) } } }
        } else {
            dashEntries.chunked(2).forEachIndexed { i, pair ->
                item(key = "t:$i") {
                    Row(horizontalArrangement = Arrangement.spacedBy(FinDim.gap)) {
                        pair.forEach { e -> DashTile(e, status(e), Modifier.weight(1f)) { onOpen(e.dashboard) } }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        others.forEachIndexed { i, e ->
            item(key = "o:$i") {
                when (e.kind) {
                    Pages.KIND_SECTION_TITLE -> GroupTitle(e.title)
                    Pages.KIND_HOLDINGS -> HoldingsPanel()
                    Pages.KIND_ABOUT -> AboutPanel()
                    Pages.KIND_SOURCES -> SourcesPanel()
                    else -> EntryRow(e, Pages.resolve(e, Decl.targets)) { url -> openUrl(ctx, url) }
                }
            }
        }
    }
}

/** #1399 a non-dashboard sub-page (MARKZ's holdings and pages, #1478 the PM tables): its declared panel, alone; [onOpenPage] opens a sibling sub-page. */
@Composable
private fun EntryPage(e: Entry, nav: FinNav, onOpenPage: (String) -> Unit = {}) {
    Box(Modifier.fillMaxSize().padding(horizontal = FinDim.screenPad, vertical = FinDim.gap)) {
        when (e.kind) {
            Pages.KIND_HOLDINGS -> HoldingsPanel()
            Pages.KIND_PM_TABLE -> PmPage(e.table, nav)
            Pages.KIND_CB_TABLE -> CbPage(e.view)
            Pages.KIND_QUOTE_BOARD -> QuoteBoardPage(e.view)
            Pages.KIND_FUTURES_BOARD -> FuturesBoardPage(e.view)
            Pages.KIND_HEDGE_CALC -> HedgePage()
            // #1722 a performance portfolio (EQ > Performance, the FI bond groups): Table | Graphic over the runtime dataset
            Pages.KIND_PERF_PORTFOLIO -> PerfPortfolioPage(e.view, e.fn)
            // #1832 MARKZ: the owner's portfolio-returns page, one tab per sub-page (data/markz.json)
            Pages.KIND_MARKZ -> MarkzPage(e.view, onOpenPage)
            Pages.KIND_CALC -> CalcHost(e.view, onOpenPage)
            else -> Text(e.title, color = LocalFinPalette.current.text, style = FinType.title)
        }
    }
}

/** #1399 the section's Homepage: a 2-column grid of cards, one per sub-page (icon, name, one-line description); a tap opens it. */
@Composable
private fun HomeGrid(sectionId: String, cards: List<HomeCard>, entries: List<Entry>, nav: FinNav, onOpen: (String) -> Unit) {
    // #1663 the cards under the stack's section titles (EQ: Performance, then Data), in the declared order
    val groups = remember(sectionId) { Pages.homeGroups(cards, entries) }
    // #1722 the performance portfolios of this Homepage (EQ > Performance, the FI bond groups): their cards list the top constituents with returns
    val perf = rememberPerfHome(remember(sectionId) { cards.filter { it.entry.kind == Pages.KIND_PERF_PORTFOLIO }.map { it.entry.view } })
    // #1786 the quote boxes of this Homepage (EQ World Indices Equity, every HG page): their instruments, resolved from where the page declares them
    val ctx = LocalContext.current
    val boxDecl = remember { HomeBoxesStore.decl(ctx) }
    val qDecl = remember { runCatching { com.diegonmarcos.capitalfinterm.QuotesStore.decl(ctx) }.getOrNull() }
    val boxItems = remember(sectionId, boxDecl) {
        val dashboards = AssetData.dashboards(ctx)
        cards.mapNotNull { c -> boxDecl?.quoteBoxes?.get(c.pageId)?.let { b -> c.pageId to (b to com.diegonmarcos.capitalfinterm.HomeBoxes.items(b, qDecl, dashboards)) } }.toMap()
    }
    var expanded by rememberSaveable(sectionId) { mutableStateOf("") }
    fun isOpen(page: String) = page in expanded.split(',')
    val wanted = remember(boxItems, expanded) {
        boxItems.flatMap { (page, bi) -> com.diegonmarcos.capitalfinterm.HomeBoxes.shown(bi.second, boxDecl?.top ?: 5, isOpen(page)).map { it.symbol } }.distinct()
    }
    val boxQuotes = rememberBoxQuotes(wanted)
    LazyColumn(
        Modifier.fillMaxSize().testTag(HOME_GRID + sectionId),
        contentPadding = PaddingValues(start = FinDim.screenPad, end = FinDim.screenPad, top = FinDim.gap, bottom = FinDim.bottomInset),
        verticalArrangement = Arrangement.spacedBy(FinDim.gap),
    ) {
        if (cards.any { it.entry.kind == Pages.KIND_DASHBOARD }) item(key = "search") { FinSearchField(onClick = { nav.search() }) }
        // #1786 CB: the overview of the major economies (yield curves, inflation, real GDP growth, policy rate) above the sub-page cards
        if (sectionId == SECTION_CB) {
            item(key = "s:overview") { Box(Modifier.testTag(HOME_SECTION + "Overview")) { HomeSectionTitle(boxDecl?.word("overview")?.ifEmpty { null } ?: "Overview", boxDecl?.cbBoxes?.size ?: 0) } }
            item(key = "cb_overview") { CbOverview(onOpen = onOpen) }
        }
        // #1786 EQ and FI: every portfolio of the Homepage over the full period set (1D … CAGR 36m), read from the fund each one follows
        val perfDecl = perf.decl
        if (perfDecl != null && cards.any { it.entry.kind == Pages.KIND_PERF_PORTFOLIO }) {
            item(key = "perf_periods") { PerfPeriodSummary(cards.filter { it.entry.kind == Pages.KIND_PERF_PORTFOLIO }.map { it.entry.view }, perfDecl, perf) { v -> cards.firstOrNull { it.entry.view == v }?.let { onOpen(it.pageId) } } }
        }
        groups.forEachIndexed { g, (title, group) ->
            if (title.isNotEmpty()) item(key = "s:$g") { Box(Modifier.testTag(HOME_SECTION + title)) { HomeSectionTitle(title, group.size) } }
            group.chunked(2).forEachIndexed { i, pair ->
                item(key = "h:$g:$i") {
                    Row(horizontalArrangement = Arrangement.spacedBy(FinDim.gap)) {
                        pair.forEach { c ->
                            val bi = boxItems[c.pageId]
                            val toggle = { expanded = if (isOpen(c.pageId)) expanded.split(',').filter { it != c.pageId && it.isNotEmpty() }.joinToString(",") else (expanded.split(',').filter { it.isNotEmpty() } + c.pageId).joinToString(",") }
                            HomeCardTile(c, Modifier.weight(1f), perf, box = bi, boxQuotes = boxQuotes, boxAll = isOpen(c.pageId), onToggle = toggle) { onOpen(c.pageId) }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** #1786 the section whose Homepage carries the overview of the major economies. */
const val SECTION_CB = "cb"

/** The test tag prefix of a Homepage grid (+ section id) and of one card (+ sub-page id). */
const val HOME_GRID = "home_grid:"
const val HOME_CARD = "home_card:"
/** #1663 the test tag prefix of a Homepage section heading (+ its title: Performance, Data). */
const val HOME_SECTION = "home_section:"

/** #1722 a Homepage group's heading as a terminal strip: the group's name in yellow, how many pages it holds. */
@Composable
private fun HomeSectionTitle(title: String, count: Int) {
    val p = LocalFinPalette.current
    Row(Modifier.fillMaxWidth().height(FinDim.panelHead).background(p.head2).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title.uppercase(java.util.Locale.ROOT), Modifier.weight(1f), color = p.yellow, style = FinType.label, maxLines = 1)
        Text(count.toString(), color = p.text2, style = FinType.caption, maxLines = 1)
    }
}

/**
 * A Homepage card as a terminal panel (#1722): the header strip with the page's function mnemonic in amber and its name, then its icon and one-line
 * description; a performance portfolio's card lists its top constituents with their returns and "See all" instead ([PerfCardBody]).
 */
@Composable
private fun HomeCardTile(
    c: HomeCard, modifier: Modifier, perf: PerfHomeState? = null,
    box: Pair<com.diegonmarcos.capitalfinterm.QuoteBox, List<com.diegonmarcos.capitalfinterm.BoxItem>>? = null, boxQuotes: BoxQuotes? = null, boxAll: Boolean = false, onToggle: () -> Unit = {},
    onOpen: () -> Unit,
) {
    val p = LocalFinPalette.current
    val isPerf = c.entry.kind == Pages.KIND_PERF_PORTFOLIO && perf != null
    // #1786 a quote box grows with Show all; a performance card keeps its 200dp, a plain card its 100dp
    val sized = if (box != null) modifier.heightIn(min = 200.dp) else modifier.height(if (isPerf) 200.dp else 100.dp)
    Column(sized.background(p.canvas).border(1.dp, p.hairline).clickable(onClick = onOpen).padding(1.dp).testTag(HOME_CARD + c.pageId)) {
        FinPanelHead(c.entry.fn, c.title)
        if (box != null && boxQuotes != null) QuoteBoxBody(box.first, box.second, boxQuotes, boxAll, onToggle)
        else if (isPerf && perf != null) PerfCardBody(c.entry.view, perf)
        else Row(Modifier.padding(8.dp), verticalAlignment = Alignment.Top) {
            Icon(SecondRowIcons.vector(c.icon), contentDescription = null, tint = p.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(c.subtitle, Modifier.weight(1f), color = p.text2, style = FinType.caption, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The status pill of a tile: LIVE (up), PARTLY (amber), KEY (text3); 20dp. */
@Composable
private fun StatusPill(status: DashStatus?) {
    if (status == null) return
    val p = LocalFinPalette.current
    val (word, color) = when (status) {
        DashStatus.LIVE -> "LIVE" to p.up
        DashStatus.PARTLY_LIVE -> "PARTLY" to p.amber
        else -> "KEY" to p.text3
    }
    Box(Modifier.height(20.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center) { Text(word, color = color, style = FinType.label) }
}

/** A dashboard tile of the tab's list (UI spec 3): 96dp, title, one-line description, the status pill at the top right. */
@Composable
private fun DashTile(e: Entry, status: DashStatus?, modifier: Modifier, onOpen: () -> Unit) {
    val p = LocalFinPalette.current
    Column(
        modifier.height(96.dp).clip(RoundedCornerShape(FinDim.cardRadius)).background(p.surface).border(1.dp, p.hairline, RoundedCornerShape(FinDim.cardRadius))
            .clickable(onClick = onOpen).padding(12.dp).testTag(Tags.entry(e.title)),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(e.title, Modifier.weight(1f), color = p.text, style = FinType.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(6.dp))
            StatusPill(status)
        }
        Text(e.subtitle, color = p.text2, style = FinType.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A dashboard row of the two-pane list (UI spec 4.5): 56dp; selected = surfaceRaised fill and a 3dp accent bar at the left. */
@Composable
private fun DashRow(e: Entry, status: DashStatus?, selected: Boolean, onOpen: () -> Unit) {
    val p = LocalFinPalette.current
    Row(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(8.dp)).background(if (selected) p.surfaceRaised else Color.Transparent)
        .clickable(onClick = onOpen).testTag(Tags.entry(e.title)), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(if (selected) p.accent else Color.Transparent))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(e.title, color = p.text, style = FinType.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(e.subtitle, color = p.text2, style = FinType.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        StatusPill(status)
        Spacer(Modifier.width(8.dp))
    }
}

/** Config: "Colour-blind safe" (preference fin_cvd): up turns blue, down amber (UI spec 1.1). */
@Composable
private fun CvdRow() {
    val ctx = LocalContext.current
    val p = LocalFinPalette.current
    Row(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(FinDim.cardRadius)).background(p.surface).border(1.dp, p.hairline, RoundedCornerShape(FinDim.cardRadius))
        .padding(horizontal = 12.dp).testTag("fin:cvd"), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Colour-blind safe", color = p.text, style = FinType.body)
            Text("Up in blue, down in amber; the sign always shows direction", color = p.text2, style = FinType.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Switch(FinUi.cvd, onCheckedChange = { FinUi.setCvd(ctx, it) }, colors = SwitchDefaults.colors(checkedTrackColor = p.accent))
    }
}

/** One `entry`: title and one-line description, opening its resolved target; with none it is greyed and says why. */
@Composable
private fun EntryRow(e: Entry, url: String?, onOpen: (String) -> Unit) {
    if (url == null) {
        KitCard(Modifier.alpha(0.5f).testTag(Tags.entry(e.title))) {
            KitSettingsRow(title = e.title, subtitle = e.subtitle + "\n" + e.note.ifBlank { stringResource(R.string.entry_planned) })
        }
    } else {
        KitCard(Modifier.testTag(Tags.entry(e.title))) {
            KitSettingsRow(title = e.title, subtitle = e.subtitle, onClick = { onOpen(url) },
                trailing = { Text(stringResource(R.string.entry_open), color = LocalKitPalette.current.accent) })
        }
    }
}

@Composable
private fun AboutPanel() {
    KitCard {
        KitSectionHeader(stringResource(R.string.app_name), stringResource(R.string.about_body, BuildConfig.VERSION_NAME, BuildConfig.GIT_SHORT_SHA))
    }
    DataSourcesPanel()
}

internal fun openUrl(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
