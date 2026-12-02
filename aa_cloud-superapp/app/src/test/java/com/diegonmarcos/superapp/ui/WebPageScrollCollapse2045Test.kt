package com.diegonmarcos.superapp.ui

import android.app.Application
import android.content.ComponentName
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.fragment.app.FragmentActivity
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.bottomnav.BottomNavIslandView
import com.diegonmarcos.superapp.bottomnav.BottomNavTags
import com.diegonmarcos.superapp.launcher.Sections
import com.diegonmarcos.superapp.launcher.WebPageFragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2045 (follow-up of #2042) the SuperApp's web pages (WebPageFragment: Lnktree and the declared web pages) fold the shell's bar on a
 * downward scroll (labels away, the island shrinks to its icons) and bring it back on an upward one, like every other page of this shell.
 * The SuperApp is a VIEW shell: its chrome is libs:bottomnav's BottomNavIslandView, driven by ShellBottomNav.configure's
 * collapseOnScrollIn(content), which measures every scroll inside the content host, a WebView's included; there is no Compose chrome
 * collapse here for ChromeWebScroll to feed, so the page is declared chrome=view-shell (webview-guard.json) and leaves the WebView's
 * listener slots to the shell's driver.
 *
 * The REAL page runs here: WebPageFragment added into the content host the shell configured exactly as ShellActivity does, its own
 * WebView (CloudWeb, inside its PullDownToRefresh box) scrolled through its own View scroll.
 * Mutation: .github/workflows/webview-chrome-2045-mutation.yml (superapp-scroll-unmeasured: the island no longer answers a scroll measured in the content host).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WebPageScrollCollapse2045Test {
    private val compose = createAndroidComposeRule<FragmentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, FragmentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private lateinit var nav: BottomNavIslandView

    private fun webViews(v: View): List<WebView> = when (v) {
        is WebView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { webViews(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** How many of the bar's items draw a label node (all of them unfolded, none folded). */
    private fun labels() = nav.items.count {
        compose.onAllNodesWithTag(BottomNavTags.label(it.id), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    /** activity_main's shape: the content host the shell configures, the island over it; the web page added into the host. */
    private fun showWebPage(): WebView {
        lateinit var w: WebView
        compose.runOnUiThread {
            val a = compose.activity
            val themed = ContextThemeWrapper(a, R.style.Theme_Superapp)
            nav = BottomNavIslandView(themed)
            val content = FrameLayout(themed).apply { id = View.generateViewId() }
            ShellBottomNav.configure(nav, Sections.defaultMode(), content)
            nav.selectedId = Sections.bottomNav().first().id
            val frame = FrameLayout(themed).apply {
                addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                addView(nav, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            }
            a.setContentView(frame)
            a.supportFragmentManager.beginTransaction().add(content.id, WebPageFragment.newInstance("")).commitNow()
        }
        compose.waitForIdle()
        compose.runOnUiThread {
            val found = webViews(compose.activity.window.decorView)
            assertEquals("the web page draws one WebView", 1, found.size)
            w = found.single()
        }
        return w
    }

    /**
     * The page's own View scroll, then the window's scroll notification as the frame after it delivers it on a phone
     * (ViewRootImpl.draw calls ViewTreeObserver.dispatchOnScrollChanged once a view scrolled). Robolectric draws no frame, and its
     * WebView has no content, so neither of the island driver's two channels (that frame's notification, or the direct listener it
     * puts on a view that can scroll) would fire here on its own; the notification is delivered by hand, exactly once per scroll.
     */
    private fun scrollPage(w: WebView, y: Int) {
        compose.runOnUiThread {
            w.scrollTo(0, y)
            assertEquals("the page did not scroll", y, w.scrollY)
            android.view.ViewTreeObserver::class.java.getDeclaredMethod("dispatchOnScrollChanged").apply { isAccessible = true }.invoke(w.viewTreeObserver)
        }
        compose.waitForIdle()
    }

    @Test fun `scrolling the web page down folds the shell's bar and scrolling back up restores it`() {
        val w = showWebPage()
        assertFalse("the bar started folded, so the scroll proves nothing", nav.collapsed)
        val all = labels()
        assertTrue("the bar draws its labels at rest", all > 0)
        scrollPage(w, 600)
        assertTrue("reading down the web page did not fold the shell's bar", nav.collapsed)
        assertEquals("the labels stayed while reading down", 0, labels())
        scrollPage(w, 0)
        assertFalse("reading back up the web page left the shell's bar folded", nav.collapsed)
        assertEquals("the labels did not come back", all, labels())
    }

    @Test fun `the web page leaves the WebView's listener slots to the shell's driver`() {
        val src = File("src/main/java/com/diegonmarcos/superapp/launcher/WebPageFragment.kt").readText()
            .replace(Regex("\"(?:\\\\.|[^\"\\\\\\n])*\""), "\"\"")
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("(^|[^:])//.*"), "$1")
        assertFalse(Regex("\\bsetOnTouchListener\\s*[({]").containsMatchIn(src))
        assertFalse(Regex("\\bsetOnScrollChangeListener\\s*[({]").containsMatchIn(src))
        assertFalse("a View shell has no Compose collapse to bridge to", src.contains("ChromeWebScroll.attach("))
    }
}
