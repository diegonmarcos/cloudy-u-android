package com.diegonmarcos.cloudwallet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.fleetconfigs.FleetHomeTags
import com.diegonmarcos.superapp.fleetconfigs.homeSections
import com.diegonmarcos.superapp.homegrid.HomeGridBody

/** #2489 the Home tab, on the phone and the web page: every page of the wallet as the fleet's icon grid (#2484). */
@Composable
fun WalletHomeGrid(sections: List<NavSection>, accent: Color, ink: Color, onOpen: (section: String, page: String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        HomeGridBody(homeSections(sections), FleetHomeTags, accent, ink) { onOpen(it.section, it.page) }
    }
}
