package com.diegonmarcos.superapp.launcher

import android.webkit.WebViewClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2148 follow-up: a main-frame ERR_NAME_NOT_RESOLVED while the phone is otherwise online serves the cached copy, not errorHtml. */
class OfflineFallbackTest {
    private val url = "https://diegonmarcos.github.io/cloud-webapps/cloud/webapps/?embed=1"

    @Test fun `name-not-resolved, disconnected, timeout and connect failures serve the cache once`() {
        for (c in listOf(WebViewClient.ERROR_HOST_LOOKUP, WebViewClient.ERROR_UNKNOWN, WebViewClient.ERROR_TIMEOUT, WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_IO)) {
            assertTrue("code $c", OfflineFallback.shouldServeCache(c, url, null))
            assertFalse("second failure of the cached attempt shows the error page, code $c", OfflineFallback.shouldServeCache(c, url, url))
        }
    }

    @Test fun `a missed lookup retries the network with backoff before any fallback`() {
        val c = WebViewClient.ERROR_HOST_LOOKUP
        assertEquals(1_000L, OfflineFallback.retryDelayMs(c, url, 0, null))
        assertEquals(3_000L, OfflineFallback.retryDelayMs(c, url, 1, null))
        assertEquals(8_000L, OfflineFallback.retryDelayMs(c, url, 2, null))
        assertEquals(null, OfflineFallback.retryDelayMs(c, url, 3, null))
        assertEquals(null, OfflineFallback.retryDelayMs(c, url, 0, url))
        assertEquals(null, OfflineFallback.retryDelayMs(WebViewClient.ERROR_BAD_URL, url, 0, null))
    }

    @Test fun `a page that answered badly is not an offline case`() {
        assertFalse(OfflineFallback.isOfflineError(WebViewClient.ERROR_BAD_URL))
        assertFalse(OfflineFallback.isOfflineError(WebViewClient.ERROR_UNSUPPORTED_SCHEME))
    }

    @Test fun `banner reads offline copy with the time`() {
        assertTrue(OfflineFallback.bannerScript("13:03").contains("offline copy \u00b7 13:03"))
    }

    /** Fails on the old onReceivedError, which went straight to errorHtml for every main-frame error. */
    @Test fun `onReceivedError consults the offline fallback before the error page`() {
        val src = listOf("src/main/java", "app/src/main/java").map { File(it, "com/diegonmarcos/superapp/launcher/WebPageFragment.kt") }.first { it.exists() }.readText()
        val body = src.substringAfter("override fun onReceivedError(")
        val fallback = body.indexOf("OfflineFallback.shouldServeCache")
        val errorPage = body.indexOf("errorHtml(host")
        assertTrue("backoff retry missing", body.indexOf("OfflineFallback.retryDelayMs") in 1 until fallback)
        assertTrue("fallback missing", fallback > 0)
        assertTrue("fallback must come before errorHtml", fallback < errorPage)
        assertTrue(src.contains("LOAD_CACHE_ELSE_NETWORK"))
        assertEquals(1, Regex("fun onReceivedError\\(").findAll(src).count())
    }
}
