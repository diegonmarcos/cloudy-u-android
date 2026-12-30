package com.diegonmarcos.cloudagenda.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.diegonmarcos.cloudagenda.data.AgentConfig
import com.diegonmarcos.cloudagenda.data.Backlog
import com.diegonmarcos.cloudagenda.data.BacklogSnapshot
import com.diegonmarcos.cloudagenda.data.BacklogSource
import com.diegonmarcos.cloudagenda.data.Attachment
import com.diegonmarcos.cloudagenda.data.MockTask
import com.diegonmarcos.cloudagenda.data.MockTasks
import com.diegonmarcos.cloudagenda.data.NotesModel
import com.diegonmarcos.cloudagenda.data.ProjectScopes
import com.diegonmarcos.cloudagenda.data.Structure
import com.diegonmarcos.cloudagenda.data.TripRoadmap
import com.diegonmarcos.cloudagenda.data.ThemeMode
import com.diegonmarcos.cloudagenda.time.LocalDate
import com.diegonmarcos.superapp.ai.AiAgent
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.superapp.ai.AiModel
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.cloudagenda.R
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.bottomnav.TopBarDecl
import com.diegonmarcos.superapp.bottomnav.TopBarDrawer
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the shell needs from the app around it. MainActivity supplies the real one; the layout-tree tests a fake. */
interface TasksEnv {
    val controller: TasksController
    val themeMode: ThemeMode
    fun saveThemeMode(mode: ThemeMode)
    val host: TasksHost
    /** A link a system picker returned while the editor was open; the page takes it into the draft once. */
    val pickedLink: Attachment?
    fun consumePicked()
    /** The mock fixture (assets/mock-tasks.json, FAKE) behind the collection pages and the Calendar, Gantt, Kanban and Mindmap views. */
    val mock: List<MockTask>
    /** #1757 Home's project selector: which projects feed Inbox, Backlog, Tasks and Library (committed prefs), and the per-project calendar config. */
    val projectScope: ProjectScope
    /** Cloud Me's own structure for the Inboxes, Backlogs, Library and Projects tabs (data/Structure.kt); the mock items hang under its nodes. */
    val structure: Structure
    /** #2475 fetch the vault folders again. */
    fun refreshStructure() {}
    /** Inboxes > Notes: the card notes (data/Notes.kt), persisted in the prefs file declared by data/notes/notes.json. */
    val notes: NotesModel
    /** #1974 Backlog tickets, RoadMap and Assets: the clone of cloud-me-pvt-tasks (data/BacklogData.kt). */
    val backlog: BacklogSource get() = BacklogSource.EMPTY
    /** #1975 Files > RoadMap's trip section (assets/trip-roadmap.json). */
    val trip: TripRoadmap get() = TripRoadmap.EMPTY
    val chat: AiChatState
    val agents: List<AiAgent>
    fun loadModels(): List<AiModel>
    val secret: String
    val secretAvailable: Boolean
    /** Stores the declaration and its secret, and (re)schedules the worker. */
    fun saveAgent(config: AgentConfig, secret: String)
    /** One pass of the agent, blocking; the result is in the declaration's status afterwards. */
    fun runAgent()
}

private val PageMapSaver = listSaver<androidx.compose.runtime.snapshots.SnapshotStateMap<String, String>, String>(
    save = { m -> m.entries.flatMap { listOf(it.key, it.value) } },
    restore = { l -> mutableStateMapOf<String, String>().also { m -> l.chunked(2).forEach { m[it[0]] = it[1] } } },
)

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** The app: theme, then the shell. */
@Composable
fun TasksApp(env: TasksEnv, nav: NavDecl = Declarations.nav) {
    var mode by remember { mutableStateOf(env.themeMode) }
    TasksTheme(mode) {
        val dark = LocalDarkTheme.current
        val view = LocalView.current
        // #1986 a dark Clock page (every one but the World clock) keeps the system bars' icons light like the rest of its chrome
        val clockShown by com.diegonmarcos.clocktools.ClockLink.shown.collectAsState()
        val barsDark = dark || com.diegonmarcos.clocktools.ClockLook.darkChrome(clockShown)
        SideEffect {
            view.context.activity()?.window?.let { WindowCompat.getInsetsController(it, view).apply {
                isAppearanceLightStatusBars = !barsDark
                isAppearanceLightNavigationBars = !barsDark
            } }
        }
        TasksShell(env, nav, mode, onThemeMode = { mode = it; env.saveThemeMode(it) })
    }
}

