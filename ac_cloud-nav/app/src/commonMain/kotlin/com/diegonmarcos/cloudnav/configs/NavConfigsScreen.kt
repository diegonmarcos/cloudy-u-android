package com.diegonmarcos.cloudnav.configs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudnav.tracker.TrackerPage
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** The Configs tab: the fleet's second row over [pages], and the selected page under it. */
@Composable
fun NavConfigsScreen(pages: List<NavPage>, selectedId: String, onSelect: (NavPage) -> Unit, body: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        NavBarTopSecondRow(pages = pages, selectedId = selectedId, onSelect = onSelect, underTopChrome = false)
        Box(Modifier.weight(1f).fillMaxWidth()) { body() }
    }
}

object NeedsPhoneTags {
    fun page(id: String) = "needs-phone:$id"
}

/** What a page that reads the phone shows in a browser: it says so, and shows no reading of its own. */
@Composable
fun NeedsPhonePage(id: String, title: String, reads: String) {
    val p = LocalKitPalette.current
    Box(Modifier.testTag(NeedsPhoneTags.page(id))) {
        TrackerPage {
            KitSectionHeader(title, "")
            KitCard {
                Text("This page needs the phone.", color = p.textPrimary, style = MaterialTheme.typography.titleMedium)
                Text("$reads Open Cloud Nav on the phone to see it.", color = p.textSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
