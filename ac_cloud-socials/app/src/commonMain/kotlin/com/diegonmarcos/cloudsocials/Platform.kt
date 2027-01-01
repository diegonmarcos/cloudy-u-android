package com.diegonmarcos.cloudsocials

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.bottomnav.NavDecl

/** build.json::ui: the APK's baked BuildConfig fields, the page's document bundle. */
internal expect fun platformNavDecl(): NavDecl

/** Opens the fleet's Configs on General; false = no Configs activity here and the shell draws the same screen in place. */
internal expect fun platformOpenFleetConfigs(ctx: FleetContext): Boolean

/** The web view of one sign-in [store] showing [url]. In a browser the store is the browser's own (an iframe has no second jar). */
internal expect fun accountWebHost(store: String, url: String): WebHost

/** Whether the WebView can keep one sign-in store per account. */
internal expect fun storesAreSeparate(): Boolean

/** Whether [store] holds the session [cookie] for [url]; null = it cannot be told. */
internal expect fun signedIn(store: String, url: String, cookie: String): Boolean?

/** A public picture; null when it cannot be fetched or decoded. */
internal expect suspend fun loadImage(url: String): ImageBitmap?

/** The fleet's AI; null = the top bar's own panel. */
@Composable
internal expect fun aiLauncher(): (() -> Unit)?

/** The system Back while [enabled]. */
@Composable
internal expect fun SocialsBackHandler(enabled: Boolean, onBack: () -> Unit)
