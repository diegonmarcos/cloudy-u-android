package com.diegonmarcos.superapp.bottomnav

import android.view.View
import org.robolectric.RuntimeEnvironment
import com.google.android.material.appbar.AppBarLayout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2099 an XML toolbar follows the fleet's scroll-hide setting: it scrolls away and returns under Hide, and stays put under every other policy. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChromeAppBar2099Test {
    private val hide = AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL or AppBarLayout.LayoutParams.SCROLL_FLAG_ENTER_ALWAYS

    private fun toolbar(): View {
        val ctx = android.view.ContextThemeWrapper(RuntimeEnvironment.getApplication(), com.google.android.material.R.style.Theme_Material3_DayNight)
        val bar = AppBarLayout(ctx)
        val tb = View(ctx)
        bar.addView(tb, AppBarLayout.LayoutParams(-1, 56))
        return tb
    }

    private fun flags(v: View) = (v.layoutParams as AppBarLayout.LayoutParams).scrollFlags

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

    @Test fun `a toolbar outside an AppBarLayout is left alone`() {
        val ctx = RuntimeEnvironment.getApplication()
        val v = View(ctx)
        ChromeAppBar.follow(v, ChromeScrollPolicy.Hide)
        assertEquals(null, v.layoutParams)
    }
}
