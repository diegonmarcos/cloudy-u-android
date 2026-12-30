package com.diegonmarcos.cloudnews

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.TopBarDrawer
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody
import com.diegonmarcos.superapp.fleetconfigs.isFleetConfigsPage
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.HierarchyEntry
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.themebg.ThemeBackground
import kotlinx.coroutines.launch

/** build.json::ui: the bottom nav (Media, Events, News, Saved, Configs) and its sections. */
val NAV: NavDecl by lazy { NavDecl.parse(AppConfig.UI_SECTIONS, AppConfig.UI_BOTTOM_NAV, AppConfig.UI_DEFAULT_SECTION) }

private const val CONFIGS = "configs"

/** Where the shell is, and what the tabs keep across visits. [start] is a section or a Configs page of build.json::ui. */
class ShellState(start: String?) {
    var section by mutableStateOf(
        NAV.sections.firstOrNull { it.id == start }?.id
            ?: CONFIGS.takeIf { NAV.section(CONFIGS)?.pages.orEmpty().any { p -> p.id == start } }
            ?: NAV.default()?.id ?: "feed",
    )
    var configsPage by mutableStateOf(NAV.section(CONFIGS)?.pages.orEmpty().firstOrNull { it.id == start }?.id ?: "media")
    val media = MediaState()
    val events = EventsState()
    val feed = FeedState()

    fun go(id: String) { section = id }
}

private data class PageLook(val dark: Boolean, val images: Boolean, val youtube: Boolean)

/**
 * The one shell of the phone and the page: the shared first row and bottom nav around the five tabs. [host] is the real one (Media
 * always reads YouTube itself), [demo] the one every other tab reads through; [underlay] is what the platform keeps under the tabs.
 */
@Composable
fun NewsShell(shell: ShellState, host: AppHost, demo: DemoHost, onAi: (() -> Unit)? = null, underlay: @Composable () -> Unit = {}) {
    val section = shell.section
    val configsPage = shell.configsPage
    val media = shell.media
    val scope = rememberCoroutineScope()
    // theme, pictures and the sources on offer, re-read on every tab and after Configs changes one
    var pageLook by remember { mutableStateOf<PageLook?>(null) }
    var lookVersion by remember { mutableIntStateOf(0) }
    val systemDark = isSystemInDarkTheme()
    LaunchedEffect(section) {
        // what the engine holds may have changed since the last tab
        demo.forget()
        if (media.playing.isNotEmpty()) host.playerMode(section != "media", media.slot)
    }
    LaunchedEffect(section, lookVersion, systemDark) {
        val prefs = demo.stored(EventsKeys.SOURCES)
        pageLook = PageLook(
            dark = PageStorage.dark(demo.stored(PageStorage.THEME), systemDark),
            images = PageStorage.images(demo.stored(PageStorage.IMAGES)),
            youtube = sourceOffered(parseSourceDecls(demo.sourceDecl()), prefs, "media", "youtube"),
        )
    }
    // #1470 Configs: Media | Events | News | Apify are the app's own groups, General | Perms | About the fleet's shared pages.
    val pickConfigs: (String) -> Unit = { shell.configsPage = it }
    val current = NAV.section(section)
    NavBarTopFirstRowScaffold(
        title = current?.label ?: AppConfig.DISPLAY_NAME,
        // The title island lists the five sections (each a single page), so a pick switches the tab.
        // #1483 under the open Configs its pages (the app's own groups + the fleet tail), so the dropdown lists each and a pick lands on it
        hierarchy = NAV.bottomSections().flatMap { s ->
            if (s.id == section && s.id == CONFIGS)
                titleHierarchy(s.copy(pages = FleetConfigsExtensions.withTail(s.pages)), configsPage)
            else listOf(HierarchyEntry(s.id, s.label, 0, s.id, selected = s.id == section))
        },
        // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
        sections = NAV.sections,
        onNavigate = { e -> if (e.depth > 0 && e.sectionId == CONFIGS) pickConfigs(e.id) else shell.go(e.sectionId) },
        onAccount = rememberAccountLauncher(),
        onConfigs = { shell.go(CONFIGS) },
        onAi = onAi,
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        TopBarDrawer { close ->
            NAV.bottomSections().forEach { sec ->
                Text(
                    sec.label,
                    Modifier.fillMaxWidth().clickable { shell.go(sec.id); close() }.padding(horizontal = 20.dp, vertical = 14.dp),
                )
            }
        }
        NavBarBottomHost(
            entries = NAV.islandEntries(),
            selectedId = section,
            onSelect = { shell.go(it.id) },
        ) {
            val configsOpen = section == CONFIGS
            Column(Modifier.fillMaxSize()) {
                if (configsOpen) {
                    NavBarTopSecondRow(
                        // #1630 {own tabs} | Agents, Perms, Logcat, X-Ray App, About
                        pages = FleetConfigsExtensions.withTail(current?.pages.orEmpty()), selectedId = configsPage,
                        onSelect = { pickConfigs(it.id) }, dark = true, underTopChrome = false,
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    underlay()
                    val look = pageLook
                    // every tab but Media reads through [DemoHost]; Media always reads YouTube itself
                    if (look != null && section != "media") Column(Modifier.fillMaxSize()) {
                        if (demo.on) DemoBanner(dark = look.dark) { scope.launch { demo.setMode("off") } }
                        when (section) {
                            "feed" -> key(demo.generation) { FeedScreen(demo, shell.feed, dark = look.dark, images = look.images, Modifier.testTag("news:feed")) }
                            "saved" -> key(demo.generation) { SavedScreen(demo, dark = look.dark, images = look.images, Modifier.testTag("news:saved")) }
                            "events" -> key(demo.generation) { EventsScreen(demo, shell.events, dark = look.dark, images = look.images, Modifier.testTag("news:events")) }
                            else -> ConfigsScreen(demo, configsPage, dark = look.dark, onLook = { lookVersion++ }, Modifier.testTag("news:configs"))
                        }
                    }
                    if (section == "media" && look != null) MediaScreen(host, media, dark = look.dark, images = look.images, offered = look.youtube, Modifier.testTag("news:media"))
                    if (configsOpen && isFleetConfigsPage(configsPage)) {
                        Box(Modifier.fillMaxSize().background(ThemeBackground.colors(true).top).testTag("news:configs:page:$configsPage")) {
                            FleetConfigsPageBody(configsPage, onAppConfigs = { pickConfigs("news") })
                        }
                    }
                }
            }
        }
    }
}
