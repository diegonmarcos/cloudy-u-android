package com.diegonmarcos.superapp.bottomnav

import android.view.View
import com.google.android.material.appbar.AppBarLayout

/**
 * #2099 the View-side form of the shared hide, for the screens that draw their top bar from XML (a MaterialToolbar in an AppBarLayout
 * over a view with appbar_scrolling_view_behavior; Cloud Dialer's secondary activities). Under the fleet's scroll policy [Hide] the toolbar
 * scrolls away with the page (swipe down), the scrolling view takes its room, and it returns on a swipe up (enterAlways); under
 * any other policy (scroll-hide turned off in the app's nav UI settings) it stays where it is, as every other app's bars do. Call it
 * from onResume: the setting can change while the activity is away.
 */
public object ChromeAppBar {
    /** The AppBarLayout scroll flags a toolbar wears under [policy]: scrolls away and returns only when the fleet hides on scroll. */
    public fun scrollFlagsFor(policy: ChromeScrollPolicy): Int =
        if (policy == ChromeScrollPolicy.Hide) AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL or AppBarLayout.LayoutParams.SCROLL_FLAG_ENTER_ALWAYS else 0

    /** [toolbar] (a direct child of an AppBarLayout) follows the settings in force for this app. */
    public fun follow(toolbar: View) {
        follow(toolbar, resolveNavUi(NavUiDecl.DEFAULT, NavUiPrefs.of(toolbar.context)).scrollPolicy())
    }

    /** [toolbar] under an explicit [policy] (the settings' answer; tests). */
    public fun follow(toolbar: View, policy: ChromeScrollPolicy) {
        val lp = toolbar.layoutParams as? AppBarLayout.LayoutParams ?: return
        val flags = scrollFlagsFor(policy)
        if (lp.scrollFlags != flags) { lp.scrollFlags = flags; toolbar.layoutParams = lp }
    }
}
