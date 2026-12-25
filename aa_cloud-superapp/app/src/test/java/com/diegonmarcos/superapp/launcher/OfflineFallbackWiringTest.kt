package com.diegonmarcos.superapp.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2148 / #2359 the host keeps consulting the shared fallback before the error page, and no web page of it can leave for another browser. */
class OfflineFallbackWiringTest {
    private val src = listOf("src/main/java", "app/src/main/java")
        .map { File(it, "com/diegonmarcos/superapp/launcher/WebPageFragment.kt") }.first { it.exists() }.readText()

    /** Fails on the old onReceivedError, which went straight to errorHtml for every main-frame error. */
    @Test fun `onReceivedError consults the offline fallback before the error page`() {
        val body = src.substringAfter("override fun onReceivedError(")
        val fallback = body.indexOf("OfflineFallback.shouldServeCache")
        val errorPage = body.indexOf("errorHtml(host")
        assertTrue("backoff retry missing", body.indexOf("OfflineFallback.retryDelayMs") in 1 until fallback)
        assertTrue("fallback missing", fallback > 0)
        assertTrue("fallback must come before errorHtml", fallback < errorPage)
        assertTrue(src.contains("LOAD_CACHE_ELSE_NETWORK"))
        assertEquals(1, Regex("fun onReceivedError\\(").findAll(src).count())
    }

    /** #2359 no unpinned intent is built here: links leave only through ShellActivity (embedded) or the package-pinned Cloud Browser. */
    @Test fun `the web apps host builds no external-browser intent`() {
        for (banned in listOf("ACTION_VIEW", "CustomTabs", "CloudWeb.openInCloudBrowser")) assertFalse(banned, src.contains(banned))
        assertTrue(src.contains("WebAppPolicy.route("))
    }
}
