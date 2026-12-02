package app.sterna.ui.message

import android.app.Application
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.ChromeScrollPolicy
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2045 (follow-up of #2042) a message body read inside the nav chrome (the two-pane inbox's reading pane) hides the first row and the
 * bars on a downward scroll and brings them back on an upward one, like every other page. The body is a WebView: its scroll reaches no
 * Compose nested-scroll connection, so [bodyFeedsChrome] bridges it to the shell's ONE collapse with libs:bottomnav ChromeWebScroll.
 * The behaviour half drives a WebView that, like BodyWebView, handles its own drags in onTouchEvent and reports in onScrollChanged
 * (overrides the bridge must not disturb), through its real listener slots; the wiring half holds EmailWebView on [bodyFeedsChrome] in
 * its factory, its update and its release into the pool.
 * Mutations: .github/workflows/webview-chrome-2045-mutation.yml (mail-unbridged, mail-pool-keeps-chrome).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BodyScrollHide2045Test {
    /** BodyWebView's shape: its own touch routing and scroll report, as overrides. */
    private class Body : WebView(RuntimeEnvironment.getApplication()) {
        val touches = ArrayList<Int>()
        var scrolls = 0
        override fun onTouchEvent(event: MotionEvent): Boolean { touches += event.actionMasked; return super.onTouchEvent(event) }
        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) { super.onScrollChanged(l, t, oldl, oldt); scrolls++ }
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
        val t0 = SystemClock.uptimeMillis()
        touch(w, MotionEvent.ACTION_DOWN, 1200f, t0); touch(w, MotionEvent.ACTION_MOVE, 900f, t0)
        w.scrollTo(0, 400); touch(w, MotionEvent.ACTION_MOVE, 600f, t0); w.scrollTo(0, 800)
        touch(w, MotionEvent.ACTION_UP, 600f, t0)
    }

    private fun readUp(w: WebView) {
        val t0 = SystemClock.uptimeMillis()
        touch(w, MotionEvent.ACTION_DOWN, 600f, t0); touch(w, MotionEvent.ACTION_MOVE, 900f, t0)
        w.scrollTo(0, 400); touch(w, MotionEvent.ACTION_MOVE, 1200f, t0); w.scrollTo(0, 0)
        touch(w, MotionEvent.ACTION_UP, 1200f, t0)
    }

    private fun hiding() = BottomNavCollapse().apply { policy = ChromeScrollPolicy.Hide }

    @Test fun `a message body hides the nav chrome on a downward scroll and shows it on an upward one, its own touch handling intact`() {
        val w = Body()
        val c = hiding()
        bodyFeedsChrome(w, c)
        assertSame("the body's touch slot holds the scroll bridge", ChromeWebScroll.bridgeOf(w), touchSlot(w))
        readDown(w)
        assertTrue("a downward scroll hides the chrome", c.hidden)
        assertEquals("the body's own onTouchEvent still sees every event", 4, w.touches.size)
        assertTrue("the body's own scroll report still runs", w.scrolls >= 2)
        readUp(w)
        assertFalse("an upward scroll brings the chrome back", c.collapsed)
    }

    @Test fun `a body released into the pool feeds no chrome`() {
        val w = Body()
        val c = hiding()
        bodyFeedsChrome(w, c)
        bodyFeedsChrome(w, null)
        readDown(w)
        assertFalse("an idle pooled body moves nobody's bars", c.collapsed)
    }

    private fun src(): String =
        listOf(File("src/main/kotlin/app/sterna/ui/message/MessageScreen.kt"), File("app/src/main/kotlin/app/sterna/ui/message/MessageScreen.kt"))
            .first { it.isFile }.readText()

    @Test fun `EmailWebView bridges its body in the factory, on every update and detaches it on release`() {
        val ms = src()
        val factory = ms.substringAfter("val webView = ReaderWebViews.pool.acquire(ctx)").substringBefore("update = { frame ->")
        assertTrue("the factory bridges the pooled body", factory.contains("bodyFeedsChrome(webView, chrome)"))
        val update = ms.substringAfter("update = { frame ->").substringBefore("onRelease = { frame ->")
        assertTrue("every update re-bridges the body", update.contains("bodyFeedsChrome(webView, chrome)"))
        val release = ms.substringAfter("onRelease = { frame ->").substringBefore("ReaderWebViews.pool.release(webView)")
        assertTrue("a released body is detached before it goes back to the pool", release.contains("bodyFeedsChrome(webView, null)"))
        assertTrue("the collapse is the shell's", ms.contains("val chrome = LocalNavChromeCollapse.current"))
        val code = ms.lines().filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }.joinToString("\n")
        assertFalse(Regex("\\bsetOnTouchListener\\s*[({]").containsMatchIn(code))
        assertFalse(Regex("\\bsetOnScrollChangeListener\\s*[({]").containsMatchIn(code))
    }
}
