package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.Composable

/** #2358 the fleet Configs pages of libs:ui-nav-bars for AppRoot: a seam, since the app's commonMain names that lib only through one. */
@Composable
expect fun platformConfigsPage(id: String, onAppConfigs: () -> Unit)

/** #2490 the AI panel of the first row: the fleet chat on the phone (libs:ai is not built for the browser yet). */
@Composable
expect fun platformAiPanel()
