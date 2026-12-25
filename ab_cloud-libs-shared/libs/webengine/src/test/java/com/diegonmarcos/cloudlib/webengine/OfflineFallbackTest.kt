package com.diegonmarcos.cloudlib.webengine

import android.webkit.WebViewClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
