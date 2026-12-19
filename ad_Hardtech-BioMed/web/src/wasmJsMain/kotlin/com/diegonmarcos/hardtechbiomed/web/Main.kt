package com.diegonmarcos.hardtechbiomed.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import com.diegonmarcos.hardtechbiomed.web.generated.Res
import com.diegonmarcos.superapp.bottomnav.BottomNavHost
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.PageTabs
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.fleet.web.FleetWebTheme
import com.diegonmarcos.superapp.uikit.KitEmptyState
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.browser.document
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// The palette is the web page's own declaration; the kit holds no colour literal.
private val NavPalette = KitPalette(
    surface = Color(0xFF14181D), surfaceSelected = Color(0xFF1E252D),
    textPrimary = Color(0xFFE8EAED), textSecondary = Color(0xFF9AA0A6),
    accent = Color(0xFF7CC4FF), hairline = Color(0xFF2A3038), tileInk = Color(0xFF0B0D10),
)

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport(document.body!!) {
        FleetWebTheme(NavPalette) {
            NavScreen()
        }
    }
}

/** build.json::ui as the page's build copied it (hardtech-biomed-nav.json), turned into the one NavDecl the Android shell reads. */
private fun parseNav(text: String): NavDecl {
    val ui = Json.parseToJsonElement(text).jsonObject
    return NavDecl.parse(
        sections = ui["sections"].toString(),
        bottomNav = ui["bottom_nav"].toString(),
        defaultSection = ui["default_section"]?.jsonPrimitive?.contentOrNull ?: "",
    )
}

@Composable
private fun NavScreen() {
    var nav by remember { mutableStateOf<NavDecl?>(null) }
    LaunchedEffect(Unit) {
        nav = parseNav(Res.readBytes("files/hardtech-biomed-nav.json").decodeToString())
    }
    val decl = nav
    if (decl == null) {
        Box(Modifier.fillMaxSize().padding(12.dp)) { KitEmptyState(null, "Loading Hardtech-BioMed…") }
    } else {
        NavShell(decl)
    }
}

/** The island of the fleet (libs:bottomnav, the one the Android app draws) over the section's page. */
@Composable
private fun NavShell(decl: NavDecl) {
    var selected by remember { mutableStateOf(decl.default()?.id) }
    var page by remember(selected) { mutableStateOf<String?>(null) }
    val entries = decl.islandEntries { rememberVectorPainter(GenericIcons.of(it)) }
    BottomNavHost(entries = entries, selectedId = selected, onSelect = { selected = it.id }) {
        val section = decl.section(selected)
        val pageId = page ?: section?.pages?.firstOrNull()?.id
        Column(Modifier.fillMaxSize()) {
            if (section != null && section.pages.size > 1) {
                PageTabs(section.pages, pageId ?: section.pages.first().id, onSelect = { page = it.id })
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp)) {
                if (section != null && section.id == decl.default()?.id && section.pages.isNotEmpty()) DeclaredPage(section)
                else KitEmptyState(null, "${section?.label ?: "This"} lives in the Android app for now")
            }
        }
    }
}

/** The default section's page: what the app DECLARES (build.json::ui), one card per declared page, labelled sample data; the page bodies live in the Android app. */
@Composable
private fun DeclaredPage(section: NavSection) {
    val p = LocalKitPalette.current
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { KitSectionHeader(section.label, "${section.pages.size} declared pages · sample data") }
        items(section.pages, key = { it.id }) { pg ->
            KitCard {
                Text(pg.label, color = p.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text("${pg.id} · opens in the Android app", color = p.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
    }
}
