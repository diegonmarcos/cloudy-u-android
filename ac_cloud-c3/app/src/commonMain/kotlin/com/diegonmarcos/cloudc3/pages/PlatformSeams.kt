package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap

/** #2358 the fleet Configs pages of libs:ui-nav-bars for AppRoot: a seam, since the app's commonMain names that lib only through one. */
@Composable
expect fun platformConfigsPage(id: String, onAppConfigs: () -> Unit)

/** #2490 the AI panel of the first row: the fleet chat on the phone (libs:ai is not built for the browser yet). */
@Composable
expect fun platformAiPanel()

/** #2274 a ticket's image asset, decoded; null when the bytes are no image the platform reads. */
expect fun platformAssetImage(bytes: ByteArray): ImageBitmap?

/** #2274 whether an HTML mock of a ticket can be drawn inline: only the phone has the fleet web view for foreign markup. */
expect val platformDrawsHtml: Boolean

@Composable
expect fun platformHtmlMock(html: String, modifier: Modifier)

/** #2490 the system Back gesture of an in-page detail view; a browser has none to hand the page, which draws its own Back. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
