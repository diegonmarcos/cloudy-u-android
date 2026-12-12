package com.diegonmarcos.superapp.bottomnav

import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * #2099 an XML toolbar follows the fleet's scroll-hide setting: it scrolls away and returns under Hide, and stays put under every other policy.
 * The layout params here are a stand-in with AppBarLayout.LayoutParams' public `scrollFlags` field (the lib has no Material dependency).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChromeAppBar2099Test {
    class BarParams : ViewGroup.MarginLayoutParams(-1, 56) { @JvmField var scrollFlags: Int = 0 }

    private val hide = 0x1 or 0x4   // SCROLL_FLAG_SCROLL | SCROLL_FLAG_ENTER_ALWAYS, the values AppBarLayout.LayoutParams declares

    private fun toolbar(): View = View(RuntimeEnvironment.getApplication()).also { it.layoutParams = BarParams() }
    private fun flags(v: View) = (v.layoutParams as BarParams).scrollFlags

    @Test fun `scroll-hide on lets the toolbar scroll away and return`() {
        val tb = toolbar(); ChromeAppBar.follow(tb, ChromeScrollPolicy.Hide)
        assertEquals(hide, flags(tb))
    }

    @Test fun `scroll-hide off pins the toolbar, and turning it off later takes the flags back`() {
        val tb = toolbar(); ChromeAppBar.follow(tb, ChromeScrollPolicy.Hide)
        ChromeAppBar.follow(tb, ChromeScrollPolicy.Pinned)
        assertEquals(0, flags(tb))
        ChromeAppBar.follow(tb, ChromeScrollPolicy.Shrink)
        assertEquals("the Shrink policy never moves a toolbar either", 0, flags(tb))
    }

    @Test fun `a view without scroll flags is left alone`() {
        val v = View(RuntimeEnvironment.getApplication()).also { it.layoutParams = ViewGroup.LayoutParams(-1, 56) }
        ChromeAppBar.follow(v, ChromeScrollPolicy.Hide)
        assertEquals(56, v.layoutParams.height)
        ChromeAppBar.follow(View(RuntimeEnvironment.getApplication()), ChromeScrollPolicy.Hide)
    }
}