/**
 * The shell: the fleet's top bar (libs:bottomnav AppTopBar: hamburger and page-managed drawer, title, AI panel,
 * Settings dropdown), the page, and the fleet's bottom island. Navigation is the declaration (build.json::ui) read
 * through NavDecl: the island is ui.bottom_nav, a section's pages are its tab strip (PageTabs). Settings is a
 * declared section that is not on the island: the top bar's Settings > Configs opens it, Back (or any island item) leaves.
 */
@Composable
fun TasksShell(env: TasksEnv, nav: NavDecl, themeMode: ThemeMode, onThemeMode: (ThemeMode) -> Unit, topBar: TopBarDecl? = Declarations.topBar) {
    val dark = LocalDarkTheme.current

    var section by rememberSaveable { mutableStateOf(nav.default()?.id ?: Ids.TASKS) }
    var returnTo by rememberSaveable { mutableStateOf(nav.default()?.id ?: Ids.TASKS) }
    val pageOf = rememberSaveable(saver = PageMapSaver) { mutableStateMapOf<String, String>() }

    val current = nav.section(section)
    // #1630 Settings (the app's Configs) ends with the fleet-default tail: {own tabs} | Agents, Perms, Logcat, X-Ray App, About.
    val pages = current?.pages.orEmpty().let { if (section == Ids.SETTINGS) FleetConfigsExtensions.withTail(it) else it }
    val tailTab = section == Ids.SETTINGS && FleetConfigsExtensions.isOptInTail(pageOf[section])
    val page = if (tailTab) pageOf[section].orEmpty() else current?.page(pageOf[section])?.id.orEmpty()
    val onIsland = section in nav.bottomNav
    val today = remember { LocalDate.now() }
    // #1757 the Home selector: the fixture rows (and, for the Calendar, the database's tasks) of the selected projects only.
    val sel = env.projectScope.selection
    val scoped = ProjectScopes.filter(env.mock, sel)
    // #1974 the Product Backlog (tickets, RoadMap, Assets) read off the main thread; its scope names join the selector's chips.
    var backlog by remember { mutableStateOf(BacklogSnapshot(reason = "Reading the backlog...")) }
    LaunchedEffect(env) { backlog = withContext(Dispatchers.IO) { runCatching { env.backlog.load() }.getOrElse { BacklogSnapshot(reason = "The backlog could not be read: " + it.message) } } }
    LaunchedEffect(env) { env.refreshStructure() } // #2475 the vault folders from cloud-me-api
    val ctxTrip = LocalContext.current
    val backlogNames = remember(backlog) { Backlog.projectNames(backlog.tickets) }
    val known = ProjectScopes.names(env.mock, env.controller.snapshot, backlogNames)

    fun go(id: String, pg: String? = null) {
        val (sec, p) = Ids.resolve(id, pg)   // #1964 an old route (Library, Tasks > Clock) lands on its new home
        section = sec; if (p != null) pageOf[sec] = p
    }
    BackHandler(enabled = section == Ids.SETTINGS) { go(returnTo) }
    // #1987 a link to a Clock page opens the Clock (FullClock then turns to the page and clears the link)
    val clockLink by com.diegonmarcos.clocktools.ClockLink.pending.collectAsState()
    // #2054 the Clock's pages are this section's top bar: the link names one (an old id through ClockSubpages.resolve) and is answered here
    LaunchedEffect(clockLink) {
        val link = clockLink ?: return@LaunchedEffect
        go(Ids.CLOCK, com.diegonmarcos.clocktools.ClockSubpages.resolve(link))
        com.diegonmarcos.clocktools.ClockLink.pending.value = null
    }

    val page0: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize()) {
            if (pages.size > 1) {
                // #2054 the Clock's subpages too (World clock, Alarms, ...): over a dark Clock page the strip takes the dark palette
                val clockStripDark = section == Ids.CLOCK && com.diegonmarcos.clocktools.ClockLook.darkChrome(com.diegonmarcos.clocktools.ClockSubpages.resolve(page))
                NavBarTopSecondRow(
                    pages = pages, selectedId = page, onSelect = { pageOf[section] = it.id },
                    underTopChrome = false,
                    // The Clock section is declared `theme` (build.json): a dark Clock page asks the declaration for its dark
                    // surface (nav-shape N9: the surface comes from the declaration, never named in code).
                    surface = nav.stripSurface(section, clockStripDark || dark, page),
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (section) {
                    // The collection sections list their rows in the Cloud Me Tasks layout (one page each).
                    // Inboxes is Notes | Synced: the card notes, then the synced inbox sources (what Inboxes showed before).
                    // #1757 Inbox, Backlog, Tasks and Library read the Home selector: only the rows of the selected projects are listed.
                    Ids.INBOXES -> when (page) {
                        Ids.PAGE_NOTES -> NotesPage(env.notes)
                        Ids.PAGE_SYNCED -> Column(Modifier.fillMaxSize()) { ScopeLine(sel); CollectionPage(Ids.INBOXES, env.structure, scoped, today, Modifier.weight(1f)) }
                    }
                    // #1974 Files (the old Backlog slot): RoadMap | Assets. Both read the Home selection, like the Backlog did.
                    Ids.FILES -> Column(Modifier.fillMaxSize()) {
                        SectionPagesDrawer(pages, page) { pageOf[section] = it.id }
                        ScopeLine(sel)
                        when (page) {
                            Ids.PAGE_ROADMAP -> RoadMapPage(backlog, sel, env.trip, onTarget = { t -> openTripTarget(ctxTrip, t, env.trip, ::go) }, modifier = Modifier.weight(1f))
                            Ids.PAGE_ASSETS -> AssetsPage(backlog, env.structure, scoped, today, Modifier.weight(1f))
                        }
                    }
                    // #1964 the Clock: libs:clock-tools' FullClock, its subpages ClockSubpages.IDS (Cloud Calc's Tools > Clock), shared BY REFERENCE.
                    // #2054 its subpages are the top subpage bar above (build.json clock pages = ClockSubpages.BAR); FullClock draws the page picked, no island.
                    Ids.CLOCK -> com.diegonmarcos.clocktools.ui.FullClock(Modifier.testTag("tasks:" + Ids.PAGE_CLOCK), page = when (page) {
                        Ids.PAGE_CLOCK_WORLD, Ids.PAGE_CLOCK_ALARMS, Ids.PAGE_CLOCK_STOPWATCH, Ids.PAGE_CLOCK_TIMERS,
                        Ids.PAGE_CLOCK_INTERVAL, Ids.PAGE_CLOCK_BEDTIME, Ids.PAGE_CLOCK_POMODORO -> page
                        else -> Ids.PAGE_CLOCK_WORLD
                    })
                    // #1757 Home: Overview (the selector and the status cards).
                    Ids.HOME -> when (page) {
                        Ids.PAGE_OVERVIEW -> HomePage(
                            env.mock + MockTasks.fromSnapshot(env.controller.snapshot, today, includeUndated = true), env.controller.snapshot, env.projectScope, today,
                            backlog = backlog.tickets, onDeleteProject = env.controller::deleteProject,
                        )
                        // #1974 Projects and Library are no longer Home pages (owner-named removals); Library's content is Files > Assets > Library.
                    }
                    Ids.TASKS -> {
                        // #1974 Backlog is Tasks' first page: the tickets of the Home selection (and the Cloud Me structure it showed before).
                        if (page == Ids.PAGE_BACKLOG) Column(Modifier.fillMaxSize()) { SectionPagesDrawer(pages, page) { pageOf[section] = it.id }; ScopeLine(sel); BacklogPage(backlog, sel, env.structure, scoped, today, Modifier.weight(1f)) }
                        else if (page == Ids.PAGE_LIST) TasksScreen(env.controller, env.host, env.pickedLink, onPickedConsumed = env::consumePicked, selection = sel)
                        else {
                            SectionPagesDrawer(pages, page) { pageOf[section] = it.id }
                            val dated = ProjectScopes.filter(env.mock + MockTasks.fromSnapshot(env.controller.snapshot, today), sel)
                            Column(Modifier.fillMaxSize()) {
                                ScopeLine(sel)
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    when (page) {
                                        Ids.PAGE_CALENDAR -> CalendarView(dated, today, projects = env.projectScope, known = known)
                                        Ids.PAGE_GANTT -> GanttView(ProjectScopes.filter(env.mock, sel), today)
                                        Ids.PAGE_KANBAN -> KanbanView(ProjectScopes.filter(env.mock, sel), today)
                                        Ids.PAGE_MINDMAP -> MindmapView(ProjectScopes.filter(env.mock, sel))
                                    }
                                }
                            }
                        }
                    }
                    Ids.SETTINGS -> {
                        SectionPagesDrawer(pages, page) { pageOf[section] = it.id }
                        SettingsContent(env, page, themeMode, onThemeMode) { pageOf[Ids.SETTINGS] = Ids.PAGE_APPEARANCE }
                    }
                }
            }
        }
    }
    val content: @Composable () -> Unit = { CompositionLocalProvider(LocalVaultRetry provides { env.refreshStructure() }) { page0() } }

    // #1766 events handed over by another app: the New event sheet, then the saved events on the Calendar.
    ImportSheet(env.controller)
    NewTaskSheet(env.controller) // #2064 Add to a Task from Cloud Mail
    val importNote = env.controller.lastImport
    val ctx = LocalContext.current
    LaunchedEffect(importNote) {
        if (importNote != null) {
            section = Ids.TASKS; pageOf[Ids.TASKS] = Ids.PAGE_CALENDAR
            android.widget.Toast.makeText(ctx, importNote, android.widget.Toast.LENGTH_LONG).show()
            env.controller.clearImportNote()
        }
    }

    // #1986 on a dark Clock page (every one but the World clock) the app's own top bar and bottom nav take the dark palette over
    // the Clock's black (ClockLook.BACKGROUND, painted under the status band, the bars and the nav's slot); every item stays.
    val clockShown by com.diegonmarcos.clocktools.ClockLink.shown.collectAsState()
    val clockDark = section == Ids.CLOCK && com.diegonmarcos.clocktools.ClockLook.darkChrome(clockShown)
    val chromeDark = dark || clockDark
    NavBarBottomHost(
        entries = nav.islandEntries(),
        selectedId = if (onIsland) section else null,
        onSelect = { entry -> go(entry.id) },
        dark = chromeDark,
    ) {
        Box(Modifier.fillMaxSize().then(if (clockDark) Modifier.drawBehind {
            // beyond these bounds on purpose: up under the status band, down under the bottom nav's slot (drawn later, on top)
            drawRect(androidx.compose.ui.graphics.Color(com.diegonmarcos.clocktools.ClockLook.BACKGROUND), androidx.compose.ui.geometry.Offset(0f, -size.height),
                androidx.compose.ui.geometry.Size(size.width, size.height * 3))
        } else Modifier).statusBarsPadding()) {
            // #1157 the first row is libs:ui-nav-bars's (Profile top-right launches Cloud Account, the title island lists the section and its pages).
            if (topBar == null) content() else NavBarTopFirstRowScaffold(
                title = stringResource(R.string.app_name),
                hierarchy = current?.let { titleHierarchy(it, page) }.orEmpty(),
                // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
                sections = nav.sections,
                onNavigate = { e -> go(e.sectionId, if (e.depth > 0) e.id else null) },
                onAccount = rememberAccountLauncher(),
                onConfigs = { if (section != Ids.SETTINGS) returnTo = section; go(Ids.SETTINGS) },
                aiPanel = { AiPanel(env.chat) },
                content = content,
            )
        }
    }
}

