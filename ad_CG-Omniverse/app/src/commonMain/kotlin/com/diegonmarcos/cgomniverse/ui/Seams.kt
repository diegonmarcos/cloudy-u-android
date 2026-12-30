package com.diegonmarcos.cgomniverse.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.diegonmarcos.cgomniverse.ModelRef

/** The pages and pieces that hold a web scene or a device API: each target draws its own. */
@Composable
internal expect fun PlatformAvatarPage()

@Composable
internal expect fun PlatformGalaxyPage(galaxy: GalaxyTabs)

@Composable
internal expect fun PlatformModelPhoto(m: ModelRef, modifier: Modifier)

/** Opens a link in the fleet's browser. */
@Composable
internal expect fun rememberBrowser(): (String) -> Unit
