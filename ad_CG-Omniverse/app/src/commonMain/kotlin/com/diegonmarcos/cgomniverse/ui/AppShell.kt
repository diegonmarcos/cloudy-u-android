package com.diegonmarcos.cgomniverse.ui

import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetString
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cgomniverse.Decl
import com.diegonmarcos.cgomniverse.GalaxyList
import com.diegonmarcos.cgomniverse.GalaxyWorld
import com.diegonmarcos.cgomniverse.Pages
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.cgomniverse.GalaxyRows
import com.diegonmarcos.cgomniverse.Launch
import com.diegonmarcos.cgomniverse.Tabs
import com.diegonmarcos.cgomniverse.World
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.themebg.themeBackground

/** Galaxy's tabs as the pages see them: the state, and what opening a world, selecting, closing and "+" do. */
class GalaxyTabs(
    val state: Tabs.State,
    val open: (World) -> Unit,
    val select: (String) -> Unit,
    val close: (String) -> Unit,
    val add: () -> Unit,
    /** #2501 the runtime galaxy list, the catalogue the tabs draw from, and the Galaxys | Favs sub-pages. */
    val list: List<GalaxyWorld> = emptyList(),
    val worlds: List<World> = emptyList(),
    /** #2510 the Galaxies | Favs rows of the card, and a tap on one of their tabs. */
    val rows: NavSection? = null,
    val pick: (String) -> Unit = {},
    val page: String = GalaxyList.GALAXYS,
    val listing: Boolean = false,
    val status: GalaxyStatus = GalaxyStatus.LOADING,
    val showPage: (String) -> Unit = {},
    val refresh: () -> Unit = {},
)

/** What the shown galaxy list is: being read, just read, the cached copy (the list did not answer), or none at all. */
enum class GalaxyStatus { LOADING, LIVE, CACHED, NONE }

/** The last galaxy list read ([GalaxyList.encode]). */
private const val LIST_KEY = "galaxy.list"

/** Galaxy's open tabs and the selected one ([Tabs.encode]); absent until the first save. */
private const val TABS_KEY = "galaxy.tabs"
/** #1711 the declared default tabs this device was already given ([Tabs.seed]); absent until the first save. */
private const val TABS_SEEDED_KEY = "galaxy.tabs.seeded"

/** The test tags the shell is driven by. */
object Tags {
    const val SHELL = "app_shell"
    const val PAGE = "app_page"
    const val AVATAR = "avatar"
    const val AVATAR_SCENE = "avatar_scene"
    const val AVATAR_RESET = "avatar_reset"
    const val STORE = "store"
    const val STORE_COUNT = "store_count"
    const val GALAXY = "galaxy"
    const val GALAXY_LIST = "galaxy_list"
    const val GALAXY_LIST_STATUS = "galaxy_list_status"
    const val GALAXY_LIST_REFRESH = "galaxy_list_refresh"
    fun galaxyRow(id: String): String = "galaxy_row:$id"
    fun galaxyOrigin(id: String): String = "galaxy_origin:$id"
    fun galaxyOffline(id: String): String = "galaxy_offline:$id"
    const val GALAXY_TABS = "galaxy_tabs"
    const val GALAXY_ADD = "galaxy_add"
    const val GALAXY_EMPTY = "galaxy_empty"
    const val WORLD = "world"
    const val MODEL = "model"
    const val MODEL_WEB = "model_web"
    const val MODEL_RELOAD = "model_reload"
    const val MODEL_PHOTO = "model_photo"
    const val WORLD_WEB = "world_web"
    const val WORLD_RELOAD = "world_reload"
    const val WORLD_DESKTOP = "world_desktop"
    const val WORLD_DIAG = "world_diag"
    const val WORLD_DIAG_SHEET = "world_diag_sheet"
    const val WORLD_DIAG_FAILED = "world_diag_failed"
    const val WORLD_STATS = "world_stats"
    const val WORLD_STATS_HUD = "world_stats_hud"
    const val WORLD_GPU = "world_gpu"
    const val WORLD_GPU_STAY = "world_gpu_stay"
    const val WORLD_VR = "world_vr"
    const val WORLD_FALLBACK = "world_fallback"
    const val WORLD_OFFLINE = "world_offline"
    const val WORLD_OFFLINE_WAYBACK = "world_offline_wayback"
    const val WORLD_RENDER_LOADING = "world_render_loading"
    const val WORLD_RENDER_NONE = "world_render_none"
    const val WORLD_RENDER_DIAG = "world_render_diag"
    const val WORLD_RENDER_GPU = "world_render_gpu"
    fun statusBadge(id: String): String = "status_badge:$id"
    fun entry(title: String): String = "entry:$title"
    fun avatarGroup(id: String): String = "avatar_group:$id"
    fun avatarOption(group: String, id: String): String = "avatar_option:$group:$id"
    fun world(id: String): String = "world:$id"
    fun modelFacts(id: String): String = "model_facts:$id"
    fun openGalaxy(id: String): String = "open_galaxy:$id"
    fun galaxyTab(id: String): String = "galaxy_tab:$id"
    fun galaxyTabClose(id: String): String = "galaxy_tab_close:$id"
}

