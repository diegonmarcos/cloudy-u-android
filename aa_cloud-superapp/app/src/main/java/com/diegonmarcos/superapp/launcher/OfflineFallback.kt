package com.diegonmarcos.superapp.launcher

import android.webkit.WebViewClient

/**
 * #2148 follow-up: an embedded page (Cloud > WebApps, Linktree, any http(s) tile) that fails its main-frame load because the device
 * cannot resolve or reach the host (net::ERR_NAME_NOT_RESOLVED while the rest of the phone is online, ERR_INTERNET_DISCONNECTED,
 * a timeout) must show the LAST GOOD COPY from the WebView HTTP cache, with a small "offline copy" banner, and keep retrying the
 * network in the background. The error page is only for a page that was never cached. Pure functions, so the JVM can test them.
 */
internal object OfflineFallback {
    const val RETRY_MS = 30_000L
    const val BANNER_ID = "c3-offline-copy"

    /** The main-frame errors that mean "the network path failed", as opposed to a page that answered badly. */
    private val CODES = setOf(
        WebViewClient.ERROR_HOST_LOOKUP,          // net::ERR_NAME_NOT_RESOLVED
        WebViewClient.ERROR_CONNECT,
        WebViewClient.ERROR_TIMEOUT,
        WebViewClient.ERROR_IO,
        WebViewClient.ERROR_UNKNOWN,              // net::ERR_INTERNET_DISCONNECTED and friends
        WebViewClient.ERROR_PROXY_AUTHENTICATION,
    )

    /** A single missed lookup (a resolver restart, a handshake gap) is not an error: retry the network with these delays first. */
    val BACKOFF_MS = longArrayOf(1_000L, 3_000L, 8_000L)

    /** Delay before network retry number [attempt] (0-based) for this failure, or null when the retries are spent / not a network error. */
    fun retryDelayMs(code: Int, url: String, attempt: Int, cacheTried: String?): Long? =
        if (isOfflineError(code) && cacheTried != url && attempt in BACKOFF_MS.indices) BACKOFF_MS[attempt] else null

    fun isOfflineError(code: Int): Boolean = code in CODES

    /**
     * Whether to serve the cached copy for this failure: the error is a network one, and the cache has not already been tried for
     * this url (a second failure of the cached attempt means there is no copy: show the error page).
     */
    fun shouldServeCache(code: Int, url: String, alreadyTried: String?): Boolean = isOfflineError(code) && alreadyTried != url

    /** JS that adds (or refreshes) a fixed banner on the cached page. [time] is already formatted, e.g. 13:03. */
    fun bannerScript(time: String): String {
        val text = "offline copy \u00b7 $time"
        return "(function(){var b=document.getElementById('$BANNER_ID');if(!b){b=document.createElement('div');b.id='$BANNER_ID';" +
            "b.style.cssText='position:fixed;left:0;right:0;bottom:0;z-index:2147483647;padding:4px 10px;font:12px monospace;" +
            "background:#2d2540;color:#e9d8fd;text-align:center;opacity:.92';(document.body||document.documentElement).appendChild(b);}" +
            "b.textContent='$text';})();"
    }
}
