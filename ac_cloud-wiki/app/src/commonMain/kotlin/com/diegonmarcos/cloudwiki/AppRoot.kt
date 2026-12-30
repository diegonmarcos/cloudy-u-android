package com.diegonmarcos.cloudwiki

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import com.diegonmarcos.cloudwiki.ui.AppTheme
import com.diegonmarcos.cloudwiki.ui.LibraryPage
import com.diegonmarcos.cloudwiki.ui.Tags
import com.diegonmarcos.cloudwiki.ui.WikiNav
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavSectionLayout
import com.diegonmarcos.superapp.themebg.themeBackground
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** The pages this root draws from the dataset: every topic and hub of the side menu, and the graph. The others are the host's. */
private val DRAWN_ELSEWHERE = setOf(Chronos.PARENT, "sacred", "settings")

/**
 * #2352 the app outside the phone: the APK's theme, first row and section layout over its own pages (LibraryPage: hubs, topics, graph).
 * The pages are the content repo's own generated wiki.json (build.json::web.dataset_url): the phone clones that repo, a browser reads the one
 * file. [onPhone] draws the pages that need that clone (the Chronos simulators, Sacred Geometry).
 */
@Composable
fun AppRoot(platform: AppPlatform, appName: String, page: String?, onOpen: (String) -> Unit, onPhone: @Composable (String) -> Unit) {
    val decl = remember { NavDecl.parse(platform.docs.document("ui.sections").orEmpty(), "", Chronos.SECTION) }
    val declared = decl.section(Chronos.SECTION) ?: return
    val wiki = remember(declared) { withChronos(declared, Chronos.parse(platform.docs.document("ui.sections").orEmpty())) }
    var data by remember { mutableStateOf<WikiData?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    val nav = remember { WikiNav() }
    LaunchedEffect(Unit) {
        val reply = platform.http.send(FleetRequest(platform.docs.document("dataset_url").orEmpty(), anonymous = true))
        val parsed = if (reply.ok) Wiki.parse(reply.body).takeIf { it.topics.isNotEmpty() } else null
        if (parsed != null) data = parsed else failure = if (reply.ok) "no topics in the answer" else "HTTP ${reply.code}"
    }
    val current = page?.takeIf { p -> p in DRAWN_ELSEWHERE || wiki.allPages().any { it.id == p } } ?: wiki.pages.first().id
    AppTheme {
        Box(Modifier.fillMaxSize().themeBackground(dark = true)) {
            NavBarTopFirstRowScaffold(
                title = wiki.allPages().firstOrNull { it.id == current }?.label ?: appName,
                hierarchy = titleHierarchy(wiki, current),
                sections = decl.sections,
                onNavigate = { e -> if (e.depth > 0) onOpen(e.id) },
                onAccount = rememberAccountLauncher(),
                onConfigs = { onOpen("settings") },
                dark = true,
            ) {
                NavSectionLayout(wiki, current, onSelect = { onOpen(it.id) }, modifier = Modifier.fillMaxSize().testTag(Tags.MENU)) {
                    Box(Modifier.fillMaxSize().fleetPage(current)) {
                        val loaded = data
                        if (current in DRAWN_ELSEWHERE) onPhone(current)
                        else if (loaded != null) LibraryPage(loaded, wiki, current, nav, onTopic = onOpen)
                        else KitStoreCaption(
                            failure?.let { fleetString("web_failed").replace("%1\$s", it) } ?: fleetString("web_loading"),
                            Modifier.fillMaxWidth().padding(KitStoreRow.padH).testTag(Tags.LOADING), color = LocalKitPalette.current.textSecondary, align = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}