/**
 * The shell: the shared first row (Profile at the top right opens Cloud Account, the gear opens the About section), the shared
 * bottom nav, the shared page gradient and the shared scroll collapse, all from libs (#1154, #1157). Which sections exist is
 * build.json::ui, read through [Decl.nav]; what a section's page shows is ui.stacks, drawn by [SectionPage]. Galaxy's tabs ([Tabs])
 * live here and persist on the device: a world opened from the Store or a launch extra adds (or focuses) its tab and shows Galaxy.
 */
@Composable
fun AppShell(startSection: String? = null, startWorld: String? = null, incoming: String? = null, onIncoming: () -> Unit = {}) {
    val nav = Decl.nav
    val platform = LocalAppPlatform.current
    // the same "worlds" preference file the app has always kept its tabs in
    val worldsStore = platform.kv("worlds")
    // #2501 the galaxy list: the cached copy at once, then the published one(s)
    var list by remember { mutableStateOf(GalaxyList.parse(worldsStore.getString(LIST_KEY))) }
    var status by remember { mutableStateOf(GalaxyStatus.LOADING) }
    var reads by remember { mutableStateOf(0) }
    val dataset = rememberFleetDataset(GalaxyList.DATASET)
    LaunchedEffect(reads) {
        status = GalaxyStatus.LOADING
        val indexes = GalaxyList.indexes(dataset()).ifEmpty { GalaxyList.declared(Pages.entries(Decl.stacks, Decl.SECTION_GALAXY)) }
        val read = indexes.mapNotNull { GalaxyList.address(Decl.targets, it) }.map { address ->
            val reply = platform.http.send(FleetRequest(readable(address), anonymous = true))
            if (reply.ok) GalaxyList.parse(reply.body) else emptyList()
        }
        // one list that did not answer keeps the whole cached copy: a partial read never drops worlds
        if (read.isNotEmpty() && read.all { it.isNotEmpty() }) {
            list = read.flatten().distinctBy { it.id }
            worldsStore.putString(LIST_KEY, GalaxyList.encode(list))
            status = GalaxyStatus.LIVE
        } else status = if (list.isEmpty()) GalaxyStatus.NONE else GalaxyStatus.CACHED
    }
    val catalogue = remember(list) { GalaxyList.catalogue(Decl.worlds, list) }
    val declared = nav.section(Decl.SECTION_GALAXY)
    val rows = remember(list) { declared?.let { GalaxyRows.section(it, list) } }
    // a tab's page id is its world's id: `section <world id>` opens that world, list read or not
    val tabIds = declared?.pages.orEmpty().map { it.id }.toSet()
    val start = remember {
        val sections = nav.sections.map { it.id }.toSet()
        Launch.resolve(startSection, startWorld ?: startSection?.takeIf { it !in sections && it in tabIds }, sections, catalogue.map { it.id }.toSet() + tabIds,
            nav.default()?.id ?: Decl.SECTION_ABOUT, declared?.groups.orEmpty().associate { it.id to Decl.SECTION_GALAXY })
    }
    var section by rememberSaveable { mutableStateOf(start.section) }
    var page by rememberSaveable { mutableStateOf(start.page ?: GalaxyList.GALAXYS) }
    var listing by rememberSaveable { mutableStateOf(start.page != null) }
    val sec = nav.section(section)
    var tabs by remember {
        // #1711 the first launch opens the declared default tabs; a device that already has tabs is given the declared ones it never had, once
        val restored = Tabs.restore(worldsStore.getString(TABS_KEY), worldsStore.getString(TABS_SEEDED_KEY), Decl.galaxyTabs, catalogue)
        worldsStore.putString(TABS_SEEDED_KEY, restored.seeded)
        val saved = restored.state
        mutableStateOf(start.worldId?.let { Tabs.open(saved, it) } ?: saved)
    }
    LaunchedEffect(tabs) { worldsStore.putString(TABS_KEY, Tabs.encode(tabs)) }
    val galaxy = GalaxyTabs(
        state = tabs,
        open = { w -> tabs = Tabs.open(tabs, w.id); section = Decl.SECTION_GALAXY; listing = false },
        select = { id -> tabs = Tabs.open(tabs, id); listing = false },
        close = { id -> tabs = Tabs.close(tabs, id) },
        add = { section = Decl.SECTION_STORE },
        list = list, worlds = catalogue, rows = rows, page = page,
        // a tab opens its world under the card; one the list has not brought yet shows its row's overview
        pick = { id ->
            if (catalogue.any { it.id == id }) { tabs = Tabs.open(tabs, id); listing = false }
            else rows?.groups?.firstOrNull { g -> g.pages.any { it.id == id } }?.let { page = it.id; listing = true }
        }, listing = listing, status = status,
        showPage = { id -> page = id; listing = true },
        refresh = { reads++ },
    )
    LaunchedEffect(incoming) {
        val w = incoming?.let { id -> catalogue.firstOrNull { it.id == id } } ?: return@LaunchedEffect
        galaxy.open(w); onIncoming()
    }
    // #1697 the gear opens the fleet Configs strip: {own pages} | Agents, Perms, Logcat, X-Ray App, About (FleetConfigsScreen draws the tail
    // through FleetConfigsExtensions.stripOrder). The app's former Configs target stays one tap away: General > App.
    var fleetConfigsOpen by rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.remember {
        com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.register(com.diegonmarcos.superapp.fleetconfigs.FleetConfigsTab("app_page", "App", "info") { _ -> SectionPage(Decl.SECTION_ABOUT, galaxy) })
    }
    if (fleetConfigsOpen) com.diegonmarcos.superapp.fleetconfigs.FleetConfigsScreen(com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage.General, dark = true, onDismiss = { fleetConfigsOpen = false }, onAppConfigs = { section = Decl.SECTION_ABOUT })
    Box(Modifier.fillMaxSize().themeBackground(dark = true).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))) {
        NavBarTopFirstRowScaffold(
            title = sec?.label ?: fleetString("app_name"),
            hierarchy = sec?.let { titleHierarchy(it, null) }.orEmpty(),
            // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
            sections = nav.sections,
            onNavigate = { e -> section = e.sectionId },
            onAccount = rememberAccountLauncher(),
            onConfigs = { fleetConfigsOpen = true },
            dark = true,
        ) {
            NavBarBottomHost(
                entries = nav.islandEntries(),
                selectedId = section,
                onSelect = { section = it.id },
                modifier = Modifier.testTag(Tags.SHELL),
            ) {
                SectionPage(section, galaxy)
            }
        }
    }
}
