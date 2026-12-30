package com.diegonmarcos.cgomniverse.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import com.diegonmarcos.cgomniverse.GalaxyWorld
import com.diegonmarcos.cgomniverse.ModelRef
import com.diegonmarcos.cgomniverse.World

/** The pages and pieces that hold a web scene or a device API: each target draws its own. */
@Composable
internal expect fun PlatformWorldView(w: World, modifier: Modifier)

/** #2501 the shown tab's row of the galaxy list (null for a Store-only world), and how a page's link to another world opens its tab. */
internal class GalaxyHost(val world: GalaxyWorld? = null, val openWorld: (String) -> Unit = {})

internal val LocalGalaxyHost = compositionLocalOf { GalaxyHost() }

/** #2501 a galaxy world's copy on this device: its state, and the action that downloads or refreshes it. */
@Composable
internal expect fun PlatformWorldOffline(galaxy: GalaxyWorld)

/** #2501 reads one fleet dataset's text; null where there is none to read (no provider, the web page). */
@Composable
internal expect fun rememberFleetDataset(name: String): suspend () -> String?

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
