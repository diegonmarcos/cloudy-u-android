package com.diegonmarcos.cloudme

import android.content.Context
import java.io.File

/**
 * #2038 E the WebView's own HTTP cache (cache/WebView, Chromium's "HTTP Cache" and "Code Cache"), counted by Android as Cache.
 *
 * A page the app has stored is answered by shouldInterceptRequest ([LnktreeCache.intercept]); an intercepted response never passes Chromium's network
 * stack, so it never enters this cache. What does: a file the copy lacks (a miss), which the WebView downloads itself while the app's background path
 * stores the same URL in the page cache (from then on the page cache answers it), and a video played by Range from the network. That second copy is
 * dead weight once the page cache holds the file, and Chromium sizes this cache on its own. So the declaration bounds it:
 * `ui.lnktree_cache.webview_http_cache.max_mb`. Over it, the cache is cleared at app start through WebView.clearCache(true), Chromium's own call (safe
 * while a WebView runs; never a file deleted under it). Logged as WEBVIEW_HTTP_CACHE, and shown in Configs > Cache & Data.
 */
object WebHttpCache {
    /** What the last check at start found and did. */
    data class Check(val at: Long, val bytes: Long, val capBytes: Long, val action: String)

    @Volatile var last: Check? = null

    /** The folder Android counts and the page's "WebView HTTP cache" row measures. */
    fun dir(cacheDir: File) = File(cacheDir, "WebView")

    /** Bytes under [dir] (every file, each once). */
    fun bytes(dir: File): Long = if (!dir.exists()) 0L else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** The decision, apart from Android: clear when a cap is declared and the cache is over it. */
    fun over(bytes: Long, capBytes: Long): Boolean = capBytes > 0 && bytes > capBytes

    /** The check of an app start: measured off the main thread, cleared on it (WebView calls belong there). */
    fun enforce(ctx: Context, capBytes: Long, clock: () -> Long = System::currentTimeMillis) {
        if (capBytes <= 0) return
        val app = ctx.applicationContext
        Thread({
            val b = bytes(dir(app.cacheDir))
            if (!over(b, capBytes)) { last = Check(clock(), b, capBytes, "kept"); return@Thread }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                val done = runCatching { android.webkit.WebView(app).apply { clearCache(true); destroy() } }.isSuccess
                last = Check(clock(), b, capBytes, if (done) "cleared" else "clear-failed")
                android.util.Log.i("CloudMeWeb", "WEBVIEW_HTTP_CACHE bytes=$b cap=$capBytes action=${last?.action}")
            }
        }, "webview-http-cache").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }
}
