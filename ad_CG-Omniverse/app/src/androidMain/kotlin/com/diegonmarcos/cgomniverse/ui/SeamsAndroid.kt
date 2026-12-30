package com.diegonmarcos.cgomniverse.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cgomniverse.AvatarSpec
import com.diegonmarcos.cgomniverse.GalaxyWorld
import com.diegonmarcos.superapp.fleetdata.FleetData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.diegonmarcos.cgomniverse.ModelRef
import com.diegonmarcos.cgomniverse.World

internal actual fun readable(url: String): String = url

@Composable
internal actual fun PlatformWorldView(w: World, modifier: Modifier) = GalaxyWorldView(w, LocalGalaxyHost.current, modifier)

@Composable
internal actual fun PlatformWorldOffline(galaxy: GalaxyWorld) = WorldOfflineRow(galaxy)

@Composable
internal actual fun rememberFleetDataset(name: String): suspend () -> String? {
    val ctx = LocalContext.current.applicationContext
    return remember(name) {
        val read: suspend () -> String? = { withContext(Dispatchers.IO) { runCatching { FleetData.get(ctx, name) { it } }.getOrNull() } }
        read
    }
}

@Composable
internal actual fun PlatformModelStage(w: World, m: ModelRef, modifier: Modifier, onGone: () -> Unit) = ModelStageView(w, m, modifier, onGone)

@Composable
internal actual fun rememberBrowser(): (String) -> Unit {
    val ctx = LocalContext.current
    return { url -> Web.openInBrowser(ctx, url) }
}

internal actual val controlsOverScene: Boolean = true

@Composable
internal actual fun PlatformAvatarScene(spec: AvatarSpec, bottomCss: () -> Int, onScene: (AvatarScene?) -> Unit, onEvent: (String) -> Unit, modifier: Modifier) =
    AvatarSceneView(spec, bottomCss, onScene, onEvent, modifier)

@Composable
internal actual fun rememberAvatarServices(): AvatarServices = deviceAvatarServices()

@Composable
internal actual fun avatarThumb(path: String?): ImageBitmap? = assetThumb(path)
