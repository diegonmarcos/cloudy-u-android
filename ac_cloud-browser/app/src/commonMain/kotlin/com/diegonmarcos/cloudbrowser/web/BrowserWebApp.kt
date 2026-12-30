package com.diegonmarcos.cloudbrowser.web

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudbrowser.shell.BrowserFrame
import com.diegonmarcos.cloudbrowser.shell.BrowserShell
import com.diegonmarcos.cloudbrowser.sites.WebySeed
import com.diegonmarcos.cloudbrowser.sites.obj
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.TopBarDrawerWithActions
import com.diegonmarcos.superapp.bottomnav.UrlUriDecl
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody
import com.diegonmarcos.superapp.fleetconfigs.isFleetConfigsPage
import com.diegonmarcos.superapp.navbarbottom.NavBarBottom
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.serialization.json.Json

private const val ADDRESS = "address"

/**
 * The browser outside the phone: the APK's first row, tabs and island (shell/BrowserShell over the shared nav libs), its sections and island (build.json::ui), its tabs,
 * bookmarks, history and search, and each site in a frame. [route] is `section` or `section/page`; [onRoute] writes it back.
 */
@Composable
fun BrowserWebApp(platform: AppPlatform, appName: String, palette: KitPalette, route: String, onRoute: (String) -> Unit) {
    val docs = platform.docs
    val decl = remember { NavDecl.parse(docs.require("ui.sections"), docs.require("ui.bottom_nav"), docs.require("ui.default_section")) }
    val state = remember {
        val json = { name: String -> Json.parseToJsonElement(docs.require(name)).obj() }
        BrowserState(platform, BrowserDecl(json("ui.browser"), json("sites"), docs.document("frame_refusers").orEmpty()))
    }
    val weby = remember { WebySeed.derive(state.decl.sites["weby"].obj()) }
    val urlUri = remember { UrlUriDecl.parse(docs.require("ui.url_uri")) }

    val wanted = route.substringBefore('/')
    val selected = if (wanted == ADDRESS || decl.section(wanted) != null) wanted else docs.require("ui.default_section")
    val pages = decl.section(selected)?.pages.orEmpty()
    val asked = route.substringAfter('/', "")
    // Configs carries the fleet's own tail tabs beside the declared ones
    val sub = asked.takeIf { a -> pages.any { it.id == a } || isFleetConfigsPage(a) } ?: pages.firstOrNull()?.id
    val go = { section: String -> onRoute(section) }
    val open = { url: String -> state.open(url); onRoute("browser") }
    val outside = { url: String -> platform.actions.openUrl(url); Unit }
    fun menu(name: String): List<Link> = when (name) {
        "weby" -> weby.flatMap { it.tiles }.mapNotNull { t -> t.url?.let { Link(t.label, it) } }
        "cloudy" -> decl.section("cloudy")?.pages.orEmpty().map { Link(it.label, "") }
        else -> emptyList()
    }

    CloudKitTheme(palette) {
        BrowserFrame(
            onCollapse = {},
            island = { NavBarBottom(entries = decl.islandEntries(), selectedId = selected, onSelect = { go(it.id) }, dark = true) },
        ) {
            BrowserShell(
                decl = decl,
                selectedId = selected,
                title = if (selected == "browser") state.tab?.url?.let(::hostOf).orEmpty().ifEmpty { appName } else decl.section(selected)?.label ?: appName,
                configsPage = sub,
                sitesPage = sub,
                onOpenSection = go,
                onSitesPage = { onRoute("$selected/$it") },
                onConfigsPage = { onRoute("configs/$it") },
                onTitleClick = if (selected == "browser") ({ go(ADDRESS) }) else null,
                urlUri = urlUri,
                defaultSection = docs.require("ui.default_section"),
                onUrlUriAction = { id -> if (id == "back") state.back() else if (id == "home") open(state.home()) else if (id == "reload") state.reload() },
                drawer = {
                    TopBarDrawerWithActions { close ->
                        val p = LocalKitPalette.current
                        val actions = listOf<Pair<String, () -> Unit>>(
                            "Back" to { state.back() }, "Forward" to { state.forward() }, "Reload" to { state.reload() },
                            "New tab" to { state.newTab(); go("browser") }, "New private tab" to { state.newTab(private = true); go("browser") },
                        )
                        for ((label, run) in actions) {
                            Text(label, color = p.textPrimary, modifier = Modifier.fillMaxWidth().clickable { run(); close() }.padding(horizontal = 20.dp, vertical = 14.dp))
                        }
                    }
                },
            ) {
                LaunchedEffect(selected) { if (selected == "browser" && state.tab == null) state.newTab() }
                Box(Modifier.fillMaxSize().fleetPage(route).testTag("browser:web:$selected")) {
                    when (selected) {
                        "browser" -> PagePane(state, outside, ::menu)
                        ADDRESS -> AddressPage(state, open)
                        "tabs" -> TabsPage(state) { go("browser") }
                        "favourites" -> FavouritesPage(state, open)
                        "search" -> SearchPage(state, open)
                        "weby" -> WebyWebPage(weby, open)
                        "cloudy" -> CloudyWebPage(sub, state.decl.sites, open)
                        "domains" -> when (sub) {
                            "history" -> HistoryPage(state, open)
                            "visited" -> VisitedPage(state, open)
                            "site_perms" -> ConfigsWebPage("permissions", state, open)
                            "files" -> Listing("domains:files") { item { Line("Files Cached", "Site copies are stored by the installed app; a web page cannot read your browser's cache.") } }
                            "webview" -> Listing("domains:webview") { item { Line("WebView agents", "They drive the installed app's off-screen WebViews.") } }
                            else -> ConfigsWebPage("headless", state, open)
                        }
                        "configs" -> if (isFleetConfigsPage(sub)) FleetConfigsPageBody(sub.orEmpty(), onAppConfigs = { onRoute("configs/sites") }) else ConfigsWebPage(sub, state, open)
                        else -> Unit
                    }
                }
            }
        }
    }
}
