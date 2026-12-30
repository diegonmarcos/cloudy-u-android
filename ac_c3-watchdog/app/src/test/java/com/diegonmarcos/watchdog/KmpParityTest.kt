package com.diegonmarcos.watchdog

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.diegonmarcos.superapp.watchdog.WatchdogBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** #2463 parity of the Kotlin Multiplatform port: the same page, asset, bridge, web settings and palette names as the Android-only screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class KmpParityTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun webViews(v: View): List<WebView> = when (v) {
        is WebView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { webViews(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun theDashboardIsTheSamePageWithTheSameBridge() {
        compose.waitForIdle()
        val web = webViews(compose.activity.window.decorView).single()
        assertEquals("file:///android_asset/watchdog-app.html", shadowOf(web).lastLoadedUrl)
        compose.activity.assets.open(DASHBOARD_ASSET).use { assertNotEquals(-1, it.read()) }
        assertSame(compose.activity.bridge, shadowOf(web).getJavascriptInterface("AndroidWatchdog") as WatchdogBridge)
        assertFalse(web.settings.useWideViewPort)
        assertFalse(web.settings.loadWithOverviewMode)
    }

    @Test fun everyPaletteColourTheRootReadsByNameIsDeclared() {
        val names = listOf("kit_surface", "kit_surface_selected", "kit_text_primary", "kit_text_secondary", "kit_accent", "kit_hairline", "kit_tile_ink")
        val app = compose.activity
        for (name in names) assertNotEquals(name, 0, app.resources.getIdentifier(name, "color", app.packageName))
    }
}
