package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.Composable
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody

/** #2358 the fleet Configs pages of libs:ui-nav-bars for [AppRoot]: a seam, since the app's commonMain names that lib only through one. */
@Composable
actual fun platformConfigsPage(id: String, onAppConfigs: () -> Unit) {
    FleetConfigsPageBody(id, onAppConfigs = onAppConfigs)
}

@Composable
actual fun platformAiPanel() {
    com.diegonmarcos.superapp.ai.AiFleetChatPanel(com.diegonmarcos.cloudc3.BuildConfig.AI_GATEWAY_URL)
}

actual fun platformAgiMl(text: String): AgiMl? = agiMl(text)

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)
}
