package com.diegonmarcos.fleet.platform

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * #2294 a web view the SCREEN drives (a JS bridge, a client, scroll hooks), beyond [WebPane]. Android: the app builds and configures its own WebView
 * in [create] (CloudWeb, its listeners, its bridge) and follows its state in [update]; neither is called in a browser, which draws an iframe of [html]
 * (when set) or [url], read on every composition. The parity run draws an empty box on both sides: a web page is not comparable across the two engines.
 */
interface WebHost {
    val url: String? get() = null
    val html: String? get() = null

    /** Android only: the android.content.Context in, the android.view.View out. */
    fun create(context: Any): Any

    /** Android only: every composition, with the view [create] returned. */
    fun update(view: Any) {}
}

@Composable
fun HostedWebView(host: WebHost, modifier: Modifier = Modifier) {
    if (LocalAppPlatform.current.target == PlatformTarget.FIXTURE) Box(modifier) else platformHostedWeb(host, modifier)
}

@Composable
internal expect fun platformHostedWeb(host: WebHost, modifier: Modifier)
