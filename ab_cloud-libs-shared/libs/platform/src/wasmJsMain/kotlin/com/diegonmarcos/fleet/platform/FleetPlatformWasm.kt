package com.diegonmarcos.fleet.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.WebElementView
import kotlinx.browser.document
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.w3c.dom.HTMLIFrameElement

/*
 * #2216 the browser twins of the functions libs/platform/src/commonMain names (same name, package and signature in src/main; guard G7):
 *   internal fun platformIoDispatcher(): CoroutineDispatcher
 *   @Composable internal fun platformWebPane(url: String, modifier: Modifier)
 *   @Composable internal fun platformHostedWeb(host: WebHost, modifier: Modifier)
 */

/** A browser has one thread and no blocking I/O: every call that would block is a suspend seam, so Default is IO's equal here. */
internal actual fun platformIoDispatcher(): CoroutineDispatcher = Dispatchers.Default

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun platformWebPane(url: String, modifier: Modifier) {
    WebElementView(
        factory = {
            (document.createElement("iframe") as HTMLIFrameElement).apply {
                src = url
                style.border = "none"
                style.width = "100%"
                style.height = "100%"
            }
        },
        modifier = modifier,
        update = { f -> if (f.src != url) f.src = url },
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun platformHostedWeb(host: WebHost, modifier: Modifier) {
    val html = host.html
    val url = host.url
    WebElementView(
        factory = {
            (document.createElement("iframe") as HTMLIFrameElement).apply {
                style.border = "none"
                style.width = "100%"
                style.height = "100%"
            }
        },
        modifier = modifier,
        update = { f ->
            if (html != null) { if (f.srcdoc != html) f.srcdoc = html }
            else {
                f.removeAttribute("srcdoc")
                if (url != null && f.src != url) f.src = url
            }
        },
    )
}
