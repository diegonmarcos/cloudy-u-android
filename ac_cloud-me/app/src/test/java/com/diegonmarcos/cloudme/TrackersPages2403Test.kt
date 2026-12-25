package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.diegonmarcos.superapp.navbartop2.SecondRowTags
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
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
 * #2403 Pers > Trackers, DRAWN: the row is Nav | Health | Money | Media; Health is one page holding every former subpage as a section, in order,
 * with an index on top; Money's Analytics and Statements are tabs in the page's own header. Mutations of the declaration and the sources:
 * test/test-trackers-2089.sh.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrackersPages2403Test {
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

    private val sections get() = Sections.details(RuntimeEnvironment.getApplication(), "pers").filter { it.tab == "trk-health" }

    private fun show(page: String) {
        val fetched: suspend (String) -> Result<Unit> = { Result.success(Unit) }
        compose.setContent {
            CompositionLocalProvider(LocalPageFetch provides fetched) {
                CloudKitTheme(KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Magenta, Color.Gray, Color.Black)) { SectionScreen("pers", page) }
            }
        }
        compose.waitForIdle()
    }

    private fun top(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y

    @Test fun `the Trackers row is Nav, Health, Money, Media and none of them has a strip below`() {
        val row = Sections.byId("pers")!!.nav.rowGroups().first { it.label == "Trackers" }.pages
        assertEquals(listOf("Nav", "Health", "Money", "Media"), row.map { it.label })
        assertTrue(row.all { it.pages.isEmpty() })
    }

    // #2408 the sections are tiles of the page itself (opening and parity: HealthBento2408Test); no index of chips
    @Test fun `Health is one page with every former subpage as a section, grouped in order, and no strip of them`() {
        assertEquals(20, sections.size)
        assertEquals(listOf("Trackers", "Plan", "Record"), sections.map { it.group }.distinct())
        show("trk-health")
        for (d in sections) {
            compose.onNodeWithTag("me:health:section:${d.id}", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("me:health:index:${d.id}").assertDoesNotExist()
        }
        val groups = sections.groupBy { it.group }.values.map { g -> g.map { top("me:health:section:${it.id}") } }
        groups.zipWithNext { above, below -> assertTrue("the chapters are not drawn in the declared order", above.max() < below.min()) }
        compose.onNodeWithTag(SecondRowTags.tab("tracked")).assertDoesNotExist()
    }

    @Test fun `a deep link to an old subpage id opens the Health page with that tile open`() {
        show("workout")
        compose.onNodeWithTag("me:health:section:workout", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("me:health:open:workout", useUnmergedTree = true).assertExists()
    }

    @Test fun `Money holds Analytics and Statements as tabs above its content`() {
        show("trk-money")
        compose.onNodeWithTag(SecondRowTags.tab("trk-money-analytics")).assertIsDisplayed().assertIsSelected()
        val tabs = compose.onNodeWithTag(SecondRowTags.tab("trk-money-statements")).fetchSemanticsNode().positionInRoot.y
        assertTrue("the tabs are not above the page content", tabs < compose.onNodeWithText("By category").fetchSemanticsNode().positionInRoot.y)
        compose.onNodeWithTag(SecondRowTags.tab("trk-money-statements")).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(SecondRowTags.tab("trk-money-statements")).assertIsSelected()
        compose.onNodeWithText("Statement 2026-12 (EUR)").assertExists()
    }

    @Test fun `a deep link to Statements opens that tab`() {
        show("trk-money-statements")
        compose.onNodeWithTag(SecondRowTags.tab("trk-money-statements")).assertIsSelected()
    }
}
