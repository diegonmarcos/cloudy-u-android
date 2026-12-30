package com.diegonmarcos.uibaseline

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.fleetconfigs.FleetSettingsPage
import com.diegonmarcos.superapp.fleetconfigs.FleetSettingsTags
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.TopFirstRowTags
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.testshots.Shots
import com.github.takahirom.roborazzi.captureRoboImage
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2484 Settings as Cloud Me, Calc and Cloud C3 draw it, from each app's own build.json: the shared first row, the parents on the
 * shared page bar and the page inline. It asserts both bars are there, then saves build/outputs/roborazzi/settings/<app>-<page>.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-port-420dpi")
class SettingsShots {
    @get:Rule val compose = createComposeRule()

    private fun shots(app: String, name: String) {
        val repo = File(System.getProperty("baseline.repo") ?: "../../..")
        val ui = JSONObject(File(repo, "$app/build.json").readText()).getJSONObject("ui")
        val decl = NavDecl.parse(ui.getJSONArray("sections"), ui.optJSONArray("bottom_nav")?.toString() ?: "", ui.optString("default_section"))
        val first = decl.sections.first()
        compose.setContent {
            NavBarTopFirstRowScaffold(
                title = first.label, hierarchy = titleHierarchy(first, null), sections = decl.sections,
                onNavigate = {}, onAccount = {}, onConfigs = {}, appName = name,
            ) { Text("$name page", Modifier.fillMaxSize()) }
        }
        compose.onNodeWithTag(TopFirstRowTags.SETTINGS).performClick()
        for (page in listOf(FleetSettingsPage.DefaultConfigs, FleetSettingsPage.Ui)) {
            compose.onNodeWithTag(FleetSettingsTags.parent(page)).performScrollTo().performClick()
            compose.waitForIdle()
            compose.onNodeWithTag(TopFirstRowTags.ROW).assertIsDisplayed()
            compose.onNodeWithTag(FleetSettingsTags.PARENTS).assertIsDisplayed()
            val path = "build/outputs/roborazzi/settings/$app-${page.id}.png"
            compose.onRoot().fetchSemanticsNode().size.let { Shots.record(File(path), it.width, it.height) { own -> compose.onRoot().captureRoboImage(own.path) } }
        }
    }

    @Test fun cloudMe() = shots("ac_cloud-me", "Cloud Me")
    @Test fun calc() = shots("ac_cloud-calc", "Cloud Calc")
    @Test fun cloudC3() = shots("ac_cloud-c3", "Cloud C3")
}
