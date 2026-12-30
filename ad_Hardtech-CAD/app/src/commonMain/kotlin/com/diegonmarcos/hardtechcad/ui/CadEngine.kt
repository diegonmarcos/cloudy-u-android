package com.diegonmarcos.hardtechcad.ui

import androidx.compose.ui.graphics.ImageBitmap
import com.diegonmarcos.fleet.platform.WebHost

/** The web view's real surface, for the X-Ray record. */
data class CadSurface(val width: Int, val height: Int, val shown: Boolean, val accelerated: Boolean)

/**
 * What the viewer needs from its host: the web view that runs libs:cad-core's page, the model file it opens and, on the phone, the measurement of
 * what reaches the screen. Twin: platformCadEngine() in src/androidMain (the WebView) and src/wasmJsMain (an iframe of the same page).
 */
interface CadEngine : WebHost {
    override val url: String

    /** The page's events, one JSON object each, on the main thread. */
    var onEvent: (String) -> Unit

    /** The web view was replaced (a dead renderer): the page starts over. */
    var onRecovered: () -> Unit

    /** Runs [js] in the page; [done] gets the result JSON-encoded, as a WebView's evaluateJavascript hands it back. */
    fun evaluate(js: String, done: ((String?) -> Unit)? = null)

    /** The model at [base] + [path], fetched once and verified by [sha256]: the address the page opens. */
    suspend fun fetchModel(base: String, path: String, format: String, sha256: String): String

    /** The address of a model packed with the app. */
    fun bundledUrl(asset: String): String

    fun surface(): CadSurface?

    /** The share of the viewer ON THE SCREEN that is not background; -1 when it cannot be measured. */
    suspend fun screenPct(): Double

    /** Keeps a canvas snapshot (a data URL) as a file the emulator proof pulls; nothing on the web. */
    fun writeSnapshot(name: String, dataUrl: String)

    /** The bytes of a frame the page drew, as an image (the 'host' presentation). */
    fun decodeFrame(bytes: ByteArray): ImageBitmap?

    fun dispose()
}
