package com.diegonmarcos.cgomniverse.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cgomniverse.ModelRef

@Composable
internal actual fun PlatformAvatarPage() = AvatarPage()

@Composable
internal actual fun PlatformGalaxyPage(galaxy: GalaxyTabs) = GalaxyPage(galaxy.state, galaxy.select, galaxy.close, galaxy.add)

@Composable
internal actual fun PlatformModelPhoto(m: ModelRef, modifier: Modifier) = ModelPhoto(m, modifier)

@Composable
internal actual fun rememberBrowser(): (String) -> Unit {
    val ctx = LocalContext.current
    return { url -> Web.openInBrowser(ctx, url) }
}
