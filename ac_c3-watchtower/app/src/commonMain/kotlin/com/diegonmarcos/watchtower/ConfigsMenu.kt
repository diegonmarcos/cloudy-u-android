package com.diegonmarcos.watchtower

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** #2463 the fleet's Configs ▸ General / ▸ About menu in the screen's header (libs:ui-nav-bars, not yet a multiplatform module). */
@Composable
internal expect fun ConfigsMenu(tint: Color)
