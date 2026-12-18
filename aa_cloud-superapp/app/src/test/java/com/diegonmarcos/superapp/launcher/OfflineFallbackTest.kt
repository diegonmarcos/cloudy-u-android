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
        assertTrue("fallback missing", fallback > 0)
        assertTrue("fallback must come before errorHtml", fallback < errorPage)
        assertTrue(src.contains("LOAD_CACHE_ELSE_NETWORK"))
        assertEquals(1, Regex("fun onReceivedError\\(").findAll(src).count())
    }
}
