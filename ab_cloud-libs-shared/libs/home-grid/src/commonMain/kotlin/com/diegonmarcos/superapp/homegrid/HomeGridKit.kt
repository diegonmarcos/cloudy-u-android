package com.diegonmarcos.superapp.homegrid

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * libs:home-grid: the fleet's icon-grid Homepage (#2182, #2465) in the kit palette. #2484 the component and its data classes moved to
 * libs:ui-nav-bars (same package), which every app links; these two keep the signatures the hosts call.
 */

/** The grid on its own page: scrolls by itself. */
@Composable
fun HomeGridScreen(sections: List<HomeSection>, tags: HomeGridTagSet, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) { HomeGridContent(sections, tags, onOpen) }
}

/** The grid as content of a page that scrolls (Home: the down-containers card above it). */
@Composable
fun HomeGridContent(sections: List<HomeSection>, tags: HomeGridTagSet, onOpen: (String) -> Unit) {
    val p = LocalKitPalette.current
    HomeGridBody(sections, tags, p.accent, p.textPrimary) { onOpen(it.page) }
}
