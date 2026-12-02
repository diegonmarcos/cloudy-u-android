package com.diegonmarcos.morpheus

import android.app.Application
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.CHROME_SINK_TAG
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2045 (follow-up of #2042) a Morpheus web tab (Workflows: Dagu, Boards: Paca) hides its chrome (the tab row with the Configs menu) on a downward scroll of the page and brings it back on an upward one,
 * like every page of the fleet. The real [MainActivity] runs here: its screen owns the fleet's ONE chrome collapse (NavChromeScroll,
 * published on the window's root View under CHROME_SINK_TAG) and bridges the WebView's scroll to it with libs:bottomnav ChromeWebScroll;
 * touch and scroll events go through the WebView's own listener slots.
 * Mutations: .github/workflows/webview-chrome-2045-mutation.yml (morpheus-unbridged, morpheus-tabs-pinned); fleet guard: cloud-android-webview-chrome-guard.py.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TabsScrollHide2045Test {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun webViews(v: View): List<WebView> = when (v) {
        is WebView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { webViews(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun web(): WebView = webViews(compose.activity.window.decorView).also { assertEquals("one page WebView on screen", 1, it.size) }.single()

    private fun collapse(): BottomNavCollapse {
        val c = compose.activity.window.decorView.rootView.getTag(CHROME_SINK_TAG) as? BottomNavCollapse
        assertNotNull("the screen owns the chrome collapse (NavChromeScroll)", c)
        return c!!
    }

    private fun touchSlot(v: View): Any? {
        val info = View::class.java.getDeclaredMethod("getListenerInfo").apply { isAccessible = true }.invoke(v)
        return info.javaClass.getDeclaredField("mOnTouchListener").apply { isAccessible = true }.get(info)
    }

    private fun touch(w: WebView, action: Int, y: Float, t0: Long) {
        val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), action, 200f, y, 0)
        w.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun readDown(w: WebView) {
        compose.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            touch(w, MotionEvent.ACTION_DOWN, 1200f, t0); touch(w, MotionEvent.ACTION_MOVE, 900f, t0)
            w.scrollTo(0, 400); touch(w, MotionEvent.ACTION_MOVE, 600f, t0); w.scrollTo(0, 800)
            touch(w, MotionEvent.ACTION_UP, 600f, t0)
        }
        compose.waitForIdle()
    }

    private fun readUp(w: WebView) {
        compose.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            touch(w, MotionEvent.ACTION_DOWN, 600f, t0); touch(w, MotionEvent.ACTION_MOVE, 900f, t0)
            w.scrollTo(0, 400); touch(w, MotionEvent.ACTION_MOVE, 1200f, t0); w.scrollTo(0, 0)
            touch(w, MotionEvent.ACTION_UP, 1200f, t0)
        }
        compose.waitForIdle()
    }

    private fun bars() = compose.onAllNodesWithTag(MainActivity.TABS_TAG, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun `a web tab hides the tab row on a downward scroll and shows it on an upward one`() {
        compose.waitForIdle()
        val w = web()
        val c = collapse()
        assertSame("the WebView's touch slot holds the scroll bridge", ChromeWebScroll.bridgeOf(w), touchSlot(w))
        assertEquals("the chrome is shown at rest", 1, bars())
        readDown(w)
        assertTrue("a downward scroll collapses the chrome", c.collapsed)
        assertEquals("a downward scroll hides the chrome", 0, bars())
        readUp(w)
        assertFalse("an upward scroll restores the chrome", c.collapsed)
        assertEquals("an upward scroll brings the chrome back", 1, bars())
    }

    @Test fun `the Morpheus screen never sets a listener over the bridge`() {
        val src = File("src/main/java/com/diegonmarcos/morpheus/MainActivity.kt").readText()
            .replace(Regex("\"(?:\\\\.|[^\"\\\\\\n])*\""), "\"\"")
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("(^|[^:])//.*"), "$1")
        assertTrue(src.contains("ChromeWebScroll.attach("))
        assertFalse(Regex("\\bsetOnTouchListener\\s*[({]").containsMatchIn(src))
        assertFalse(Regex("\\bsetOnScrollChangeListener\\s*[({]").containsMatchIn(src))
    }
}
