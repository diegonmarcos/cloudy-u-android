package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody

/** #2358 the fleet Configs pages of libs:ui-nav-bars for AppRoot: a seam, since the app's commonMain names that lib only through one. */
@Composable
actual fun platformConfigsPage(id: String, onAppConfigs: () -> Unit) {
    FleetConfigsPageBody(id, onAppConfigs = onAppConfigs)
}

@Composable
actual fun platformAiPanel() {
    Text("The fleet AI chat needs the phone", Modifier.padding(16.dp))
}

actual fun platformAgiMl(text: String): AgiMl? = agiMl(text)

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
}
