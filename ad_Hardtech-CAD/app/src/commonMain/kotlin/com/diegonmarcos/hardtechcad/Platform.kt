package com.diegonmarcos.hardtechcad

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.hardtechcad.ui.CadEngine

/** A string of res/values/strings.xml (the one place the words are spelled), its %1$s arguments filled. */
@Composable
internal fun str(name: String, vararg args: Any?): String = if (args.isEmpty()) fleetString(name) else fleetString(name).fleetFormat(*args)

/** A file the APK packs as an asset (the web page serves the same files under assets/); null when there is none. */
internal expect suspend fun platformAsset(path: String): ByteArray?

/** The bytes of a JPEG / PNG as an image; null when they do not decode. */
internal expect fun platformImage(bytes: ByteArray): ImageBitmap?

/** The address the models repository is read at from this platform. */
internal expect fun platformDataUrl(base: String): String

/** The viewer's host: a WebView on the phone, an iframe of the same page in a browser. */
internal expect fun platformCadEngine(): CadEngine

/** #2511 the web view of a `web` entry: the phone keeps what it loaded and shows that copy without a network. */
internal expect fun platformSiteHost(url: String): WebHost

/** A file another app asked this one to show, drawn over the section; false when there is none (always, in a browser). */
@Composable
internal expect fun platformOpenedOverlay(): Boolean

/** The platform's own registrations, once (the browser's X-Ray page; the phone registers its own in MainActivity). */
internal expect fun platformSetup()
