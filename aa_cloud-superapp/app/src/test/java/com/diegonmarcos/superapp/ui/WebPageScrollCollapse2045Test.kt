package com.diegonmarcos.superapp.ui

import android.app.Application
import android.webkit.WebView
import android.widget.FrameLayout
import com.diegonmarcos.superapp.launcher.Sections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2045 (follow-up of #2042) the SuperApp's web pages (WebPageFragment: Lnktree and the declared web pages) collapse the shell's bar on a
 * downward scroll and restore it on an upward one, like every other page of this shell. The SuperApp is a VIEW shell: its chrome is
 * libs:bottomnav's BottomNavIslandView driven by ShellBottomNav.configure's collapseOnScrollIn(content), which measures every scroll inside
 * the content host, a WebView's included; there is no Compose chrome collapse here for libs:bottomnav ChromeWebScroll to feed, so the
 * page is declared chrome=view-shell (webview-guard.json) and must leave the WebView's listener slots to the shell's driver.
 * The island is the one ShellActivity configures (ShellIslandHarness); the WebView scrolls through its own View scroll.
 * Mutation: .github/workflows/webview-chrome-2045-mutation.yml (superapp-shell-unwired).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WebPageScrollCollapse2045Test : ShellIslandHarness() {

    @Test fun `a web page scrolled in the content host collapses the shell's bar and scrolling back restores it`() {
        showShellNav(Sections.bottomNav().first().id)
        lateinit var w: WebView
        compose.runOnUiThread {
            w = WebView(themed)
            content.addView(w, FrameLayout.LayoutParams(VIEWPORT_PX, VIEWPORT_PX))
            layOut(content)
        }
        compose.waitForIdle()
        assertFalse("the bar started collapsed, so the scroll proves nothing", nav.collapsed)
        compose.runOnUiThread { w.scrollTo(0, 600); assertEquals("the page did not scroll", 600, w.scrollY) }
        compose.waitForIdle()
        assertTrue("reading down a web page did not collapse the shell's bar", nav.collapsed)
        compose.runOnUiThread { w.scrollTo(0, 0) }
        compose.waitForIdle()
        assertFalse("reading back up a web page left the shell's bar collapsed", nav.collapsed)
    }

    @Test fun `the web page leaves the WebView's listener slots to the shell's driver`() {
        val src = File("src/main/java/com/diegonmarcos/superapp/launcher/WebPageFragment.kt").readText()
            .replace(Regex("\"(?:\\\\.|[^\"\\\\\\n])*\""), "\"\"")
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("(^|[^:])//.*"), "$1")
        assertFalse(Regex("\\bsetOnTouchListener\\s*[({]").containsMatchIn(src))
        assertFalse(Regex("\\bsetOnScrollChangeListener\\s*[({]").containsMatchIn(src))
        assertFalse("a View shell has no Compose collapse to bridge to", src.contains("ChromeWebScroll.attach("))
        assertTrue("WebPageFragment is a page of the shell's content host (a Fragment the shell swaps in)", src.contains("class WebPageFragment"))
    }
}
