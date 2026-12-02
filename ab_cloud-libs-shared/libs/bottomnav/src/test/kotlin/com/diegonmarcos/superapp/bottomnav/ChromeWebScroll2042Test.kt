package com.diegonmarcos.superapp.bottomnav

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * #2042 the WebView scroll bridge owns the View's ONE touch and ONE scroll-change slot. A host that set its own touch listener after
 * [ChromeWebScroll.attach] (Cloud Me's pull-to-refresh probe) replaced the bridge: no finger was seen, every scroll was dropped as
 * "untouched" and no bar ever hid on that page. Now attach re-installs the bridge on every call and a host chains its handling with
 * [ChromeWebScroll.hostTouch]. Events go through the WebView's real listener slots (dispatchTouchEvent, scrollTo).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChromeWebScroll2042Test {
    private fun slot(v: View, field: String): Any? {
        val info = View::class.java.getDeclaredMethod("getListenerInfo").apply { isAccessible = true }.invoke(v)
        return info.javaClass.getDeclaredField(field).apply { isAccessible = true }.get(info)
    }

    private fun touch(w: WebView, action: Int, y: Float, t0: Long) {
        val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), action, 100f, y, 0)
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

    @Test fun `a host touch handler chained with hostTouch keeps the bridge, runs after it on every event, and the bars hide and come back`() {
        val w = WebView(RuntimeEnvironment.getApplication())
        val c = hiding()
        ChromeWebScroll.attach(w, c)
        val seen = ArrayList<Int>()
        ChromeWebScroll.hostTouch(w) { _, e -> seen += e.actionMasked; false }
        ChromeWebScroll.attach(w, c)   // a recomposition
        assertSame("the touch slot holds the bridge", ChromeWebScroll.bridgeOf(w), slot(w, "mOnTouchListener"))
        assertSame("the scroll-change slot holds the bridge", ChromeWebScroll.bridgeOf(w), slot(w, "mOnScrollChangeListener"))
        readDown(w)
        assertTrue("a downward read hides the chrome", c.hidden)
        assertEquals("the host saw every event of the gesture", listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP), seen)
        readUp(w)
        assertFalse("an upward read brings the chrome back", c.collapsed)
    }

    @Test fun `a listener set over the bridge is undone by the next attach, and the bars hide again`() {
        val w = WebView(RuntimeEnvironment.getApplication())
        val c = hiding()
        ChromeWebScroll.attach(w, c)
        w.setOnTouchListener { _, _ -> false }   // the #1947 probe as it was written
        assertNotSame(ChromeWebScroll.bridgeOf(w), slot(w, "mOnTouchListener"))
        readDown(w)
        assertFalse("with the bridge replaced no scroll reaches the chrome (the #2042 bug)", c.collapsed)
        ChromeWebScroll.attach(w, c)   // the next composition
        assertSame(ChromeWebScroll.bridgeOf(w), slot(w, "mOnTouchListener"))
        w.scrollTo(0, 0)
        readDown(w)
        assertTrue("the healed bridge hides the chrome", c.hidden)
    }

    @Test fun `a second hostTouch replaces the first, so a kept WebView re-attached by a new composition does not stack them`() {
        val w = WebView(RuntimeEnvironment.getApplication())
        ChromeWebScroll.attach(w, hiding())
        var a = 0; var b = 0
        ChromeWebScroll.hostTouch(w) { _, _ -> a++; false }
        ChromeWebScroll.hostTouch(w) { _, _ -> b++; false }
        touch(w, MotionEvent.ACTION_DOWN, 100f, SystemClock.uptimeMillis())
        assertEquals(0, a); assertEquals(1, b)
    }
}
