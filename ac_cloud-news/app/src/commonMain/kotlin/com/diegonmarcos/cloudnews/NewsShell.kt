package com.diegonmarcos.cloudnews

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** build.json::ui: the bottom nav (News, Media, Topics, Events, Research, Digest, Saved), Configs off the bar, and each section's pages. */
val NAV: NavDecl by lazy { NavDecl.parse(AppConfig.UI_SECTIONS, AppConfig.UI_BOTTOM_NAV, AppConfig.UI_DEFAULT_SECTION) }

private const val CONFIGS = "configs"
private const val NEWS = "feed"

/** Declared pages a later phase of the redesign fills. */
private val PLACEHOLDERS = mapOf(
    "topics" to "Topic chips, News, Events and Insights arrive here in phase 2.",
    "research" to "Equity research reports, coverage and earnings arrive here in phase 3.",
    "digest" to "Daily editions of the followed channels arrive here in phase 2.",
)

private fun pagesOf(section: String) = NAV.section(section)?.pages.orEmpty()

/** Where the shell is, and what the tabs keep across visits. [start] is a section, a News sub-page or a Configs page of build.json::ui. */
class ShellState(start: String?) {
    var section by mutableStateOf(
        NAV.sections.firstOrNull { it.id == start }?.id
            ?: NEWS.takeIf { pagesOf(NEWS).any { p -> p.id == start } }
            ?: CONFIGS.takeIf { pagesOf(CONFIGS).any { p -> p.id == start } }
            ?: NAV.default()?.id ?: NEWS,
    )
    var newsPage by mutableStateOf(pagesOf(NEWS).firstOrNull { it.id == start }?.id ?: PAPERS)
    var configsPage by mutableStateOf(pagesOf(CONFIGS).firstOrNull { it.id == start }?.id ?: "media")
    val media = MediaState()
    val events = EventsState()
    val feed = FeedState()

    fun go(id: String) { section = id }
}

private data class PageLook(val dark: Boolean, val images: Boolean, val youtube: Boolean)

/**
 * The one shell of the phone and the page: the shared first row and bottom nav around the tabs. [host] is the real one (Media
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
    var demoMode by remember { mutableStateOf("auto") }
    var tracked by remember { mutableStateOf("") }
    var topicsVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(section, demo.generation) { demoMode = demo.stored(FeedKeys.DEMO) ?: "auto" }
    // #1470 Configs: Media | Events | News | Apify are the app's own groups, General | Perms | About the fleet's shared pages.
    val pickConfigs: (String) -> Unit = { shell.configsPage = it }
    val current = NAV.section(section)
    NavBarTopFirstRowScaffold(
        title = current?.label ?: AppConfig.DISPLAY_NAME,
        // The title island lists the sections, so a pick switches the tab; News and Configs list their pages under themselves.
        // #1483 under the open Configs its pages (the app's own groups + the fleet tail), so the dropdown lists each and a pick lands on it
        hierarchy = (NAV.bottomSections() + listOfNotNull(NAV.section(CONFIGS).takeIf { section == CONFIGS })).flatMap { s ->
            if (s.id == section && s.id == CONFIGS)
                titleHierarchy(s.copy(pages = FleetConfigsExtensions.withTail(s.pages)), configsPage)
            else if (s.id == section && s.id == NEWS) titleHierarchy(s, shell.newsPage)
            else listOf(HierarchyEntry(s.id, s.label, 0, s.id, selected = s.id == section))
        },
        // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
        sections = NAV.sections,
        onNavigate = { e ->
            if (e.depth > 0 && e.sectionId == CONFIGS) pickConfigs(e.id)
            else {
                if (e.depth > 0 && e.sectionId == NEWS) shell.newsPage = e.id
                shell.go(e.sectionId)
            }
        },
        onAccount = rememberAccountLauncher(),
        onConfigs = { shell.go(CONFIGS) },
        onAi = onAi,
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        TopBarDrawer { close ->
            NAV.sections.forEach { sec ->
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
                if (!configsOpen) {
                    HeaderRow(NewsColors(pageLook?.dark ?: true), demoMode, tracked, onDemo = {
                        val modes = ConfigText.DEMO_MODES.map { it.first }
                        val next = modes[(modes.indexOf(demoMode) + 1) % modes.size]
                        demoMode = next
                        scope.launch { demo.setMode(next) }
                    }) { query ->
                        scope.launch {
                            val why = runCatching { refusal(demo.call("addTopic", query, query)) }.getOrElse { it.message.orEmpty() }
                            tracked = if (why == null) GdeltText.TRACKED + query else ConfigText.ADD_FAILED + ": " + why
                            if (why == null) topicsVersion++
                        }
                    }
                }
                if (section == NEWS) {
                    NavBarTopSecondRow(pages = pagesOf(NEWS), selectedId = shell.newsPage, onSelect = { shell.newsPage = it.id }, dark = pageLook?.dark ?: true, underTopChrome = false)
                }
                if (configsOpen) {
                    NavBarTopSecondRow(
                        // #1630 {own tabs} | Agents, Perms, Logcat, X-Ray App, About
                        pages = FleetConfigsExtensions.withTail(current?.pages.orEmpty()), selectedId = configsPage,
                        onSelect = { pickConfigs(it.id) }, dark = true, underTopChrome = false,
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth().then(if (pageLook?.dark != false) Modifier.background(ThemeBackground.brush(true)) else Modifier)) {
                    underlay()
                    val look = pageLook
                    // every tab but Media reads through [DemoHost]; Media always reads YouTube itself
                    if (look != null && section != "media") Column(Modifier.fillMaxSize()) {
                        if (demo.on) DemoBanner(dark = look.dark) { scope.launch { demo.setMode("off") } }
                        when (section) {
                            "feed" -> key(demo.generation, topicsVersion) {
                                FeedScreen(
                                    demo, shell.feed, dark = look.dark, images = look.images, Modifier.testTag("news:feed"),
                                    page = shell.newsPage, onPage = { shell.newsPage = it },
                                )
                            }
                            "topics", "research", "digest" -> Placeholder(current?.label.orEmpty(), PLACEHOLDERS.getValue(section), NewsColors(look.dark))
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

/** The demo-mode pill (the Configs > News > Demo data setting) and the search box whose Track adds a GDELT topic (the same store). */
@Composable
private fun HeaderRow(colors: NewsColors, mode: String, message: String, onDemo: () -> Unit, onTrack: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FeedPill(GdeltText.DEMO_PILL + ConfigText.DEMO_MODES.firstOrNull { it.first == mode }?.second.orEmpty(), false, false, colors, onDemo)
            Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).border(1.dp, colors.border, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 7.dp)) {
                if (query.isEmpty()) Text(GdeltText.SEARCH_HINT, color = colors.textMuted, fontSize = 13.sp, maxLines = 1)
                BasicTextField(
                    query, { query = it }, Modifier.fillMaxWidth().semantics { contentDescription = GdeltText.SEARCH_HINT },
                    textStyle = TextStyle(color = colors.text, fontSize = 13.sp), singleLine = true, cursorBrush = SolidColor(colors.text),
                )
            }
            FeedPill(GdeltText.TRACK, true, true, colors) {
                val q = query.trim()
                if (q.isNotEmpty()) {
                    onTrack(q)
                    query = ""
                }
            }
        }
        if (message.isNotEmpty()) Text(message, color = colors.textMuted, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun Placeholder(title: String, words: String, colors: NewsColors) {
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text(title, color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
        Quiet(words, colors)
    }
}
