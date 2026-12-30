package com.diegonmarcos.superapp.navbartop1

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.fleetconfigs.FleetHomeTags
import com.diegonmarcos.superapp.fleetconfigs.FleetSettingsPage
import com.diegonmarcos.superapp.fleetconfigs.FleetSettingsTags
import com.diegonmarcos.superapp.fleetconfigs.FleetSourceTags
import com.diegonmarcos.superapp.fleetconfigs.FleetUiTags
import org.junit.Assert.assertEquals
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

/** #2484 the shared scaffold's bar is Home, AI, Settings: Home shows the generated grid, Settings every parent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeSettingsBar2484Test {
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

    private val sections = listOf(NavSection("files", "Files", "folder", listOf(NavPage("recent", "Recent", "history"))))
    private var picked: HierarchyEntry? = null
    private var configs = 0

    private fun show() = compose.setContent {
        NavBarTopFirstRowScaffold(
            title = "Files", hierarchy = titleHierarchy(sections.first(), null), sections = sections,
            onNavigate = { picked = it }, onAccount = {}, onConfigs = { configs++ }, appName = "App",
        ) { Text("page") }
    }

    private fun tap(tag: String) { compose.onNodeWithTag(tag).performClick(); compose.waitForIdle() }

    @Test fun `Home opens the grid of the declared pages and a tile opens its page`() {
        show()
        tap(TopFirstRowTags.HOME)
        compose.onNodeWithTag(FleetHomeTags.SCREEN).assertIsDisplayed()
        tap(FleetHomeTags.tile("files", "recent"))
        assertEquals("recent" to "files", picked?.let { it.id to it.sectionId })
        compose.onNodeWithTag(FleetHomeTags.SCREEN).assertDoesNotExist()
    }

    @Test fun `Settings carries every parent, UI and Source are drawn and Apps Configs opens the app's own`() {
        show()
        tap(TopFirstRowTags.SETTINGS)
        for (p in FleetSettingsPage.entries) compose.onNodeWithTag(FleetSettingsTags.parent(p)).assertExists()
        tap(FleetSettingsTags.parent(FleetSettingsPage.Ui))
        compose.onNodeWithTag(FleetUiTags.PAGE).assertIsDisplayed()
        tap(FleetSettingsTags.parent(FleetSettingsPage.Source))
        compose.onNodeWithTag(FleetSourceTags.PAGE).assertIsDisplayed()
        tap(FleetSettingsTags.parent(FleetSettingsPage.AppsConfigs))
        assertEquals(1, configs)
        compose.onNodeWithTag(FleetSettingsTags.SCREEN).assertDoesNotExist()
    }

    @Test fun `the app's Configs section reads as the Apps Configs subpage of Settings, its page untouched`() {
        val configsSection = NavSection("configs", "Configs", "settings")
        compose.setContent {
            NavBarTopFirstRowScaffold(
                title = "Configs", hierarchy = titleHierarchy(configsSection, null), sections = sections + configsSection,
                onNavigate = {}, onAccount = {}, onConfigs = { configs++ }, appName = "App",
            ) { Text("every field of the app's configs") }
        }
        compose.onNodeWithTag(FleetSettingsTags.STRIP).assertIsDisplayed()
        for (p in FleetSettingsPage.entries) compose.onNodeWithTag(FleetSettingsTags.stripParent(p)).assertExists()
        compose.onNodeWithText("every field of the app's configs").assertIsDisplayed()
        tap(FleetSettingsTags.stripParent(FleetSettingsPage.Source))
        compose.onNodeWithTag(FleetSourceTags.PAGE).assertIsDisplayed()
    }
}
