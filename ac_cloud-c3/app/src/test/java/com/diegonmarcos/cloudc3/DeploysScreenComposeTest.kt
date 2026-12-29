package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudc3.pages.DeploysExport
import com.diegonmarcos.cloudc3.pages.DeploysModel
import com.diegonmarcos.cloudc3.pages.DeploysScreen
import com.diegonmarcos.cloudc3.pages.DeploysTags
import com.diegonmarcos.cloudc3.pages.DeploysUi
import com.diegonmarcos.cloudc3.pages.StoresBoard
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

/** #2459 the page driven: the view switch changes the grouping, a chip filters, an export hands the table on, a row opens its detail. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeploysScreenComposeTest {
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

    private val palette = KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Cyan, Color.Gray, Color.Black)

    private fun item(name: String, flags: Set<String>) = DeploysModel.Item(
        name, name, DeploysModel.Kind.CONTAINER, "oci-apps", "ALWAYS", listOf("Cloudy-C3", "Infra Apps"), mapOf("host" to DeploysModel.Cell("oci-apps")), flags, StoresBoard.Tone.OK,
        StoresBoard.Row(name, "oci-apps", "matches", StoresBoard.Tone.OK, name, "detail of $name"), name,
    )

    @Test
    fun `view switch, chip, export and detail`() {
        val exports = mutableListOf<DeploysExport>()
        var view by mutableStateOf("category")
        val ui = DeploysUi(DeploysModel.Page.DEPLOYED, listOf(item("alpha", setOf("running")), item("beta", setOf("drift"))), emptyList(), "06:41", "docker", "abc")
        compose.setContent {
            CloudKitTheme(palette) {
                DeploysScreen(ui, view, { view = it }, {}, { "" }, { exports += it }, detailHost = { _, content -> content() })
            }
        }
        compose.onNodeWithTag(DeploysTags.head("/Cloudy-C3")).assertIsDisplayed()
        compose.onNodeWithTag(DeploysTags.view("host")).performClick()
        compose.onNodeWithTag(DeploysTags.head("oci-apps/Always on")).assertIsDisplayed()
        compose.onNodeWithTag(DeploysTags.export("csv")).performClick()
        assertEquals("c3-deployed.csv", exports.single().fileName)
        assertTrue(exports.single().text.contains("alpha") && exports.single().text.contains("beta"))
        compose.onNodeWithTag(DeploysTags.chip("drift")).performClick()
        compose.onNodeWithTag(DeploysTags.row("alpha")).assertDoesNotExist()
        compose.onNodeWithTag(DeploysTags.row("beta")).performClick()
        compose.onNodeWithText("detail of beta").assertIsDisplayed()
    }

    @Test
    fun `#2466 the Map view shows blocks and legend, zooms, goes back and exports the legend rows`() {
        val exports = mutableListOf<DeploysExport>()
        var view by mutableStateOf("category")
        fun sized(name: String, disk: Double) = item(name, emptySet()).copy(metrics = mapOf("disk" to disk))
        val ui = DeploysUi(DeploysModel.Page.DECLARED, listOf(sized("alpha", 3000.0), sized("beta", 1000.0)), emptyList(), "06:41", "docker", "abc")
        compose.setContent {
            CloudKitTheme(palette) {
                DeploysScreen(ui, view, { view = it }, {}, { "" }, { exports += it }, detailHost = { _, content -> content() })
            }
        }
        compose.onNodeWithTag(DeploysTags.present("map")).performClick()
        assertEquals("category|map", view)
        compose.onNodeWithTag(DeploysTags.MAP).assertIsDisplayed()
        compose.onNodeWithTag(DeploysTags.block("Cloudy-C3")).assertIsDisplayed()
        compose.onNodeWithTag(DeploysTags.export("csv")).performClick()
        assertEquals("c3-declared-map-disk.csv", exports.single().fileName)
        assertTrue(exports.single().text.contains("Share") && exports.single().text.contains("Cloudy-C3"))
        compose.onNodeWithTag(DeploysTags.legend("Cloudy-C3")).performClick()
        compose.onNodeWithTag(DeploysTags.crumb(1)).assertIsDisplayed()
        compose.onNodeWithTag(DeploysTags.MAP_UP).performClick()
        compose.onNodeWithTag(DeploysTags.crumb(1)).assertDoesNotExist()
        compose.onNodeWithTag(DeploysTags.present("table")).performClick()
        compose.onNodeWithTag(DeploysTags.row("alpha")).assertIsDisplayed()
    }
}
