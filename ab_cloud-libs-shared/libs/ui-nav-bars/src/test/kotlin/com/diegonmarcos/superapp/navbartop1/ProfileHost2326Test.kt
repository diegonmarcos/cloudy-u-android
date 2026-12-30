package com.diegonmarcos.superapp.navbartop1

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.diegonmarcos.superapp.bottomnav.AppProfileTags
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.navEntry
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbarbottom.BottomTags
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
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

/** #2326 Profile is a page inside the app's navigation host: the top bar reads "{App} / Profile", the bottom nav stays, Back returns. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProfileHost2326Test {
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

    private val sections = listOf(NavSection("files", "Files", "folder"), NavSection("apps", "Apps", "apps"))

    @androidx.compose.runtime.Composable
    private fun Shell() {
        var section by rememberSaveable { mutableStateOf("files") }
        NavBarTopFirstRowScaffold(
            title = section,
            hierarchy = titleHierarchy(sections.first { it.id == section }, null),
            sections = sections,
            onNavigate = { section = it.sectionId },
            onAccount = rememberAccountLauncher(),
            onConfigs = {},
            appName = "Cloud C3",
        ) {
            NavBarBottomHost(sections.map { navEntry(it.id, it.label, it.icon) }, section, { section = it.id }) {
                Text("page:$section", Modifier.fillMaxSize())
            }
        }
    }

    private fun profile() = compose.onAllNodesWithTag(AppProfileTags.ROOT).fetchSemanticsNodes()

    private fun openProfile() {
        compose.onNodeWithTag(TopFirstRowTags.SETTINGS).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(com.diegonmarcos.superapp.fleetconfigs.FleetSettingsTags.parent(com.diegonmarcos.superapp.fleetconfigs.FleetSettingsPage.Profile)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(AppProfileTags.ROOT).assertIsDisplayed()
    }

    @Test fun `the page renders between the top bar and the visible bottom nav`() {
        compose.setContent { Shell() }
        openProfile()
        compose.onNodeWithTag(TopFirstRowTags.ISLAND).assertTextContains("Profile", substring = true)
        for (tag in listOf(TopFirstRowTags.HOME, TopFirstRowTags.AI, TopFirstRowTags.SETTINGS, AppProfileTags.BACK, BottomTags.BAR)) compose.onNodeWithTag(tag).assertIsDisplayed()
        val page = compose.onNodeWithTag(AppProfileTags.ROOT).fetchSemanticsNode().boundsInRoot
        val bar = compose.onNodeWithTag(BottomTags.BAR).fetchSemanticsNode().boundsInRoot
        val top = compose.onNodeWithTag(TopFirstRowTags.ROW).fetchSemanticsNode().boundsInRoot
        assertTrue("the page starts under the top bar: $page vs $top", page.top >= top.bottom - 1f)
        assertTrue("the page ends above the bottom nav: $page vs $bar", page.bottom <= bar.top + 1f)
        assertTrue("no Close inside a navigation host", compose.onAllNodesWithTag(AppProfileTags.CLOSE).fetchSemanticsNodes().isEmpty())
    }

    @Test fun `Back and the bar's Back button return to the previous page`() {
        compose.setContent { Shell() }
        openProfile()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertTrue(profile().isEmpty())
        compose.onNodeWithText("page:files").assertIsDisplayed()
        openProfile()
        compose.onNodeWithTag(AppProfileTags.BACK).performClick()
        compose.waitForIdle()
        assertTrue(profile().isEmpty())
    }

    @Test fun `a tap on the bottom nav leaves the page and opens that section`() {
        compose.setContent { Shell() }
        openProfile()
        // the section already shown: only the bar itself can leave the page here
        compose.onNodeWithTag(BottomTags.item("files")).performClick()
        compose.waitForIdle()
        assertTrue(profile().isEmpty())
        openProfile()
        compose.onNodeWithTag(BottomTags.item("apps")).performClick()
        compose.waitForIdle()
        assertTrue(profile().isEmpty())
        compose.onNodeWithText("page:apps").assertIsDisplayed()
    }

    @Test fun `the open page and its tab survive recreation`() {
        val restore = StateRestorationTester(compose)
        restore.setContent { Shell() }
        openProfile()
        compose.onNodeWithTag(AppProfileTags.tab("sources")).performScrollTo().performClick()
        compose.waitForIdle()
        restore.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithTag(AppProfileTags.tab("sources")).assertIsSelected()
    }
}
