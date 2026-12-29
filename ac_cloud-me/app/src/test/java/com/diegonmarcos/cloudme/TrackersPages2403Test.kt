package com.diegonmarcos.cloudme

import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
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
 * with an index on top. (Money's parts became the hero switch of #2409: MoneyPage2409Test.) Mutations of the declaration and the sources:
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
        assertEquals(21, sections.size)
        assertEquals(listOf("Trackers", "Plan", "Performance"), sections.map { it.group }.distinct())
        show("trk-health")
        for (d in sections) {
            compose.onNodeWithTag("me:health:section:${d.id}", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("me:health:index:${d.id}").assertDoesNotExist()
        }
        val groups = sections.groupBy { it.group }.values.map { g -> g.map { top("me:health:section:${it.id}") } }
        groups.zipWithNext { above, below -> assertTrue("the chapters are not drawn in the declared order", above.max() < below.min()) }
        compose.onNodeWithTag(SecondRowTags.tab("tracked")).assertDoesNotExist()
    }

    // #2471 the top menu: Pers > Trackers > Health, the chapters and every section; the old Record id opens inside Performance
    @Test fun `the top menu lists every page of the declared tree and a leaf opens its section`() {
        show("trk-health")
        compose.onNodeWithTag("me:health:menu").performClick()
        compose.waitForIdle()
        for (id in listOf("pers", "trackers", "trk-health", "group:Trackers", "group:Plan", "group:Performance") + sections.map { it.id }) {
            compose.onNodeWithTag("me:health:menu:$id").assertExists()
        }
        compose.onNodeWithTag("me:health:menu:gym").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("me:health:open:gym", useUnmergedTree = true).assertExists()
    }

    @Test fun `an old Record link opens the record inside Performance`() {
        show("health-profile")
        compose.onNodeWithTag("me:health:open:health-profile", useUnmergedTree = true).assertExists()
        assertEquals("Performance", sections.first { it.id == "health-profile" }.group)
    }

    @Test fun `a deep link to an old subpage id opens the Health page with that tile open`() {
        show("workout")
        compose.onNodeWithTag("me:health:section:workout", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("me:health:open:workout", useUnmergedTree = true).assertExists()
    }
}
