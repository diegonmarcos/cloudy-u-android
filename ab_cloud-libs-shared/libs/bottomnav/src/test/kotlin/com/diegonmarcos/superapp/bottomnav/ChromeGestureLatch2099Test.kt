package com.diegonmarcos.superapp.bottomnav

import android.os.SystemClock
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.ScrollView
import android.view.View
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * #2099 (owner report: the SuperApp's bars came back during the same held drag when it reversed, unlike every other fleet app) THE
 * scroll-hide gesture rule, one state machine in libs:bottomnav, read by the Compose chrome and the View island alike:
 *  - a downward scroll hides the bars;
 *  - while that finger is still down, scrolling back up does NOT bring them back, nor does that gesture's fling;
 *  - they come back only on a NEW gesture: the finger lifted, then a new scroll up.
 * The machine ([BottomNavCollapse] under [ChromeScrollPolicy.Hide]) is driven through the lib's one finger watcher ([ChromeTouchWatch]),
 * and the island ([BottomNavIslandView]) is driven through its window-touch feed and its two scroll channels (the View offset and the
 * Compose nested scroll), which before #2099 applied a stateless rule (collapseFor) that revealed on any upward delta.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChromeGestureLatch2099Test {
    private val finger = NestedScrollSource.UserInput
    private val fling = NestedScrollSource.Fling

    private fun machine() = BottomNavCollapse().apply { policy = ChromeScrollPolicy.Hide }

    // ── the state machine, through the shared finger watcher ──

    @Test fun `down then up in the same touch stays hidden`() {
        val c = machine(); val w = ChromeTouchWatch(c)
        w.onDown(100f, 900f)
        w.onMove(100f, 600f, SLOP); c.onScrollDelta(300f)          // the finger travels up the screen: the page reads down
        assertTrue("a downward scroll did not hide the bars", c.hidden)
        c.onScrollDelta(-200f)                                     // the same finger reverses: the page reads back up
        assertTrue("an upward scroll in the touch that hid the bars brought them back", c.hidden)
        w.onMove(100f, 900f + 4 * SLOP, SLOP)                      // and past where it started: a scroll up by the finger itself
        assertTrue("the held finger dragging down the screen brought the bars back", c.hidden)
        w.onUp()
        assertTrue("lifting the finger alone brought the bars back", c.hidden)
    }

    @Test fun `release then a scroll up in a new touch reveals`() {
        val c = machine(); val w = ChromeTouchWatch(c)
        w.onDown(100f, 900f); c.onScrollDelta(300f); w.onUp()
        assertTrue(c.hidden)
        w.onDown(100f, 400f); c.onScrollDelta(-120f)
        assertFalse("a scroll up in a new touch did not bring the bars back", c.hidden)
        assertEquals(ChromeScrollState.Default, c.state)
    }

    @Test fun `a new touch dragging down the screen reveals even when the page has nothing left to scroll`() {
        val c = machine(); val w = ChromeTouchWatch(c)
        w.onDown(100f, 900f); c.onScrollDelta(300f); w.onUp()
        w.onDown(100f, 400f)
        w.onMove(100f, 400f + SLOP / 2, SLOP)
        assertTrue("a move inside the slop is not a scroll", c.hidden)
        w.onMove(100f, 400f + 3 * SLOP, SLOP)
        assertFalse("a new touch dragging down the screen did not bring the bars back", c.hidden)
    }

    @Test fun `a sideways drag in a new touch is not a scroll up`() {
        val c = machine(); val w = ChromeTouchWatch(c)
        w.onDown(100f, 900f); c.onScrollDelta(300f); w.onUp()
        w.onDown(100f, 400f); w.onMove(100f + 10 * SLOP, 400f + 3 * SLOP, SLOP)
        assertTrue("a mostly horizontal drag (a pager swipe) brought the bars back", c.hidden)
    }

    @Test fun `a new touch that scrolls down keeps them hidden and its own reversal cannot reveal`() {
        val c = machine(); val w = ChromeTouchWatch(c)
        w.onDown(100f, 900f); c.onScrollDelta(300f); w.onUp()
        w.onDown(100f, 900f); c.onScrollDelta(200f)
        assertTrue(c.hidden)
        c.onScrollDelta(-200f)
        assertTrue("the second touch's own reversal brought the bars back", c.hidden)
        w.onUp(); w.onDown(100f, 400f); c.onScrollDelta(-50f)
        assertFalse("the third touch's scroll up did not bring them back", c.hidden)
    }

    @Test fun `the fling of the touch that hid the bars never reveals, the next touch does`() {
        val c = machine(); val w = ChromeTouchWatch(c)
        w.onDown(100f, 900f)
        c.onPreScroll(Offset(0f, -40f), finger)
        assertTrue("a nested downward drag did not hide the bars", c.hidden)
        c.onPreScroll(Offset(0f, 30f), finger)
        assertTrue("the same nested drag reversed brought the bars back", c.hidden)
        w.onUp()
        runBlocking { c.onPreFling(Velocity(0f, 2400f)) }
        c.onPreScroll(Offset(0f, 60f), fling)
        assertTrue("the upward fling of the touch that hid the bars brought them back", c.hidden)
        c.onScrollDelta(-80f)
        assertTrue("that fling's measured settle brought them back", c.hidden)
        w.onDown(100f, 400f)
        c.onPreScroll(Offset(0f, 25f), finger)
        assertFalse("the next touch's scroll up did not bring the bars back", c.hidden)
    }

    @Test fun `a lost lift is closed by the next finger-down`() {
        val c = machine(); val w = ChromeTouchWatch(c)
        w.onDown(100f, 900f); c.onScrollDelta(300f)
        // #1483 the UP never reached the watcher (an embedded View list took the stream); the next down is a new gesture
        w.onDown(100f, 400f); c.onScrollDelta(-60f)
        assertFalse("the next touch counted as the one that hid the bars", c.hidden)
    }

    // ── the View shell's island reads the same machine ──

    private fun ev(action: Int, y: Float, down: Long): MotionEvent = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 120f, y, 0)

    private fun island(): BottomNavIslandView = BottomNavIslandView(RuntimeEnvironment.getApplication())

    private fun slop(v: View) = android.view.ViewConfiguration.get(v.context).scaledTouchSlop.toFloat()

    @Test fun `the island, a held drag on a Compose page reversed stays hidden, a new touch up reveals`() {
        val nav = island(); val t = SystemClock.uptimeMillis()
        nav.onWindowTouch(ev(MotionEvent.ACTION_DOWN, 900f, t))
        nav.composeScroll.onPreScroll(Offset(0f, -40f), finger)
        assertTrue("a downward scroll did not hide the island", nav.hidden)
        nav.composeScroll.onPreScroll(Offset(0f, 40f), finger)
        nav.onWindowTouch(ev(MotionEvent.ACTION_MOVE, 900f + 6 * slop(nav), t))
        assertTrue("the island came back during the same held drag", nav.hidden)
        nav.onWindowTouch(ev(MotionEvent.ACTION_UP, 900f + 6 * slop(nav), t))
        runBlocking { nav.composeScroll.onPreFling(Velocity(0f, 2400f)) }
        nav.composeScroll.onPreScroll(Offset(0f, 50f), fling)
        assertTrue("the island came back on the fling of the touch that hid it", nav.hidden)
        val t2 = SystemClock.uptimeMillis()
        nav.onWindowTouch(ev(MotionEvent.ACTION_DOWN, 400f, t2))
        nav.composeScroll.onPreScroll(Offset(0f, 30f), finger)
        assertFalse("a scroll up in a new touch did not bring the island back", nav.hidden)
    }

    @Test fun `the island, a held drag on a View page reversed stays hidden, a new touch up reveals`() {
        val ctx = RuntimeEnvironment.getApplication()
        val nav = island()
        val scroller = ScrollView(ctx).apply { addView(View(ctx).apply { minimumHeight = 6000 }, FrameLayout.LayoutParams(1080, 6000)) }
        val content = FrameLayout(ctx).apply { addView(scroller, FrameLayout.LayoutParams(1080, 1080)) }
        nav.collapseOnScrollIn(content)
        content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        content.layout(0, 0, 1080, 1080)
        val t = SystemClock.uptimeMillis()
        nav.onWindowTouch(ev(MotionEvent.ACTION_DOWN, 900f, t))
        scroller.scrollTo(0, 800); assertEquals("the page did not scroll", 800, scroller.scrollY)
        assertTrue("a downward scroll of the View page did not hide the island", nav.hidden)
        scroller.scrollTo(0, 300)
        nav.onWindowTouch(ev(MotionEvent.ACTION_MOVE, 900f + 6 * slop(nav), t))
        assertTrue("the island came back during the same held drag on a View page", nav.hidden)
        nav.onWindowTouch(ev(MotionEvent.ACTION_CANCEL, 900f + 6 * slop(nav), t))
        assertTrue("a cancelled touch brought the island back by itself", nav.hidden)
        nav.onWindowTouch(ev(MotionEvent.ACTION_DOWN, 400f, SystemClock.uptimeMillis()))
        scroller.scrollTo(0, 100)
        assertFalse("a scroll up in a new touch did not bring the island back", nav.hidden)
    }

    private companion object { const val SLOP = 16f }
}
