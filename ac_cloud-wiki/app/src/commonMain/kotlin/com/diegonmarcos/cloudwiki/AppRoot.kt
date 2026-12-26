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
import com.diegonmarcos.superapp.themebg.themeBackground
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** The pages of the web (build.json::web.screens_on_web), each with its mark: the parity run and the parity guard read them. */
private val MARKS: Map<String, Modifier> = mapOf(
    "math" to Modifier.fleetPage("math"),
    "cs" to Modifier.fleetPage("cs"),
    "physics" to Modifier.fleetPage("physics"),
    "astronomy" to Modifier.fleetPage("astronomy"),
    "eng" to Modifier.fleetPage("eng"),
    "medicine" to Modifier.fleetPage("medicine"),
    "anthropology" to Modifier.fleetPage("anthropology"),
    "beliefs" to Modifier.fleetPage("beliefs"),
    "art" to Modifier.fleetPage("art"),
    "theater" to Modifier.fleetPage("theater"),
    "music" to Modifier.fleetPage("music"),
    "movies" to Modifier.fleetPage("movies"),
    "graph" to Modifier.fleetPage("graph"),
    "sacred-sciences" to Modifier.fleetPage("sacred-sciences"),
    "harmonics" to Modifier.fleetPage("harmonics"),
    "symbolic-architecture" to Modifier.fleetPage("symbolic-architecture"),
    "divination" to Modifier.fleetPage("divination"),
    "alchemy" to Modifier.fleetPage("alchemy"),
    "ceremonial-magic" to Modifier.fleetPage("ceremonial-magic"),
    "folk-magic" to Modifier.fleetPage("folk-magic"),
    "talismans" to Modifier.fleetPage("talismans"),
    "western-esoteric" to Modifier.fleetPage("western-esoteric"),
    "eastern-esoteric" to Modifier.fleetPage("eastern-esoteric"),
    "mystery-schools" to Modifier.fleetPage("mystery-schools"),
)

/**
 * #2352 the root of the generated web page (partial mode: the topics and the graph, build.json::web.screens_on_web). The pages are the content
 * repo's own generated wiki.json (build.json::web.dataset_url): the phone clones that repo, a browser reads the one file. The screens are the
 * ones the APK draws (LibraryPage). Home, the Chronos simulators and Sacred Geometry need the clone and stay on the APK.
 */
@Composable
fun AppRoot(platform: AppPlatform, page: String) {
    val wiki = remember {
        NavDecl.parse(platform.docs.document("ui.sections").orEmpty(), "", Chronos.SECTION).section(Chronos.SECTION)
    } ?: return
    var data by remember { mutableStateOf<WikiData?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    // a tapped result or graph node moves within this page; the generated navigation's own pick wins again
    var current by remember(page) { mutableStateOf(page) }
    val nav = remember { WikiNav() }
    LaunchedEffect(Unit) {
        val reply = platform.http.send(FleetRequest(platform.docs.document("dataset_url").orEmpty(), anonymous = true))
        val parsed = if (reply.ok) Wiki.parse(reply.body).takeIf { it.topics.isNotEmpty() } else null
        if (parsed != null) data = parsed else failure = if (reply.ok) "no topics in the answer" else "HTTP ${reply.code}"
    }
    AppTheme {
        Box(Modifier.fillMaxSize().themeBackground(dark = true).then(MARKS[page] ?: Modifier)) {
            val loaded = data
            if (loaded != null) LibraryPage(loaded, wiki, current, nav, onTopic = { current = it })
            else KitStoreCaption(
                failure?.let { fleetString("web_failed").replace("%1\$s", it) } ?: fleetString("web_loading"),
                Modifier.fillMaxWidth().padding(KitStoreRow.padH).testTag(Tags.LOADING), color = LocalKitPalette.current.textSecondary, align = TextAlign.Center,
            )
        }
    }
}
