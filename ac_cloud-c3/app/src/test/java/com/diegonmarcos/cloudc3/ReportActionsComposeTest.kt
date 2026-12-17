package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudc3.pages.HealthBoard
import com.diegonmarcos.cloudc3.pages.HealthPageScreen
import com.diegonmarcos.cloudc3.pages.HealthPageUi
import com.diegonmarcos.cloudc3.pages.HealthDetailHost
import com.diegonmarcos.cloudc3.pages.ReportBar
import com.diegonmarcos.cloudc3.pages.ReportController
import com.diegonmarcos.cloudc3.pages.ReportMd
import com.diegonmarcos.cloudc3.pages.ReportTags
import com.diegonmarcos.cloudc3.pages.VpnModel
import com.diegonmarcos.cloudc3.pages.VpnScreen
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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
 * The report actions, DRAWN and tapped (#2155, #2167): "Export .md" and "Copy" in the header of Health > Summary only, in the header of every VPN page,
 * and the same pair on the Routing pages. A tap builds the report and hands it to the clipboard or the file picker, named kind-report-yyyyMMdd-HHmm.md.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReportActionsComposeTest {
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
    private val now = 1_800_000_000_000L
    private val inline: HealthDetailHost = { _, content -> content() }
    private val copied = ArrayList<String>()
    private val saved = ArrayList<Pair<String, String>>()

    private fun controller(kind: String, text: String = "# $kind\n") =
        ReportController(CoroutineScope(Dispatchers.Unconfined), kind, { text }, { copied += it; true }, { n, t -> saved += n to t }, { now })

    private fun board(page: String) = HealthBoard.Board(page, emptyList(), HealthBoard.counts(emptyList()), HealthBoard.Stamp(now - 300_000, emptyList(), false), HealthBoard.label(page), HealthBoard.Tone.UNKNOWN)

    @Test fun `Health Summary draws Export and Copy and each does its work`() {
        val c = controller("health", "# Cloud C3 Health report\nall five pages\n")
        compose.setContent { CloudKitTheme(palette) { HealthPageScreen(HealthPageUi(board(HealthBoard.SUMMARY), now), {}, { _, _ -> }, detailHost = inline, report = c) } }
        compose.onNodeWithTag(ReportTags.export("health")).assertTextEquals("Export .md")
        compose.onNodeWithTag(ReportTags.copy("health")).assertTextEquals("Copy")
        compose.onNodeWithTag(ReportTags.copy("health")).performClick()
        assertEquals(listOf("# Cloud C3 Health report\nall five pages\n"), copied)
        compose.waitForIdle()
        compose.onNodeWithTag(ReportTags.note("health")).assertExists()
        compose.onNodeWithTag(ReportTags.export("health")).performClick()
        assertEquals(listOf(ReportMd.fileName("health", now) to "# Cloud C3 Health report\nall five pages\n"), saved)
        assertTrue(Regex("health-report-\\d{8}-\\d{4}\\.md").matches(saved.single().first))
    }

    @Test fun `the four area pages carry no report action - it is Summary's, covering all five`() {
        val c = controller("health")
        var page by mutableStateOf(HealthBoard.INFRA)
        compose.setContent { CloudKitTheme(palette) { HealthPageScreen(HealthPageUi(board(page), now), {}, { _, _ -> }, detailHost = inline, report = c) } }
        HealthBoard.AREAS.forEach { p ->
            page = p
            compose.waitForIdle()
            compose.onAllNodesWithTag(ReportTags.export("health")).assertCountEquals(0)
            compose.onAllNodesWithTag(ReportTags.copy("health")).assertCountEquals(0)
        }
    }

    @Test fun `every VPN page draws the pair in its header`() {
        val dir = FleetFixtures.moduleDir()
        val mesh = Json.parseToJsonElement(File(dir, "data/mesh.json").readText()).jsonObject
        val cfg = VpnModel.cfg(Json.parseToJsonElement(File(dir, "data/ops_maps.json").readText()).jsonObject)
        val c = controller("vpn", "# Cloud C3 VPN report\n")
        var view by mutableStateOf("health")
        compose.setContent { CloudKitTheme(palette) { VpnScreen(view, mesh, cfg, null, "not read yet", emptyList(), report = c) } }
        listOf("health", "tiers", "peers", "keys").forEach { v ->
            view = v
            compose.waitForIdle()
            compose.onNodeWithTag(ReportTags.export("vpn")).assertTextEquals("Export .md")
            compose.onNodeWithTag(ReportTags.copy("vpn")).assertTextEquals("Copy")
        }
        compose.onNodeWithTag(ReportTags.copy("vpn")).performClick()
        assertEquals(listOf("# Cloud C3 VPN report\n"), copied)
    }

    @Test fun `the Routing bar copies and exports its own report`() {
        val c = controller("routing", "# Cloud C3 Routing report\n")
        compose.setContent { CloudKitTheme(palette) { ReportBar(c) } }
        compose.onNodeWithTag(ReportTags.export("routing")).performClick()
        assertEquals(ReportMd.fileName("routing", now), saved.single().first)
        compose.onNodeWithTag(ReportTags.copy("routing")).performClick()
        assertEquals(listOf("# Cloud C3 Routing report\n"), copied)
    }
}
