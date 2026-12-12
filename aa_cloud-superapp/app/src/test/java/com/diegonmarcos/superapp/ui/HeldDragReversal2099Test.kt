package com.diegonmarcos.superapp.ui

import android.app.Application
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.launcher.Sections
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * #2099 (owner report) the SuperApp's scroll-to-hide behaves like every other fleet app: a downward drag hides the bars, and while that
 * finger is still down, dragging back up does NOT bring them back; they return only on a NEW gesture (the finger lifted, then a new
 * scroll up). Before the fix the shell's island applied a stateless rule (libs:bottomnav collapseFor) on both of its scroll channels and
 * revealed on the first upward delta of the same held drag.
 *
 * Real drags: MotionEvents dispatched through the window's content exactly as ShellActivity.dispatchTouchEvent does it (the island sees
 * the touch first, [com.diegonmarcos.superapp.bottomnav.BottomNavIslandView.onWindowTouch], then the window dispatches it), onto a REAL
 * page in the content host the shell configured (a ScrollView for the View pages, a KitPage LazyColumn for the KitComposeFragment pages).
 * The page itself scrolls; every reversal is checked to have really scrolled the page back, so a held-hidden bar is not a dead driver.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HeldDragReversal2099Test : ShellIslandHarness() {

    private var downAt = 0L
    private var at = 0L

    /** One touch event, routed as ShellActivity routes it. [gapMs] of time pass first (a held finger, a slow move). */
    private fun touch(action: Int, y: Float, gapMs: Long = 16) {
        compose.runOnUiThread { ShadowLooper.idleMainLooper(gapMs, TimeUnit.MILLISECONDS) }
        at = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downAt = at
        val e = MotionEvent.obtain(downAt, at, action, X, y, 0)
        compose.runOnUiThread {
            nav.onWindowTouch(e)
            frame.dispatchTouchEvent(e)
        }
        e.recycle()
        compose.waitForIdle()
    }

    /** A drag of the held finger from [from] to [to] in small steps. */
    private fun drag(from: Float, to: Float) {
        val steps = 8
        for (i in 1..steps) touch(MotionEvent.ACTION_MOVE, from + (to - from) * i / steps)
    }

    /** The room release that follows a hide settles (the island ignores the page's own resize meanwhile); a held finger waits it out. */
    private fun settle() { compose.runOnUiThread { ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS) }; compose.waitForIdle() }

    private fun scrollY(): Int = compose.runOnUiThread<Int> { scroller.scrollY }

    @Test fun `a held drag on a View page reversed keeps the bars hidden, a new touch scrolling up brings them back`() {
        showShellNav(Sections.bottomNav().first().id)
        givePageToScroll()
        assertFalse("the bars started hidden, so the drag proves nothing", nav.hidden)

        touch(MotionEvent.ACTION_DOWN, 1000f)
        drag(1000f, 200f)
        val deep = scrollY()
        assertTrue("the page did not scroll down under the finger", deep > 0)
        assertTrue("dragging the page down did not hide the bars", nav.hidden)
        settle()

        drag(200f, 700f)                                      // the SAME finger reverses
        assertTrue("the reversal did not scroll the page back up, so it proves nothing", scrollY() < deep)
        assertTrue("the bars came back during the same held drag (the SuperApp's #2099 defect)", nav.hidden)
        touch(MotionEvent.ACTION_UP, 700f, gapMs = 500)
        assertTrue("lifting the finger alone brought the bars back", nav.hidden)

        val before = scrollY()
        assertTrue("no room left to scroll up in the next touch", before > 0)
        touch(MotionEvent.ACTION_DOWN, 300f, gapMs = 300)
        drag(300f, 700f)
        assertTrue("the next touch did not scroll the page up", scrollY() < before)
        assertFalse("a scroll up in a new touch did not bring the bars back", nav.hidden)
        touch(MotionEvent.ACTION_UP, 700f, gapMs = 500)
    }

    @Test fun `a held drag dragged back past its start keeps the bars hidden, a new touch dragging down brings them back at the top`() {
        showShellNav(Sections.bottomNav().first().id)
        givePageToScroll()

        touch(MotionEvent.ACTION_DOWN, 1000f)
        drag(1000f, 400f)
        assertTrue("dragging the page down did not hide the bars", nav.hidden)
        settle()
        drag(400f, 1060f)                                     // back past where the finger started: the page is at its top again
        assertTrue("the bars came back while the finger that hid them was still down", nav.hidden)
        touch(MotionEvent.ACTION_UP, 1060f, gapMs = 500)
        assertTrue(nav.hidden)

        touch(MotionEvent.ACTION_DOWN, 300f, gapMs = 300)
        drag(300f, 700f)                                      // nothing left to scroll: the finger itself is the scroll up
        assertFalse("a new touch dragging down at the top did not bring the bars back", nav.hidden)
        touch(MotionEvent.ACTION_UP, 700f, gapMs = 500)
    }

    @Test fun `a held drag on a Compose page reversed keeps the bars hidden, a new touch scrolling up brings them back`() {
        showShellNav(Sections.bottomNav().first().id)
        val list = LazyListState()
        compose.runOnUiThread {
            val page = androidx.compose.ui.platform.ComposeView(themed).apply {
                setContent {
                    com.diegonmarcos.superapp.uikit.KitPage {
                        androidx.compose.foundation.lazy.LazyColumn(androidx.compose.ui.Modifier.fillMaxSize(), state = list) {
                            items(200) { androidx.compose.material3.Text("row $it", androidx.compose.ui.Modifier.padding(24.dp)) }
                        }
                    }
                }
            }
            content.addView(page, FrameLayout.LayoutParams(VIEWPORT_PX, VIEWPORT_PX))
        }
        compose.waitForIdle()
        fun position() = compose.runOnUiThread<Int> { list.firstVisibleItemIndex * 100_000 + list.firstVisibleItemScrollOffset }
        assertFalse(nav.hidden)

        touch(MotionEvent.ACTION_DOWN, 1000f)
        drag(1000f, 200f)
        val deep = position()
        assertTrue("the Compose page did not scroll down under the finger", deep > 0)
        assertTrue("dragging the Compose page down did not hide the bars", nav.hidden)
        settle()

        drag(200f, 700f)
        assertTrue("the reversal did not scroll the Compose page back up, so it proves nothing", position() < deep)
        assertTrue("the bars came back during the same held drag on a Compose page", nav.hidden)
        touch(MotionEvent.ACTION_UP, 700f, gapMs = 500)
        assertTrue("lifting the finger alone brought the bars back", nav.hidden)

        val before = position()
        touch(MotionEvent.ACTION_DOWN, 300f, gapMs = 300)
        drag(300f, 700f)
        assertTrue("the next touch did not scroll the Compose page up", position() < before)
        assertFalse("a scroll up in a new touch did not bring the bars back", nav.hidden)
        touch(MotionEvent.ACTION_UP, 700f, gapMs = 500)
    }

    /** The routing above is ShellActivity's own: its dispatchTouchEvent feeds the island before the window dispatches the touch. */
    @Test fun `the shell feeds the window's touch to the island's gesture rule`() {
        val src = File("src/main/java/com/diegonmarcos/superapp/ShellActivity.kt").readText()
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("(^|[^:])//.*"), "$1")
        val body = Regex("override fun dispatchTouchEvent\\(ev: android\\.view\\.MotionEvent\\): Boolean \\{(.*?)\\n    \\}", RegexOption.DOT_MATCHES_ALL)
            .find(src)?.groupValues?.get(1) ?: ""
        assertTrue("ShellActivity.dispatchTouchEvent is gone", body.isNotEmpty())
        val feed = body.indexOf("bottomNav.onWindowTouch(ev)")
        assertTrue("ShellActivity no longer feeds the window's touch to the island (the bars would come back mid-drag)", feed >= 0)
        assertTrue("the island must see the touch before the window dispatches it", feed < body.indexOf("super.dispatchTouchEvent(ev)"))
    }

    @org.junit.After
    fun dropSink() { com.diegonmarcos.superapp.uikit.KitScroll.connection = null }

    private companion object { const val X = 540f }
}
