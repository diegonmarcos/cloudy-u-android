package com.diegonmarcos.hardtechcad.ui

import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.hardtechcad.platformSiteHost
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clip
import com.diegonmarcos.hardtechcad.str
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.hardtechcad.Decl
import com.diegonmarcos.hardtechcad.Entry
import com.diegonmarcos.hardtechcad.Pages
import com.diegonmarcos.superapp.uikit.GroupTitle
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.KitSettingsRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * A section's (or, for a section with sub-pages, a sub-page's) page: its declared entries (ui.stacks[id]) drawn by kind. Nothing here is
 * typed text: the words are build.json's. [onNav] opens another section / sub-page (the `nav` kind of the Home overview).
 */
@Composable
fun SectionPage(sectionId: String, onNav: (String, String) -> Unit = { _, _ -> }, start: String? = null, header: @Composable () -> Unit = {}) {
    val actions = LocalAppPlatform.current.actions
    val entries = remember(sectionId) { Pages.entries(Decl.stacks, sectionId) }
    var openLibrary by rememberSaveable(sectionId) { mutableStateOf<String?>(null) }
    openLibrary?.let { id -> LibraryPage(id) { openLibrary = null }; return }
    // #1542 a `models` entry: the models table, and the model page a tap opens (it takes the whole screen, like a library page)
    val catalog = if (entries.any { it.kind == Pages.KIND_MODELS || it.kind == Pages.KIND_VIEWER }) rememberModelCatalog() else null
    var openModel by rememberSaveable(sectionId) { mutableStateOf(start?.takeIf { it.startsWith(MODEL_ADDRESS) }?.removePrefix(MODEL_ADDRESS)) }
    openModel?.let { id -> catalog?.models?.firstOrNull { it.id == id } }?.let { m -> ModelPage(m, catalog!!.categories) { openModel = null }; return }
    val tabs = remember(entries) { Pages.tabs(entries) }
    var tab by rememberSaveable(sectionId) { mutableStateOf(tabs.firstOrNull().orEmpty()) }
    // #2511 keyed by page: a filter or a scroll position of one tab never carries over to the next
    key(sectionId) { Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp).testTag(Tags.PAGE),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        header()
        if (tabs.isNotEmpty()) {
            val first = entries.first()
            CadHeading(first.title)
            CadChips(tabs.map { it to it }, tab, "view") { tab = it }
            Text(first.subtitle, color = LocalKitPalette.current.textSecondary, fontSize = CadType.label)
        }
        entries.forEach { e ->
            if (tabs.isNotEmpty() && e.tab != tab) return@forEach
            when (e.kind) {
                Pages.KIND_SECTION_TITLE -> GroupTitle(e.title)
                Pages.KIND_HOLDINGS -> HoldingsPanel()
                Pages.KIND_ABOUT -> AboutPanel()
                Pages.KIND_MODELS -> ModelsPage(catalog, e.category) { openModel = it.id }
                Pages.KIND_VIEWER -> ViewerCard(e, catalog)
                Pages.KIND_WEB -> SiteCard(e, Pages.resolve(e, Decl.targets)) { url -> actions.openUrl(url) }
                Pages.KIND_LIBRARY -> LibraryRow(e) { openLibrary = e.library }
                Pages.KIND_INFO -> InfoCard(e)
                Pages.KIND_NAV -> NavCard(e) { onNav(e.section, e.page) }
                else -> EntryRow(e, Pages.resolve(e, Decl.targets)) { url -> actions.openUrl(url) }
            }
        }
    } }
}

/** One `entry`: title and one-line description, opening its resolved target; with none it is greyed and says why. */
@Composable
private fun EntryRow(e: Entry, url: String?, onOpen: (String) -> Unit) {
    if (url == null) {
        KitCard(Modifier.alpha(0.5f).testTag(Tags.entry(e.title))) {
            KitSettingsRow(
                title = e.title,
                subtitle = e.subtitle + "\n" + e.note.ifBlank { str("entry_planned") },
            )
        }
    } else {
        KitCard(Modifier.testTag(Tags.entry(e.title))) {
            KitSettingsRow(
                title = e.title,
                subtitle = e.subtitle,
                onClick = { onOpen(url) },
                trailing = { Text(str("entry_open"), color = LocalKitPalette.current.accent) },
            )
        }
    }
}

/** #1404 a `library` entry: opens its model-library sub-page. */
@Composable
private fun LibraryRow(e: Entry, onOpen: () -> Unit) {
    KitCard(Modifier.testTag(Tags.entry(e.title))) {
        KitSettingsRow(
            title = e.title,
            subtitle = e.subtitle,
            onClick = onOpen,
            trailing = { Text(str("entry_open"), color = LocalKitPalette.current.accent) },
        )
    }
}

/** #1777 `info`: a title and its description, readable (not greyed). */
@Composable
private fun InfoCard(e: Entry) {
    KitCard(Modifier.testTag(Tags.entry(e.title))) { KitSettingsRow(title = e.title, subtitle = e.subtitle) }
}

/** #2511 `viewer`: the model picked from the chips, drawn in 3D by the same viewer the model page uses. */
@Composable
private fun ViewerCard(e: Entry, catalog: ModelCatalog?) {
    if (catalog == null) { Text(str("models_loading"), color = LocalKitPalette.current.textSecondary); return }
    var picked by rememberSaveable { mutableStateOf("") }
    val model = catalog.models.firstOrNull { it.id == picked } ?: catalog.models.firstOrNull() ?: return
    Column(Modifier.testTag(Tags.entry(e.title)), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CadChips(catalog.models.map { it.id to it.name }, model.id, "viewer_model") { picked = it }
        key(model.id) { ModelViewer(model) }
    }
}

/** #2511 `web`: the resolved page drawn inside the app; with no address it is the greyed entry. */
@Composable
private fun SiteCard(e: Entry, url: String?, onOpen: (String) -> Unit) {
    if (url == null) { EntryRow(e, url, onOpen); return }
    val host = remember(url) { platformSiteHost(url) }
    HostedWebView(host, Modifier.fillMaxWidth().height(430.dp).clip(RoundedCornerShape(14.dp)).testTag(Tags.entry(e.title)))
}

/** #1777 `nav`: opens another section / sub-page of this app. */
@Composable
private fun NavCard(e: Entry, onOpen: () -> Unit) {
    KitCard(Modifier.testTag(Tags.entry(e.title))) {
        KitSettingsRow(
            title = e.title,
            subtitle = e.subtitle,
            onClick = onOpen,
            trailing = { Text(str("entry_open"), color = LocalKitPalette.current.accent) },
        )
    }
}

@Composable
private fun AboutPanel() {
    KitCard {
        KitSectionHeader(str("app_name"), str("about_body", Decl.baked.versionName, Decl.baked.gitShortSha))
    }
}
