package com.diegonmarcos.superapp.navbartop2

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.diegonmarcos.superapp.bottomnav.NavPage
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

/** #2271 a page declared `rowBreakBefore` starts the strip's second row: every page stays, the earlier ones on one line above the rest. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w480dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TwoRowStripTest {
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

    private fun top(id: String) = compose.onNodeWithTag(SecondRowTags.tab(id), useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y

    @Test fun `the pages from the break on are drawn on a second line`() {
        val pages = listOf("cloud", "torrent", "general", "about").map { NavPage(it, it, "folder", rowBreakBefore = it == "general") }
        compose.setContent { NavBarTopSecondRow(pages, "cloud", {}, dark = true) }
        compose.waitForIdle()
        pages.forEach { compose.onNodeWithTag(SecondRowTags.tab(it.id), useUnmergedTree = true).assertIsDisplayed() }
        assertEquals(top("cloud"), top("torrent"), 0.5f)
        assertEquals(top("general"), top("about"), 0.5f)
        assertTrue("the default row sits under the app row", top("general") > top("cloud"))
    }
}
