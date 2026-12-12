package com.diegonmarcos.superapp.bottomnav

import androidx.compose.ui.Modifier
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #2099 the shared chrome hide state: the child-page pills (PageTabs) are chrome, so they leave with the bars and come back with them
 * on the window's [ChromeHideState] (the one a View shell's island writes) with NO per-app code, and the padding maths that
 * releases a bar's reserved room is exact at both ends.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChromeHide2099Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val pages = listOf(NavPage("app", "APP", "apps"), NavPage("web", "WEBAPP", "language"), NavPage("setup", "SETUP", "settings"))

    private fun pills() = pages.count {
        compose.onAllNodesWithTag(PageTabsTags.tab(it.id), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun `the page pills leave with the window's chrome and come back with it`() {
        lateinit var state: ChromeHideState
        compose.setContent {
            state = LocalView.current.chromeHideState()
            PageTabsImpl(pages, "app", {}, modifier = Modifier, onReselect = {}, underTopChrome = false, insets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0))
        }
        compose.waitForIdle()
        assertEquals("the pills draw at rest", pages.size, pills())
        compose.runOnUiThread { state.hidden = true }
        compose.waitForIdle()
        assertEquals("the pills stayed while the chrome is hidden", 0, pills())
        compose.runOnUiThread { state.hidden = false }
        compose.waitForIdle()
        assertEquals("the pills did not come back", pages.size, pills())
    }

    @Test fun `a reserved room is released to zero and restored exactly`() {
        assertEquals(92, animatedPadding(92, 0, 0f))
        assertEquals(46, animatedPadding(92, 0, 0.5f))
        assertEquals(0, animatedPadding(92, 0, 1f))
        assertEquals(92, animatedPadding(0, 92, 1f))
        assertEquals("a fraction past the ends is clamped", 0, animatedPadding(92, 0, 3f))
    }
}
