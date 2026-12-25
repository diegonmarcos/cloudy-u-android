package com.diegonmarcos.cloudlib.webengine

import android.webkit.WebView
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.WebProfile
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** #2359 parity of the moved WebView code: both hosts keep exactly their libs:web-core settings, and the moved pages are unchanged. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HostParityTest {
    private fun settings(w: WebView) = with(w.settings) {
        listOf(javaScriptEnabled, domStorageEnabled, allowFileAccess, allowContentAccess, mixedContentMode, mediaPlaybackRequiresUserGesture,
            builtInZoomControls, cacheMode, javaScriptCanOpenWindowsAutomatically, userAgentString)
    }

    @Test fun `the host steps change no setting for the SuperApp page or the Browser tab`() {
        val ctx = RuntimeEnvironment.getApplication()
        for (profile in listOf(WebProfile.APP_PAGE, WebProfile.BROWSER)) {
            val plain = CloudWeb.create(ctx, profile)
            val hosted = CloudWeb.create(ctx, profile, prepare = { NamedProfiles.bind(it, null) })
            ServiceWorkers.configure(null)
            WebDownloads.attach(hosted)
            assertEquals(profile.name, settings(plain), settings(hosted))
        }
    }

    @Test fun `the moved error pages read as before`() {
        assertEquals("<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><body style='font-family:sans-serif;background:#1A0033;color:#fff;padding:24px'>" +
            "<h2>This page keeps stopping</h2><p>The page on <b>a.b</b> made the browser's renderer stop several times in a minute, so it was not loaded again.</p><p>Pull down or use Reload to try once more.</p>",
            ErrorPages.rendererStopped("a.<b"))
        val mesh = ErrorPages.loadError("paca", "x", publicHost = false)
        assert(mesh.contains("Could not load paca") && mesh.contains("WireGuard"))
        assert(ErrorPages.loadError("x.github.io", null, publicHost = true).contains("Pull down to try again"))
    }
}
