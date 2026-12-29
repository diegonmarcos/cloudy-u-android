package com.diegonmarcos.fleet.platform

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.WebProfile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/*
 * #2216 the Android twins of the functions libs/platform/src/commonMain names (same name, package and signature in src/wasmJsMain; guard G7):
 *   internal fun platformIoDispatcher(): CoroutineDispatcher
 *   @Composable internal fun platformWebPane(url: String, modifier: Modifier)
 *   @Composable internal fun platformHostedWeb(host: WebHost, modifier: Modifier)
 */

internal actual fun platformIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

/** libs:web-core's one WebView factory, WEB_WORLD profile (a third-party page: JavaScript and storage on, links stay in the pane). */
@Composable
internal actual fun platformWebPane(url: String, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx -> CloudWeb.create(ctx, WebProfile.WEB_WORLD).apply { loadUrl(url) } },
        update = { v -> if (v.url != url) v.loadUrl(url) },
    )
}

/** The app's own WebView ([WebHost.create] builds it through CloudWeb). */
@Composable
internal actual fun platformHostedWeb(host: WebHost, modifier: Modifier) {
    AndroidView(modifier = modifier, factory = { ctx -> host.create(ctx) as View }, update = { host.update(it) })
}