/** The drawer of a section with no content of its own: its pages, so the hamburger always has somewhere to go. */
@Composable
private fun SectionPagesDrawer(pages: List<NavPage>, selected: String, onSelect: (NavPage) -> Unit) {
    TopBarDrawer { close ->
        val p = LocalKitPalette.current
        Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 24.dp)) {
            for (pg in pages) {
                Text(
                    pg.label, color = if (pg.id == selected) p.accent else p.textPrimary, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onSelect(pg); close() }.padding(horizontal = 20.dp, vertical = 14.dp)
                        .testTag("drawer_page_" + pg.id),
                )
            }
        }
    }
}

@Composable
private fun SettingsContent(env: TasksEnv, page: String, themeMode: ThemeMode, onThemeMode: (ThemeMode) -> Unit, onAppConfigs: () -> Unit) {
    val controller = env.controller
    val dark = LocalDarkTheme.current
    when (page) {
        // #1443 the fleet's shared Configs pages (libs:ui-nav-bars) come after the own pages (#1852): General | Perms | About.
        Ids.PAGE_GENERAL, Ids.PAGE_PERMS, Ids.PAGE_ABOUT, "privacy", "update", "health", "storage", "backup", "export", "agents", "cache", "logcat", "xray", "remote", "notifications" -> Box(Modifier.fillMaxSize().background(ThemeBackground.colors(dark).top).testTag("tasks:configs:page:" + page)) {
            FleetConfigsPageBody(page, dark, onAppConfigs)
        }
        Ids.PAGE_APPEARANCE -> AppearancePage(themeMode, onThemeMode)
        Ids.PAGE_AGENT -> AgentPageHost(env)
        Ids.PAGE_INBOX -> {
            val target = controller.agent.targetListId.takeIf { controller.snapshot.list(it) != null } ?: controller.selectedListId
            InboxPage(
                controller.proposals,
                onApprove = { controller.decide(it.id, true, target.ifBlank { controller.snapshot.lists.firstOrNull()?.id }) },
                onReject = { controller.decide(it.id, false, null) },
            )
        }
        Ids.PAGE_FEEDS -> LegacyWeb(tab = "configs", Modifier.fillMaxSize())
    }
}

@Composable
private fun AgentPageHost(env: TasksEnv) {
    val controller = env.controller
    var models by remember { mutableStateOf(emptyList<AiModel>()) }
    var mailReason by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            models = runCatching { env.loadModels() }.getOrDefault(emptyList())
            mailReason = runCatching { env.host.mail.unavailableReason() }.getOrElse { it.message }
        }
    }
    AgentPage(
        config = controller.agent, snapshot = controller.snapshot, agents = env.agents, models = models, mailReason = mailReason,
        secret = env.secret, secretAvailable = env.secretAvailable, running = running,
        onSave = { cfg, secret -> env.saveAgent(cfg, secret) },
        onRunNow = {
            scope.launch {
                running = true
                withContext(Dispatchers.IO) { runCatching { env.runAgent() } }
                running = false
                controller.refreshAgent()
            }
        },
    )
}
