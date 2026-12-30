package com.diegonmarcos.hardtechbiomed.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.hardtechbiomed.Decl
import com.diegonmarcos.hardtechbiomed.Entry
import com.diegonmarcos.hardtechbiomed.Pages
import com.diegonmarcos.superapp.uikit.GroupTitle
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.KitSettingsRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.hardtechbiomed.platformBaked

/** A section's page: its declared entries (ui.stacks[section]) drawn by kind. Nothing here is typed text: the words are build.json's. */
@Composable
fun SectionPage(sectionId: String) {
    val actions = LocalAppPlatform.current.actions
    val entries = remember(sectionId) { Pages.entries(Decl.stacks, sectionId) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp).testTag(Tags.PAGE),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        entries.forEach { e ->
            when (e.kind) {
                Pages.KIND_SECTION_TITLE -> GroupTitle(e.title)
                Pages.KIND_HOLDINGS -> HoldingsPanel()
                Pages.KIND_ABOUT -> AboutPanel()
                Pages.KIND_SCENE -> SceneScreen(e)
                else -> EntryRow(e, Pages.resolve(e, Decl.targets)) { url -> actions.openUrl(url) }
            }
        }
    }
}

/** One `entry`: title and one-line description, opening its resolved target; with none it is greyed and says why. */
@Composable
private fun EntryRow(e: Entry, url: String?, onOpen: (String) -> Unit) {
    if (url == null) {
        KitCard(Modifier.alpha(0.5f).testTag(Tags.entry(e.title))) {
            KitSettingsRow(
                title = e.title,
                subtitle = e.subtitle + "\n" + e.note.ifBlank { fleetString("entry_planned") },
            )
        }
    } else {
        KitCard(Modifier.testTag(Tags.entry(e.title))) {
            KitSettingsRow(
                title = e.title,
                subtitle = e.subtitle,
                onClick = { onOpen(url) },
                trailing = { Text(fleetString("entry_open"), color = LocalKitPalette.current.accent) },
            )
        }
    }
}

@Composable
private fun AboutPanel() {
    val baked = remember { platformBaked() }
    KitCard {
        KitSectionHeader(fleetString("app_name"), fleetString("about_body").fleetFormat(baked.versionName, baked.gitShortSha))
    }
}
