package com.diegonmarcos.cgomniverse.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.diegonmarcos.cgomniverse.ModelRef
import com.diegonmarcos.cgomniverse.World

/** The pages and pieces that hold a web scene or a device API: each target draws its own. */
@Composable
internal expect fun PlatformWorldView(w: World, modifier: Modifier)

/** The model viewer page holding [m]; [onGone] when its renderer died and the page has to be built again. */
@Composable
internal expect fun PlatformModelStage(w: World, m: ModelRef, modifier: Modifier, onGone: () -> Unit)

@Composable
internal expect fun PlatformModelPhoto(m: ModelRef, modifier: Modifier)

/** Opens a link in the fleet's browser. */
@Composable
internal expect fun rememberBrowser(): (String) -> Unit

/** The address this target can read a public file or feed of [url]'s repository from. */
internal expect fun readable(url: String): String
