package com.diegonmarcos.clouddrive.sync

import android.app.Application
import android.content.ComponentName
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import com.diegonmarcos.superapp.bottomnav.ChromeScrollPolicy
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File

/**
 * #2045 (follow-up of #2042) Git ▸ Open repo on web: the viewer's bar (close, title, menu) hides on a downward scroll of the repository
 * page and comes back on an upward one, like the nav chrome of every other page. The viewer is a full-screen dialog over the app's bars, so
 * it keeps its own chrome collapse and bridges the WebView's scroll to it with libs:bottomnav ChromeWebScroll. The real [RepoWebViewer]
 * runs here; touch and scroll events go through the WebView's own listener slots.
 * Mutations: .github/workflows/webview-chrome-2045-mutation.yml (drive-unbridged, drive-bar-pinned, drive-no-restore); fleet guard: cloud-android-webview-chrome-guard.py.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
class RepoWebScrollHide2045Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private fun webViews(v: View): List<WebView> = when (v) {
        is WebView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { webViews(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** The viewer's WebView, in the dialog's own window. */
    private fun web(): WebView {
        val d = ShadowDialog.getLatestDialog()
        assertNotNull("the viewer is a dialog", d)
        return webViews(d.window!!.decorView).also { assertEquals("one page WebView in the viewer", 1, it.size) }.single()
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

    private fun bars() = compose.onAllNodesWithTag(RepoWebMenu.BAR, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun `the repository web viewer hides its bar on a downward scroll and shows it on an upward one`() {
        val c = BottomNavCollapse().apply { policy = ChromeScrollPolicy.Hide }
        compose.setContent {
            CompositionLocalProvider(LocalNavChromeCollapse provides c) {
                MaterialTheme { RepoWebViewer("https://example.invalid/repo") {} }
            }
        }
        compose.waitForIdle()
        val w = web()
        assertSame("the WebView's touch slot holds the scroll bridge", ChromeWebScroll.bridgeOf(w), touchSlot(w))
        assertEquals("the bar is shown at rest", 1, bars())
        readDown(w)
        assertEquals("a downward scroll hides the bar", 0, bars())
        assertTrue("the shell's chrome is hidden with it", c.hidden)
        readUp(w)
        assertEquals("an upward scroll brings the bar back", 1, bars())
    }

    @Test fun `closing the viewer gives the app its chrome back`() {
        val c = BottomNavCollapse().apply { policy = ChromeScrollPolicy.Hide }
        val open = androidx.compose.runtime.mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalNavChromeCollapse provides c) {
                MaterialTheme { if (open.value) RepoWebViewer("https://example.invalid/repo") { open.value = false } }
            }
        }
        compose.waitForIdle()
        readDown(web())
        assertTrue("reading down in the viewer hid the chrome", c.hidden)
        compose.runOnUiThread { open.value = false }
        compose.waitForIdle()
        assertFalse("the app's bars are back once the viewer is closed", c.collapsed)
    }

    @Test fun `the viewer never sets a listener over the bridge`() {
        val src = File("src/main/java/com/diegonmarcos/clouddrive/sync/RepoWebViewer.kt").readText()
            .replace(Regex("\"(?:\\\\.|[^\"\\\\\\n])*\""), "\"\"")
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("(^|[^:])//.*"), "$1")
        assertTrue("the viewer attaches its WebView to its chrome", src.contains("ChromeWebScroll.attach("))
        assertFalse(Regex("\\bsetOnTouchListener\\s*[({]").containsMatchIn(src))
        assertFalse(Regex("\\bsetOnScrollChangeListener\\s*[({]").containsMatchIn(src))
    }
}
