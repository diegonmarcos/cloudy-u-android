package com.diegonmarcos.superapp.ui

import androidx.compose.ui.Modifier
import android.app.Application
import android.content.ComponentName
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.fragment.app.FragmentActivity
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.bottomnav.BottomNavIslandView
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.PageTabsImpl
import com.diegonmarcos.superapp.bottomnav.PageTabsTags
import com.diegonmarcos.superapp.launcher.Sections
import org.junit.Assert.assertEquals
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

/**
 * #2099 (owner report, Cloud page): a swipe down hides EVERY bar and gives their room to the page. The shell's content host reserves
 * the toolbar island's room above and the bottom island's below (activity_main: shell_top_inset / 92dp); under the shared hide state
 * that room is released (the content's bounds GROW by exactly the bars' heights) and the child-page pills (shared PageTabs) are not
 * drawn; a swipe up restores all of it. The REAL ShellBottomNav.configure wires it, as ShellActivity does.
 * Mutations: .github/workflows/webview-chrome-2045-mutation.yml legs superapp-room-kept (no room release) and superapp-pills-stay.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChromeRoomRelease2099Test {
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

    private val topRoom = 120
    private val bottomRoom = 276
    private lateinit var nav: BottomNavIslandView
    private lateinit var content: FrameLayout
    private lateinit var overlay: FrameLayout
    private val pages = listOf(NavPage("app", "APP", "apps"), NavPage("web", "WEBAPP", "language"), NavPage("setup", "SETUP", "settings"))

    private fun show() {
        compose.runOnUiThread {
            val themed = ContextThemeWrapper(compose.activity, R.style.Theme_Superapp)
            nav = BottomNavIslandView(themed)
            content = FrameLayout(themed).apply { setPadding(0, topRoom, 0, bottomRoom); clipToPadding = false }
            overlay = FrameLayout(themed).apply { setPadding(0, topRoom, 0, bottomRoom) }
            val topBar = View(themed)
            ShellBottomNav.configure(nav, Sections.defaultMode(), content, topBar, overlay)
            nav.selectedId = Sections.bottomNav().first().id
            val strip = ComposeView(themed).apply {
                setContent { PageTabsImpl(pages, "app", {}, modifier = Modifier, onReselect = {}, underTopChrome = false, insets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)) }
            }
            content.addView(strip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            compose.activity.setContentView(FrameLayout(themed).apply {
                addView(content, FrameLayout.LayoutParams(-1, -1)); addView(overlay, FrameLayout.LayoutParams(-1, -1))
                addView(topBar, FrameLayout.LayoutParams(-1, topRoom, Gravity.TOP))
                addView(nav, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            })
        }
        compose.waitForIdle()
    }

    private fun settle() {
        compose.runOnUiThread { org.robolectric.shadows.ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS) }
        compose.waitForIdle()
    }

    private fun pills() = pages.count {
        compose.onAllNodesWithTag(PageTabsTags.tab(it.id), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun `hiding the bars gives their room to the page and pulls the pills, showing them restores both`() {
        show()
        assertEquals("the pills draw at rest", pages.size, pills())
        compose.runOnUiThread { nav.collapsed = true }
        settle()
        assertTrue("the bars are away", nav.hidden)
        compose.runOnUiThread {
            assertEquals("the content kept the top bar's room", 0, content.paddingTop)
            assertEquals("the content kept the bottom bar's blank band", 0, content.paddingBottom)
            assertEquals("the overlay host kept the top room", 0, overlay.paddingTop)
            assertEquals("the overlay host kept the bottom band", 0, overlay.paddingBottom)
        }
        assertEquals("the child-page pills stayed while the bars are away", 0, pills())
        compose.runOnUiThread { nav.collapsed = false }
        settle()
        compose.runOnUiThread {
            assertEquals("the top room did not come back", topRoom, content.paddingTop)
            assertEquals("the bottom room did not come back", bottomRoom, content.paddingBottom)
            assertEquals("the overlay's rooms did not come back", topRoom to bottomRoom, overlay.paddingTop to overlay.paddingBottom)
        }
        assertEquals("the pills did not come back", pages.size, pills())
    }
}
