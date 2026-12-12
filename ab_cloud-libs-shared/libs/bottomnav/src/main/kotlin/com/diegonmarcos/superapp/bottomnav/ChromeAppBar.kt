package com.diegonmarcos.superapp.bottomnav

import android.view.View

/**
 * #2099 the View-side form of the shared hide, for the screens that draw their top bar from XML (a MaterialToolbar in an AppBarLayout
 * over a view with appbar_scrolling_view_behavior; Cloud Dialer's secondary activities). Under the fleet's scroll policy [Hide] the toolbar
 * scrolls away with the page (swipe down), the scrolling view takes its room, and it returns on a swipe up (enterAlways); under
 * any other policy (scroll-hide turned off in the app's nav UI settings) it stays where it is, as every other app's bars do. Call it
 * from onResume: the setting can change while the activity is away.
 *
 * The flags are written through the public `scrollFlags` field of AppBarLayout.LayoutParams by name, so this lib compiles without
 * Material (apps that pin their dependency hashes would otherwise have to verify it for every lib that merely links bottomnav).
 */
public object ChromeAppBar {
    /** AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL */
    private const val SCROLL = 0x1
    /** AppBarLayout.LayoutParams.SCROLL_FLAG_ENTER_ALWAYS */
    private const val ENTER_ALWAYS = 0x4

    /** The AppBarLayout scroll flags a toolbar wears under [policy]: scrolls away and returns only when the fleet hides on scroll. */
    public fun scrollFlagsFor(policy: ChromeScrollPolicy): Int =
        if (policy == ChromeScrollPolicy.Hide) SCROLL or ENTER_ALWAYS else 0

    /** [toolbar] (a direct child of an AppBarLayout) follows the settings in force for this app. */
    public fun follow(toolbar: View) {
        follow(toolbar, resolveNavUi(NavUiDecl.DEFAULT, NavUiPrefs.of(toolbar.context)).scrollPolicy())
    }

    /** [toolbar] under an explicit [policy] (the settings' answer; tests). A view whose layout params carry no `scrollFlags` is left alone. */
    public fun follow(toolbar: View, policy: ChromeScrollPolicy) {
        val lp = toolbar.layoutParams ?: return
        val field = runCatching { lp.javaClass.getField("scrollFlags") }.getOrNull() ?: return
        val flags = scrollFlagsFor(policy)
        if (field.getInt(lp) != flags) { field.setInt(lp, flags); toolbar.layoutParams = lp }
    }
}
