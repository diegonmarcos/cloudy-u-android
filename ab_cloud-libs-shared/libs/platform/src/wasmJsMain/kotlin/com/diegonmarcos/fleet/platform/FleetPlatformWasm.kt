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

// Compose re-orders its interop elements with insertBefore, and a browser reloads an iframe re-inserted that way: a pane lost its page's
// state right after showing it. moveBefore keeps the document alive. Not every browser has it yet: there a page that keeps state must notice the reload.
@JsFun("""() => { if (window.__fleetMoves || !Element.prototype.moveBefore) return; window.__fleetMoves = true;
  const insert = Node.prototype.insertBefore;
  Node.prototype.insertBefore = function (n, ref) { if (n.parentNode === this && n.isConnected) { this.moveBefore(n, ref || null); return n; } return insert.call(this, n, ref); }; }""")
private external fun jsKeepFrames()

// Every frame here sits over the Compose canvas. Current Chromium then stops showing what Compose draws around it (the page's top
// bar went missing) unless the frame is composited with the canvas; an opacity just under 1 makes it so and cannot be seen.
private const val FRAME_OPACITY = "0.999"

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun platformWebPane(url: String, modifier: Modifier) {
    jsKeepFrames()
    WebElementView(
        factory = {
            (document.createElement("iframe") as HTMLIFrameElement).apply {
                src = url
                style.border = "none"
                style.width = "100%"
                style.height = "100%"
                style.opacity = FRAME_OPACITY
            }
        },
        modifier = modifier,
        update = { f -> if (f.src != url) f.src = url },
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun platformHostedWeb(host: WebHost, modifier: Modifier) {
    jsKeepFrames()
    val html = host.html
    val url = host.url
    WebElementView(
        factory = {
            (document.createElement("iframe") as HTMLIFrameElement).apply {
                style.border = "none"
                style.width = "100%"
                style.height = "100%"
                style.opacity = FRAME_OPACITY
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
