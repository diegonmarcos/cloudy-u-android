package com.diegonmarcos.cloudlib.localserve

import android.app.Application
import android.content.ComponentName
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.ChromeScrollPolicy
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier

/** A served page on disk (the Editor's Served mode serves its folder over loopback). */
private val PAGE: java.io.File by lazy {
    java.io.File.createTempFile("served2045", "").let { it.delete(); it.mkdirs(); java.io.File(it, "index.html") }
        .also { it.writeText("<html><body>" + "<p>line</p>".repeat(400) + "</body></html>") }
}

/**
 * #2045 (follow-up of #2042) the Editor's Served mode page (ServedPage, Cloud Drive) hides the nav chrome on a downward scroll and brings it back on an upward one, like every other
 * page of the fleet. The page is a WebView: its scroll reaches no Compose nested-scroll connection, so it is bridged to the shell's ONE
 * collapse with libs:bottomnav ChromeWebScroll. The real page composable runs here under the collapse the shell provides; touch and
 * scroll events go through the WebView's own listener slots.
 * Mutations: .github/workflows/webview-chrome-2045-mutation.yml (served-unbridged, served-no-restore); fleet guard: cloud-android-webview-chrome-guard.py.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ServedPageScrollHide2045Test {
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

    private fun web(): WebView = webViews(compose.activity.window.decorView).also { assertEquals("one page WebView on screen", 1, it.size) }.single()

    private fun touchSlot(v: View): Any? {
        val info = View::class.java.getDeclaredMethod("getListenerInfo").apply { isAccessible = true }.invoke(v)
        return info.javaClass.getDeclaredField("mOnTouchListener").apply { isAccessible = true }.get(info)
    }

    private fun touch(w: WebView, action: Int, y: Float, t0: Long) {
        val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), action, 200f, y, 0)
        w.dispatchTouchEvent(e)
        e.recycle()
    }

    /** A finger travelling UP the screen while the page scrolls down (reading down), then lifting. */
    private fun readDown(w: WebView) {
        compose.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            touch(w, MotionEvent.ACTION_DOWN, 1200f, t0); touch(w, MotionEvent.ACTION_MOVE, 900f, t0)
            w.scrollTo(0, 400); touch(w, MotionEvent.ACTION_MOVE, 600f, t0); w.scrollTo(0, 800)
            touch(w, MotionEvent.ACTION_UP, 600f, t0)
        }
        compose.waitForIdle()
    }

    /** A new finger travelling DOWN the screen (reading up), the page scrolling back to its top. */
    private fun readUp(w: WebView) {
        compose.runOnUiThread {
            val t0 = SystemClock.uptimeMillis()
            touch(w, MotionEvent.ACTION_DOWN, 600f, t0); touch(w, MotionEvent.ACTION_MOVE, 900f, t0)
            w.scrollTo(0, 400); touch(w, MotionEvent.ACTION_MOVE, 1200f, t0); w.scrollTo(0, 0)
            touch(w, MotionEvent.ACTION_UP, 1200f, t0)
        }
        compose.waitForIdle()
    }

    private fun hiding() = BottomNavCollapse().apply { policy = ChromeScrollPolicy.Hide }

    private fun show(c: BottomNavCollapse) {
        compose.setContent { CompositionLocalProvider(LocalNavChromeCollapse provides c) { MaterialTheme { ServedPage(PAGE, Modifier.fillMaxSize()) } } }
        compose.waitForIdle()
    }

    @Test fun `a served page hides the nav chrome on a downward scroll and shows it on an upward one`() {
        val c = hiding()
        show(c)
        val w = web()
        assertSame("the WebView's touch slot holds the scroll bridge", ChromeWebScroll.bridgeOf(w), touchSlot(w))
        assertFalse("the chrome is full at rest", c.collapsed)
        readDown(w)
        assertTrue("a downward scroll hides the chrome", c.hidden)
        readUp(w)
        assertFalse("an upward scroll brings the chrome back", c.collapsed)
    }

    @Test fun `a served page opens with the chrome in full`() {
        val c = hiding()
        c.onFinger(true); c.onDragDelta(1f)   // the previous page left the chrome hidden
        assertTrue(c.hidden)
        show(c)
        assertFalse("the page opens with every bar shown", c.collapsed)
    }

    @Test fun `the served page never sets a listener over the bridge`() {
        val src = java.io.File("src/main/java/com/diegonmarcos/cloudlib/localserve/ServedPage.kt").readText()
            .replace(Regex("\"(?:\\\\.|[^\"\\\\\\n])*\""), "\"\"")
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("(^|[^:])//.*"), "$1")
        assertTrue("the page attaches its WebView to the chrome", src.contains("ChromeWebScroll.attach("))
        assertFalse("a touch listener set over the bridge", Regex("\\bsetOnTouchListener\\s*[({]").containsMatchIn(src))
        assertFalse("a scroll listener set over the bridge", Regex("\\bsetOnScrollChangeListener\\s*[({]").containsMatchIn(src))
    }
}
